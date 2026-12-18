package com.alushestore.domain

import com.alushestore.data.local.entities.ProductoEntity
import com.alushestore.data.remote.CatalogoRemotoService
import com.alushestore.data.remote.ProductoRemoto
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Productos archivados desde el admin web: no se ofrecen para elegir, pero
 * siguen existiendo para todo lo que los busca por id.
 */
class ProductoArchivadoTest {

    private fun web(id: Long, nombre: String, archivado: Boolean? = null) =
        ProductoRemoto(id = id, nombre = nombre, precio = "MX$100", costo = 10.0, stock = 3, archivado = archivado)

    private fun local(id: Long, nombre: String) =
        ProductoEntity(id = id, sku = "ALU-$id", nombre = nombre, costoUnitario = 10.0, precioVenta = 100.0, stockDisponible = 2)

    @Test
    fun `null y false cuentan como no archivado`() {
        assertFalse(web(1, "Bolsa").estaArchivado)
        assertFalse(web(1, "Bolsa", archivado = false).estaArchivado)
        assertTrue(web(1, "Bolsa", archivado = true).estaArchivado)
    }

    @Test
    fun `lee el campo de Supabase y no truena si no viene`() {
        val con = Gson().fromJson("""{"id":7,"nombre":"Bolsa","archivado":true}""", ProductoRemoto::class.java)
        val sin = Gson().fromJson("""{"id":8,"nombre":"Cartera"}""", ProductoRemoto::class.java)
        assertTrue(con.estaArchivado)
        assertNull(sin.archivado)
        assertFalse(sin.estaArchivado)
    }

    @Test
    fun `un archivado no esta disponible ni marca stock bajo`() {
        val p = web(1, "Bolsa", archivado = true).copy(stockMinimo = 5)
        assertFalse(p.disponible)
        assertFalse(p.stockBajo)
    }

    @Test
    fun `se oculta de las listas para elegir pero sigue en la fusion por id`() {
        val fusion = ProductoUnificado.fusionar(
            emptyList(),
            listOf(web(1, "Bolsa"), web(2, "Cartera vieja", archivado = true))
        )
        // El mapa completo lo sigue teniendo: ventas y apartados viejos lo encuentran
        assertNotNull(fusion.firstOrNull { it.idRemoto == 2L })
        // Pero no se ofrece
        val visibles = ProductoUnificado.paraElegir(fusion)
        assertEquals(listOf(1L), visibles.map { it.idRemoto })
    }

    @Test
    fun `el gemelo local de un archivado tampoco se ofrece y conserva su enlace`() {
        val fusion = ProductoUnificado.fusionar(
            listOf(local(10, "Cartera vieja"), local(11, "Monedero")),
            listOf(web(2, "Cartera vieja", archivado = true))
        )
        val gemelo = fusion.first { it.idLocal == 10L }
        assertEquals(2L, gemelo.idRemoto)
        assertTrue(gemelo.archivado)
        // Un producto sólo local, sin pareja en la web, no se ve afectado
        assertEquals(listOf(11L), ProductoUnificado.paraElegir(fusion).map { it.idLocal })
    }

    @Test
    fun `al restaurarlo en la web vuelve a ofrecerse`() {
        val fusion = ProductoUnificado.fusionar(emptyList(), listOf(web(2, "Cartera vieja", archivado = false)))
        assertEquals(1, ProductoUnificado.paraElegir(fusion).size)
    }

    @Test
    fun `nombre repetido al dar de alta se reconoce`() {
        assertTrue(CatalogoRemotoService.esNombreDuplicado(409, ""))
        assertTrue(CatalogoRemotoService.esNombreDuplicado(400,
            """{"code":"23505","message":"duplicate key value violates unique constraint \"productos_nombre_key\""}"""))
        assertFalse(CatalogoRemotoService.esNombreDuplicado(401, "JWT expired"))
        assertTrue(CatalogoRemotoService.MENSAJE_NOMBRE_DUPLICADO.contains("archivado"))
    }
}
