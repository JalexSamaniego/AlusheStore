package com.alushestore.data.local.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Una pieza de un apartado de varias piezas (se arma como el carrito del POS).
 *
 * Los apartados de una sola pieza anteriores a la v13 no tienen filas aquí:
 * siguen usando [ApartadoEntity.productoId] / [ApartadoEntity.productoRemotoId].
 *
 * El nombre, precio, costo y foto son copias del momento de apartar, para que
 * el apartado se vea igual aunque el producto cambie o se archive después.
 */
@Entity(
    tableName = "apartado_piezas",
    foreignKeys = [ForeignKey(
        entity = ApartadoEntity::class,
        parentColumns = ["id"],
        childColumns = ["apartadoId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["apartadoId"])]
)
data class ApartadoPiezaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val apartadoId: Long,
    /** Producto del teléfono, si lo es */
    val productoId: Long? = null,
    /** Producto del almacén compartido de alushe.store, si lo es */
    val productoRemotoId: Long? = null,
    val nombre: String,
    val cantidad: Int,
    val precioUnitario: Double,
    /** Costo de una pieza, congelado al apartar */
    val costoUnitario: Double = 0.0,
    /** Cuántas de [cantidad] ya se llevó el cliente (entrega parcial) */
    val entregadas: Int = 0,
    val fotoUrl: String? = null
) {
    val pendientes: Int get() = (cantidad - entregadas).coerceAtLeast(0)
    val subtotal: Double get() = precioUnitario * cantidad
}
