package com.alushestore.viewmodel

import com.alushestore.audio.Sonido
import com.alushestore.audio.Sonidos
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.alushestore.data.local.entities.AbonoEntity
import com.alushestore.data.local.entities.ApartadoConAbonos
import com.alushestore.data.local.entities.ApartadoEntity
import com.alushestore.data.local.entities.ClienteEntity
import com.alushestore.data.local.entities.ClienteResumen
import com.alushestore.data.local.entities.EstadoApartado
import com.alushestore.data.local.entities.MetodoPago
import com.alushestore.data.local.entities.TipoApartado
import com.alushestore.data.repository.AlusheRepository
import com.alushestore.data.remote.CatalogoRemotoService
import com.alushestore.data.remote.ProductoRemoto
import com.alushestore.data.repository.ResultadoMovimiento
import com.alushestore.domain.ProductoUnificado
import com.alushestore.domain.ResumenBaja
import com.google.api.client.googleapis.extensions.android.gms.auth.UserRecoverableAuthIOException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class ClientesUiState(
    val clientes: List<ClienteEntity> = emptyList(),
    /** clienteId → apartados pendientes y saldo por cobrar */
    val resumenes: Map<Long, ClienteResumen> = emptyMap(),
    val totalPorCobrar: Double = 0.0,
    val totalPendientes: Int = 0,
    val isLoading: Boolean = true,
    val isRespaldando: Boolean = false,
    val mensaje: String? = null,
    val needsGoogleAccount: Boolean = false,
    val authConsentIntent: Intent? = null
)

data class ClienteDetalleUiState(
    val cliente: ClienteEntity? = null,
    val apartados: List<ApartadoConAbonos> = emptyList(),
    val saldoPendiente: Double = 0.0,
    val countPendientes: Int = 0,
    val isLoading: Boolean = true,
    val mensaje: String? = null
)

class ClientesViewModel(private val repository: AlusheRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(ClientesUiState())
    val uiState: StateFlow<ClientesUiState> = _uiState.asStateFlow()

    // ── Sheets ──
    private val _showAddClienteSheet = MutableStateFlow(false)
    val showAddClienteSheet: StateFlow<Boolean> = _showAddClienteSheet.asStateFlow()

    private val _clienteEditando = MutableStateFlow<ClienteEntity?>(null)
    val clienteEditando: StateFlow<ClienteEntity?> = _clienteEditando.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                repository.getAllClientes(),
                repository.getResumenPorCliente()
            ) { lista, resumenes ->
                Triple(lista, resumenes.associateBy { it.clienteId }, resumenes)
            }.collect { (lista, porCliente, resumenes) ->
                _uiState.update {
                    it.copy(
                        clientes = lista,
                        resumenes = porCliente,
                        totalPorCobrar = resumenes.sumOf { r -> r.saldo },
                        totalPendientes = resumenes.sumOf { r -> r.pendientes },
                        isLoading = false
                    )
                }
            }
        }
    }

    fun agregarCliente(nombre: String, telefono: String, notas: String) {
        if (nombre.isBlank()) return
        viewModelScope.launch {
            repository.agregarCliente(nombre, telefono, notas)
            Sonidos.reproducir(Sonido.LISTO)
            mostrarMensaje("Cliente agregado ✓")
        }
    }

    fun editarCliente(cliente: ClienteEntity) {
        viewModelScope.launch {
            repository.editarCliente(cliente)
            mostrarMensaje("Cliente actualizado ✓")
        }
    }

    // ── Baja de clientes ──────────────────────────────────────────────────────

    /** Cliente por dar de baja con lo que tiene detrás; null = sin diálogo */
    data class BajaPendiente(val cliente: ClienteEntity, val resumen: ResumenBaja)

    private val _baja = MutableStateFlow<BajaPendiente?>(null)
    val baja: StateFlow<BajaPendiente?> = _baja.asStateFlow()

    val archivados: StateFlow<List<ClienteEntity>> = repository.clientes.getClientesArchivados()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Reúne qué se conserva y qué cambia antes de preguntar */
    fun pedirBaja(cliente: ClienteEntity) {
        viewModelScope.launch { _baja.value = BajaPendiente(cliente, repository.clientes.resumenDeBaja(cliente.id)) }
    }

    fun cerrarBaja() { _baja.value = null }

    fun confirmarBaja(cliente: ClienteEntity, devolvioDinero: Boolean) {
        _baja.value = null
        viewModelScope.launch {
            try {
                val r = repository.eliminarCliente(cliente, devolvioDinero)
                val almacen = r.almacen
                Sonidos.reproducir(if (almacen is ResultadoMovimiento.Rechazado) Sonido.ERROR else Sonido.QUITAR)
                mostrarMensaje(
                    when {
                        r.borrado -> "Cliente eliminado"
                        almacen is ResultadoMovimiento.Rechazado ->
                            "Archivado, pero el almacén no aceptó una pieza: ${almacen.motivo}. Revisa el stock"
                        almacen is ResultadoMovimiento.Encolado ->
                            "Cliente archivado — el almacén se ajusta al volver el internet"
                        else -> "Cliente archivado ✓ · su historial se conserva"
                    }
                )
            } catch (e: Exception) {
                Sonidos.reproducir(Sonido.ERROR)
                mostrarMensaje("No se pudo dar de baja: ${e.message}")
            }
        }
    }

    fun restaurarCliente(cliente: ClienteEntity) {
        viewModelScope.launch {
            repository.clientes.restaurarCliente(cliente.id)
            Sonidos.reproducir(Sonido.LISTO)
            mostrarMensaje("${cliente.nombre} está de vuelta ✓")
        }
    }

    // ── Respaldo manual en Drive ──────────────────────────────────────────────

    fun respaldarEnDrive() {
        viewModelScope.launch {
            if (!repository.tieneDriveService()) {
                _uiState.update { it.copy(needsGoogleAccount = true) }
                return@launch
            }
            _uiState.update { it.copy(isRespaldando = true) }
            val result = repository.respaldarClientes()
            val ex = result.exceptionOrNull()
            when {
                result.isSuccess -> mostrarMensaje("Clientes respaldados en Google Drive ✓")
                ex is UserRecoverableAuthIOException ->
                    _uiState.update { it.copy(authConsentIntent = ex.intent) }
                else -> mostrarMensaje("Error al respaldar: ${ex?.message}")
            }
            _uiState.update { it.copy(isRespaldando = false) }
        }
    }

    fun onCuentaSeleccionada(accountName: String, context: Context) {
        repository.inicializarDriveService(context, accountName)
        _uiState.update { it.copy(needsGoogleAccount = false) }
        respaldarEnDrive()
    }

    fun onPickAccountCancelled() {
        _uiState.update { it.copy(needsGoogleAccount = false) }
    }

    fun onAuthGranted() {
        _uiState.update { it.copy(authConsentIntent = null) }
        respaldarEnDrive()
    }

    fun onAuthConsentMostrado() {
        _uiState.update { it.copy(authConsentIntent = null) }
    }

    fun abrirAddClienteSheet() { _showAddClienteSheet.value = true }
    fun cerrarAddClienteSheet() { _showAddClienteSheet.value = false }

    fun abrirEditClienteSheet(cliente: ClienteEntity) { _clienteEditando.value = cliente }
    fun cerrarEditClienteSheet() { _clienteEditando.value = null }

    fun mensajeMostrado() = _uiState.update { it.copy(mensaje = null) }
    private fun mostrarMensaje(msg: String) = _uiState.update { it.copy(mensaje = msg) }
}

class ClienteDetalleViewModel(
    private val repository: AlusheRepository,
    private val clienteId: Long
) : ViewModel() {

    private val _uiState = MutableStateFlow(ClienteDetalleUiState())
    val uiState: StateFlow<ClienteDetalleUiState> = _uiState.asStateFlow()

    private val _showAddApartadoSheet = MutableStateFlow(false)
    val showAddApartadoSheet: StateFlow<Boolean> = _showAddApartadoSheet.asStateFlow()

    private val _apartadoEditando = MutableStateFlow<ApartadoConAbonos?>(null)
    val apartadoEditando: StateFlow<ApartadoConAbonos?> = _apartadoEditando.asStateFlow()

    private val _apartadoParaAbonar = MutableStateFlow<ApartadoConAbonos?>(null)
    val apartadoParaAbonar: StateFlow<ApartadoConAbonos?> = _apartadoParaAbonar.asStateFlow()

    private val _apartadoParaEntregar = MutableStateFlow<ApartadoConAbonos?>(null)
    val apartadoParaEntregar: StateFlow<ApartadoConAbonos?> = _apartadoParaEntregar.asStateFlow()

    private val catalogoRemoto = CatalogoRemotoService()
    private val _catalogoWeb = MutableStateFlow<List<ProductoRemoto>>(emptyList())

    /**
     * El catálogo completo, del teléfono y del almacén compartido, para poder
     * apartar una pieza concreta en vez de sólo escribir una descripción.
     *
     * Leer el catálogo web no necesita sesión: la política `lectura_publica` de
     * Supabase deja hacer SELECT con la clave publishable. Emparejar sólo hace
     * falta para escribir, y eso ya lo resuelve la cola si no hay sesión.
     */
    val productosCatalogo: StateFlow<List<ProductoUnificado>> = combine(
        repository.inventario.getProductosActivos(),
        _catalogoWeb,
        repository.cola.comprometidoPorProducto()
    ) { locales, remotos, comprometido ->
        // Lo archivado en la web no se ofrece; fusionar sigue recibiendo todo
        ProductoUnificado.paraElegir(ProductoUnificado.fusionar(locales.filter { it.activo }, remotos))
            .map { p ->
                val pend = p.idRemoto?.let { comprometido[it] } ?: 0
                if (pend > 0) p.copy(stockDisponible = (p.stockDisponible - pend).coerceAtLeast(0)) else p
            }
            .filter { it.stockDisponible > 0 }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        cargarCatalogoWeb()
        viewModelScope.launch {
            combine(
                repository.getClienteById(clienteId),
                repository.getApartadosConAbonosByCliente(clienteId),
                repository.getSaldoPendienteByCliente(clienteId),
                repository.getCountPendientesByCliente(clienteId)
            ) { cliente, apartadosConAbonos, saldo, count ->
                ClienteDetalleUiState(
                    cliente = cliente,
                    apartados = apartadosConAbonos,
                    saldoPendiente = saldo ?: 0.0,
                    countPendientes = count,
                    isLoading = false
                )
            }.collect { nuevo ->
                // Conserva el mensaje en curso al refrescar los datos
                _uiState.update { nuevo.copy(mensaje = it.mensaje) }
            }
        }
    }

    /**
     * Crea el apartado o pedido unificando stock local, almacén compartido y
     * registro opcional del anticipo en la base activa con método de pago y vendedor.
     */
    fun agregarApartado(
        descripcion: String,
        monto: Double,
        anticipo: Double,
        notas: String,
        tipo: TipoApartado,
        vincularBaseActiva: Boolean = true,
        metodoPago: MetodoPago = MetodoPago.EFECTIVO,
        producto: ProductoUnificado? = null,
        /** Piezas del carrito: si trae, es un apartado de varias piezas */
        piezas: List<com.alushestore.data.repository.CartItem> = emptyList()
    ) {
        if (descripcion.isBlank() && piezas.isEmpty()) return
        viewModelScope.launch {
            try {
                val baseId = if (anticipo > 0.0 && vincularBaseActiva) {
                    repository.getBaseActivaSync()?.id ?: repository.crearBase("Mi primera base")
                } else null

                val vendedor = repository.vendedorActivo.ifBlank { "PRINCIPAL" }

                if (piezas.isNotEmpty()) {
                    val r = repository.clientes.crearApartadoConPiezas(
                        clienteId = clienteId,
                        piezas = piezas,
                        monto = monto,
                        anticipo = anticipo,
                        notas = notas,
                        baseId = baseId,
                        vendedor = vendedor,
                        metodoPago = if (anticipo > 0.0) metodoPago.name else null
                    )
                    if (r.almacen != null) cargarCatalogoWeb()
                    val n = piezas.sumOf { it.cantidad }
                    Sonidos.reproducir(Sonido.LISTO)
                    mostrarMensaje(
                        if (r.almacen is ResultadoMovimiento.Encolado)
                            "Apartado de $n piezas creado — el almacén se ajusta al volver el internet"
                        else "Apartado de $n piezas creado y reservado ✓"
                    )
                    return@launch
                }

                val r = repository.clientes.crearApartado(
                    clienteId = clienteId,
                    descripcion = descripcion,
                    monto = monto,
                    anticipo = anticipo,
                    notas = notas,
                    tipo = tipo,
                    producto = producto,
                    baseId = baseId,
                    vendedor = vendedor,
                    metodoPago = if (anticipo > 0.0) metodoPago.name else null
                )

                if (r.almacen != null) cargarCatalogoWeb()

                val mensaje = when {
                    tipo == TipoApartado.PEDIDO ->
                        if (anticipo > 0.0 && baseId != null) "Pedido y anticipo registrados ✓" else "Pedido agregado ✓"
                    r.almacen is ResultadoMovimiento.Encolado ->
                        "Apartado creado — la pieza se descuenta del almacén al volver el internet"
                    r.almacen != null && r.reservoLocal ->
                        "Apartado creado y pieza reservada (local y almacén compartido) ✓"
                    r.almacen != null ->
                        "Apartado creado y pieza sacada del almacén compartido ✓"
                    r.reservoLocal ->
                        "Apartado creado y pieza reservada ✓"
                    else ->
                        if (anticipo > 0.0 && baseId != null) "Apartado y anticipo registrados ✓" else "Apartado agregado ✓"
                }

                Sonidos.reproducir(Sonido.LISTO)
                mostrarMensaje(mensaje)
            } catch (e: Exception) {
                Sonidos.reproducir(Sonido.ERROR)
                mostrarMensaje("No se creó el apartado: ${e.message}")
            }
        }
    }

    fun cargarCatalogoWeb() {
        viewModelScope.launch {
            catalogoRemoto.listarProductos().getOrNull()?.let { _catalogoWeb.value = it }
        }
    }

    fun editarApartado(apartado: ApartadoEntity) {
        viewModelScope.launch {
            repository.editarApartado(apartado)
            mostrarMensaje("Actualizado ✓")
        }
    }

    fun eliminarApartado(apartadoId: Long, devolvioDinero: Boolean = false) {
        viewModelScope.launch {
            val r = repository.clientes.eliminarApartado(apartadoId, devolvioDinero)
            if (r != null) cargarCatalogoWeb()
            Sonidos.reproducir(Sonido.QUITAR)
            mostrarMensaje(
                when (r) {
                    is ResultadoMovimiento.Encolado ->
                        "Eliminado — la pieza vuelve al almacén al volver el internet"
                    is ResultadoMovimiento.Rechazado ->
                        "Eliminado, pero el almacén no aceptó la pieza de vuelta: ${r.motivo}. Revisa el stock en Inventario"
                    else -> "Eliminado"
                }
            )
        }
    }

    fun confirmarEntrega(
        apartadoId: Long,
        teniaSaldo: Boolean,
        liquidarSaldo: Boolean = true,
        vincularBaseActiva: Boolean = true,
        metodoPago: MetodoPago = MetodoPago.EFECTIVO
    ) {
        viewModelScope.launch {
            try {
                val baseId = if (teniaSaldo && liquidarSaldo && vincularBaseActiva) {
                    repository.getBaseActivaSync()?.id ?: repository.crearBase("Mi primera base")
                } else null
                val vendedor = repository.vendedorActivo.ifBlank { "PRINCIPAL" }

                when (val r = repository.clientes.entregarApartado(
                    apartadoId = apartadoId,
                    liquidarSaldo = liquidarSaldo,
                    baseId = baseId,
                    metodoPago = if (liquidarSaldo) metodoPago.name else null,
                    vendedor = vendedor
                )) {
                    is ResultadoMovimiento.Rechazado -> {
                        Sonidos.reproducir(Sonido.ERROR)
                        mostrarMensaje("No se pudo: ${r.motivo}")
                        }
                    else -> {
                        val msg = when {
                            teniaSaldo && liquidarSaldo && baseId != null ->
                                "Saldo liquidado en caja y marcado como entregado ✓"
                            teniaSaldo && liquidarSaldo ->
                                "Saldo liquidado y marcado como entregado ✓"
                            else ->
                                "Marcado como entregado ✓"
                        }
                        Sonidos.reproducir(Sonido.LISTO)
                        mostrarMensaje(msg)
                    }
                }
            } catch (e: Exception) {
                Sonidos.reproducir(Sonido.ERROR)
                mostrarMensaje("Error al entregar: ${e.message}")
            }
        }
    }

    /** Agrega o quita piezas de un apartado pendiente (y ajusta su total) */
    fun editarPiezas(
        apartadoId: Long,
        carrito: List<com.alushestore.data.repository.CartItem>,
        monto: Double,
        notas: String
    ) {
        viewModelScope.launch {
            try {
                val r = repository.clientes.editarPiezas(apartadoId, carrito, monto, notas)
                if (r != null) cargarCatalogoWeb()
                Sonidos.reproducir(if (r is ResultadoMovimiento.Rechazado) Sonido.ERROR else Sonido.LISTO)
                mostrarMensaje(
                    when (r) {
                        is ResultadoMovimiento.Rechazado -> "No se cambió: ${r.motivo}"
                        ResultadoMovimiento.Encolado -> "Apartado actualizado — el almacén se ajusta al volver el internet"
                        else -> "Apartado actualizado ✓"
                    }
                )
            } catch (e: Exception) {
                Sonidos.reproducir(Sonido.ERROR)
                mostrarMensaje("No se cambió el apartado: ${e.message}")
            }
        }
    }

    /**
     * Entrega todas o sólo algunas piezas de un apartado de varias piezas.
     * @param seleccion id de pieza → cuántas se lleva hoy
     */
    fun entregarPiezas(
        apartadoId: Long,
        seleccion: Map<Long, Int>,
        cobrar: Double,
        vincularBaseActiva: Boolean,
        metodoPago: MetodoPago
    ) {
        if (seleccion.values.sum() <= 0) return
        viewModelScope.launch {
            try {
                val baseId = if (cobrar > 0.0 && vincularBaseActiva) {
                    repository.getBaseActivaSync()?.id ?: repository.crearBase("Mi primera base")
                } else null
                val r = repository.clientes.entregarPiezas(
                    apartadoId = apartadoId,
                    seleccion = seleccion,
                    cobrar = cobrar,
                    baseId = baseId,
                    metodoPago = if (cobrar > 0.0) metodoPago.name else null,
                    vendedor = repository.vendedorActivo.ifBlank { "PRINCIPAL" }
                )
                val cobro = if (cobrar > 0.0) " · cobrado ${"$%,.2f".format(cobrar)}" else ""
                Sonidos.reproducir(Sonido.LISTO)
                mostrarMensaje(
                    if (r.completo) "Apartado entregado completo ✓$cobro"
                    else "Entregadas ${seleccion.values.sum()} piezas, el resto sigue apartado ✓$cobro"
                )
            } catch (e: Exception) {
                Sonidos.reproducir(Sonido.ERROR)
                mostrarMensaje("No se pudo entregar: ${e.message}")
            }
        }
    }

    fun marcarEntregado(apartado: ApartadoEntity) {
        cambiarEstado(apartado, EstadoApartado.ENTREGADO, "Marcado como entregado ✓")
    }

    fun marcarCancelado(apartado: ApartadoEntity) {
        cambiarEstado(apartado, EstadoApartado.CANCELADO, "Apartado cancelado")
    }

    fun reactivar(apartado: ApartadoEntity) {
        cambiarEstado(apartado, EstadoApartado.PENDIENTE, "Reactivado ✓")
    }

    /**
     * Cambia el estado y devuelve/reserva la pieza, según corresponda.
     */
    private fun cambiarEstado(
        apartado: ApartadoEntity,
        nuevoEstado: EstadoApartado,
        mensajeOk: String
    ) {
        viewModelScope.launch {
            when (val r = repository.clientes.cambiarEstadoApartado(apartado, nuevoEstado)) {
                is ResultadoMovimiento.Rechazado -> {
                    Sonidos.reproducir(Sonido.ERROR)
                    mostrarMensaje("No se pudo: ${r.motivo}")
                    }
                is ResultadoMovimiento.Encolado -> {
                    cargarCatalogoWeb()
                    Sonidos.reproducir(if (nuevoEstado == EstadoApartado.CANCELADO) Sonido.QUITAR else Sonido.LISTO)
                    mostrarMensaje("$mensajeOk — la pieza del almacén se ajusta al volver el internet")
                }
                else -> {
                    if (apartado.productoRemotoId != null) cargarCatalogoWeb()
                    Sonidos.reproducir(if (nuevoEstado == EstadoApartado.CANCELADO) Sonido.QUITAR else Sonido.LISTO)
                    mostrarMensaje(mensajeOk)
                }
            }
        }
    }

    fun registrarAbono(
        apartadoId: Long,
        monto: Double,
        nota: String = "",
        vincularBaseActiva: Boolean = false,
        metodoPago: MetodoPago = MetodoPago.EFECTIVO
    ) {
        if (monto <= 0) return
        viewModelScope.launch {
            try {
                val baseId = if (vincularBaseActiva) {
                    repository.getBaseActivaSync()?.id ?: repository.crearBase("Mi primera base")
                } else null
                val vendedor = repository.vendedorActivo.ifBlank { "PRINCIPAL" }
                repository.registrarAbono(
                    apartadoId = apartadoId,
                    monto = monto,
                    nota = nota,
                    baseId = baseId,
                    metodoPago = metodoPago.name,
                    vendedor = vendedor
                )
                Sonidos.reproducir(Sonido.LISTO)
                mostrarMensaje(if (baseId != null) "Abono registrado en caja ✓" else "Abono registrado ✓")
            } catch (e: Exception) {
                // Antes una falla aquí cerraba la app
                Sonidos.reproducir(Sonido.ERROR)
                mostrarMensaje("No se registró el abono: ${e.message}")
            }
        }
    }

    fun eliminarAbono(abono: AbonoEntity) {
        viewModelScope.launch {
            repository.eliminarAbono(abono)
            Sonidos.reproducir(Sonido.QUITAR)
            mostrarMensaje("Abono eliminado")
        }
    }

    fun abrirAddApartadoSheet() { _showAddApartadoSheet.value = true }
    fun cerrarAddApartadoSheet() { _showAddApartadoSheet.value = false }

    fun abrirEditApartadoSheet(apartado: ApartadoConAbonos) { _apartadoEditando.value = apartado }
    fun cerrarEditApartadoSheet() { _apartadoEditando.value = null }

    fun abrirAbonarSheet(apartado: ApartadoConAbonos) { _apartadoParaAbonar.value = apartado }
    fun cerrarAbonarSheet() { _apartadoParaAbonar.value = null }

    fun abrirEntregarSheet(apartado: ApartadoConAbonos) { _apartadoParaEntregar.value = apartado }
    fun cerrarEntregarSheet() { _apartadoParaEntregar.value = null }

    private val _apartadoParaComprobante = MutableStateFlow<ApartadoConAbonos?>(null)
    val apartadoParaComprobante: StateFlow<ApartadoConAbonos?> = _apartadoParaComprobante.asStateFlow()

    fun abrirComprobante(apartado: ApartadoConAbonos) { _apartadoParaComprobante.value = apartado }
    fun cerrarComprobante() { _apartadoParaComprobante.value = null }

    fun mensajeMostrado() = _uiState.update { it.copy(mensaje = null) }
    private fun mostrarMensaje(msg: String) = _uiState.update { it.copy(mensaje = msg) }
}

class ClientesViewModelFactory(private val repository: AlusheRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return ClientesViewModel(repository) as T
    }
}

class ClienteDetalleViewModelFactory(
    private val repository: AlusheRepository,
    private val clienteId: Long
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return ClienteDetalleViewModel(repository, clienteId) as T
    }
}
