package com.alushestore.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.alushestore.data.local.entities.EntregaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface EntregaDao {

    @Insert
    suspend fun insertar(entrega: EntregaEntity): Long

    @Update
    suspend fun actualizar(entrega: EntregaEntity)

    @Query("DELETE FROM entregas WHERE id = :id")
    suspend fun eliminar(id: Long)

    @Query("SELECT * FROM entregas WHERE id = :id")
    suspend fun porId(id: Long): EntregaEntity?

    /** Todas las de un rango (para la franja de días y la ruta del día) */
    @Query("SELECT * FROM entregas WHERE fecha >= :desde AND fecha < :hasta ORDER BY fecha ASC")
    fun entre(desde: Long, hasta: Long): Flow<List<EntregaEntity>>

    /** Pendientes por venir, para reprogramar los recordatorios */
    @Query("SELECT * FROM entregas WHERE estado = 'PENDIENTE' AND fecha > :desde")
    suspend fun pendientesDesde(desde: Long): List<EntregaEntity>

    /** Para el número sobre el botón de la agenda */
    @Query("SELECT COUNT(*) FROM entregas WHERE estado = 'PENDIENTE' AND fecha >= :desde AND fecha < :hasta")
    fun contarPendientesEntre(desde: Long, hasta: Long): Flow<Int>

    /** Entregas pendientes vinculadas a un apartado específico */
    @Query("SELECT * FROM entregas WHERE apartadoId = :apartadoId AND estado = 'PENDIENTE'")
    suspend fun pendientesPorApartado(apartadoId: Long): List<EntregaEntity>

    /** Mantiene el saldo por cobrar de la ruta al día cuando entra o se borra un abono */
    @Query("UPDATE entregas SET monto = :nuevoSaldo WHERE apartadoId = :apartadoId AND estado = 'PENDIENTE'")
    suspend fun actualizarMontoPendienteDeApartado(apartadoId: Long, nuevoSaldo: Double)
}
