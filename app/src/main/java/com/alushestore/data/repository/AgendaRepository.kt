package com.alushestore.data.repository

import android.content.Context
import com.alushestore.data.local.AlusheDatabase
import com.alushestore.data.local.entities.EntregaEntity
import com.alushestore.data.local.entities.EstadoApartado
import com.alushestore.data.local.entities.EstadoEntrega
import com.alushestore.domain.OrigenProducto
import com.alushestore.domain.ProductoUnificado
import com.alushestore.workers.AgendaRecordatorios
import kotlinx.coroutines.flow.Flow

/** Lo que pasó al marcar una entrega como hecha */
sealed interface ResultadoEntrega {
    data class Lista(val piezaEnCola: Boolean) : ResultadoEntrega
    data class NoSePudo(val motivo: String) : ResultadoEntrega
}

/**
 * Agenda de entregas. Al marcar una como entregada registra la venta en la
 * base activa, por el mismo camino que ya usa el resto de la app:
 *
 * - **De un apartado:** cobra el saldo como abono vinculado a la base (así
 *   carga su parte del costo) y marca el apartado como entregado.
 * - **De un producto del catálogo:** saca la pieza del almacén compartido si
 *   es de ahí, y cobra como venta de POS, con su costo.
 * - **Sólo descripción:** venta simple.
 *
 * El envío a domicilio va como venta aparte sin costo: es ganancia completa.
 */
class AgendaRepository(
    private val db: AlusheDatabase,
    private val context: Context,
    private val clientes: ClientesRepository,
    private val inventario: InventarioRepository,
    private val ventas: BasesVentasRepository,
    private val almacen: AlmacenCompartidoRepository
) {
    private val dao = db.entregaDao()

    fun entre(desde: Long, hasta: Long): Flow<List<EntregaEntity>> = dao.entre(desde, hasta)

    fun contarPendientesEntre(desde: Long, hasta: Long): Flow<Int> = dao.contarPendientesEntre(desde, hasta)

    fun apartadosPendientes() = db.apartadoDao().getApartadosPendientes()

    /** Piezas de los apartados de varias piezas, para su foto */
    fun piezasDeApartados() = db.apartadoPiezaDao().todas()

    suspend fun porId(id: Long): EntregaEntity? = dao.porId(id)

    /** Crea o actualiza, y deja armados sus recordatorios */
    suspend fun guardar(entrega: EntregaEntity): Long {
        val id = if (entrega.id == 0L) dao.insertar(entrega) else entrega.id.also { dao.actualizar(entrega) }
        AgendaRecordatorios.programar(context, entrega.copy(id = id))
        return id
    }

    suspend fun cancelar(entrega: EntregaEntity) {
        dao.actualizar(entrega.copy(estado = EstadoEntrega.CANCELADA.name))
        AgendaRecordatorios.cancelar(context, entrega.id)
    }

    suspend fun eliminar(entrega: EntregaEntity) {
        dao.eliminar(entrega.id)
        AgendaRecordatorios.cancelar(context, entrega.id)
    }

    suspend fun marcarEntregada(
        entrega: EntregaEntity,
        baseId: Long,
        vendedor: String,
        metodoPago: String
    ): ResultadoEntrega {
        val nota = "Entrega · ${entrega.lugar}"
        var piezaEnCola = false

        val apartado = entrega.apartadoId?.let { db.apartadoDao().getApartadoByIdSync(it) }
        when {
            entrega.apartadoId != null -> {
                // Si el apartado ya había sido entregado desde Clientes, no se vuelve a cobrar
                if (apartado != null && apartado.estado == EstadoApartado.PENDIENTE) {
                    clientes.entregarApartado(
                        apartadoId = apartado.id,
                        liquidarSaldo = true,
                        baseId = baseId,
                        metodoPago = metodoPago,
                        vendedor = vendedor,
                        notaAbono = "Liquidado al entregar"
                    )
                }
            }

            entrega.productoIdLocal != null || entrega.productoRemotoId != null -> {
                entrega.productoRemotoId?.let { remoto ->
                    when (val r = almacen.sacar(remoto, entrega.descripcion, 1, vendedor, "Entrega agendada")) {
                        is ResultadoMovimiento.Rechazado -> return ResultadoEntrega.NoSePudo(r.motivo)
                        ResultadoMovimiento.Encolado -> piezaEnCola = true
                        ResultadoMovimiento.Enviado -> Unit
                    }
                }
                val producto = ProductoUnificado(
                    idLocal = entrega.productoIdLocal,
                    idRemoto = entrega.productoRemotoId,
                    nombre = entrega.descripcion,
                    costo = entrega.costoUnitario,
                    precio = entrega.monto,
                    origen = if (entrega.productoIdLocal != null) OrigenProducto.LOCAL else OrigenProducto.WEB
                )
                inventario.cobrarVentaPos(baseId, vendedor, listOf(CartItem(producto, 1, entrega.monto)), nota, metodoPago)
            }

            else -> if (entrega.monto > 0) {
                ventas.agregarVenta(baseId, entrega.descripcion, entrega.monto, nota, vendedor = vendedor, metodoPago = metodoPago)
            }
        }

        if (entrega.envio > 0) {
            val para = entrega.clienteNombre.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            ventas.agregarVenta(baseId, "Envío a domicilio$para", entrega.envio, nota, vendedor = vendedor, metodoPago = metodoPago)
        }

        dao.actualizar(entrega.copy(estado = EstadoEntrega.ENTREGADA.name))
        AgendaRecordatorios.cancelar(context, entrega.id)
        return ResultadoEntrega.Lista(piezaEnCola)
    }
}
