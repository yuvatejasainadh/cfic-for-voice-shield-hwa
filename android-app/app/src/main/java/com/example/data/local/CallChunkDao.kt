package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entities.CallChunkEntity

@Dao
interface CallChunkDao {
    @Query("SELECT * FROM call_chunks WHERE sessionId = :sessionId ORDER BY sequenceNumber ASC")
    suspend fun getChunksForSession(sessionId: String): List<CallChunkEntity>

    @Query("SELECT * FROM call_chunks WHERE idempotencyKey = :idempotencyKey LIMIT 1")
    suspend fun getChunkByIdempotencyKey(idempotencyKey: String): CallChunkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunk(chunk: CallChunkEntity)

    @Update
    suspend fun updateChunk(chunk: CallChunkEntity)

    @Query("DELETE FROM call_chunks WHERE sessionId = :sessionId")
    suspend fun deleteChunksForSession(sessionId: String)
}
