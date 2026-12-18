package com.alushestore.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.alushestore.data.local.ActiveUserManager
import com.alushestore.data.local.RecordatoriosManager
import com.alushestore.data.local.entities.EntregaEntity
import com.alushestore.data.local.entities.MetodoPago
import com.alushestore.data.remote.CatalogoRemotoService
import com.alushestore.data.remote.ProductoRemoto
import com.alushestore.data.remote.PuntoEntrega
import com.alushestore.data.remote.PuntosEntregaService
import com.alushestore.data.repository.AlusheRepository
import com.alushestore.data.repository.ResultadoEntrega
import com.alushestore.domain.ProductoUnificado
import com.alushestore.workers.AgendaRecordatorios
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Calendar

/** Un apartado pendiente listo para agendarse, con su cliente y su foto */
data class ApartadoAgendable(
    val apartadoId: Long,
    val clienteNombre: String,
    val telefono: String,
    val descripcion: String,
    val saldo: Double,
    val foto: String?
)

/** Un día de la franja de arriba */
data class DiaAgenda(val inicio: Long, val pendientes: Int)

@OptIn(ExperimentalCoroutinesApi::class)
class AgendaViewModel(
    private val repository: AlusheRepository,
    context: Context
) : ViewModel() {

    private val app = context.applicationContext
    private val agenda = requireNotNull(repository.agenda)
    private val puntosService = PuntosEntregaService(app)
    private val catalogoRemoto = CatalogoRemotoService()
    private val usuarios = ActiveUserManager.getInstance(app)
    private val recordatoriosManager = RecordatoriosManager.getInstance(app)

    val usuario1 = usuarios.usuario1
    val usuario2 = usuarios.usuario2
    val vendedorActivo = usuarios.vendedorActivo
    val recordatorios: StateFlow<Set<Int>> = recordatoriosManager.minutos

    private val _dia = MutableStateFlow(inicioDelDia(System.currentTimeMillis()))
    val dia: StateFlow<Long> = _dia.asStateFlow()

    /** Reloj de un minuto, para la cuenta regresiva de la siguiente parada */
    val ahora: StateFlow<Long> = flow {
        while (true) { emit(System.currentTimeMillis()); delay(30_000) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), System.currentTimeMillis())

    val entregasDelDia: StateFlow<List<EntregaEntity>> = _dia
        .flatMapLatest { agenda.entre(it, it + DIA) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Dos semanas desde hoy, con cuántas entregas pendientes tiene cada día */
    val franja: StateFlow<List<DiaAgenda>> = run {
        val hoy = inicioDelDia(System.currentTimeMillis())
        agenda.entre(hoy, hoy + DIAS_FRANJA * DIA).map { lista ->
            val porDia = lista.filter { it.esPendiente }.groupingBy { inicioDelDia(it.fecha) }.eachCount()
            (0 until DIAS_FRANJA).map { i -> val d = hoy + i * DIA; DiaAgenda(d, porDia[d] ?: 0) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _puntos = MutableStateFlow(puntosService.guardados())
    val puntos: StateFlow<List<PuntoEntrega>> = _puntos.asStateFlow()

    private val _catalogoWeb = MutableStateFlow<List<ProductoRemoto>>(emptyList())

    /**
     * Catálogo completo, archivados incluidos: sólo para buscar por id
     * (la foto de un apartado viejo cuyo producto se archivó en la web).
     */
    private val catalogoCompleto: StateFlow<List<ProductoUnificado>> = combine(
        repository.inventario.getProductosActivos(),
        _catalogoWeb
    ) { locales, remotos ->
        ProductoUnificado.fusionar(locales.filter { it.activo }, remotos)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Lo que se puede elegir para entregar: sin lo archivado en la web */
    val catalogo: StateFlow<List<ProductoUnificado>> = catalogoCompleto
        .map { ProductoUnificado.paraElegir(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val apartados: StateFlow<List<ApartadoAgendable>> = combine(
        agenda.apartadosPendientes(),
        repository.getAllClientes(),
        catalogoCompleto,
        agenda.piezasDeApartados()
    ) { apartados, clientes, productos, piezas ->
        val porId = clientes.associateBy { it.id }
        val fotoDePiezas = piezas.groupBy { it.apartadoId }
            .mapValues { (_, ps) -> ps.firstNotNullOfOrNull { it.fotoUrl?.takeIf { f -> f.isNotBlank() } } }
        apartados.map { a ->
            // Varias piezas: la foto de la primera que tenga; una pieza: la del catálogo
            val foto = fotoDePiezas[a.id] ?: productos.firstOrNull { p ->
                (a.productoId != null && p.idLocal == a.productoId) ||
                    (a.productoRemotoId != null && p.idRemoto == a.productoRemotoId)
            }?.urlImagen
            ApartadoAgendable(
                apartadoId = a.id,
                clienteNombre = porId[a.clienteId]?.nombre.orEmpty(),
                telefono = porId[a.clienteId]?.telefono.orEmpty(),
                descripcion = a.descripcion,
                saldo = a.saldo,
                foto = foto
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _mensaje = MutableStateFlow<String?>(null)
    val mensaje: StateFlow<String?> = _mensaje.asStateFlow()
    fun mensajeMostrado() { _mensaje.value = null }

    /** Entrega abierta en la hoja de detalle (también desde la notificación) */
    private val _enfocada = MutableStateFlow<EntregaEntity?>(null)
    val enfocada: StateFlow<EntregaEntity?> = _enfocada.asStateFlow()

    init {
        viewModelScope.launch { _puntos.value = puntosService.actualizar() }
        viewModelScope.launch { catalogoRemoto.listarProductos().getOrNull()?.let { _catalogoWeb.value = it } }
    }

    fun elegirDia(inicio: Long) { _dia.value = inicio }

    fun enfocar(entrega: EntregaEntity?) { _enfocada.value = entrega }

    /** Desde la notificación: abre esa entrega en su día */
    fun enfocarPorId(id: Long) {
        viewModelScope.launch {
            agenda.porId(id)?.let { e ->
                _dia.value = inicioDelDia(e.fecha)
                _enfocada.value = e
            }
        }
    }

    fun guardar(entrega: EntregaEntity) {
        viewModelScope.launch {
            agenda.guardar(entrega)
            _dia.value = inicioDelDia(entrega.fecha)
            com.alushestore.audio.Sonidos.reproducir(com.alushestore.audio.Sonido.LISTO)
            _mensaje.value = if (entrega.id == 0L) "Entrega agendada ✓" else "Entrega actualizada ✓"
        }
    }

    fun cancelar(entrega: EntregaEntity) {
        viewModelScope.launch {
            agenda.cancelar(entrega)
            _enfocada.value = null
            com.alushestore.audio.Sonidos.reproducir(com.alushestore.audio.Sonido.QUITAR)
            _mensaje.value = "Entrega cancelada"
        }
    }

    fun eliminar(entrega: EntregaEntity) {
        viewModelScope.launch {
            agenda.eliminar(entrega)
            _enfocada.value = null
            com.alushestore.audio.Sonidos.reproducir(com.alushestore.audio.Sonido.QUITAR)
            _mensaje.value = "Entrega eliminada"
        }
    }

    fun marcarEntregada(entrega: EntregaEntity, metodo: MetodoPago) {
        viewModelScope.launch {
            try {
                val baseId = repository.getBaseActivaSync()?.id ?: repository.crearBase("Mi primera base")
                // La venta se apunta a quien entregó, si es uno de los dos perfiles
                val perfiles = listOf(usuario1.value, usuario2.value)
                val vendedor = entrega.quienEntrega.takeIf { it in perfiles } ?: vendedorActivo.value
                when (val r = agenda.marcarEntregada(entrega, baseId, vendedor, metodo.name)) {
                    is ResultadoEntrega.Lista -> {
                        _enfocada.value = null
                        com.alushestore.audio.Sonidos.reproducir(com.alushestore.audio.Sonido.VENTA)
                        _mensaje.value = if (r.piezaEnCola) "Entregada ✓ · la pieza se descontará al volver el internet"
                        else "Entregada ✓ · venta registrada en la base"
                    }
                    is ResultadoEntrega.NoSePudo -> {
                        com.alushestore.audio.Sonidos.reproducir(com.alushestore.audio.Sonido.ERROR)
                        _mensaje.value = "No se registró: ${r.motivo}"
                    }
                }
            } catch (e: Exception) {
                com.alushestore.audio.Sonidos.reproducir(com.alushestore.audio.Sonido.ERROR)
                _mensaje.value = "No se registró la entrega: ${e.message}"
            }
        }
    }

    fun guardarRecordatorios(minutos: Set<Int>) {
        recordatoriosManager.guardar(minutos)
        viewModelScope.launch { AgendaRecordatorios.reprogramarTodas(app) }
        _mensaje.value = if (minutos.isEmpty()) "Recordatorios apagados" else "Recordatorios guardados ✓"
    }

    companion object {
        const val DIA = 24L * 60 * 60 * 1000
        const val DIAS_FRANJA = 14

        fun inicioDelDia(t: Long): Long = Calendar.getInstance().apply {
            timeInMillis = t
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}

class AgendaViewModelFactory(
    private val repository: AlusheRepository,
    private val context: Context
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return AgendaViewModel(repository, context) as T
    }
}
