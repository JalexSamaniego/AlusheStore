package com.alushestore.data.local.entities

import androidx.room.*

enum class EstadoApartado { PENDIENTE, ENTREGADO, CANCELADO }

/** Apartado = artículo que se aparta del stock · Pedido = artículo que se encarga */
enum class TipoApartado { APARTADO, PEDIDO }

@Entity(tableName = "clientes")
data class ClienteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nombre: String,
    val telefono: String = "",
    val notas: String = "",
    val fechaCreacion: Long = System.currentTimeMillis(),
    /** Cuándo se archivó; null = activo. Archivar conserva apartados, abonos y ventas. */
    val archivadoEn: Long? = null
)

@Entity(
    tableName = "apartados",
    foreignKeys = [ForeignKey(
        entity = ClienteEntity::class,
        parentColumns = ["id"],
        childColumns = ["clienteId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [
        Index(value = ["clienteId"]),
        Index(value = ["syncUuid"]),
        Index(value = ["productoId"])
    ]
)
data class ApartadoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clienteId: Long,
    val descripcion: String,
    val monto: Double,
    val anticipo: Double = 0.0,
    val estado: EstadoApartado = EstadoApartado.PENDIENTE,
    val fecha: Long = System.currentTimeMillis(),
    val notas: String = "",
    val tipo: TipoApartado = TipoApartado.APARTADO,
    val vendedor: String = "PRINCIPAL",
    val syncUuid: String? = null,
    val productoId: Long? = null,
    /**
     * Producto del catálogo compartido de alushe.store, cuando la pieza
     * apartada no es de este teléfono. Excluyente con [productoId].
     *
     * La pieza ya salió del stock compartido al crear el apartado, para que no
     * se la venda el otro teléfono. Si el apartado se cancela, se devuelve.
     */
    val productoRemotoId: Long? = null,
    /**
     * Costo de la pieza congelado al apartarla, igual que hace el POS con
     * [DetalleVentaEntity.costoUnitarioHistorico]. Con esto cada abono que
     * entra a una base descuenta su parte del costo y la utilidad no sale
     * inflada. null en pedidos y en apartados sin producto.
     */
    val costoUnitario: Double? = null
) {
    /** Lo que falta por cobrar de este apartado */
    val saldo: Double get() = (monto - anticipo).coerceAtLeast(0.0)
}

/** Resumen por cliente para la lista (apartados pendientes y lo que debe) */
data class ClienteResumen(
    val clienteId: Long,
    val pendientes: Int,
    val saldo: Double
)
