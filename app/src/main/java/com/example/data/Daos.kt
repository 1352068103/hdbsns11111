package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomPhraseDao {
    @Query("SELECT * FROM custom_phrases ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<CustomPhraseEntity>>

    @Query("SELECT * FROM custom_phrases")
    suspend fun getAllSnapshot(): List<CustomPhraseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CustomPhraseEntity)

    @Query("DELETE FROM custom_phrases WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM custom_phrases")
    suspend fun count(): Int
}

@Dao
interface CorrectionLogDao {
    @Query("SELECT * FROM correction_logs ORDER BY timestamp DESC LIMIT 100")
    fun observeRecent(): Flow<List<CorrectionLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CorrectionLogEntity)

    @Query("DELETE FROM correction_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM correction_logs")
    suspend fun clearAll()
}
