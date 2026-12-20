package com.example.data.remote

import com.example.domain.model.AnalysisReport
import com.example.domain.model.AnalysisSource
import com.example.domain.model.RiskLevel
import com.example.domain.model.SuspiciousIndicator
import com.example.domain.model.TranscriptSegment
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

// ==========================================
// Health & Readiness Models
// ==========================================

@JsonClass(generateAdapter = true)
data class HealthResponse(
    @Json(name = "status") val status: String = "ok",
    @Json(name = "service") val service: String? = null,
    @Json(name = "version") val version: String? = null
)

@JsonClass(generateAdapter = true)
data class ReadyResponse(
    @Json(name = "status") val status: String = "ready",
    @Json(name = "version") val version: String? = "v2",
    @Json(name = "database") val database: Any? = null,
    @Json(name = "detector") val detector: Any? = null,
    @Json(name = "model_version") val modelVersion: String? = null,
    @Json(name = "providers") val providers: Map<String, Any>? = null,
    @Json(name = "primary_realtime_detector") val primaryRealtimeDetector: String? = null,
    @Json(name = "file_analysis_detector") val fileAnalysisDetector: String? = null
) {
    val isDatabaseConnected: Boolean
        get() = when (database) {
            is Boolean -> database
            is String -> database.equals("connected", ignoreCase = true) || database.equals("ok", ignoreCase = true) || database.equals("ready", ignoreCase = true)
            else -> true
        }
}

// ==========================================
// Primary Analysis API Models
// ==========================================

@JsonClass(generateAdapter = true)
data class TranscriptionSummary(
    @Json(name = "text") val text: String = "",
    @Json(name = "language") val language: String? = null,
    @Json(name = "language_probability") val languageProbability: Double? = null,
    @Json(name = "duration_seconds") val durationSeconds: Double? = null,
    @Json(name = "provider") val provider: String? = null,
    @Json(name = "model") val model: String? = null,
    @Json(name = "mode") val mode: String? = null
)

@JsonClass(generateAdapter = true)
data class TranscriptionMetadata(
    @Json(name = "provider") val provider: String? = null,
    @Json(name = "model") val model: String? = null,
    @Json(name = "mode") val mode: String? = null,
    @Json(name = "language_requested") val languageRequested: String? = null,
    @Json(name = "language_detected") val languageDetected: String? = null,
    @Json(name = "quality_score") val qualityScore: Double? = null,
    @Json(name = "quality_status") val qualityStatus: String? = null, // accepted, degraded, rejected
    @Json(name = "quality_reasons") val qualityReasons: List<String> = emptyList(),
    @Json(name = "fallback_used") val fallbackUsed: Boolean = false,
    @Json(name = "fallback_reason") val fallbackReason: String? = null
)

@JsonClass(generateAdapter = true)
data class ProviderAttempt(
    @Json(name = "provider") val provider: String? = null,
    @Json(name = "model") val model: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "quality_score") val qualityScore: Double? = null,
    @Json(name = "quality_status") val qualityStatus: String? = null,
    @Json(name = "quality_reasons") val qualityReasons: List<String> = emptyList(),
    @Json(name = "error_type") val errorType: String? = null,
    @Json(name = "latency_ms") val latencyMs: Long? = null
)

@JsonClass(generateAdapter = true)
data class ProviderStatus(
    @Json(name = "primary") val primary: String? = null,
    @Json(name = "used") val used: String? = null,
    @Json(name = "fallback_used") val fallbackUsed: Boolean = false,
    @Json(name = "attempts") val attempts: List<ProviderAttempt> = emptyList()
)

@JsonClass(generateAdapter = true)
data class SpeakerInfo(
    @Json(name = "id") val id: String,
    @Json(name = "label") val label: String
)

@JsonClass(generateAdapter = true)
data class SpeakerTranscriptItem(
    @Json(name = "speaker") val speaker: String,
    @Json(name = "speaker_label") val speakerLabel: String,
    @Json(name = "start") val start: Double,
    @Json(name = "end") val end: Double,
    @Json(name = "text") val text: String,
    @Json(name = "confidence") val confidence: Double? = null
)

@JsonClass(generateAdapter = true)
data class VoiceAnalysis(
    @Json(name = "analysis_id") val analysisId: String,
    @Json(name = "status") val status: String = "completed",
    @Json(name = "classification") val classification: String = "SUSPICIOUS",
    @Json(name = "risk_score") val riskScore: Int = 50,
    @Json(name = "confidence") val confidence: Float? = null,
    @Json(name = "ai_probability") val aiProbability: Float? = null,
    @Json(name = "duration_seconds") val durationSeconds: Double? = null,
    @Json(name = "segments_analyzed") val segmentsAnalyzed: Int? = null,
    @Json(name = "processing_time_ms") val processingTimeMs: Long? = null,
    @Json(name = "detector_version") val detectorVersion: String? = null,
    @Json(name = "reasons") val reasons: List<String> = emptyList(),
    @Json(name = "created_at") val createdAt: String? = null
)

@JsonClass(generateAdapter = true)
data class ProcessingInfo(
    @Json(name = "transcription_ms") val transcriptionMs: Long? = null,
    @Json(name = "diarization_ms") val diarizationMs: Long? = null,
    @Json(name = "voice_analysis_ms") val voiceAnalysisMs: Long? = null,
    @Json(name = "alignment_ms") val alignmentMs: Long? = null,
    @Json(name = "total_ms") val totalMs: Long? = null
)

@JsonClass(generateAdapter = true)
data class CombinedAnalysisResponse(
    @Json(name = "success") val success: Boolean = true,
    @Json(name = "transcription") val transcription: TranscriptionSummary? = null,
    @Json(name = "transcription_metadata") val transcriptionMetadata: TranscriptionMetadata? = null,
    @Json(name = "provider_status") val providerStatus: ProviderStatus? = null,
    @Json(name = "speakers") val speakers: List<SpeakerInfo> = emptyList(),
    @Json(name = "speaker_transcript") val speakerTranscript: List<SpeakerTranscriptItem> = emptyList(),
    @Json(name = "voice_analysis") val voiceAnalysis: VoiceAnalysis? = null,
    @Json(name = "processing_time_ms") val processingTimeMs: Long? = null,
    @Json(name = "processing") val processing: ProcessingInfo? = null
) {
    fun toDomain(
        customTitle: String? = null,
        source: AnalysisSource = AnalysisSource.AUDIO_FILE
    ): AnalysisReport {
        val analysis = voiceAnalysis ?: VoiceAnalysis(
            analysisId = "an_${System.currentTimeMillis()}",
            status = if (success) "completed" else "failed",
            classification = "SUSPICIOUS",
            riskScore = 50
        )

        val parsedRiskLevel = when (analysis.classification.uppercase()) {
            "LIKELY_GENUINE" -> RiskLevel.LOW
            "SUSPICIOUS" -> RiskLevel.MEDIUM
            "LIKELY_AI_GENERATED" -> RiskLevel.HIGH
            else -> RiskLevel.fromScore(analysis.riskScore)
        }

        val displayTitle = customTitle ?: when (analysis.classification.uppercase()) {
            "LIKELY_GENUINE" -> "Genuine Voice Recording"
            "SUSPICIOUS" -> "Suspicious Voice Analysis"
            "LIKELY_AI_GENERATED" -> "AI Voice Clone Detected"
            else -> "Voice Security Analysis"
        }

        val indicators = analysis.reasons.map { reason ->
            SuspiciousIndicator(
                title = reason,
                severity = parsedRiskLevel,
                description = "Detector Finding: $reason",
                category = "Acoustic Detection"
            )
        }

        val timestampMillis = try {
            if (!analysis.createdAt.isNullOrBlank()) {
                java.time.Instant.parse(analysis.createdAt).toEpochMilli()
            } else {
                System.currentTimeMillis()
            }
        } catch (_: Exception) {
            System.currentTimeMillis()
        }

        val durationSec = (analysis.durationSeconds ?: transcription?.durationSeconds ?: 0.0).toInt().coerceAtLeast(1)

        val recommendations = when (parsedRiskLevel) {
            RiskLevel.LOW -> listOf(
                "Acoustic signatures match authentic vocal tract resonance.",
                "No synthetic speech synthesis or clone anomalies identified.",
                "Standard security verification remains recommended for any financial requests."
            )
            RiskLevel.MEDIUM -> listOf(
                "Unusual vocal prosody or acoustic compression artifacts detected.",
                "Verify speaker identity via an alternative known communication channel.",
                "Do not disclose one-time passwords (OTP) or sensitive credentials."
            )
            RiskLevel.HIGH, RiskLevel.CRITICAL -> listOf(
                "High probability of AI-generated synthetic speech or voice cloning.",
                "Do not transfer funds or execute urgent requests based on this audio.",
                "Call the contact back directly on their verified phone number.",
                "Report suspected AI impersonation to your organization's security team."
            )
        }

        val action = when (parsedRiskLevel) {
            RiskLevel.LOW -> "Voice appears authentic. Proceed with standard awareness."
            RiskLevel.MEDIUM -> "Exercise caution. Confirm identity through a trusted channel."
            RiskLevel.HIGH, RiskLevel.CRITICAL -> "Impersonation risk high. Do not comply with requests without verification."
        }

        val summary = if (analysis.reasons.isNotEmpty()) {
            analysis.reasons.joinToString(separator = " • ")
        } else {
            when (analysis.classification.uppercase()) {
                "LIKELY_GENUINE" -> "Voice analysis indicates natural human vocal acoustics with no synthetic manipulation detected."
                "SUSPICIOUS" -> "Voice analysis detected ambiguous acoustic patterns or compression artifacts."
                "LIKELY_AI_GENERATED" -> "Voice analysis detected synthetic spectral markers consistent with AI voice synthesis models."
                else -> "Voice analysis completed."
            }
        }

        // Convert speaker transcript items to domain segments
        val segments = speakerTranscript.map { item ->
            TranscriptSegment(
                speaker = item.speakerLabel,
                text = item.text,
                timestamp = item.start,
                isSuspicious = (parsedRiskLevel == RiskLevel.HIGH || parsedRiskLevel == RiskLevel.CRITICAL),
                highlightedPhrases = emptyList()
            )
        }

        return AnalysisReport(
            id = analysis.analysisId,
            title = displayTitle,
            source = source,
            timestamp = timestampMillis,
            durationSeconds = durationSec,
            riskScore = analysis.riskScore.coerceIn(0, 100),
            riskLevel = parsedRiskLevel,
            syntheticProbability = analysis.aiProbability ?: (analysis.riskScore / 100f),
            speakerConsistency = analysis.confidence ?: 0.9f,
            conversationRisk = (analysis.riskScore / 100f),
            prosodicAnomaly = if (parsedRiskLevel == RiskLevel.HIGH) 0.82f else 0.12f,
            acousticAnomaly = if (parsedRiskLevel == RiskLevel.HIGH) 0.88f else 0.15f,
            summaryText = summary,
            suspiciousIndicators = indicators,
            transcriptSegments = segments,
            safetyRecommendations = recommendations,
            recommendedAction = action,
            classification = analysis.classification,
            confidence = analysis.confidence ?: 0f,
            aiProbability = analysis.aiProbability,
            segmentsAnalyzed = analysis.segmentsAnalyzed ?: 1,
            processingTimeMs = processingTimeMs ?: analysis.processingTimeMs ?: processing?.totalMs ?: 0L,
            detectorVersion = analysis.detectorVersion ?: "",
            reasons = analysis.reasons,
            createdAt = analysis.createdAt ?: "",
            detectedLanguage = transcription?.language ?: transcriptionMetadata?.languageDetected,
            detectedLanguageCode = transcriptionMetadata?.languageDetected,
            languageProbability = transcription?.languageProbability,
            fullTranscript = transcription?.text,
            speakerCount = speakers.size.coerceAtLeast(if (speakerTranscript.isNotEmpty()) speakerTranscript.map { it.speaker }.distinct().size else 1),
            speakerList = speakers,
            speakerTimeline = speakerTranscript,
            providerUsed = providerStatus?.used ?: transcription?.provider ?: transcriptionMetadata?.provider,
            providerModel = transcription?.model ?: transcriptionMetadata?.model,
            providerFallbackUsed = providerStatus?.fallbackUsed ?: transcriptionMetadata?.fallbackUsed ?: false,
            transcriptionQualityStatus = transcriptionMetadata?.qualityStatus,
            transcriptionQualityReasons = transcriptionMetadata?.qualityReasons ?: emptyList()
        )
    }
}

// ==========================================
// Standalone / History / Direct Analysis Models
// ==========================================

@JsonClass(generateAdapter = true)
data class AnalysisResponse(
    @Json(name = "analysis_id") val analysisId: String,
    @Json(name = "status") val status: String,
    @Json(name = "classification") val classification: String,
    @Json(name = "risk_score") val riskScore: Int,
    @Json(name = "confidence") val confidence: Float? = null,
    @Json(name = "ai_probability") val aiProbability: Float? = null,
    @Json(name = "duration_seconds") val durationSeconds: Double? = null,
    @Json(name = "segments_analyzed") val segmentsAnalyzed: Int? = null,
    @Json(name = "processing_time_ms") val processingTimeMs: Long? = null,
    @Json(name = "detector_version") val detectorVersion: String? = null,
    @Json(name = "reasons") val reasons: List<String> = emptyList(),
    @Json(name = "created_at") val createdAt: String? = null
) {
    fun toDomain(
        customTitle: String? = null,
        source: AnalysisSource = AnalysisSource.AUDIO_FILE
    ): AnalysisReport {
        val parsedRiskLevel = when (classification.uppercase()) {
            "LIKELY_GENUINE" -> RiskLevel.LOW
            "SUSPICIOUS" -> RiskLevel.MEDIUM
            "LIKELY_AI_GENERATED" -> RiskLevel.HIGH
            else -> RiskLevel.fromScore(riskScore)
        }

        val displayTitle = customTitle ?: when (classification.uppercase()) {
            "LIKELY_GENUINE" -> "Genuine Voice Recording"
            "SUSPICIOUS" -> "Suspicious Voice Analysis"
            "LIKELY_AI_GENERATED" -> "AI Voice Clone Detected"
            else -> "Voice Analysis"
        }

        val indicators = reasons.map { reason ->
            SuspiciousIndicator(
                title = reason,
                severity = parsedRiskLevel,
                description = "Detector signal: $reason",
                category = "Acoustic Detection"
            )
        }

        val timestampMillis = try {
            if (!createdAt.isNullOrBlank()) {
                java.time.Instant.parse(createdAt).toEpochMilli()
            } else {
                System.currentTimeMillis()
            }
        } catch (_: Exception) {
            System.currentTimeMillis()
        }

        val displayDuration = (durationSeconds ?: 0.0).toInt().coerceAtLeast(1)

        val recommendations = when (parsedRiskLevel) {
            RiskLevel.LOW -> listOf(
                "Acoustic signatures match authentic vocal tract resonance.",
                "No synthetic speech synthesis anomalies identified.",
                "Standard verification practices remain recommended for financial requests."
            )
            RiskLevel.MEDIUM -> listOf(
                "Unusual vocal prosody or acoustic compression detected.",
                "Verify speaker identity via an alternative known channel.",
                "Do not disclose sensitive personal information or passwords."
            )
            RiskLevel.HIGH, RiskLevel.CRITICAL -> listOf(
                "High probability of AI-generated synthetic speech or voice cloning.",
                "Do not transfer funds or execute urgent requests based on this call/audio.",
                "Call the contact back directly on their verified personal phone number.",
                "Report suspected AI impersonation to your organization's security team."
            )
        }

        val action = when (parsedRiskLevel) {
            RiskLevel.LOW -> "Voice appears authentic. Proceed with standard awareness."
            RiskLevel.MEDIUM -> "Exercise caution. Confirm identity through a trusted channel."
            RiskLevel.HIGH, RiskLevel.CRITICAL -> "Impersonation risk high. Do not comply with requests without verification."
        }

        val summary = if (reasons.isNotEmpty()) {
            reasons.joinToString(separator = " • ")
        } else {
            when (classification.uppercase()) {
                "LIKELY_GENUINE" -> "Voice analysis indicates natural human vocal acoustics with no synthetic manipulation detected."
                "SUSPICIOUS" -> "Voice analysis detected ambiguous acoustic patterns or compression artifacts."
                "LIKELY_AI_GENERATED" -> "Voice analysis detected synthetic spectral markers consistent with AI voice synthesis models."
                else -> "Voice analysis completed."
            }
        }

        return AnalysisReport(
            id = analysisId,
            title = displayTitle,
            source = source,
            timestamp = timestampMillis,
            durationSeconds = displayDuration,
            riskScore = riskScore.coerceIn(0, 100),
            riskLevel = parsedRiskLevel,
            syntheticProbability = aiProbability ?: (riskScore / 100f),
            speakerConsistency = confidence ?: 0.9f,
            conversationRisk = (riskScore / 100f),
            prosodicAnomaly = if (parsedRiskLevel == RiskLevel.HIGH) 0.82f else 0.12f,
            acousticAnomaly = if (parsedRiskLevel == RiskLevel.HIGH) 0.88f else 0.15f,
            summaryText = summary,
            suspiciousIndicators = indicators,
            transcriptSegments = emptyList(),
            safetyRecommendations = recommendations,
            recommendedAction = action,
            classification = classification,
            confidence = confidence ?: 0f,
            aiProbability = aiProbability,
            segmentsAnalyzed = segmentsAnalyzed ?: 1,
            processingTimeMs = processingTimeMs ?: 0L,
            detectorVersion = detectorVersion ?: "",
            reasons = reasons,
            createdAt = createdAt ?: ""
        )
    }
}

@JsonClass(generateAdapter = true)
data class HistoryResponse(
    @Json(name = "page") val page: Int = 1,
    @Json(name = "limit") val limit: Int = 10,
    @Json(name = "total") val total: Int = 0,
    @Json(name = "items") val items: List<AnalysisResponse> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TranscriptionResponse(
    @Json(name = "success") val success: Boolean = true,
    @Json(name = "transcription") val transcription: TranscriptionSummary? = null,
    @Json(name = "speaker_transcript") val speakerTranscript: List<SpeakerTranscriptItem> = emptyList(),
    @Json(name = "speakers") val speakers: List<SpeakerInfo> = emptyList(),
    @Json(name = "metadata") val metadata: TranscriptionMetadata? = null
)

// ==========================================
// Centralized Error Parsing
// ==========================================

@JsonClass(generateAdapter = true)
data class ApiErrorDetail(
    @Json(name = "code") val code: String? = null,
    @Json(name = "message") val message: String? = null
)

@JsonClass(generateAdapter = true)
data class ApiValidationErrorItem(
    @Json(name = "loc") val loc: List<String>? = null,
    @Json(name = "msg") val msg: String? = null,
    @Json(name = "type") val type: String? = null
)

// ==========================================
// Device Compatibility API Models
// ==========================================

@JsonClass(generateAdapter = true)
data class DeviceCompatibilityRequest(
    @Json(name = "manufacturer") val manufacturer: String,
    @Json(name = "model") val model: String,
    @Json(name = "os_family") val osFamily: String = "Android",
    @Json(name = "os_version") val osVersion: String = android.os.Build.VERSION.RELEASE ?: "15",
    @Json(name = "android_version") val androidVersion: String = android.os.Build.VERSION.RELEASE ?: "15",
    @Json(name = "sdk_version") val sdkVersion: Int = if (android.os.Build.VERSION.SDK_INT != 0) android.os.Build.VERSION.SDK_INT else 35
)

@JsonClass(generateAdapter = true)
data class DeviceConfigurationSchema(
    @Json(name = "search_scope") val searchScope: String? = "ROOT",
    @Json(name = "recording_folder") val recordingFolder: String? = null,
    @Json(name = "extensions") val extensions: List<String> = listOf(".m4a")
)

@JsonClass(generateAdapter = true)
data class DeviceCompatibilityResponse(
    @Json(name = "supported") val supported: Boolean = false,
    @Json(name = "profile") val profile: String? = null,
    @Json(name = "configuration") val configuration: DeviceConfigurationSchema? = null,
    @Json(name = "profile_version") val profileVersion: Int? = null,
    @Json(name = "message") val message: String? = null
)

// API v1 Device Compatibility Assessment Models

@JsonClass(generateAdapter = true)
data class DeviceInformation(
    @Json(name = "manufacturer") val manufacturer: String,
    @Json(name = "brand") val brand: String = "",
    @Json(name = "model") val model: String,
    @Json(name = "android_version") val androidVersion: String,
    @Json(name = "api_level") val apiLevel: Int,
    @Json(name = "security_patch") val securityPatch: String? = null
)

@JsonClass(generateAdapter = true)
data class PermissionInformation(
    @Json(name = "microphone") val microphone: Boolean? = null,
    @Json(name = "notifications") val notifications: Boolean? = null,
    @Json(name = "battery_optimization_exempt") val batteryOptimizationExempt: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class CapabilityInformation(
    @Json(name = "microphone_available") val microphoneAvailable: Boolean? = null,
    @Json(name = "foreground_service_supported") val foregroundServiceSupported: Boolean? = null,
    @Json(name = "background_microphone_supported") val backgroundMicrophoneSupported: Boolean? = null,
    @Json(name = "supported_sample_rates") val supportedSampleRates: List<Int> = emptyList(),
    @Json(name = "websocket_supported") val websocketSupported: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class NetworkInformation(
    @Json(name = "internet_available") val internetAvailable: Boolean? = null,
    @Json(name = "websocket_test_passed") val websocketTestPassed: Boolean? = null,
    @Json(name = "latency_ms") val latencyMs: Float? = null
)

@JsonClass(generateAdapter = true)
data class DeviceAssessmentSubmissionRequest(
    @Json(name = "device") val device: DeviceInformation,
    @Json(name = "permissions") val permissions: PermissionInformation,
    @Json(name = "capabilities") val capabilities: CapabilityInformation,
    @Json(name = "network") val network: NetworkInformation
)

@JsonClass(generateAdapter = true)
data class RuleEvaluation(
    @Json(name = "rule_id") val ruleId: String? = null,
    @Json(name = "category") val category: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "evidence") val evidence: String? = null
)

@JsonClass(generateAdapter = true)
data class DeviceCompatibilityAssessmentResponse(
    @Json(name = "assessment_id") val assessmentId: String,
    @Json(name = "overall_status") val overallStatus: String,
    @Json(name = "compatibility_score") val compatibilityScore: Int,
    @Json(name = "assessed_at") val assessedAt: String,
    @Json(name = "rule_set_version") val ruleSetVersion: String,
    @Json(name = "blocking_issues") val blockingIssues: List<String> = emptyList(),
    @Json(name = "warnings") val warnings: List<String> = emptyList(),
    @Json(name = "recommendations") val recommendations: List<String> = emptyList(),
    @Json(name = "capabilities") val capabilities: List<RuleEvaluation> = emptyList()
)

@JsonClass(generateAdapter = true)
data class AssessmentHistoryResponse(
    @Json(name = "assessments") val assessments: List<DeviceCompatibilityAssessmentResponse> = emptyList()
)

@JsonClass(generateAdapter = true)
data class DeviceRequirementsResponse(
    @Json(name = "minimum_api_level") val minimumApiLevel: Int? = null,
    @Json(name = "required_permissions") val requiredPermissions: List<String> = emptyList(),
    @Json(name = "audio_requirements") val audioRequirements: Map<String, Any>? = null,
    @Json(name = "network_requirements") val networkRequirements: Map<String, Any>? = null
)

@JsonClass(generateAdapter = true)
data class OemRulesResponse(
    @Json(name = "rules") val rules: List<Map<String, Any>> = emptyList(),
    @Json(name = "manufacturers") val manufacturers: List<String> = emptyList()
)

// ==========================================
// Realtime API Models
// ==========================================

@JsonClass(generateAdapter = true)
data class RealtimeSessionRequest(
    @Json(name = "client_session_id") val clientSessionId: String,
    @Json(name = "started_at") val startedAt: String // ISO 8601
)

@JsonClass(generateAdapter = true)
data class RealtimeSessionResponse(
    @Json(name = "session_id") val sessionId: String,
    @Json(name = "client_session_id") val clientSessionId: String? = null,
    @Json(name = "status") val status: String? = null
)

@JsonClass(generateAdapter = true)
data class RealtimeChunkResponse(
    @Json(name = "session_id") val sessionId: String,
    @Json(name = "sequence_number") val sequenceNumber: Int,
    @Json(name = "risk_state") val riskState: String, // LOW, MEDIUM, HIGH, UNKNOWN
    @Json(name = "score") val score: Double = 0.0,
    @Json(name = "state_changed") val stateChanged: Boolean = false,
    @Json(name = "notification_required") val notificationRequired: Boolean = false,
    @Json(name = "provider_latency_ms") val providerLatencyMs: Long? = null,
    @Json(name = "total_processing_ms") val totalProcessingMs: Long? = null
)

@JsonClass(generateAdapter = true)
data class RealtimeCompleteResponse(
    @Json(name = "session_id") val sessionId: String,
    @Json(name = "status") val status: String,
    @Json(name = "final_risk") val finalRisk: String? = null,
    @Json(name = "final_score") val finalScore: Int? = null
)

@JsonClass(generateAdapter = true)
data class WindowEvidenceSchema(
    @Json(name = "windowId") val windowId: String,
    @Json(name = "sequenceNumber") val sequenceNumber: Int,
    @Json(name = "windowStartMs") val windowStartMs: Long,
    @Json(name = "windowEndMs") val windowEndMs: Long,
    @Json(name = "rawClassification") val rawClassification: String,
    @Json(name = "normalizedClassification") val normalizedClassification: String,
    @Json(name = "score") val score: Double,
    @Json(name = "confidence") val confidence: Double,
    @Json(name = "processingMs") val processingMs: Int = 0,
    @Json(name = "reason") val reason: String? = null,
    @Json(name = "timestampMs") val timestampMs: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class CallReportSchema(
    @Json(name = "callSessionId") val callSessionId: String,
    @Json(name = "status") val status: String,
    @Json(name = "startedAt") val startedAt: String,
    @Json(name = "endedAt") val endedAt: String? = null,
    @Json(name = "finalClassification") val finalClassification: String,
    @Json(name = "riskLevel") val riskLevel: String,
    @Json(name = "confidence") val confidence: Double? = null,
    @Json(name = "score") val score: Double? = null,
    @Json(name = "chunksAnalyzed") val chunksAnalyzed: Int = 0,
    @Json(name = "totalDurationSeconds") val totalDurationSeconds: Double = 0.0,
    @Json(name = "evidence") val evidence: List<WindowEvidenceSchema> = emptyList(),
    @Json(name = "detectorVersion") val detectorVersion: String = "aurigin-realtime",
    @Json(name = "lastUpdatedAt") val lastUpdatedAt: String
)

@JsonClass(generateAdapter = true)
data class CallReportsResponse(
    @Json(name = "page") val page: Int = 1,
    @Json(name = "limit") val limit: Int = 10,
    @Json(name = "total") val total: Int = 0,
    @Json(name = "items") val items: List<CallReportSchema> = emptyList()
)

// WebSocket Event DTOs
sealed interface WebSocketEvent {
    data class Connected(val sessionId: String) : WebSocketEvent
    data class Disconnected(
        val reason: String,
        val closeCode: Int? = null,
        val initiator: String = "REMOTE",
        val timestamp: Long = System.currentTimeMillis()
    ) : WebSocketEvent
    data class Error(
        val message: String,
        val errorCode: String? = null,
        val detail: String? = null,
        val timestamp: Long = System.currentTimeMillis()
    ) : WebSocketEvent

    data class CallStarted(
        val sessionId: String,
        val timestamp: Long
    ) : WebSocketEvent

    data class CallReportCreated(
        val sessionId: String,
        val report: CallReportSchema
    ) : WebSocketEvent

    data class CallReportUpdated(
        val sessionId: String,
        val report: CallReportSchema,
        val latestWindow: WindowEvidenceSchema? = null
    ) : WebSocketEvent

    data class CallReportCompleted(
        val sessionId: String,
        val report: CallReportSchema
    ) : WebSocketEvent

    data class ServerFinalResult(val sessionId: String, val status: String, val payload: String) : WebSocketEvent

    data class DetectionResult(
        val sessionId: String,
        val sequenceNumber: Int,
        val windowStartMs: Long,
        val windowEndMs: Long,
        val result: String,
        val score: Double,
        val confidence: Double,
        val decisionState: String,
        val userLabel: String,
        val notificationRequired: Boolean,
        val stateChanged: Boolean,
        val isEarlyDetection: Boolean,
        val reason: String?,
        val processingTimeMs: Long,
        val metrics: Map<String, Any>? = null,
        val serverTimestampMs: Long
    ) : WebSocketEvent

    data class SessionClosed(
        val sessionId: String,
        val timestamp: Long? = null,
        val reason: String? = null
    ) : WebSocketEvent

    data object Pong : WebSocketEvent

    // Legacy (Backwards-compatible alias if needed internally)
    data class RiskUpdate(
        val sessionId: String,
        val riskScore: Int,
        val riskLevel: String,
        val syntheticProbability: Float,
        val speakerConsistency: Float,
        val conversationRisk: Float
    ) : WebSocketEvent
}
