package com.alushestore.domain

import com.alushestore.data.local.entities.*
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

/** Dar de baja a alguien nunca debe llevarse ventas ya cobradas */
class BajaClienteTest {

    private fun item(estado: EstadoApartado, abonado: Double, piezas: List<ApartadoPiezaEntity> = emptyList()) =
        ApartadoConAbonos(
            apartado = ApartadoEntity(id = 1, clienteId = 1, descripcion = "x", monto = 500.0, estado = estado),
            abonos = if (abonado > 0) listOf(AbonoEntity(apartadoId = 1, baseId = 1, ventaId = 9, monto = abonado)) else emptyList(),
            piezas = piezas
        )

    private fun pieza(cantidad: Int, entregadas: Int) =
        ApartadoPiezaEntity(apartadoId = 1, nombre = "p", cantidad = cantidad, precioUnitario = 10.0, entregadas = entregadas)

    @Test
    fun `lo entregado nunca revierte ventas aunque digan que si`() {
        val e = item(EstadoApartado.ENTREGADO, 500.0)
        assertFalse(ReglasBaja.revierteVentas(e, devolvioDinero = true))
        assertFalse(ResumenBaja.de(listOf(e)).preguntaDevolucion)
    }

    @Test
    fun `lo cancelado tampoco`() =
        assertFalse(ReglasBaja.revierteVentas(item(EstadoApartado.CANCELADO, 100.0), devolvioDinero = true))

    @Test
    fun `lo pendiente solo si se devolvio el dinero`() {
        val p = item(EstadoApartado.PENDIENTE, 100.0)
        assertTrue(ReglasBaja.revierteVentas(p, devolvioDinero = true))
        assertFalse(ReglasBaja.revierteVentas(p, devolvioDinero = false))
    }

    @Test
    fun `una entrega parcial no revierte ventas ni pregunta`() {
        val parcial = item(EstadoApartado.PENDIENTE, 100.0, listOf(pieza(2, 1)))
        assertFalse(ReglasBaja.revierteVentas(parcial, devolvioDinero = true))
        val r = ResumenBaja.de(listOf(parcial))
        assertEquals(1, r.parciales)
        assertFalse(r.preguntaDevolucion)
    }

    @Test
    fun `el resumen solo pregunta por lo que no se ha entregado`() {
        val r = ResumenBaja.de(listOf(
            item(EstadoApartado.ENTREGADO, 500.0), item(EstadoApartado.PENDIENTE, 120.0), item(EstadoApartado.PENDIENTE, 0.0)
        ))
        assertEquals(3, r.apartados)
        assertEquals(2, r.pendientes)
        assertEquals(120.0, r.montoDevolvible, 0.001)
        assertFalse(r.sinHistorial)
        assertTrue(ResumenBaja.de(emptyList()).sinHistorial)
    }

    @Test
    fun `un respaldo viejo de Drive trae clientes activos`() {
        val c = Gson().fromJson("""{"id":1,"nombre":"Ana","telefono":"","notas":"","fechaCreacion":1}""", ClienteEntity::class.java)
        assertNull(c.archivadoEn)
    }
}
