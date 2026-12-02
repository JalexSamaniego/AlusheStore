package com.alushestore.domain

import com.alushestore.data.remote.PuntoEntrega
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La hora de cada punto viene escrita a mano en la web ("4:30 pm") */
class HoraPuntoTest {

    @Test
    fun `lee las horas como las escriben en la web`() {
        assertEquals(16 * 60, PuntoEntrega.leerHora("4:00 pm"))
        assertEquals(16 * 60 + 30, PuntoEntrega.leerHora("4:30 pm"))
        assertEquals(18 * 60 + 30, PuntoEntrega.leerHora("6:30 PM"))
    }

    @Test
    fun `acepta variantes comunes`() {
        assertEquals(16 * 60, PuntoEntrega.leerHora("4 pm"))
        assertEquals(17 * 60, PuntoEntrega.leerHora("5:00 p.m."))
        assertEquals(16 * 60 + 30, PuntoEntrega.leerHora("16:30"))
        assertEquals(12 * 60, PuntoEntrega.leerHora("12:00 pm"))
        assertEquals(0, PuntoEntrega.leerHora("12:00 am"))
    }

    @Test
    fun `lo que no se entiende queda vacio`() {
        assertNull(PuntoEntrega.leerHora("en la tarde"))
        assertNull(PuntoEntrega.leerHora("25:00"))
    }
}
