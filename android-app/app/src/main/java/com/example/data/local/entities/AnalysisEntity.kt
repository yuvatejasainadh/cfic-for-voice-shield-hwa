package com.example.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.remote.SpeakerInfo
import com.example.data.remote.SpeakerTranscriptItem
import com.example.domain.model.AnalysisReport
import com.example.domain.model.AnalysisSource
import com.example.domain.model.RiskLevel
import com.example.domain.model.SuspiciousIndicator
import com.example.domain.model.TranscriptSegment
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

@Entity(tableName = "analysis_history")
data class AnalysisEntity(
    @PrimaryKey val id: String,
    val title: String,
    val source: String,
    val timestamp: Long,
    val durationSeconds: Int,
    val riskScore: Int,
    val riskLevel: String,
    val syntheticProbability: Float,
    val speakerConsistency: Float,
    val conversationRisk: Float,
    val prosodicAnomaly: Float,
    val acousticAnomaly: Float,
    val summaryText: String,
    val suspiciousIndicatorsJson: String,
    val transcriptSegmentsJson: String,
    val safetyRecommendationsJson: String,
    val recommendedAction: String,
    val status: String = "COMPLETED",
    val classification: String = "",
    val confidence: Float = 0f,
    val aiProbability: Float? = null,
    val segmentsAnalyzed: Int = 1,
    val processingTimeMs: Long = 0L,
    val detectorVersion: String = "",
    val reasonsJson: String = "[]",
    val createdAt: String = "",
    val endedAt: Long? = null,
    val lastUpdatedAt: Long = System.currentTimeMillis(),
    val detectedLanguage: String? = null,
    val detectedLanguageCode: String? = null,
    val languageProbability: Double? = null,
    val fullTranscript: String? = null,
    val speakerCount: Int = 0,
    val speakerListJson: String = "[]",
    val speakerTimelineJson: String = "[]",
    val providerUsed: String? = null,
    val providerModel: String? = null,
    val providerFallbackUsed: Boolean = false,
    val transcriptionQualityStatus: String? = null,
    val transcriptionQualityReasonsJson: String = "[]"
) {
    fun toDomain(): AnalysisReport {
        val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

        val indicatorListType = Types.newParameterizedType(List::class.java, SuspiciousIndicatorDto::class.java)
        val indicatorAdapter = moshi.adapter<List<SuspiciousIndicatorDto>>(indicatorListType)
        val rawIndicators = try {
            indicatorAdapter.fromJson(suspiciousIndicatorsJson) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val segmentListType = Types.newParameterizedType(List::class.java, TranscriptSegmentDto::class.java)
        val segmentAdapter = moshi.adapter<List<TranscriptSegmentDto>>(segmentListType)
        val rawSegments = try {
            segmentAdapter.fromJson(transcriptSegmentsJson) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val stringListType = Types.newParameterizedType(List::class.java, String::class.java)
        val stringAdapter = moshi.adapter<List<String>>(stringListType)
        val rawRecs = try {
            stringAdapter.fromJson(safetyRecommendationsJson) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val rawReasons = try {
            stringAdapter.fromJson(reasonsJson) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val rawQualityReasons = try {
            stringAdapter.fromJson(transcriptionQualityReasonsJson) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val speakerListType = Types.newParameterizedType(List::class.java, SpeakerInfo::class.java)
        val speakerAdapter = moshi.adapter<List<SpeakerInfo>>(speakerListType)
        val rawSpeakers = try {
            speakerAdapter.fromJson(speakerListJson) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val speakerTimelineType = Types.newParameterizedType(List::class.java, SpeakerTranscriptItem::class.java)
        val timelineAdapter = moshi.adapter<List<SpeakerTranscriptItem>>(speakerTimelineType)
        val rawTimeline = try {
            timelineAdapter.fromJson(speakerTimelineJson) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val parsedSource = try {
            AnalysisSource.valueOf(source)
        } catch (_: Exception) {
            AnalysisSource.AUDIO_FILE
        }

        val parsedStatus = try {
            com.example.domain.model.AnalysisStatus.valueOf(status)
        } catch (_: Exception) {
            if (status == "ENDING") com.example.domain.model.AnalysisStatus.ACTIVE
            else com.example.domain.model.AnalysisStatus.COMPLETED
        }

        val safeClassification = classification.uppercase()
        val parsedRiskLevel = when (safeClassification) {
            "LIKELY_GENUINE" -> RiskLevel.LOW
            "SUSPICIOUS" -> RiskLevel.MEDIUM
            "LIKELY_AI_GENERATED" -> RiskLevel.HIGH
            else -> try {
                RiskLevel.valueOf(riskLevel)
            } catch (_: Exception) {
                RiskLevel.fromScore(riskScore)
            }
        }

        return AnalysisReport(
            id = id,
            title = title,
            source = parsedSource,
            timestamp = timestamp,
            durationSeconds = durationSeconds,
            riskScore = riskScore,
            riskLevel = parsedRiskLevel,
            syntheticProbability = syntheticProbability,
            speakerConsistency = speakerConsistency,
            conversationRisk = conversationRisk,
            prosodicAnomaly = prosodicAnomaly,
            acousticAnomaly = acousticAnomaly,
            summaryText = summaryText,
            suspiciousIndicators = rawIndicators.map { it.toDomain() },
            transcriptSegments = rawSegments.map { it.toDomain() },
            safetyRecommendations = rawRecs,
            recommendedAction = recommendedAction,
            status = parsedStatus,
            classification = classification,
            confidence = confidence,
            aiProbability = aiProbability,
            segmentsAnalyzed = segmentsAnalyzed,
            processingTimeMs = processingTimeMs,
            detectorVersion = detectorVersion,
            reasons = rawReasons,
            createdAt = createdAt,
            endedAt = endedAt,
            lastUpdatedAt = lastUpdatedAt,
            detectedLanguage = detectedLanguage,
            detectedLanguageCode = detectedLanguageCode,
            languageProbability = languageProbability,
            fullTranscript = fullTranscript,
            speakerCount = speakerCount,
            speakerList = rawSpeakers,
            speakerTimeline = rawTimeline,
            providerUsed = providerUsed,
            providerModel = providerModel,
            providerFallbackUsed = providerFallbackUsed,
            transcriptionQualityStatus = transcriptionQualityStatus,
            transcriptionQualityReasons = rawQualityReasons
        )
    }

    companion object {
        private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

        fun fromDomain(report: AnalysisReport): AnalysisEntity {
            val indicatorListType = Types.newParameterizedType(List::class.java, SuspiciousIndicatorDto::class.java)
            val indicatorAdapter = moshi.adapter<List<SuspiciousIndicatorDto>>(indicatorListType)
            val indDtos = report.suspiciousIndicators.map {
                SuspiciousIndicatorDto(it.title, it.severity.name, it.description, it.category)
            }

            val segmentListType = Types.newParameterizedType(List::class.java, TranscriptSegmentDto::class.java)
            val segmentAdapter = moshi.adapter<List<TranscriptSegmentDto>>(segmentListType)
            val segDtos = report.transcriptSegments.map {
                TranscriptSegmentDto(it.speaker, it.text, it.timestamp, it.isSuspicious, it.highlightedPhrases)
            }

            val stringListType = Types.newParameterizedType(List::class.java, String::class.java)
            val stringAdapter = moshi.adapter<List<String>>(stringListType)

            val speakerListType = Types.newParameterizedType(List::class.java, SpeakerInfo::class.java)
            val speakerAdapter = moshi.adapter<List<SpeakerInfo>>(speakerListType)

            val speakerTimelineType = Types.newParameterizedType(List::class.java, SpeakerTranscriptItem::class.java)
            val timelineAdapter = moshi.adapter<List<SpeakerTranscriptItem>>(speakerTimelineType)

            return AnalysisEntity(
                id = report.id,
                title = report.title,
                source = report.source.name,
                timestamp = report.timestamp,
                durationSeconds = report.durationSeconds,
                riskScore = report.riskScore,
                riskLevel = report.riskLevel.name,
                syntheticProbability = report.syntheticProbability,
                speakerConsistency = report.speakerConsistency,
                conversationRisk = report.conversationRisk,
                prosodicAnomaly = report.prosodicAnomaly,
                acousticAnomaly = report.acousticAnomaly,
                summaryText = report.summaryText,
                suspiciousIndicatorsJson = indicatorAdapter.toJson(indDtos),
                transcriptSegmentsJson = segmentAdapter.toJson(segDtos),
                safetyRecommendationsJson = stringAdapter.toJson(report.safetyRecommendations),
                recommendedAction = report.recommendedAction,
                status = report.status.name,
                classification = report.classification,
                confidence = report.confidence,
                aiProbability = report.aiProbability,
                segmentsAnalyzed = report.segmentsAnalyzed,
                processingTimeMs = report.processingTimeMs,
                detectorVersion = report.detectorVersion,
                reasonsJson = stringAdapter.toJson(report.reasons),
                createdAt = report.createdAt,
                endedAt = report.endedAt,
                lastUpdatedAt = report.lastUpdatedAt,
                detectedLanguage = report.detectedLanguage,
                detectedLanguageCode = report.detectedLanguageCode,
                languageProbability = report.languageProbability,
                fullTranscript = report.fullTranscript,
                speakerCount = report.speakerCount,
                speakerListJson = speakerAdapter.toJson(report.speakerList),
                speakerTimelineJson = timelineAdapter.toJson(report.speakerTimeline),
                providerUsed = report.providerUsed,
                providerModel = report.providerModel,
                providerFallbackUsed = report.providerFallbackUsed,
                transcriptionQualityStatus = report.transcriptionQualityStatus,
                transcriptionQualityReasonsJson = stringAdapter.toJson(report.transcriptionQualityReasons)
            )
        }
    }
}

data class SuspiciousIndicatorDto(
    val title: String,
    val severity: String,
    val description: String,
    val category: String = "Behavioral"
) {
    fun toDomain(): SuspiciousIndicator {
        val level = try { RiskLevel.valueOf(severity) } catch (_: Exception) { RiskLevel.MEDIUM }
        return SuspiciousIndicator(title, level, description, category)
    }
}

data class TranscriptSegmentDto(
    val speaker: String,
    val text: String,
    val timestamp: Double = 0.0,
    val isSuspicious: Boolean = false,
    val highlightedPhrases: List<String> = emptyList()
) {
    fun toDomain(): TranscriptSegment =
        TranscriptSegment(speaker, text, timestamp, isSuspicious, highlightedPhrases)
}
