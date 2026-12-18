package com.alushestore.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.alushestore.data.local.entities.ApartadoPiezaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ApartadoPiezaDao {

    @Insert
    suspend fun insertar(piezas: List<ApartadoPiezaEntity>): List<Long>

    @Insert
    suspend fun insertarUna(pieza: ApartadoPiezaEntity): Long

    @Update
    suspend fun actualizar(pieza: ApartadoPiezaEntity)

    @Query("SELECT * FROM apartado_piezas WHERE apartadoId = :apartadoId ORDER BY id")
    suspend fun deApartado(apartadoId: Long): List<ApartadoPiezaEntity>

    @Query("DELETE FROM apartado_piezas WHERE id = :id")
    suspend fun eliminar(id: Long)

    @Query("UPDATE apartado_piezas SET entregadas = cantidad WHERE apartadoId = :apartadoId")
    suspend fun marcarTodasEntregadas(apartadoId: Long)

    @Query("UPDATE apartado_piezas SET entregadas = 0 WHERE apartadoId = :apartadoId")
    suspend fun marcarTodasPendientes(apartadoId: Long)

    /** Para la foto de los apartados en la agenda */
    @Query("SELECT * FROM apartado_piezas ORDER BY id")
    fun todas(): Flow<List<ApartadoPiezaEntity>>

    @Query("SELECT * FROM apartado_piezas ORDER BY id")
    suspend fun todasSync(): List<ApartadoPiezaEntity>
}
