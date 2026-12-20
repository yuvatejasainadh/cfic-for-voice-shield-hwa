package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entities.AnalysisEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CallAnalysisDao {

    @Query("SELECT * FROM analysis_history ORDER BY timestamp DESC")
    fun getAllAnalyses(): Flow<List<AnalysisEntity>>

    @Query("SELECT * FROM analysis_history ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentAnalyses(limit: Int = 3): Flow<List<AnalysisEntity>>

    @Query("SELECT * FROM analysis_history WHERE id = :id LIMIT 1")
    fun getAnalysisById(id: String): Flow<AnalysisEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnalysis(analysis: AnalysisEntity)

    @Query("DELETE FROM analysis_history WHERE id = :id")
    suspend fun deleteAnalysisById(id: String)

    @Query("DELETE FROM analysis_history")
    suspend fun deleteAllAnalyses()
}
