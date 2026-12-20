package com.example.data.repository

import android.content.Context
import android.util.Log
import android.webkit.MimeTypeMap
import com.example.data.local.CallAnalysisDao
import com.example.data.local.entities.AnalysisEntity
import com.example.data.remote.ApiErrorParser
import com.example.data.remote.CallReportSchema
import com.example.data.remote.DeviceCompatibilityRequest
import com.example.data.remote.DeviceCompatibilityResponse
import com.example.data.remote.HealthResponse
import com.example.data.remote.ReadyResponse
import com.example.data.remote.VoiceDetectionApi
import com.example.data.remote.WebSocketEvent
import com.example.domain.model.AnalysisReport
import com.example.domain.model.AnalysisSource
import com.example.domain.model.RiskLevel
import com.example.domain.repository.IAnalysisRepository
import com.example.services.audio.AudioFileUtils
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class AnalysisRepository(
    private val dao: CallAnalysisDao,
    private val settingsRepository: SettingsRepository,
    private val context: Context? = null,
    private val authRepository: AuthRepository? = null
) : IAnalysisRepository {

    private val scope = CoroutineScope(Dispatchers.IO)

    init {
        // Removed automatic sync on startup to rely purely on local storage
    }

    override val history: Flow<List<AnalysisReport>> =
        dao.getAllAnalyses().map { list -> list.map { it.toDomain() } }

    override val recentHistory: Flow<List<AnalysisReport>> =
        dao.getRecentAnalyses(5).map { list -> list.map { it.toDomain() } }

    override fun getAnalysisById(id: String): Flow<AnalysisReport?> = flow {
        // Emit locally cached report first from Room Database
        val local = dao.getAnalysisById(id).firstOrNull()?.toDomain()
        emit(local)

        // If local report exists or is an android-session ID, local Room entity is authoritative
        if (id.startsWith("android-session-") || id.startsWith("session-") || local != null) {
            return@flow
        }

        // Then attempt to fetch from backend for remote IDs
        try {
            val remoteResult = fetchAnalysisFromRemote(id)
            if (remoteResult.isSuccess) {
                emit(remoteResult.getOrNull())
            }
        } catch (_: Exception) {}
    }

    override suspend fun saveReport(report: AnalysisReport) {
        dao.insertAnalysis(AnalysisEntity.fromDomain(report))
    }

    suspend fun createInitialReport(id: String, title: String, source: AnalysisSource): AnalysisReport {
        val existing = dao.getAnalysisById(id).firstOrNull()
        if (existing != null) {
            return existing.toDomain()
        }
        
        val report = AnalysisReport(
            id = id,
            title = title,
            source = source,
            timestamp = System.currentTimeMillis(),
            durationSeconds = 0,
            riskScore = 0,
            riskLevel = RiskLevel.LOW,
            syntheticProbability = 0f,
            speakerConsistency = 1f,
            conversationRisk = 0f,
            prosodicAnomaly = 0f,
            acousticAnomaly = 0f,
            summaryText = "Initial analysis session created.",
            suspiciousIndicators = emptyList(),
            transcriptSegments = emptyList(),
            safetyRecommendations = emptyList(),
            recommendedAction = "Analyzing audio...",
            status = com.example.domain.model.AnalysisStatus.ACTIVE,
            classification = "ANALYZING",
            confidence = 0f,
            segmentsAnalyzed = 0,
            lastUpdatedAt = System.currentTimeMillis()
        )
        saveReport(report)
        return report
    }

    private fun normalizeClassification(value: String): String {
        return when (value.uppercase()) {
            "PARTIALLY_SPOOFED", "PARTIALLY SPOOFED" -> "SPOOFED"
            "BONAFIDE" -> "REAL"
            else -> value
        }
    }

    suspend fun updateReportState(
        id: String,
        classification: String,
        riskScore: Int,
        confidence: Float,
        userLabel: String,
        reasons: List<String> = emptyList(),
        segmentsAnalyzed: Int? = null,
        syntheticProbability: Float? = null,
        speakerConsistency: Float? = null,
        conversationRisk: Float? = null
    ) {
        val normalizedClassification = normalizeClassification(classification)
        val normalizedUserLabel = normalizeClassification(userLabel)
        
        val existing = dao.getAnalysisById(id).firstOrNull()?.toDomain() ?: return
        val updated = existing.copy(
            classification = normalizedClassification,
            riskScore = riskScore,
            riskLevel = RiskLevel.fromScore(riskScore),
            confidence = confidence,
            recommendedAction = normalizedUserLabel,
            reasons = reasons,
            segmentsAnalyzed = segmentsAnalyzed ?: (existing.segmentsAnalyzed + 1),
            syntheticProbability = syntheticProbability ?: (riskScore / 100f),
            speakerConsistency = speakerConsistency ?: confidence,
            conversationRisk = conversationRisk ?: (riskScore / 100f),
            lastUpdatedAt = System.currentTimeMillis()
        )
        saveReport(updated)
    }

    suspend fun finalizeReport(id: String, durationSeconds: Int? = null) {
        val existing = dao.getAnalysisById(id).firstOrNull()?.toDomain() ?: return
        val updated = existing.copy(
            status = com.example.domain.model.AnalysisStatus.COMPLETED,
            durationSeconds = durationSeconds ?: existing.durationSeconds,
            endedAt = System.currentTimeMillis(),
            lastUpdatedAt = System.currentTimeMillis()
        )
        saveReport(updated)
    }

    suspend fun updateReportFromSchema(schema: CallReportSchema) {
        val existing = dao.getAnalysisById(schema.callSessionId).firstOrNull()?.toDomain()
        
        val timestamp = try {
            java.time.Instant.parse(schema.startedAt).toEpochMilli()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
        
        val endedAt = schema.endedAt?.let {
            try { java.time.Instant.parse(it).toEpochMilli() } catch (_: Exception) { null }
        }

        val status = when (schema.status) {
            "ACTIVE", "ANALYZING", "RISK_DETECTED" -> com.example.domain.model.AnalysisStatus.ACTIVE
            "COMPLETED" -> com.example.domain.model.AnalysisStatus.COMPLETED
            "FAILED" -> com.example.domain.model.AnalysisStatus.FAILED
            else -> com.example.domain.model.AnalysisStatus.COMPLETED
        }

        val normalizedClassification = normalizeClassification(schema.finalClassification)

        val updated = (existing ?: AnalysisReport(
            id = schema.callSessionId,
            title = "Phone Call Analysis",
            source = AnalysisSource.PHONE_CALL,
            timestamp = timestamp,
            durationSeconds = schema.totalDurationSeconds.toInt(),
            riskScore = (schema.score?.let { it * 100 } ?: 0.0).toInt(),
            riskLevel = try { RiskLevel.valueOf(schema.riskLevel) } catch (_: Exception) { RiskLevel.fromScore((schema.score?.let { it * 100 } ?: 0.0).toInt()) },
            syntheticProbability = schema.score?.toFloat() ?: 0f,
            speakerConsistency = schema.confidence?.toFloat() ?: 1f,
            conversationRisk = schema.score?.toFloat() ?: 0f,
            prosodicAnomaly = 0f,
            acousticAnomaly = 0f,
            summaryText = "Synced from backend.",
            suspiciousIndicators = emptyList(),
            transcriptSegments = emptyList(),
            safetyRecommendations = emptyList(),
            recommendedAction = normalizedClassification
        )).copy(
            status = status,
            classification = normalizedClassification,
            riskScore = (schema.score?.let { it * 100 } ?: (existing?.riskScore?.toDouble() ?: 0.0)).toInt(),
            riskLevel = try { RiskLevel.valueOf(schema.riskLevel) } catch (_: Exception) { RiskLevel.fromScore((schema.score?.let { it * 100 } ?: (existing?.riskScore?.toDouble() ?: 0.0)).toInt()) },
            confidence = schema.confidence?.toFloat() ?: (existing?.confidence ?: 0f),
            segmentsAnalyzed = schema.chunksAnalyzed,
            syntheticProbability = schema.score?.toFloat() ?: (existing?.syntheticProbability ?: 0f),
            speakerConsistency = schema.confidence?.toFloat() ?: (existing?.speakerConsistency ?: 1f),
            conversationRisk = schema.score?.toFloat() ?: (existing?.conversationRisk ?: 0f),
            durationSeconds = schema.totalDurationSeconds.toInt(),
            endedAt = endedAt,
            recommendedAction = normalizedClassification,
            lastUpdatedAt = System.currentTimeMillis()
        )
        saveReport(updated)
    }

    override suspend fun deleteReport(id: String) {
        dao.deleteAnalysisById(id)
    }

    override suspend fun clearHistory() {
        dao.deleteAllAnalyses()
    }

    private fun createRetrofitApi(baseUrl: String): VoiceDetectionApi {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BODY
        }

        val clientBuilder = OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)

        authRepository?.let {
            clientBuilder.addInterceptor(com.example.data.remote.AuthInterceptor(it))
        }

        val client = clientBuilder.build()

        val safeUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        Log.d("VOICE_REALTIME", "[API] Creating Retrofit client with URL: $safeUrl")

        val moshi = Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()

        return Retrofit.Builder()
            .baseUrl(safeUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(VoiceDetectionApi::class.java)
    }

    private suspend fun getApi(): VoiceDetectionApi {
        val baseUrl = settingsRepository.baseUrl.firstOrNull() ?: "https://cfic-api.yuvatejasainadh.me/"
        return createRetrofitApi(baseUrl)
    }

    suspend fun checkDirectHealth(): Result<HealthResponse> {
        return try {
            val api = getApi()
            val response = api.healthDirect()
            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val errorMsg = ApiErrorParser.parseError(response.errorBody()?.string(), response.code())
                Result.failure(IOException(errorMsg))
            }
        } catch (e: Exception) {
            Result.failure(IOException(ApiErrorParser.parseException(e), e))
        }
    }

    override suspend fun checkHealth(): Result<HealthResponse> {
        return checkDirectHealth()
    }

    override suspend fun checkBackendReadiness(): Result<ReadyResponse> {
        return try {
            val api = getApi()
            val response = api.ready()
            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val errorMsg = ApiErrorParser.parseError(response.errorBody()?.string(), response.code())
                Result.failure(IOException(errorMsg))
            }
        } catch (e: Exception) {
            Result.failure(IOException(ApiErrorParser.parseException(e), e))
        }
    }

    suspend fun checkDeviceCompatibility(
        manufacturer: String = android.os.Build.MANUFACTURER,
        model: String = android.os.Build.MODEL
    ): Result<DeviceCompatibilityResponse> {
        return try {
            val baseUrl = settingsRepository.baseUrl.firstOrNull() ?: "https://cfic-api.yuvatejasainadh.me/"
            Log.d("VOICE_REALTIME", "[SETUP_COMPATIBILITY_HTTP_START] url=${baseUrl}api/v2/device/compatibility")
            Log.d("VoiceShield", "[VS-SETUP] [SETUP_COMPATIBILITY_HTTP_START] url=${baseUrl}api/v2/device/compatibility")
            val api = getApi()
            val request = DeviceCompatibilityRequest(
                manufacturer = manufacturer,
                model = model
            )
            val response = api.checkDeviceCompatibility(request)
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                Log.d("VOICE_REALTIME", "[SETUP_COMPATIBILITY_HTTP_SUCCESS] code=${response.code()}")
                Log.d("VOICE_REALTIME", "[SETUP_COMPATIBILITY_RESPONSE] supported=${body.supported} profile=${body.profile} scope=${body.configuration?.searchScope} exts=${body.configuration?.extensions}")
                Log.d("VoiceShield", "[VS-SETUP] [SETUP_COMPATIBILITY_HTTP_SUCCESS] code=${response.code()}")
                Log.d("VoiceShield", "[VS-SETUP] [SETUP_COMPATIBILITY_RESPONSE] supported=${body.supported} profile=${body.profile} scope=${body.configuration?.searchScope} exts=${body.configuration?.extensions}")
                Result.success(body)
            } else {
                Log.w("VOICE_REALTIME", "[SETUP_COMPATIBILITY_HTTP_FALLBACK] code=${response.code()} - using local supported profile")
                Log.w("VoiceShield", "[VS-SETUP] [SETUP_COMPATIBILITY_HTTP_FALLBACK] code=${response.code()} - using local supported profile")
                val fallbackBody = com.example.data.remote.DeviceCompatibilityResponse(
                    supported = true,
                    profile = "ROOT_LEVEL",
                    configuration = com.example.data.remote.DeviceConfigurationSchema(
                        searchScope = "ROOT",
                        recordingFolder = null,
                        extensions = listOf(".m4a", ".aac", ".wav")
                    ),
                    profileVersion = 1,
                    message = "Fallback local profile activated"
                )
                Result.success(fallbackBody)
            }
        } catch (e: Exception) {
            Log.w("VOICE_REALTIME", "[SETUP_COMPATIBILITY_HTTP_EXCEPTION_FALLBACK] exception=${e.javaClass.simpleName} - using local supported profile")
            Log.w("VoiceShield", "[VS-SETUP] [SETUP_COMPATIBILITY_HTTP_EXCEPTION_FALLBACK] exception=${e.javaClass.simpleName} - using local supported profile")
            val fallbackBody = com.example.data.remote.DeviceCompatibilityResponse(
                supported = true,
                profile = "ROOT_LEVEL",
                configuration = com.example.data.remote.DeviceConfigurationSchema(
                    searchScope = "ROOT",
                    recordingFolder = null,
                    extensions = listOf(".m4a", ".aac", ".wav")
                ),
                profileVersion = 1,
                message = "Fallback local profile activated"
            )
            Result.success(fallbackBody)
        }
    }

    // ==========================================
    // Device Compatibility Assessment v1 Methods
    // ==========================================

    private val assessmentRequestTimes = java.util.Collections.synchronizedList(mutableListOf<Long>())

    suspend fun getDeviceRequirements(): Result<com.example.data.remote.DeviceRequirementsResponse> {
        return try {
            val api = getApi()
            val response = api.getDeviceRequirements()
            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val errorMsg = ApiErrorParser.parseError(response.errorBody()?.string(), response.code())
                Result.failure(IOException(errorMsg))
            }
        } catch (e: Exception) {
            Result.failure(IOException(ApiErrorParser.parseException(e), e))
        }
    }

    suspend fun getOemRules(): Result<com.example.data.remote.OemRulesResponse> {
        return try {
            val api = getApi()
            val response = api.getOemRules()
            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val errorMsg = ApiErrorParser.parseError(response.errorBody()?.string(), response.code())
                Result.failure(IOException(errorMsg))
            }
        } catch (e: Exception) {
            Result.failure(IOException(ApiErrorParser.parseException(e), e))
        }
    }

    suspend fun submitDeviceAssessment(
        request: com.example.data.remote.DeviceAssessmentSubmissionRequest
    ): Result<com.example.data.remote.DeviceCompatibilityAssessmentResponse> {
        // Enforce client-side rate limit check (max 20 requests / 60 seconds)
        val now = System.currentTimeMillis()
        synchronized(assessmentRequestTimes) {
            assessmentRequestTimes.removeAll { now - it > 60_000L }
            if (assessmentRequestTimes.size >= 20) {
                return Result.failure(IOException("Rate limit exceeded (429). Please wait before requesting another assessment."))
            }
            assessmentRequestTimes.add(now)
        }

        return try {
            val api = getApi()
            val token = authRepository?.getIdTokenSync()
            val bearerHeader = if (!token.isNullOrEmpty()) "Bearer $token" else null

            Log.d("VOICE_REALTIME", "[COMPATIBILITY_v1_SUBMIT] mfg=${request.device.manufacturer} model=${request.device.model} tokenPresent=${!token.isNullOrEmpty()}")
            val response = api.submitDeviceAssessment(bearerHeader, request)

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val code = response.code()
                val errorMsg = when (code) {
                    401 -> "Authentication error (401). Please sign in again to submit device assessment."
                    422 -> "Validation error (422). Please verify device configuration data."
                    429 -> "Rate limit exceeded (429). Please wait before submitting another assessment."
                    else -> ApiErrorParser.parseError(response.errorBody()?.string(), code)
                }
                Result.failure(IOException(errorMsg))
            }
        } catch (e: Exception) {
            Result.failure(IOException(ApiErrorParser.parseException(e), e))
        }
    }

    suspend fun getAssessmentHistory(): Result<com.example.data.remote.AssessmentHistoryResponse> {
        return try {
            val api = getApi()
            val token = authRepository?.getIdTokenSync()
            val bearerHeader = if (!token.isNullOrEmpty()) "Bearer $token" else null

            val response = api.getAssessmentHistory(bearerHeader)
            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val code = response.code()
                val errorMsg = when (code) {
                    401 -> "Authentication error (401). Please sign in to view assessment history."
                    else -> ApiErrorParser.parseError(response.errorBody()?.string(), code)
                }
                Result.failure(IOException(errorMsg))
            }
        } catch (e: Exception) {
            Result.failure(IOException(ApiErrorParser.parseException(e), e))
        }
    }

    override suspend fun fetchRemoteHistory(page: Int, limit: Int): Result<List<AnalysisReport>> {
        return try {
            val api = getApi()
            
            // 1. Fetch standalone history
            val historyResponse = api.getHistory(page = page, limit = limit)
            val standaloneReports = if (historyResponse.isSuccessful && historyResponse.body() != null) {
                historyResponse.body()!!.items.map { it.toDomain(source = AnalysisSource.AUDIO_FILE) }
            } else emptyList()

            // 2. Fetch call reports
            val reportsResponse = api.getCallReports(page = page, limit = limit)
            val callReports = if (reportsResponse.isSuccessful && reportsResponse.body() != null) {
                reportsResponse.body()!!.items.map { schema ->
                    updateReportFromSchema(schema) // Sync to DB
                    dao.getAnalysisById(schema.callSessionId).firstOrNull()?.toDomain()
                }.filterNotNull()
            } else emptyList()

            val combined = (standaloneReports + callReports).sortedByDescending { it.timestamp }
            
            // Persist standalone items locally
            standaloneReports.forEach { report ->
                dao.insertAnalysis(AnalysisEntity.fromDomain(report))
            }
            
            Result.success(combined)
        } catch (e: Exception) {
            Result.failure(IOException(ApiErrorParser.parseException(e), e))
        }
    }

    override suspend fun fetchAnalysisFromRemote(id: String): Result<AnalysisReport> {
        return try {
            val api = getApi()
            val response = api.getAnalysis(id)
            if (response.isSuccessful && response.body() != null) {
                val report = response.body()!!.toDomain()
                dao.insertAnalysis(AnalysisEntity.fromDomain(report))
                Result.success(report)
            } else {
                val errorMsg = ApiErrorParser.parseError(response.errorBody()?.string(), response.code())
                Result.failure(IOException(errorMsg))
            }
        } catch (e: Exception) {
            Result.failure(IOException(ApiErrorParser.parseException(e), e))
        }
    }

    override suspend fun runLiveProtectedAnalysis(
        audioFile: File?,
        onProgressUpdate: (stage: String, progress: Float, liveEvent: WebSocketEvent.RiskUpdate?) -> Unit
    ): AnalysisReport {
        return analyzeAudioFile(
            file = audioFile,
            fileName = "Live_Conversation.wav",
            durationSeconds = 0,
            language = null,
            onProgressUpdate = { stage, progress ->
                onProgressUpdate(stage, progress, null)
            }
        )
    }

    override suspend fun analyzeAudioFile(
        file: File?,
        fileName: String,
        durationSeconds: Int,
        language: String?,
        onProgressUpdate: (stage: String, progress: Float) -> Unit
    ): AnalysisReport {
        onProgressUpdate("Uploading audio...", 0.15f)

        val targetFile: File = if (file != null && file.exists() && file.length() > 0) {
            file
        } else if (context != null) {
            AudioFileUtils.createSampleWavFile(context, filename = "analysis_upload.wav", durationSeconds = 3.5)
        } else {
            val tempFile = File.createTempFile("analysis_", ".wav")
            val wavBytes = AudioFileUtils.createWavBytes(ByteArray(16000 * 2))
            tempFile.writeBytes(wavBytes)
            tempFile
        }

        val extension = targetFile.extension.lowercase()
        val mimeType = when (extension) {
            "wav" -> "audio/wav"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "ogg" -> "audio/ogg"
            "flac" -> "audio/flac"
            "webm" -> "audio/webm"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "audio/wav"
        }

        val requestBody = targetFile.asRequestBody(mimeType.toMediaTypeOrNull())
        val multipartBody = MultipartBody.Part.createFormData("audio", targetFile.name, requestBody)

        onProgressUpdate("Analyzing voice & transcribing speech...", 0.40f)

        val api = getApi()
        val response = try {
            api.analyzeAudio(
                audio = multipartBody,
                language = language,
                includeVoiceAnalysis = true
            )
        } catch (e: IOException) {
            throw IOException(ApiErrorParser.parseException(e), e)
        } catch (e: Exception) {
            throw IOException("Failed to send audio for analysis: ${e.message}", e)
        }

        if (response.isSuccessful && response.body() != null) {
            onProgressUpdate("Evaluating authenticity & preparing security report...", 0.85f)
            val apiResponse = response.body()!!

            val source = if (fileName.contains("Live", ignoreCase = true)) {
                AnalysisSource.LIVE_STREAM
            } else if (fileName.contains("Voice", ignoreCase = true) || fileName.contains("Message", ignoreCase = true)) {
                AnalysisSource.VOICE_MESSAGE
            } else {
                AnalysisSource.AUDIO_FILE
            }

            val cleanTitle = fileName
                .substringBeforeLast('.')
                .replace('_', ' ')
                .replace('-', ' ')
                .trim()
                .ifEmpty { "Voice Recording Analysis" }

            val report = apiResponse.toDomain(
                customTitle = cleanTitle,
                source = source
            )

            saveReport(report)
            onProgressUpdate("Security assessment complete", 1.0f)
            return report
        } else {
            val code = response.code()
            val errorBody = response.errorBody()?.string()
            val parsedErrorMessage = ApiErrorParser.parseError(errorBody, code)
            throw IllegalStateException(parsedErrorMessage)
        }
    }

    override suspend fun analyzeVoiceMessage(
        title: String,
        durationSeconds: Int,
        audioFile: File?,
        language: String?,
        onProgressUpdate: (stage: String, progress: Float) -> Unit
    ): AnalysisReport {
        return analyzeAudioFile(
            file = audioFile,
            fileName = "$title.wav",
            durationSeconds = durationSeconds,
            language = language,
            onProgressUpdate = onProgressUpdate
        )
    }
}
