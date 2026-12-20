package com.example.domain.model

import com.example.data.remote.SpeakerInfo
import com.example.data.remote.SpeakerTranscriptItem

data class TranscriptSegment(
    val speaker: String,
    val text: String,
    val timestamp: Double = 0.0,
    val isSuspicious: Boolean = false,
    val highlightedPhrases: List<String> = emptyList()
)

data class SuspiciousIndicator(
    val title: String,
    val severity: RiskLevel,
    val description: String,
    val category: String = "Behavioral"
)

enum class AnalysisStatus {
    ACTIVE,
    COMPLETED,
    FAILED
}

data class AnalysisReport(
    val id: String,
    val title: String,
    val source: AnalysisSource,
    val timestamp: Long,
    val durationSeconds: Int,
    val riskScore: Int,
    val riskLevel: RiskLevel,
    val syntheticProbability: Float,
    val speakerConsistency: Float,
    val conversationRisk: Float,
    val prosodicAnomaly: Float,
    val acousticAnomaly: Float,
    val summaryText: String,
    val suspiciousIndicators: List<SuspiciousIndicator>,
    val transcriptSegments: List<TranscriptSegment>,
    val safetyRecommendations: List<String>,
    val recommendedAction: String,
    val status: AnalysisStatus = AnalysisStatus.COMPLETED,
    val classification: String = "",
    val confidence: Float = 0f,
    val aiProbability: Float? = null,
    val segmentsAnalyzed: Int = 1,
    val processingTimeMs: Long = 0L,
    val detectorVersion: String = "",
    val reasons: List<String> = emptyList(),
    val createdAt: String = "",
    val endedAt: Long? = null,
    val lastUpdatedAt: Long = System.currentTimeMillis(),
    val detectedLanguage: String? = null,
    val detectedLanguageCode: String? = null,
    val languageProbability: Double? = null,
    val fullTranscript: String? = null,
    val speakerCount: Int = 0,
    val speakerList: List<SpeakerInfo> = emptyList(),
    val speakerTimeline: List<SpeakerTranscriptItem> = emptyList(),
    val providerUsed: String? = null,
    val providerModel: String? = null,
    val providerFallbackUsed: Boolean = false,
    val transcriptionQualityStatus: String? = null,
    val transcriptionQualityReasons: List<String> = emptyList()
)
