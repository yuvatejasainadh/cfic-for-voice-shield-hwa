package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

enum class CficAnalysisMode(val value: String, val displayName: String) {
    DEEPFAKE_DETECTION("deepfake_detection", "Deepfake Detection"),
    RISK_ASSESSMENT("risk_assessment", "Risk Assessment"),
    COMBINED("combined", "Combined Analysis");

    companion object {
        fun fromValue(value: String?): CficAnalysisMode {
            if (value.isNullOrBlank()) return DEEPFAKE_DETECTION
            return entries.find { it.value.equals(value, ignoreCase = true) } ?: DEEPFAKE_DETECTION
        }
    }
}

@JsonClass(generateAdapter = true)
data class CficAudioConfig(
    @Json(name = "language") val language: String = "auto",
    @Json(name = "sample_rate") val sampleRate: Int = 16000,
    @Json(name = "chunk_duration_ms") val chunkDurationMs: Int = 2000,
    @Json(name = "audio_format") val audioFormat: String = "pcm_s16le",
    @Json(name = "channels") val channels: Int = 1
)

@JsonClass(generateAdapter = true)
data class CficStartMessage(
    @Json(name = "type") val type: String = "start",
    @Json(name = "mode") val mode: String,
    @Json(name = "session_id") val sessionId: String? = null,
    @Json(name = "config") val config: CficAudioConfig? = CficAudioConfig()
)

@JsonClass(generateAdapter = true)
data class CficEndMessage(
    @Json(name = "type") val type: String = "end",
    @Json(name = "session_id") val sessionId: String? = null
)

@JsonClass(generateAdapter = true)
data class CficSegmentData(
    @Json(name = "id") val id: String? = null,
    @Json(name = "segment_id") val segmentId: String? = null,
    @Json(name = "start") val start: Double? = null,
    @Json(name = "end") val end: Double? = null,
    @Json(name = "duration") val duration: Double? = null,
    @Json(name = "label") val label: String? = null,
    @Json(name = "result") val result: String? = null,
    @Json(name = "confidence") val confidence: Float? = null,
    @Json(name = "is_deepfake") val isDeepfake: Boolean? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "processing_status") val processingStatus: String? = null,
    @Json(name = "error") val error: String? = null
) {
    val displayLabel: String
        get() = (label ?: result ?: if (isDeepfake == true) "FAKE" else "GENUINE").uppercase()

    val displayConfidence: Float
        get() = confidence ?: 0f
}

@JsonClass(generateAdapter = true)
data class CficSegmentSummary(
    @Json(name = "total_segments") val totalSegments: Int? = null,
    @Json(name = "processed_segments") val processedSegments: Int? = null,
    @Json(name = "fake_segments") val fakeSegments: Int? = null,
    @Json(name = "genuine_segments") val genuineSegments: Int? = null,
    @Json(name = "failed_segments") val failedSegments: Int? = null
)

@JsonClass(generateAdapter = true)
data class CficDeepfakeResult(
    @Json(name = "label") val label: String? = null,
    @Json(name = "final_verdict") val finalVerdict: String? = null,
    @Json(name = "confidence") val confidence: Float? = null,
    @Json(name = "is_deepfake") val isDeepfake: Boolean? = null,
    @Json(name = "score") val score: Float? = null,
    @Json(name = "reasons") val reasons: List<String> = emptyList(),
    @Json(name = "summary") val summary: CficSegmentSummary? = null,
    @Json(name = "segments") val segments: List<CficSegmentData> = emptyList(),
    @Json(name = "error") val error: String? = null
)

@JsonClass(generateAdapter = true)
data class CficRiskResult(
    @Json(name = "risk_score") val riskScore: Int? = null,
    @Json(name = "risk_level") val riskLevel: String? = null,
    @Json(name = "indicators") val indicators: List<String> = emptyList(),
    @Json(name = "reasons") val reasons: List<String> = emptyList(),
    @Json(name = "language") val language: String? = null,
    @Json(name = "transcript") val transcript: String? = null,
    @Json(name = "error") val error: String? = null
)

@JsonClass(generateAdapter = true)
data class CficDeepfakeWrapper(
    @Json(name = "data") val data: CficDeepfakeResult? = null
)

@JsonClass(generateAdapter = true)
data class CficResultsWrapper(
    @Json(name = "deepfake_detection") val deepfakeDetectionWrapper: CficDeepfakeWrapper? = null,
    @Json(name = "risk_assessment") val riskAssessment: CficRiskResult? = null
)

@JsonClass(generateAdapter = true)
data class CficFinalResultContainer(
    @Json(name = "status") val status: String? = null,
    @Json(name = "results") val results: CficResultsWrapper? = null
)

@JsonClass(generateAdapter = true)
data class CficPredictionEvent(
    @Json(name = "result") val result: String? = null,
    @Json(name = "label") val label: String? = null,
    @Json(name = "confidence") val confidence: Float? = null,
    @Json(name = "is_deepfake") val isDeepfake: Boolean? = null,
    @Json(name = "start") val start: Double? = null,
    @Json(name = "end") val end: Double? = null,
    @Json(name = "user_label") val userLabel: String? = null
)

@JsonClass(generateAdapter = true)
data class CficServerResponse(
    @Json(name = "type") val type: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "session_id") val sessionId: String? = null,
    @Json(name = "mode") val mode: String? = null,
    @Json(name = "result") val result: String? = null,
    @Json(name = "confidence") val confidence: Float? = null,
    @Json(name = "is_deepfake") val isDeepfake: Boolean? = null,
    @Json(name = "start") val start: Double? = null,
    @Json(name = "end") val end: Double? = null,
    @Json(name = "deepfake_detection") val deepfakeDetection: CficDeepfakeResult? = null,
    @Json(name = "risk_assessment") val riskAssessment: CficRiskResult? = null,
    @Json(name = "final_result") val finalResult: CficFinalResultContainer? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
) {
    fun getEffectiveDeepfakeResult(): CficDeepfakeResult? {
        return deepfakeDetection ?: finalResult?.results?.deepfakeDetectionWrapper?.data
    }

    fun getEffectiveRiskResult(): CficRiskResult? {
        return riskAssessment ?: finalResult?.results?.riskAssessment
    }
}

sealed interface CficWebSocketEvent {
    data object Connected : CficWebSocketEvent
    data class SessionStarted(val sessionId: String) : CficWebSocketEvent
    data class IncrementalPrediction(val prediction: CficPredictionEvent) : CficWebSocketEvent
    data class Progress(val sessionId: String, val message: String) : CficWebSocketEvent
    data class AnalysisComplete(val response: CficServerResponse) : CficWebSocketEvent
    data class PartialSuccess(val response: CficServerResponse, val errorMessage: String) : CficWebSocketEvent
    data class Error(val message: String) : CficWebSocketEvent
    data class Disconnected(val reason: String) : CficWebSocketEvent
}
