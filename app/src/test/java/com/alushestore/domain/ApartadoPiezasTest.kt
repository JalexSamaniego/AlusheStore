package com.alushestore.domain

import com.alushestore.data.local.entities.AbonoEntity
import com.alushestore.data.local.entities.ApartadoConAbonos
import com.alushestore.data.local.entities.ApartadoEntity
import com.alushestore.data.local.entities.ApartadoPiezaEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Apartados de varias piezas: saldo con descuento y entrega parcial */
class ApartadoPiezasTest {

    private val apartado = ApartadoEntity(id = 1, clienteId = 1, descripcion = "Guantes ×2, Bolsa tote", monto = 450.0)

    private fun pieza(id: Long, cantidad: Int, entregadas: Int = 0, precio: Double = 20.0) =
        ApartadoPiezaEntity(id = id, apartadoId = 1, nombre = "P$id", cantidad = cantidad,
            precioUnitario = precio, entregadas = entregadas)

    @Test
    fun `pendientes y subtotal de una pieza`() {
        val p = pieza(1, cantidad = 3, entregadas = 1)
        assertEquals(2, p.pendientes)
        assertEquals(60.0, p.subtotal, 0.001)
        assertEquals(0, pieza(2, cantidad = 2, entregadas = 5).pendientes)
    }

    @Test
    fun `el saldo es el total con descuento menos lo abonado aunque falten piezas`() {
        // Piezas suman $490 pero el total acordado fue $450
        val item = ApartadoConAbonos(
            apartado = apartado,
            abonos = listOf(AbonoEntity(apartadoId = 1, monto = 100.0), AbonoEntity(apartadoId = 1, monto = 40.0)),
            piezas = listOf(pieza(1, 2, entregadas = 2), pieza(2, 1, precio = 450.0))
        )
        assertEquals(310.0, item.saldoRestante, 0.001)
    }

    @Test
    fun `parcial solo cuando ya se llevo algo y aun falta algo`() {
        val nada = ApartadoConAbonos(apartado, piezas = listOf(pieza(1, 2), pieza(2, 1)))
        val parcial = ApartadoConAbonos(apartado, piezas = listOf(pieza(1, 2, entregadas = 1), pieza(2, 1)))
        val todo = ApartadoConAbonos(apartado, piezas = listOf(pieza(1, 2, entregadas = 2), pieza(2, 1, entregadas = 1)))
        assertFalse(nada.entregaParcial)
        assertTrue(parcial.entregaParcial)
        assertFalse(todo.entregaParcial)
    }

    @Test
    fun `un apartado de una sola pieza no tiene piezas`() {
        val viejo = ApartadoConAbonos(apartado.copy(productoId = 5))
        assertFalse(viejo.tienePiezas)
        assertFalse(viejo.entregaParcial)
    }

    @Test
    fun `cada abono carga su parte del costo total de las piezas`() {
        // Costo total $200 de un apartado de $400: un abono de $100 carga $50
        val costo = CalculadoraMetricas.costoDeAbono(costoPieza = 200.0, montoApartado = 400.0, abono = 100.0, saldoAntes = 400.0)
        assertEquals(50.0, costo!!, 0.001)
    }
}
