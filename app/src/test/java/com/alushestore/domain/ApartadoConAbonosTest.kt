package com.alushestore.domain

import com.alushestore.data.local.MetasConfig
import com.alushestore.data.local.entities.AbonoEntity
import com.alushestore.data.local.entities.ApartadoConAbonos
import com.alushestore.data.local.entities.ApartadoEntity
import com.alushestore.data.local.entities.VentaEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApartadoConAbonosTest {

    @Test
    fun `totalAbonado y saldoRestante reflejan exactamente la suma de abonos`() {
        val apartado = ApartadoEntity(
            id = 10,
            clienteId = 1,
            descripcion = "Multicontacto con puertos USB",
            monto = 100.0,
            anticipo = 40.0
        )
        val abonos = listOf(
            AbonoEntity(id = 1, apartadoId = 10, baseId = 2, ventaId = 50, monto = 25.0, nota = "Efectivo · Anticipo inicial"),
            AbonoEntity(id = 2, apartadoId = 10, baseId = 2, ventaId = 51, monto = 15.0, nota = "Transferencia")
        )

        val item = ApartadoConAbonos(apartado = apartado, abonos = abonos)
        assertEquals(40.0, item.totalAbonado, 0.001)
        assertEquals(60.0, item.saldoRestante, 0.001)
        assertFalse(item.estaLiquidado)
    }

    @Test
    fun `respalda al anticipo del apartado cuando un registro legado no tiene filas de abono`() {
        val legado = ApartadoEntity(
            id = 11,
            clienteId = 1,
            descripcion = "Bolsa legada",
            monto = 200.0,
            anticipo = 80.0
        )

        val item = ApartadoConAbonos(apartado = legado, abonos = emptyList())
        assertEquals(80.0, item.totalAbonado, 0.001)
        assertEquals(120.0, item.saldoRestante, 0.001)
        assertFalse(item.estaLiquidado)
    }

    @Test
    fun `apartado sin anticipo ni abonos debe el total completo y queda liquidado al cubrirlo`() {
        val apartado = ApartadoEntity(
            id = 12,
            clienteId = 1,
            descripcion = "Llave de lavamanos giratorio 360°",
            monto = 170.0,
            anticipo = 0.0
        )

        val pendiente = ApartadoConAbonos(apartado = apartado, abonos = emptyList())
        assertEquals(0.0, pendiente.totalAbonado, 0.001)
        assertEquals(170.0, pendiente.saldoRestante, 0.001)
        assertFalse(pendiente.estaLiquidado)

        val liquidado = ApartadoConAbonos(
            apartado = apartado.copy(anticipo = 170.0),
            abonos = listOf(
                AbonoEntity(id = 3, apartadoId = 12, baseId = 1, ventaId = 99, monto = 170.0, nota = "Efectivo · Liquidado al entregar")
            )
        )
        assertEquals(170.0, liquidado.totalAbonado, 0.001)
        assertEquals(0.0, liquidado.saldoRestante, 0.001)
        assertTrue(liquidado.estaLiquidado)
    }

    @Test
    fun `abonos con vendedor activo suman en las metas del vendedor y no en PRINCIPAL`() {
        val config = MetasConfig(
            metaMensual = 1000.0,
            porVendedor = mapOf("Dulce" to 500.0, "Alejandro" to 500.0)
        )
        val ventas = listOf(
            VentaEntity(id = 1, baseId = 1, articulo = "Anticipo: Bolsa", monto = 120.0, vendedor = "Dulce"),
            VentaEntity(id = 2, baseId = 1, articulo = "Abono: Bolsa (Liquidado al entregar)", monto = 180.0, vendedor = "Dulce")
        )

        val progreso = ProgresoMetas.de(config, ventas, "Diciembre")!!
        val dulce = progreso.porVendedor.first { it.etiqueta == "Dulce" }
        assertEquals(300.0, dulce.vendido, 0.001)
    }
}
