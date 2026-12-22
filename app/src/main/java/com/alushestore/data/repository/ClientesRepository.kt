package com.alushestore.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.alushestore.data.local.AlusheDatabase
import com.alushestore.data.local.entities.AbonoEntity
import com.alushestore.data.local.entities.ApartadoConAbonos
import com.alushestore.data.local.entities.ApartadoEntity
import com.alushestore.data.local.entities.ApartadoPiezaEntity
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
import com.alushestore.domain.ReglasBaja
import com.alushestore.domain.ResumenBaja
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

    fun getClientesArchivados(): Flow<List<ClienteEntity>> = db.clienteDao().getClientesArchivados()

    /** Qué tiene el cliente detrás, para explicarlo antes de darlo de baja */
    suspend fun resumenDeBaja(clienteId: Long): ResumenBaja =
        ResumenBaja.de(db.apartadoDao().getApartadosConAbonosByClienteSync(clienteId))

    /** @property borrado true si se borró (no tenía apartados); false si se archivó */
    data class ResultadoBaja(val borrado: Boolean, val almacen: ResultadoMovimiento?)

    /**
     * Da de baja a un cliente **sin tocar las ventas ya cobradas**.
     *
     * - Sin apartados: se borra.
     * - Con apartados: se archiva. Borrarlo se llevaría sus apartados y abonos
     *   por la cascada de Room.
     * - Sus apartados pendientes se cancelan, para que las piezas vuelvan al
     *   stock y no se queden reservadas a nombre de alguien que ya no se ve.
     * - Las ventas de abonos sólo se quitan si [devolvioDinero] y el apartado
     *   nunca se entregó, ni en parte ([ReglasBaja]).
     */
    suspend fun eliminarCliente(cliente: ClienteEntity, devolvioDinero: Boolean = false): ResultadoBaja {
        val borrado = db.withTransaction {
            val vacio = db.apartadoDao().getApartadosByClienteSync(cliente.id).isEmpty()
            if (vacio) db.clienteDao().deleteCliente(cliente)
            vacio
        }
        if (borrado) {
            backupRepository?.programarRespaldoClientes()
            return ResultadoBaja(borrado = true, almacen = null)
        }

        var peor: ResultadoMovimiento? = null
        db.apartadoDao().getApartadosConAbonosByClienteSync(cliente.id)
            .filter { it.apartado.estado == EstadoApartado.PENDIENTE }
            .forEach { item ->
                if (ReglasBaja.revierteVentas(item, devolvioDinero)) marcarAbonosDevueltos(item)
                peor = peorResultado(peor, cambiarEstadoApartado(item.apartado, EstadoApartado.CANCELADO))
            }
        db.clienteDao().setArchivado(cliente.id, System.currentTimeMillis())
        backupRepository?.programarRespaldoClientes()
        return ResultadoBaja(borrado = false, almacen = peor)
    }

    suspend fun restaurarCliente(clienteId: Long) {
        db.clienteDao().setArchivado(clienteId, null)
        backupRepository?.programarRespaldoClientes()
    }

    /**
     * El dinero se devolvió: quita las ventas de esos abonos (sólo en bases
     * abiertas) y deja cada abono en $0 con su monto original en la nota. Así
     * queda el historial, y si el apartado se reactiva no aparece como pagado.
     */
    private suspend fun marcarAbonosDevueltos(item: ApartadoConAbonos) {
        var quitoDeBase = false
        db.withTransaction {
            item.abonos.filter { it.monto > 0.0 }.forEach { abono ->
                val quitada = eliminarIngresoDeAbonoSiBaseAbierta(abono)
                if (quitada) quitoDeBase = true
                val nota = listOf("Devuelto ${"$%,.2f".format(java.util.Locale.US, abono.monto)}", abono.nota)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                db.abonoDao().updateAbono(
                    // En una base cerrada la venta se queda, y el abono conserva su enlace
                    abono.copy(
                        monto = 0.0, nota = nota,
                        baseId = if (quitada) null else abono.baseId,
                        ventaId = if (quitada) null else abono.ventaId
                    )
                )
            }
            db.apartadoDao().updateAnticipo(item.apartado.id, 0.0)
        }
        if (quitoDeBase) refrescarWidgets()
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

    /**
     * Apartado de varias piezas, armado como el carrito del POS.
     *
     * - Reserva cada pieza con su cantidad: en el teléfono, en el almacén
     *   compartido o en los dos si está hermanada. Si el almacén rechaza
     *   alguna, regresa las que ya había sacado y no crea nada.
     * - [monto] es el total confirmado (puede llevar descuento); el saldo es
     *   ese total menos lo abonado.
     * - El costo del apartado es la suma de sus piezas, así cada abono carga
     *   su parte proporcional igual que en uno de una pieza.
     */
    suspend fun crearApartadoConPiezas(
        clienteId: Long,
        piezas: List<CartItem>,
        monto: Double,
        anticipo: Double = 0.0,
        notas: String = "",
        baseId: Long? = null,
        vendedor: String = "PRINCIPAL",
        metodoPago: String? = null
    ): ResultadoCrearApartado {
        val items = piezas.filter { it.cantidad > 0 }
        require(items.isNotEmpty()) { "El apartado no tiene piezas" }
        val vendedorFinal = vendedor.trim().ifBlank { "PRINCIPAL" }

        // 1. Que el teléfono tenga las piezas antes de tocar el almacén
        items.groupBy { it.producto.idLocal }.forEach { (idLocal, grupo) ->
            if (idLocal == null) return@forEach
            val p = db.inventarioDao().getProductoByIdSync(idLocal)
                ?: throw IllegalArgumentException("${grupo.first().producto.nombre} ya no existe en tu inventario")
            val pedidas = grupo.sumOf { it.cantidad }
            if (!p.activo || p.stockDisponible < pedidas) {
                throw IllegalStateException("Sólo quedan ${p.stockDisponible} de ${p.nombre}")
            }
        }

        // 2. Sacar del almacén compartido; si una falla, devolver las anteriores
        val sacadas = mutableListOf<CartItem>()
        var huboCola = false
        for (item in items) {
            val remoto = item.producto.idRemoto ?: continue
            val r = almacen?.sacar(remoto, item.producto.nombre, item.cantidad, vendedorFinal, "Apartado")
                ?: ResultadoMovimiento.Encolado
            if (r is ResultadoMovimiento.Rechazado) {
                sacadas.forEach { s ->
                    almacen?.devolver(s.producto.idRemoto!!, s.producto.nombre, s.cantidad, vendedorFinal, "Apartado no creado")
                }
                throw IllegalStateException("${item.producto.nombre}: ${r.motivo}")
            }
            if (r is ResultadoMovimiento.Encolado) huboCola = true
            sacadas += item
        }

        val descripcion = descripcionDePiezas(items)
        val costoTotal = items.sumOf { it.producto.costo * it.cantidad }
        val fecha = System.currentTimeMillis()

        // 3. Todo lo local en una sola transacción
        val apartadoId = db.withTransaction {
            val entidad = ApartadoEntity(
                clienteId = clienteId,
                descripcion = descripcion,
                monto = monto,
                anticipo = anticipo,
                estado = EstadoApartado.PENDIENTE,
                fecha = fecha,
                notas = notas.trim(),
                tipo = TipoApartado.APARTADO,
                vendedor = vendedorFinal,
                costoUnitario = costoTotal.takeIf { it > 0.0 }
            )
            val nuevoId = db.apartadoDao().insertApartado(entidad)

            db.apartadoPiezaDao().insertar(items.map { item ->
                ApartadoPiezaEntity(
                    apartadoId = nuevoId,
                    productoId = item.producto.idLocal,
                    productoRemotoId = item.producto.idRemoto,
                    nombre = item.producto.nombre,
                    cantidad = item.cantidad,
                    precioUnitario = item.precioFinal,
                    costoUnitario = item.producto.costo,
                    fotoUrl = item.producto.urlImagen
                )
            })
            items.forEach { item ->
                item.producto.idLocal?.let { db.inventarioDao().moverStockAApartado(it, item.cantidad, fecha) }
            }

            if (anticipo > 0.0) {
                insertarAnticipo(entidad.copy(id = nuevoId), anticipo, baseId, fecha, vendedorFinal, metodoPago)
            }
            nuevoId
        }

        if (anticipo > 0.0 && baseId != null) refrescarWidgets()
        val tocoLocal = items.any { it.producto.idLocal != null }
        if (tocoLocal) backupRepository?.programarRespaldoInventario()
        backupRepository?.programarRespaldoClientes()

        return ResultadoCrearApartado(
            apartadoId = apartadoId,
            reservoLocal = tocoLocal,
            almacen = when {
                sacadas.isEmpty() -> null
                huboCola -> ResultadoMovimiento.Encolado
                else -> ResultadoMovimiento.Enviado
            }
        )
    }

    /**
     * Agrega o quita piezas de un apartado pendiente.
     *
     * [nuevas] es cómo debe quedar el carrito completo. Se compara contra lo
     * que ya tenía y sólo se mueve la diferencia: lo que se agrega se reserva
     * y lo que se quita vuelve al stock (teléfono o almacén compartido). Lo
     * que el cliente ya se llevó no se puede quitar.
     *
     * Un apartado viejo de una sola pieza se convierte aquí al formato de
     * varias piezas, sin mover su stock (esa pieza ya estaba reservada).
     *
     * @return el peor resultado del almacén compartido, o Rechazado si algo
     *         no se pudo (en ese caso no se cambia nada).
     */
    suspend fun editarPiezas(
        apartadoId: Long,
        nuevas: List<CartItem>,
        monto: Double,
        notas: String
    ): ResultadoMovimiento? {
        val apartado = db.apartadoDao().getApartadoByIdSync(apartadoId)
            ?: return ResultadoMovimiento.Rechazado("El apartado ya no existe")
        if (apartado.estado != EstadoApartado.PENDIENTE) {
            return ResultadoMovimiento.Rechazado("Sólo se pueden cambiar piezas de un apartado pendiente")
        }
        val items = nuevas.filter { it.cantidad > 0 }
        if (items.isEmpty()) return ResultadoMovimiento.Rechazado("El apartado debe tener al menos una pieza")

        val abonos = db.abonoDao().getAbonosByApartadoSync(apartadoId)
        val abonado = if (abonos.isNotEmpty()) abonos.sumOf { it.monto } else apartado.anticipo
        if (monto + 0.001 < abonado) {
            return ResultadoMovimiento.Rechazado("El total no puede quedar abajo de lo abonado")
        }

        // Lo que tenía. Uno viejo de una pieza se trata como una pieza más.
        val legado = apartado.productoId != null || apartado.productoRemotoId != null
        val actuales = db.apartadoPiezaDao().deApartado(apartadoId).ifEmpty {
            if (!legado) emptyList() else listOf(
                ApartadoPiezaEntity(
                    id = 0, apartadoId = apartadoId,
                    productoId = apartado.productoId, productoRemotoId = apartado.productoRemotoId,
                    nombre = apartado.descripcion, cantidad = 1, precioUnitario = apartado.monto,
                    costoUnitario = apartado.costoUnitario ?: 0.0
                )
            )
        }

        fun llave(local: Long?, remoto: Long?) = "${local ?: "-"}|${remoto ?: "-"}"
        val porLlave = actuales.associateBy { llave(it.productoId, it.productoRemotoId) }
        val nuevasPorLlave = items.associateBy { llave(it.producto.idLocal, it.producto.idRemoto) }

        // Cambio por pieza: + reservar, − devolver
        data class Cambio(val nombre: String, val local: Long?, val remoto: Long?, val delta: Int)
        val cambios = mutableListOf<Cambio>()
        for ((k, item) in nuevasPorLlave) {
            val previa = porLlave[k]
            if (previa != null && item.cantidad < previa.entregadas) {
                return ResultadoMovimiento.Rechazado("${previa.nombre}: ya se entregaron ${previa.entregadas}, no puede quedar en ${item.cantidad}")
            }
            val delta = item.cantidad - (previa?.cantidad ?: 0)
            if (delta != 0) cambios += Cambio(item.producto.nombre, item.producto.idLocal, item.producto.idRemoto, delta)
        }
        for ((k, previa) in porLlave) {
            if (k in nuevasPorLlave) continue
            if (previa.entregadas > 0) {
                return ResultadoMovimiento.Rechazado("${previa.nombre}: ya se entregó, no se puede quitar")
            }
            cambios += Cambio(previa.nombre, previa.productoId, previa.productoRemotoId, -previa.cantidad)
        }

        // 1. El teléfono tiene que tener lo que se agrega
        cambios.filter { it.delta > 0 && it.local != null }.groupBy { it.local!! }.forEach { (idLocal, grupo) ->
            val p = db.inventarioDao().getProductoByIdSync(idLocal)
                ?: return ResultadoMovimiento.Rechazado("${grupo.first().nombre} ya no existe en tu inventario")
            val falta = grupo.sumOf { it.delta }
            if (!p.activo || p.stockDisponible < falta) {
                return ResultadoMovimiento.Rechazado("Sólo quedan ${p.stockDisponible} de ${p.nombre}")
            }
        }

        // 2. Almacén compartido; si rechaza, se deshace lo que ya se movió
        val vendedor = apartado.vendedor
        val hechosRemotos = mutableListOf<Cambio>()
        var peor: ResultadoMovimiento? = null
        for (c in cambios) {
            val remoto = c.remoto ?: continue
            val r = if (c.delta > 0) almacen?.sacar(remoto, c.nombre, c.delta, vendedor, "Pieza agregada al apartado")
            else almacen?.devolver(remoto, c.nombre, -c.delta, vendedor, "Pieza quitada del apartado")
            if (r is ResultadoMovimiento.Rechazado) {
                hechosRemotos.forEach { h ->
                    val rem = h.remoto!!
                    if (h.delta > 0) almacen?.devolver(rem, h.nombre, h.delta, vendedor, "Cambio de apartado no completado")
                    else almacen?.sacar(rem, h.nombre, -h.delta, vendedor, "Cambio de apartado no completado")
                }
                return ResultadoMovimiento.Rechazado("${c.nombre}: ${r.motivo}")
            }
            peor = peorResultado(peor, r)
            hechosRemotos += c
        }

        // 3. Todo lo local junto
        val now = System.currentTimeMillis()
        db.withTransaction {
            cambios.forEach { c ->
                val local = c.local ?: return@forEach
                if (c.delta > 0) db.inventarioDao().moverStockAApartado(local, c.delta, now)
                else db.inventarioDao().liberarStockApartado(local, -c.delta, now)
            }

            for ((k, previa) in porLlave) {
                if (k !in nuevasPorLlave && previa.id != 0L) db.apartadoPiezaDao().eliminar(previa.id)
            }
            for ((k, item) in nuevasPorLlave) {
                val previa = porLlave[k]
                if (previa != null && previa.id != 0L) {
                    db.apartadoPiezaDao().actualizar(previa.copy(cantidad = item.cantidad))
                } else {
                    db.apartadoPiezaDao().insertarUna(
                        ApartadoPiezaEntity(
                            apartadoId = apartadoId,
                            productoId = item.producto.idLocal,
                            productoRemotoId = item.producto.idRemoto,
                            nombre = previa?.nombre ?: item.producto.nombre,
                            cantidad = item.cantidad,
                            precioUnitario = previa?.precioUnitario ?: item.precioFinal,
                            costoUnitario = previa?.costoUnitario ?: item.producto.costo,
                            entregadas = previa?.entregadas ?: 0,
                            fotoUrl = previa?.fotoUrl ?: item.producto.urlImagen
                        )
                    )
                }
            }

            val finales = db.apartadoPiezaDao().deApartado(apartadoId)
            val costoTotal = finales.sumOf { it.costoUnitario * it.cantidad }
            val actualizado = apartado.copy(
                descripcion = finales.joinToString(", ") { if (it.cantidad > 1) "${it.nombre} ×${it.cantidad}" else it.nombre },
                monto = monto,
                anticipo = abonado,
                notas = notas.trim(),
                tipo = TipoApartado.APARTADO,
                // Ya vive en sus piezas: así no se cuenta dos veces
                productoId = null,
                productoRemotoId = null,
                costoUnitario = costoTotal.takeIf { it > 0.0 }
            )
            db.apartadoDao().updateApartado(actualizado)
            db.entregaDao().actualizarMontoPendienteDeApartado(apartadoId, actualizado.saldo)
        }

        if (cambios.any { it.local != null }) backupRepository?.programarRespaldoInventario()
        backupRepository?.programarRespaldoClientes()
        return peor
    }

    /** "Guantes ×2, Bolsa tote" — lo que se ve en la tarjeta y en los reportes */
    private fun descripcionDePiezas(items: List<CartItem>): String =
        items.joinToString(", ") { i -> if (i.cantidad > 1) "${i.producto.nombre} ×${i.cantidad}" else i.producto.nombre }

    /** El anticipo de un apartado nuevo: su abono y, si va a una base, su venta */
    private suspend fun insertarAnticipo(
        apartado: ApartadoEntity,
        anticipo: Double,
        baseId: Long?,
        fecha: Long,
        vendedor: String,
        metodoPago: String?
    ) {
        val etiquetaMetodo = MetodoPago.de(metodoPago)?.etiqueta
        val notaAbono = listOfNotNull(etiquetaMetodo, "Anticipo inicial").joinToString(" · ")
        val ventaId = if (baseId != null) {
            registrarIngresoEnBase(
                apartado = apartado,
                baseId = baseId,
                monto = anticipo,
                saldoAntes = apartado.monto,
                fecha = fecha,
                articulo = "Anticipo: ${apartado.descripcion}",
                vendedor = vendedor,
                metodoPago = metodoPago
            )
        } else null
        db.abonoDao().insertAbono(
            AbonoEntity(
                apartadoId = apartado.id,
                baseId = baseId,
                ventaId = ventaId,
                monto = anticipo,
                fecha = fecha,
                nota = notaAbono
            )
        )
    }

    /** Lo que pasó al entregar algunas piezas */
    data class ResultadoEntregaPiezas(val completo: Boolean, val almacen: ResultadoMovimiento?)

    /**
     * Entrega parcial: el cliente se lleva sólo algunas piezas (o algunas de
     * cada una). Las entregadas salen del stock apartado; las demás siguen
     * reservadas. Opcionalmente cobra [cobrar] como abono. Si con esto ya se
     * entregó todo, el apartado pasa a ENTREGADO.
     *
     * @param seleccion id de pieza → cuántas se lleva hoy
     */
    suspend fun entregarPiezas(
        apartadoId: Long,
        seleccion: Map<Long, Int>,
        cobrar: Double = 0.0,
        baseId: Long? = null,
        metodoPago: String? = null,
        vendedor: String = "PRINCIPAL"
    ): ResultadoEntregaPiezas {
        val piezas = db.apartadoPiezaDao().deApartado(apartadoId)
        val now = System.currentTimeMillis()

        db.withTransaction {
            piezas.forEach { pieza ->
                val n = (seleccion[pieza.id] ?: 0).coerceIn(0, pieza.pendientes)
                if (n == 0) return@forEach
                pieza.productoId?.let { db.inventarioDao().entregarStockApartado(it, n, now) }
                db.apartadoPiezaDao().actualizar(pieza.copy(entregadas = pieza.entregadas + n))
            }
        }

        if (cobrar > 0.001) {
            registrarAbono(
                apartadoId = apartadoId,
                monto = cobrar,
                nota = "Pago al entregar",
                baseId = baseId,
                metodoPago = metodoPago,
                vendedor = vendedor
            )
        }

        val quedan = db.apartadoPiezaDao().deApartado(apartadoId).sumOf { it.pendientes }
        var resultado: ResultadoMovimiento? = null
        if (quedan == 0) {
            // Ya no hay nada pendiente: cierra el apartado y sus entregas agendadas
            db.apartadoDao().getApartadoByIdSync(apartadoId)?.let {
                resultado = cambiarEstadoApartado(it, EstadoApartado.ENTREGADO)
            }
        } else {
            if (piezas.any { it.productoId != null }) backupRepository?.programarRespaldoInventario()
            backupRepository?.programarRespaldoClientes()
        }
        return ResultadoEntregaPiezas(completo = quedan == 0, almacen = resultado)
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
            val tienePiezaReservada = actual.productoId != null || actual.productoRemotoId != null ||
                db.apartadoPiezaDao().deApartado(actual.id).isNotEmpty()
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
     * Borra el registro del apartado devolviendo antes la pieza reservada y
     * cancelando sus entregas agendadas. **Sus ventas se quedan en la base**,
     * salvo que nunca se haya entregado y [devolvioDinero] sea true.
     */
    suspend fun eliminarApartado(apartadoId: Long, devolvioDinero: Boolean = false): ResultadoMovimiento? {
        val revertir = db.apartadoDao().getApartadoConAbonosById(apartadoId)
            ?.let { ReglasBaja.revierteVentas(it, devolvioDinero) } == true
        val apartado = db.apartadoDao().getApartadoByIdSync(apartadoId)
        // Se calcula antes de borrar: las piezas se van en cascada con el apartado
        val tocaLocal = apartado?.let { usaInventarioLocal(it) } == true
        val resultado = apartado?.let { liberarPiezaSiPendiente(it, "Apartado eliminado") }

        var quitoDeBase = false
        val entregasCanceladas = mutableListOf<Long>()
        db.withTransaction {
            if (revertir) db.abonoDao().getAbonosByApartadoSync(apartadoId).forEach { abono ->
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
        if (tocaLocal) backupRepository?.programarRespaldoInventario()
        backupRepository?.programarRespaldoClientes()
        return resultado
    }

    /** ¿Reservó piezas del inventario del teléfono? (una pieza o varias) */
    private suspend fun usaInventarioLocal(apartado: ApartadoEntity): Boolean =
        apartado.productoId != null || db.apartadoPiezaDao().deApartado(apartado.id).any { it.productoId != null }

    private suspend fun liberarPiezaSiPendiente(
        apartado: ApartadoEntity,
        motivo: String
    ): ResultadoMovimiento? {
        if (apartado.estado != EstadoApartado.PENDIENTE) return null

        // Varias piezas: se libera sólo lo que no se ha llevado el cliente
        val piezas = db.apartadoPiezaDao().deApartado(apartado.id)
        if (piezas.isNotEmpty()) return moverPiezasPendientes(piezas, apartado.vendedor, motivo, devolver = true)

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

        // Apartado de varias piezas: cada pieza con su cantidad
        val piezas = db.apartadoPiezaDao().deApartado(actual.id)
        if (piezas.isNotEmpty()) return cambiarEstadoConPiezas(actual, piezas, nuevoEstado)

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

    /**
     * Igual que [cambiarEstadoApartado] pero para un apartado de varias piezas.
     * Sólo se mueve lo que el cliente no se ha llevado (las pendientes).
     */
    private suspend fun cambiarEstadoConPiezas(
        actual: ApartadoEntity,
        piezas: List<ApartadoPiezaEntity>,
        nuevoEstado: EstadoApartado
    ): ResultadoMovimiento? {
        val anterior = actual.estado
        val devolver = anterior == EstadoApartado.PENDIENTE && nuevoEstado == EstadoApartado.CANCELADO
        val reservar = anterior == EstadoApartado.CANCELADO && nuevoEstado == EstadoApartado.PENDIENTE
        val entregar = anterior == EstadoApartado.PENDIENTE && nuevoEstado == EstadoApartado.ENTREGADO
        val restaurar = anterior == EstadoApartado.ENTREGADO && nuevoEstado == EstadoApartado.PENDIENTE

        var resultado: ResultadoMovimiento? = null

        if (reservar) {
            // Antes de prometerlo otra vez, que el teléfono tenga las piezas
            piezas.filter { it.pendientes > 0 && it.productoId != null }
                .groupBy { it.productoId!! }
                .forEach { (idLocal, grupo) ->
                    val p = db.inventarioDao().getProductoByIdSync(idLocal) ?: return@forEach
                    if (!p.activo || p.stockDisponible < grupo.sumOf { it.pendientes }) {
                        return ResultadoMovimiento.Rechazado("No quedan piezas de ${p.nombre} para reactivarlo")
                    }
                }
            resultado = moverPiezasPendientes(piezas, actual.vendedor, "Apartado reactivado", devolver = false)
            if (resultado is ResultadoMovimiento.Rechazado) return resultado
        }
        if (devolver) {
            resultado = moverPiezasPendientes(piezas, actual.vendedor, "Apartado cancelado", devolver = true)
        }

        val now = System.currentTimeMillis()
        val entregasCerradas = mutableListOf<Long>()
        db.withTransaction {
            if (entregar) {
                piezas.forEach { p ->
                    if (p.pendientes > 0) p.productoId?.let { db.inventarioDao().entregarStockApartado(it, p.pendientes, now) }
                }
                db.apartadoPiezaDao().marcarTodasEntregadas(actual.id)
            }
            if (restaurar) {
                // Lo entregado vuelve a quedar apartado, sin descontar otra vez del disponible
                piezas.forEach { p ->
                    if (p.entregadas > 0) p.productoId?.let { db.inventarioDao().restaurarStockApartado(it, p.entregadas, now) }
                }
                db.apartadoPiezaDao().marcarTodasPendientes(actual.id)
            }

            db.apartadoDao().updateEstado(actual.id, nuevoEstado.name)

            if (nuevoEstado == EstadoApartado.ENTREGADO || nuevoEstado == EstadoApartado.CANCELADO) {
                val estadoEntrega = if (nuevoEstado == EstadoApartado.ENTREGADO) EstadoEntrega.ENTREGADA.name
                else EstadoEntrega.CANCELADA.name
                db.entregaDao().pendientesPorApartado(actual.id).forEach { e ->
                    db.entregaDao().actualizar(e.copy(estado = estadoEntrega))
                    entregasCerradas += e.id
                }
            }
        }

        entregasCerradas.forEach { id -> appContext?.let { AgendaRecordatorios.cancelar(it, id) } }
        if (piezas.any { it.productoId != null }) backupRepository?.programarRespaldoInventario()
        backupRepository?.programarRespaldoClientes()
        return resultado
    }

    /**
     * Devuelve (o vuelve a reservar) las piezas que el cliente no se ha
     * llevado. Al reservar, si el almacén rechaza alguna, regresa las que ya
     * había sacado y no toca nada local.
     */
    private suspend fun moverPiezasPendientes(
        piezas: List<ApartadoPiezaEntity>,
        vendedor: String,
        motivo: String,
        devolver: Boolean
    ): ResultadoMovimiento? {
        var peor: ResultadoMovimiento? = null
        val hechas = mutableListOf<ApartadoPiezaEntity>()
        for (p in piezas) {
            val n = p.pendientes
            if (n == 0) continue
            p.productoRemotoId?.let { remoto ->
                val r = if (devolver) almacen?.devolver(remoto, p.nombre, n, vendedor, motivo)
                else almacen?.sacar(remoto, p.nombre, n, vendedor, motivo)
                if (!devolver && r is ResultadoMovimiento.Rechazado) {
                    hechas.forEach { h ->
                        h.productoRemotoId?.let { almacen?.devolver(it, h.nombre, h.pendientes, vendedor, "Reactivación no completada") }
                    }
                    return r
                }
                peor = peorResultado(peor, r)
            }
            hechas += p
        }
        val now = System.currentTimeMillis()
        hechas.forEach { p ->
            p.productoId?.let {
                if (devolver) db.inventarioDao().liberarStockApartado(it, p.pendientes, now)
                else db.inventarioDao().moverStockAApartado(it, p.pendientes, now)
            }
        }
        return peor
    }

    /** Para avisar al usuario: rechazado pesa más que en cola, y éste más que enviado */
    private fun peorResultado(a: ResultadoMovimiento?, b: ResultadoMovimiento?): ResultadoMovimiento? {
        fun peso(r: ResultadoMovimiento?) = when (r) {
            is ResultadoMovimiento.Rechazado -> 3
            ResultadoMovimiento.Encolado -> 2
            ResultadoMovimiento.Enviado -> 1
            null -> 0
        }
        return if (peso(b) > peso(a)) b else a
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
