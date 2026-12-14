package com.alushestore.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.alushestore.data.local.AlusheDatabase
import com.alushestore.data.local.entities.AbonoEntity
import com.alushestore.data.local.entities.ApartadoConAbonos
import com.alushestore.data.local.entities.ApartadoEntity
import com.alushestore.data.local.entities.ClienteEntity
import com.alushestore.data.local.entities.ClienteResumen
import com.alushestore.data.local.entities.DetalleVentaEntity
import com.alushestore.data.local.entities.EstadoApartado
import com.alushestore.data.local.entities.EstadoEntrega
import com.alushestore.data.local.entities.MetodoPago
import com.alushestore.data.local.entities.TipoApartado
import com.alushestore.data.local.entities.VentaEntity
import com.alushestore.domain.CalculadoraMetricas
import com.alushestore.domain.ProductoUnificado
import com.alushestore.ui.widgets.AlusheWidgetUpdater
import com.alushestore.workers.AgendaRecordatorios
import kotlinx.coroutines.flow.Flow

class ClientesRepository(
    private val db: AlusheDatabase,
    private val backupRepository: BackupRepository? = null,
    private val basesVentasRepository: BasesVentasRepository? = null,
    private val almacen: AlmacenCompartidoRepository? = null,
    private val appContext: Context? = null
) {

    // ── Clientes ──────────────────────────────────────────────────────────────

    fun getAllClientes(): Flow<List<ClienteEntity>> = db.clienteDao().getAllClientes()

    fun getClienteById(id: Long): Flow<ClienteEntity?> = db.clienteDao().getClienteById(id)

    fun getResumenPorCliente(): Flow<List<ClienteResumen>> = db.apartadoDao().getResumenPorCliente()

    suspend fun agregarCliente(nombre: String, telefono: String = "", notas: String = ""): Long {
        val id = db.clienteDao().insertCliente(
            ClienteEntity(nombre = nombre.trim(), telefono = telefono.trim(), notas = notas.trim())
        )
        backupRepository?.programarRespaldoClientes()
        return id
    }

    suspend fun editarCliente(cliente: ClienteEntity) {
        db.clienteDao().updateCliente(
            cliente.copy(
                nombre = cliente.nombre.trim(),
                telefono = cliente.telefono.trim(),
                notas = cliente.notas.trim()
            )
        )
        backupRepository?.programarRespaldoClientes()
    }

    /**
     * Borra al cliente con todos sus apartados (cascada de Room),
     * liberando stock reservado, revirtiendo abonos en bases abiertas y
     * cancelando entregas agendadas pendientes.
     */
    suspend fun eliminarCliente(cliente: ClienteEntity) {
        val apartados = db.apartadoDao().getApartadosByClienteSync(cliente.id)
        var tocoInventarioLocal = false
        apartados.forEach { ap ->
            if (ap.productoId != null && ap.estado == EstadoApartado.PENDIENTE) tocoInventarioLocal = true
            liberarPiezaSiPendiente(ap, "Cliente eliminado")
        }

        var quitoDeBase = false
        val entregasCanceladas = mutableListOf<Long>()
        db.withTransaction {
            for (ap in apartados) {
                db.abonoDao().getAbonosByApartadoSync(ap.id).forEach { abono ->
                    if (eliminarIngresoDeAbonoSiBaseAbierta(abono)) quitoDeBase = true
                }
                db.entregaDao().pendientesPorApartado(ap.id).forEach { entrega ->
                    db.entregaDao().actualizar(
                        entrega.copy(estado = EstadoEntrega.CANCELADA.name, apartadoId = null)
                    )
                    entregasCanceladas += entrega.id
                }
            }
            db.clienteDao().deleteCliente(cliente)
        }

        entregasCanceladas.forEach { id -> appContext?.let { AgendaRecordatorios.cancelar(it, id) } }
        if (quitoDeBase) refrescarWidgets()
        if (tocoInventarioLocal) backupRepository?.programarRespaldoInventario()
        backupRepository?.programarRespaldoClientes()
    }

    // ── Apartados y Abonos ────────────────────────────────────────────────────

    fun getApartadosByCliente(clienteId: Long): Flow<List<ApartadoEntity>> =
        db.apartadoDao().getApartadosByCliente(clienteId)

    fun getApartadosConAbonosByCliente(clienteId: Long): Flow<List<ApartadoConAbonos>> =
        db.apartadoDao().getApartadosConAbonosByCliente(clienteId)

    fun getAbonosByApartado(apartadoId: Long): Flow<List<AbonoEntity>> =
        db.abonoDao().getAbonosByApartado(apartadoId)

    fun getSaldoPendienteByCliente(clienteId: Long): Flow<Double?> =
        db.apartadoDao().getSaldoPendienteByCliente(clienteId)

    fun getCountPendientesByCliente(clienteId: Long): Flow<Int> =
        db.apartadoDao().getCountPendientesByCliente(clienteId)

    /** Resultado unificado de crear un apartado o pedido */
    data class ResultadoCrearApartado(
        val apartadoId: Long,
        val reservoLocal: Boolean,
        val almacen: ResultadoMovimiento?
    )

    /** Qué quedó de apartar una pieza que vive en alushe.store (compatibilidad) */
    data class ApartadoCompartido(val apartadoId: Long, val almacen: ResultadoMovimiento)

    /**
     * Único camino para crear un apartado o pedido.
     *
     * - Si es [TipoApartado.APARTADO] y trae [producto], reserva la pieza en
     *   el inventario local ([ProductoUnificado.idLocal]), en el almacén
     *   compartido ([ProductoUnificado.idRemoto]) o en ambos si está sincronizado.
     * - Respeta siempre la [descripcion] y el [monto] confirmados por el usuario.
     * - Si trae [anticipo] > 0, crea su [AbonoEntity] y, cuando [baseId] no es
     *   null, registra el ingreso en la base activa con el [vendedor], el
     *   [metodoPago] y su parte proporcional del costo congelado.
     */
    suspend fun crearApartado(
        clienteId: Long,
        descripcion: String,
        monto: Double,
        anticipo: Double = 0.0,
        notas: String = "",
        tipo: TipoApartado = TipoApartado.APARTADO,
        producto: ProductoUnificado? = null,
        baseId: Long? = null,
        vendedor: String = "PRINCIPAL",
        metodoPago: String? = null
    ): ResultadoCrearApartado {
        val descLimpia = descripcion.trim()
        val notasLimpias = notas.trim()
        val vendedorFinal = vendedor.trim().ifBlank { "PRINCIPAL" }

        // Un pedido es un encargo que aún no está en stock, por lo que no reserva pieza.
        val prodAplicable = producto?.takeIf { tipo == TipoApartado.APARTADO }
        val idLocal = prodAplicable?.idLocal
        val idRemoto = prodAplicable?.idRemoto

        // 1. Verificar disponibilidad local antes de tocar el almacén remoto.
        val prodLocal = idLocal?.let { localId ->
            val p = db.inventarioDao().getProductoByIdSync(localId)
                ?: throw IllegalArgumentException("El producto ya no existe en tu inventario")
            if (!p.activo || p.stockDisponible <= 0) {
                throw IllegalStateException("No quedan piezas disponibles de ${p.nombre}")
            }
            p
        }

        // 2. Reservar en el almacén compartido si aplica. Si el servidor rechaza, no se crea nada.
        var salidaAlmacen: ResultadoMovimiento? = null
        if (idRemoto != null) {
            val salida = almacen?.sacar(
                productoRemotoId = idRemoto,
                nombreProducto = descLimpia,
                cantidad = 1,
                vendedor = vendedorFinal,
                motivo = "Apartado"
            ) ?: ResultadoMovimiento.Encolado

            if (salida is ResultadoMovimiento.Rechazado) {
                throw IllegalStateException(salida.motivo)
            }
            salidaAlmacen = salida
        }

        val costoCongelado = prodAplicable?.costo?.takeIf { it > 0.0 }
            ?: prodLocal?.costoUnitario?.takeIf { it > 0.0 }

        // 3. Transacción atómica en Room: apartado + reserva local + abono + venta en base.
        val fecha = System.currentTimeMillis()
        val apartadoId = db.withTransaction {
            val entidad = ApartadoEntity(
                clienteId = clienteId,
                descripcion = descLimpia,
                monto = monto,
                anticipo = anticipo,
                estado = EstadoApartado.PENDIENTE,
                fecha = fecha,
                notas = notasLimpias,
                tipo = tipo,
                vendedor = vendedorFinal,
                productoId = idLocal,
                productoRemotoId = idRemoto,
                costoUnitario = costoCongelado
            )
            val nuevoId = db.apartadoDao().insertApartado(entidad)

            if (idLocal != null) {
                db.inventarioDao().moverStockAApartado(idLocal, 1, fecha)
            }

            if (anticipo > 0.0) {
                val etiquetaMetodo = MetodoPago.de(metodoPago)?.etiqueta
                val notaAbono = listOfNotNull(etiquetaMetodo, "Anticipo inicial").joinToString(" · ")

                val ventaId = if (baseId != null) {
                    registrarIngresoEnBase(
                        apartado = entidad.copy(id = nuevoId),
                        baseId = baseId,
                        monto = anticipo,
                        saldoAntes = monto,
                        fecha = fecha,
                        articulo = "Anticipo: $descLimpia",
                        vendedor = vendedorFinal,
                        metodoPago = metodoPago
                    )
                } else null

                db.abonoDao().insertAbono(
                    AbonoEntity(
                        apartadoId = nuevoId,
                        baseId = baseId,
                        ventaId = ventaId,
                        monto = anticipo,
                        fecha = fecha,
                        nota = notaAbono
                    )
                )
            }

            nuevoId
        }

        if (anticipo > 0.0 && baseId != null) refrescarWidgets()
        if (idLocal != null) backupRepository?.programarRespaldoInventario()
        backupRepository?.programarRespaldoClientes()

        return ResultadoCrearApartado(
            apartadoId = apartadoId,
            reservoLocal = idLocal != null,
            almacen = salidaAlmacen
        )
    }

    suspend fun agregarApartado(
        clienteId: Long,
        descripcion: String,
        monto: Double,
        anticipo: Double = 0.0,
        notas: String = "",
        tipo: TipoApartado = TipoApartado.APARTADO,
        baseId: Long? = null,
        vendedor: String = "PRINCIPAL",
        metodoPago: String? = null
    ): Long = crearApartado(
        clienteId = clienteId,
        descripcion = descripcion,
        monto = monto,
        anticipo = anticipo,
        notas = notas,
        tipo = tipo,
        producto = null,
        baseId = baseId,
        vendedor = vendedor,
        metodoPago = metodoPago
    ).apartadoId

    suspend fun crearApartadoCompartido(
        clienteId: Long,
        productoRemotoId: Long,
        descripcion: String,
        monto: Double,
        anticipo: Double,
        vendedor: String,
        notas: String = "",
        costoUnitario: Double? = null,
        baseId: Long? = null,
        metodoPago: String? = null
    ): ApartadoCompartido {
        val prod = ProductoUnificado(
            idRemoto = productoRemotoId,
            nombre = descripcion,
            costo = costoUnitario ?: 0.0,
            precio = monto,
            origen = com.alushestore.domain.OrigenProducto.WEB
        )
        val r = crearApartado(
            clienteId = clienteId,
            descripcion = descripcion,
            monto = monto,
            anticipo = anticipo,
            notas = notas,
            tipo = TipoApartado.APARTADO,
            producto = prod,
            baseId = baseId,
            vendedor = vendedor,
            metodoPago = metodoPago
        )
        return ApartadoCompartido(r.apartadoId, r.almacen ?: ResultadoMovimiento.Encolado)
    }

    /**
     * Actualiza los datos editables del apartado sin romper la sincronía entre
     * `apartados.anticipo` y la suma real de `abonos`, ni perder enlaces de stock.
     */
    suspend fun editarApartado(apartado: ApartadoEntity) {
        db.withTransaction {
            val actual = db.apartadoDao().getApartadoByIdSync(apartado.id) ?: apartado
            val abonos = db.abonoDao().getAbonosByApartadoSync(apartado.id)
            val anticipoSincronizado = if (abonos.isNotEmpty()) {
                abonos.sumOf { it.monto }
            } else {
                actual.anticipo
            }
            val tienePiezaReservada = actual.productoId != null || actual.productoRemotoId != null
            val tipoSeguro = if (tienePiezaReservada) TipoApartado.APARTADO else apartado.tipo

            val actualizado = actual.copy(
                descripcion = apartado.descripcion.trim(),
                monto = apartado.monto,
                anticipo = anticipoSincronizado,
                notas = apartado.notas.trim(),
                tipo = tipoSeguro
            )
            db.apartadoDao().updateApartado(actualizado)
            db.entregaDao().actualizarMontoPendienteDeApartado(actualizado.id, actualizado.saldo)
        }
        backupRepository?.programarRespaldoClientes()
    }

    /**
     * Borra el apartado devolviendo antes la pieza reservada, revirtiendo
     * abonos de bases abiertas y cancelando entregas agendadas pendientes.
     */
    suspend fun eliminarApartado(apartadoId: Long): ResultadoMovimiento? {
        val apartado = db.apartadoDao().getApartadoByIdSync(apartadoId)
        val resultado = apartado?.let { liberarPiezaSiPendiente(it, "Apartado eliminado") }

        var quitoDeBase = false
        val entregasCanceladas = mutableListOf<Long>()
        db.withTransaction {
            db.abonoDao().getAbonosByApartadoSync(apartadoId).forEach { abono ->
                if (eliminarIngresoDeAbonoSiBaseAbierta(abono)) quitoDeBase = true
            }
            db.entregaDao().pendientesPorApartado(apartadoId).forEach { entrega ->
                db.entregaDao().actualizar(
                    entrega.copy(estado = EstadoEntrega.CANCELADA.name, apartadoId = null)
                )
                entregasCanceladas += entrega.id
            }
            db.apartadoDao().deleteApartadoById(apartadoId)
        }

        entregasCanceladas.forEach { id -> appContext?.let { AgendaRecordatorios.cancelar(it, id) } }
        if (quitoDeBase) refrescarWidgets()
        if (apartado?.productoId != null) backupRepository?.programarRespaldoInventario()
        backupRepository?.programarRespaldoClientes()
        return resultado
    }

    private suspend fun liberarPiezaSiPendiente(
        apartado: ApartadoEntity,
        motivo: String
    ): ResultadoMovimiento? {
        if (apartado.estado != EstadoApartado.PENDIENTE) return null

        apartado.productoId?.let { db.inventarioDao().liberarStockApartado(it, 1) }

        return apartado.productoRemotoId?.let {
            almacen?.devolver(it, apartado.descripcion, 1, apartado.vendedor, motivo)
        }
    }

    suspend fun marcarApartadoEntregado(apartadoId: Long) {
        val apartado = db.apartadoDao().getApartadoByIdSync(apartadoId) ?: return
        cambiarEstadoApartado(apartado, EstadoApartado.ENTREGADO)
    }

    /**
     * Entrega un apartado, liquidando opcionalmente su saldo pendiente como abono
     * en la base activa con método de pago y vendedor antes de pasar a ENTREGADO.
     */
    suspend fun entregarApartado(
        apartadoId: Long,
        liquidarSaldo: Boolean = true,
        baseId: Long? = null,
        metodoPago: String? = null,
        vendedor: String = "PRINCIPAL",
        notaAbono: String = "Liquidado al entregar"
    ): ResultadoMovimiento? {
        val apartado = db.apartadoDao().getApartadoByIdSync(apartadoId) ?: return null
        val abonos = db.abonoDao().getAbonosByApartadoSync(apartadoId)
        val abonadoActual = if (abonos.isNotEmpty()) abonos.sumOf { it.monto } else apartado.anticipo
        val saldoRestante = (apartado.monto - abonadoActual).coerceAtLeast(0.0)

        if (liquidarSaldo && saldoRestante > 0.001) {
            registrarAbono(
                apartadoId = apartadoId,
                monto = saldoRestante,
                nota = notaAbono,
                baseId = baseId,
                metodoPago = metodoPago,
                vendedor = vendedor
            )
        }

        val actualizado = db.apartadoDao().getApartadoByIdSync(apartadoId) ?: apartado
        return cambiarEstadoApartado(actualizado, EstadoApartado.ENTREGADO)
    }

    /**
     * Cambia el estado de un apartado moviendo la pieza que tenía reservada:
     * - PENDIENTE -> CANCELADO: devuelve local a disponible y remoto al almacén.
     * - CANCELADO -> PENDIENTE: vuelve a reservar local y sacar de almacén remoto.
     * - PENDIENTE -> ENTREGADO: descuenta stockApartado local (en remoto ya salió al crear).
     * - ENTREGADO -> PENDIENTE: restaura stockApartado local sin volver a descontar disponible ni remoto.
     */
    suspend fun cambiarEstadoApartado(
        apartado: ApartadoEntity,
        nuevoEstado: EstadoApartado
    ): ResultadoMovimiento? {
        val actual = db.apartadoDao().getApartadoByIdSync(apartado.id) ?: apartado
        val anterior = actual.estado
        if (anterior == nuevoEstado) return null

        val local = actual.productoId
        val remoto = actual.productoRemotoId

        val devolver = anterior == EstadoApartado.PENDIENTE && nuevoEstado == EstadoApartado.CANCELADO
        val reservarDesdeCancelado = anterior == EstadoApartado.CANCELADO && nuevoEstado == EstadoApartado.PENDIENTE
        val entregar = anterior == EstadoApartado.PENDIENTE && nuevoEstado == EstadoApartado.ENTREGADO
        val restaurarDesdeEntregado = anterior == EstadoApartado.ENTREGADO && nuevoEstado == EstadoApartado.PENDIENTE

        if (reservarDesdeCancelado && local != null) {
            val prodLocal = db.inventarioDao().getProductoByIdSync(local)
            if (prodLocal != null && (!prodLocal.activo || prodLocal.stockDisponible <= 0)) {
                return ResultadoMovimiento.Rechazado("No quedan piezas disponibles en tu inventario para reactivarlo")
            }
        }

        var resultado: ResultadoMovimiento? = null

        if (remoto != null && (devolver || reservarDesdeCancelado)) {
            val motivo = if (devolver) "Apartado cancelado" else "Apartado reactivado"
            resultado = if (devolver) {
                almacen?.devolver(remoto, actual.descripcion, 1, actual.vendedor, motivo)
            } else {
                almacen?.sacar(remoto, actual.descripcion, 1, actual.vendedor, motivo)
            }

            if (reservarDesdeCancelado && resultado is ResultadoMovimiento.Rechazado) return resultado
        }

        val entregasCerradas = mutableListOf<Long>()
        db.withTransaction {
            if (local != null) {
                val dao = db.inventarioDao()
                when {
                    devolver -> dao.liberarStockApartado(local, 1)
                    reservarDesdeCancelado -> dao.moverStockAApartado(local, 1)
                    entregar -> dao.entregarStockApartado(local, 1)
                    restaurarDesdeEntregado -> dao.restaurarStockApartado(local, 1)
                }
            }

            db.apartadoDao().updateEstado(actual.id, nuevoEstado.name)

            if (nuevoEstado == EstadoApartado.ENTREGADO || nuevoEstado == EstadoApartado.CANCELADO) {
                val estadoEntrega = if (nuevoEstado == EstadoApartado.ENTREGADO) {
                    EstadoEntrega.ENTREGADA.name
                } else {
                    EstadoEntrega.CANCELADA.name
                }
                db.entregaDao().pendientesPorApartado(actual.id).forEach { entregaPend ->
                    db.entregaDao().actualizar(entregaPend.copy(estado = estadoEntrega))
                    entregasCerradas += entregaPend.id
                }
            }
        }

        entregasCerradas.forEach { id -> appContext?.let { AgendaRecordatorios.cancelar(it, id) } }
        if (local != null) backupRepository?.programarRespaldoInventario()
        backupRepository?.programarRespaldoClientes()
        return resultado
    }

    suspend fun registrarAbono(
        apartadoId: Long,
        monto: Double,
        nota: String = "",
        baseId: Long? = null,
        fecha: Long = System.currentTimeMillis(),
        metodoPago: String? = null,
        vendedor: String = "PRINCIPAL"
    ): Long {
        val notaLimpia = nota.trim()
        val etiquetaMetodo = MetodoPago.de(metodoPago)?.etiqueta
        val notaFinal = listOfNotNull(etiquetaMetodo, notaLimpia.ifBlank { null }).joinToString(" · ")

        val id = db.withTransaction {
            val apartado = db.apartadoDao().getApartadoByIdSync(apartadoId)
            val vendedorFinal = vendedor.trim().ifBlank {
                apartado?.vendedor?.takeIf { it.isNotBlank() } ?: "PRINCIPAL"
            }
            val abonosPrevios = db.abonoDao().getAbonosByApartadoSync(apartadoId)
            val abonadoAntes = if (abonosPrevios.isNotEmpty()) {
                abonosPrevios.sumOf { it.monto }
            } else {
                apartado?.anticipo ?: 0.0
            }

            val ventaId = if (baseId != null) {
                val desc = "Abono: ${apartado?.descripcion ?: "Apartado"}" +
                    if (notaLimpia.isNotBlank()) " ($notaLimpia)" else ""
                if (apartado != null) {
                    registrarIngresoEnBase(
                        apartado = apartado,
                        baseId = baseId,
                        monto = monto,
                        saldoAntes = (apartado.monto - abonadoAntes).coerceAtLeast(0.0),
                        fecha = fecha,
                        articulo = desc,
                        vendedor = vendedorFinal,
                        metodoPago = metodoPago
                    )
                } else {
                    agregarVentaEnBase(baseId, desc, monto, fecha, vendedorFinal, metodoPago)
                }
            } else null

            val nuevoId = db.abonoDao().insertAbono(
                AbonoEntity(
                    apartadoId = apartadoId,
                    baseId = baseId,
                    ventaId = ventaId,
                    monto = monto,
                    fecha = fecha,
                    nota = notaFinal
                )
            )

            val nuevoTotal = abonadoAntes + monto
            db.apartadoDao().updateAnticipo(apartadoId, nuevoTotal)

            if (apartado != null) {
                val nuevoSaldo = (apartado.monto - nuevoTotal).coerceAtLeast(0.0)
                db.entregaDao().actualizarMontoPendienteDeApartado(apartadoId, nuevoSaldo)
            }

            nuevoId
        }

        if (baseId != null) refrescarWidgets()
        backupRepository?.programarRespaldoClientes()
        return id
    }

    /**
     * Mete a la base el dinero que entró por un apartado y, si se conoce el
     * costo de la pieza, la parte proporcional de ese costo.
     */
    private suspend fun registrarIngresoEnBase(
        apartado: ApartadoEntity,
        baseId: Long,
        monto: Double,
        saldoAntes: Double,
        fecha: Long,
        articulo: String,
        vendedor: String,
        metodoPago: String? = null
    ): Long {
        val ventaId = agregarVentaEnBase(baseId, articulo, monto, fecha, vendedor, metodoPago)

        val local = apartado.productoId?.let { db.inventarioDao().getProductoByIdSync(it) }
        val costoParte = CalculadoraMetricas.costoDeAbono(
            costoPieza = apartado.costoUnitario ?: local?.costoUnitario,
            montoApartado = apartado.monto,
            abono = monto,
            saldoAntes = saldoAntes
        ) ?: return ventaId

        db.inventarioDao().insertDetalleVenta(
            DetalleVentaEntity(
                ventaId = ventaId,
                // Sólo si el producto sigue existiendo: la llave foránea lo exige
                productoId = local?.id,
                nombreProductoSnapshot = apartado.descripcion,
                cantidad = 1,
                costoUnitarioHistorico = costoParte,
                precioUnitarioFinal = monto
            )
        )
        return ventaId
    }

    private suspend fun agregarVentaEnBase(
        baseId: Long,
        articulo: String,
        monto: Double,
        fecha: Long,
        vendedor: String,
        metodoPago: String? = null
    ): Long =
        basesVentasRepository?.agregarVenta(
            baseId = baseId,
            articulo = articulo,
            monto = monto,
            notas = "",
            fecha = fecha,
            vendedor = vendedor,
            metodoPago = metodoPago
        ) ?: db.ventaDao().insertVenta(
            VentaEntity(
                baseId = baseId,
                articulo = articulo,
                monto = monto,
                fecha = fecha,
                vendedor = vendedor,
                metodoPago = metodoPago
            )
        )

    /**
     * Si el abono había generado una venta en una base que sigue abierta,
     * elimina también esa venta (y su detalle de costo por cascada) para que
     * la caja y el total de la base no queden inflados. Las bases ya cerradas
     * con corte generado nunca se alteran.
     */
    private suspend fun eliminarIngresoDeAbonoSiBaseAbierta(abono: AbonoEntity): Boolean {
        val ventaId = abono.ventaId
            ?: abono.baseId?.let { db.ventaDao().findVentaAbonoLegacyId(it, abono.fecha, abono.monto) }
            ?: return false

        val venta = db.ventaDao().getVentaByIdSync(ventaId) ?: return false
        val base = db.baseDao().getBaseById(venta.baseId)
        if (base != null && base.cerrada) return false

        db.ventaDao().deleteVentaById(ventaId)
        return true
    }

    suspend fun eliminarAbono(abono: AbonoEntity) {
        var quitoDeBase = false
        db.withTransaction {
            quitoDeBase = eliminarIngresoDeAbonoSiBaseAbierta(abono)
            db.abonoDao().deleteAbono(abono)
            val totalAbonado = db.abonoDao().getTotalAbonadoByApartado(abono.apartadoId) ?: 0.0
            db.apartadoDao().updateAnticipo(abono.apartadoId, totalAbonado)
            db.apartadoDao().getApartadoByIdSync(abono.apartadoId)?.let { ap ->
                val nuevoSaldo = (ap.monto - totalAbonado).coerceAtLeast(0.0)
                db.entregaDao().actualizarMontoPendienteDeApartado(ap.id, nuevoSaldo)
            }
        }
        if (quitoDeBase) refrescarWidgets()
        backupRepository?.programarRespaldoClientes()
    }

    private fun refrescarWidgets() {
        appContext?.let { AlusheWidgetUpdater.actualizarWidgets(it) }
    }
}
