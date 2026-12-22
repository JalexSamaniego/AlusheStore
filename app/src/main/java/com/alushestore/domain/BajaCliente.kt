package com.alushestore.domain

import com.alushestore.data.local.entities.ApartadoConAbonos
import com.alushestore.data.local.entities.EstadoApartado

/**
 * Reglas al dar de baja un cliente o un apartado.
 *
 * Una venta ya cobrada no depende del cliente: borrar o archivar a alguien no
 * la quita de la base. La única excepción es devolver el dinero de algo que
 * nunca se entregó, y eso siempre lo confirma el usuario.
 */
object ReglasBaja {

    /** Hay dinero que se pudo haber devuelto, y nada de esto se ha entregado */
    fun sePuedeDevolver(item: ApartadoConAbonos): Boolean =
        item.apartado.estado == EstadoApartado.PENDIENTE &&
            item.piezas.none { it.entregadas > 0 } &&
            item.abonos.any { it.monto > 0.0 }

    /**
     * ¿Se quitan de la base las ventas de sus abonos? Sólo si es un apartado
     * sin entregar **y** el usuario dijo que devolvió el dinero.
     */
    fun revierteVentas(item: ApartadoConAbonos, devolvioDinero: Boolean): Boolean =
        devolvioDinero && sePuedeDevolver(item)
}

/** Lo que hay detrás de un cliente, para explicarlo antes de confirmar */
data class ResumenBaja(
    val apartados: Int,
    val pendientes: Int,
    /** Pendientes de los que ya se llevó algo: su dinero no se toca */
    val parciales: Int,
    /** Lo abonado en apartados sin entregar: por esto se pregunta */
    val montoDevolvible: Double
) {
    /** Sin apartados no hay nada que conservar: se borra de verdad */
    val sinHistorial: Boolean get() = apartados == 0
    val preguntaDevolucion: Boolean get() = montoDevolvible > 0.0

    companion object {
        fun de(items: List<ApartadoConAbonos>) = ResumenBaja(
            apartados = items.size,
            pendientes = items.count { it.apartado.estado == EstadoApartado.PENDIENTE },
            parciales = items.count { it.apartado.estado == EstadoApartado.PENDIENTE && it.entregaParcial },
            montoDevolvible = items.filter(ReglasBaja::sePuedeDevolver)
                .sumOf { i -> i.abonos.sumOf { it.monto } }
        )
    }
}
