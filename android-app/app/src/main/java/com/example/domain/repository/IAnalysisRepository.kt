package com.example.domain.repository

import com.example.data.remote.HealthResponse
import com.example.data.remote.ReadyResponse
import com.example.data.remote.WebSocketEvent
import com.example.domain.model.AnalysisReport
import kotlinx.coroutines.flow.Flow
import java.io.File

interface IAnalysisRepository {
    val history: Flow<List<AnalysisReport>>
    val recentHistory: Flow<List<AnalysisReport>>

    fun getAnalysisById(id: String): Flow<AnalysisReport?>

    suspend fun checkHealth(): Result<HealthResponse>
    suspend fun checkBackendReadiness(): Result<ReadyResponse>
    suspend fun fetchRemoteHistory(page: Int = 1, limit: Int = 10): Result<List<AnalysisReport>>
    suspend fun fetchAnalysisFromRemote(id: String): Result<AnalysisReport>

    suspend fun runLiveProtectedAnalysis(
        audioFile: File? = null,
        onProgressUpdate: (stage: String, progress: Float, liveEvent: WebSocketEvent.RiskUpdate?) -> Unit
    ): AnalysisReport

    suspend fun analyzeAudioFile(
        file: File?,
        fileName: String,
        durationSeconds: Int = 0,
        language: String? = null,
        onProgressUpdate: (stage: String, progress: Float) -> Unit
    ): AnalysisReport

    suspend fun analyzeVoiceMessage(
        title: String,
        durationSeconds: Int = 0,
        audioFile: File? = null,
        language: String? = null,
        onProgressUpdate: (stage: String, progress: Float) -> Unit
    ): AnalysisReport

    suspend fun saveReport(report: AnalysisReport)
    suspend fun deleteReport(id: String)
    suspend fun clearHistory()
}
