package com.alushestore.data.local.entities

import androidx.room.*

@Entity(
    tableName = "abonos",
    foreignKeys = [
        ForeignKey(
            entity = ApartadoEntity::class,
            parentColumns = ["id"],
            childColumns = ["apartadoId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["apartadoId"]),
        Index(value = ["baseId"])
    ]
)
data class AbonoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val apartadoId: Long,
    val baseId: Long? = null,
    val monto: Double,
    val fecha: Long = System.currentTimeMillis(),
    val nota: String = "",
    /** Venta generada en la base activa al registrar este abono, para poder revertirla si se elimina */
    val ventaId: Long? = null
)

/** Relación 1 a N entre ApartadoEntity y sus Abonos registrados */
data class ApartadoConAbonos(
    @Embedded val apartado: ApartadoEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "apartadoId"
    )
    val abonos: List<AbonoEntity> = emptyList(),
    /** Piezas de un apartado de varias piezas; vacío en los de una sola */
    @Relation(
        parentColumn = "id",
        entityColumn = "apartadoId"
    )
    val piezas: List<ApartadoPiezaEntity> = emptyList()
) {
    /** Apartado armado con el carrito (varias piezas) */
    val tienePiezas: Boolean get() = piezas.isNotEmpty()

    /** Ya se llevó alguna pieza pero no todas */
    val entregaParcial: Boolean
        get() = piezas.any { it.entregadas > 0 } && piezas.any { it.pendientes > 0 }

    /** Suma total de todos los abonos registrados (con respaldo al anticipo legado si no hubiera filas) */
    val totalAbonado: Double get() = if (abonos.isNotEmpty()) abonos.sumOf { it.monto } else apartado.anticipo

    /** Saldo que falta por liquidar */
    val saldoRestante: Double get() = (apartado.monto - totalAbonado).coerceAtLeast(0.0)

    /** Indica si el monto total ha sido cubierto en su totalidad */
    val estaLiquidado: Boolean get() = saldoRestante <= 0.001
}
