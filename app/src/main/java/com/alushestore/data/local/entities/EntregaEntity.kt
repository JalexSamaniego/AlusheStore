package com.alushestore.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TipoEntrega { PUNTO, DOMICILIO }

enum class EstadoEntrega { PENDIENTE, ENTREGADA, CANCELADA }

/**
 * Una entrega agendada: en uno de los puntos de alushe.store o a domicilio.
 *
 * Guarda copias (nombre del punto, foto, costo) en vez de sólo ids, para que
 * la agenda se vea igual sin internet y aunque el punto cambie en la web.
 */
@Entity(
    tableName = "entregas",
    indices = [Index(value = ["fecha"]), Index(value = ["estado"])]
)
data class EntregaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Día y hora de la entrega, en milisegundos */
    val fecha: Long,
    val tipo: String = TipoEntrega.PUNTO.name,
    /** id del punto en `puntos_entrega` (texto, ej. "catedral"); null a domicilio */
    val puntoId: String? = null,
    /** Nombre del punto o la dirección del domicilio */
    val lugar: String,
    /** Enlace de Maps: el del punto, o el que mandó el cliente */
    val mapsUrl: String? = null,
    /** Foto del punto, para la tarjeta */
    val fotoLugar: String? = null,
    val clienteNombre: String = "",
    val telefono: String = "",
    /** Qué se entrega */
    val descripcion: String,
    /** Lo que se cobra por el producto */
    val monto: Double,
    /** Envío a domicilio que cotizan ustedes; es ganancia completa */
    val envio: Double = 0.0,
    val quienEntrega: String = "",
    val estado: String = EstadoEntrega.PENDIENTE.name,
    /** Si viene de un apartado: al entregar se cobra su saldo y se marca entregado */
    val apartadoId: Long? = null,
    /** Producto del catálogo, para la foto y para descontar stock al entregar */
    val productoIdLocal: Long? = null,
    val productoRemotoId: Long? = null,
    val costoUnitario: Double = 0.0,
    val fotoProducto: String? = null,
    val notas: String = "",
    val creada: Long = System.currentTimeMillis()
) {
    val tipoEntrega: TipoEntrega get() = runCatching { TipoEntrega.valueOf(tipo) }.getOrDefault(TipoEntrega.PUNTO)
    val estadoEntrega: EstadoEntrega get() = runCatching { EstadoEntrega.valueOf(estado) }.getOrDefault(EstadoEntrega.PENDIENTE)
    val total: Double get() = monto + envio
    val esPendiente: Boolean get() = estadoEntrega == EstadoEntrega.PENDIENTE
}
