package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entities.CallSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CallSessionDao {

    @Query("SELECT * FROM call_sessions ORDER BY startTimestamp DESC")
    fun getAllSessions(): Flow<List<CallSessionEntity>>

    @Query("SELECT * FROM call_sessions ORDER BY startTimestamp DESC LIMIT :limit")
    fun getRecentSessions(limit: Int = 5): Flow<List<CallSessionEntity>>

    @Query("SELECT * FROM call_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: String): CallSessionEntity?

    @Query("SELECT * FROM call_sessions ORDER BY startTimestamp DESC LIMIT 1")
    suspend fun getLastSession(): CallSessionEntity?

    @Query("SELECT * FROM call_sessions WHERE state = 'ACTIVE' ORDER BY startTimestamp DESC LIMIT 1")
    suspend fun getLastActiveSession(): CallSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: CallSessionEntity)

    @Update
    suspend fun updateSession(session: CallSessionEntity)

    @Query("DELETE FROM call_sessions WHERE sessionId = :sessionId")
    suspend fun deleteSession(sessionId: String)

    @Query("DELETE FROM call_sessions")
    suspend fun deleteAllSessions()
}
