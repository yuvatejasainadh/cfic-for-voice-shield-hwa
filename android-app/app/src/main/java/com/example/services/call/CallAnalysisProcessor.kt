package com.example.services.call

import android.content.Context
import android.util.Log
import com.example.data.local.entities.AnalysisEntity
import com.example.data.repository.AnalysisRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AnalysisSource
import com.example.services.notification.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

class CallAnalysisProcessor(
    private val context: Context,
    private val analysisRepository: AnalysisRepository,
    private val settingsRepository: SettingsRepository,
    private val notificationHelper: NotificationHelper
) {

    companion object {
        private const val TAG = "VoiceShield"
        private const val MAX_RETRIES = 5
        private const val INITIAL_DELAY_MS = 2000L
        private const val RETRY_INTERVAL_MS = 2500L
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val discovery = SystemRecordingDiscovery(context)

    fun processCallEnded(session: CallSession) {
        if (!settingsRepository.isAutoAnalyzeEnabled()) {
            Log.d(TAG, "[VoiceShield][Call] Auto Analyze is disabled. Skipping post-call processing.")
            return
        }

        scope.launch {
            Log.d(TAG, "[VoiceShield][Call] WAITING_FOR_RECORDER InitialDelay=${INITIAL_DELAY_MS}ms")
            delay(INITIAL_DELAY_MS)

            val safTreeUri = settingsRepository.getCallRecordingsUriSync()
            var matchedResult: MatchResult? = null

            for (attempt in 1..MAX_RETRIES) {
                Log.d(TAG, "[VoiceShield][Recording] SEARCH_ATTEMPT $attempt of $MAX_RETRIES")
                val candidates = discovery.discoverCandidateRecordings(
                    callStartTimestamp = session.startTimestamp,
                    callEndTimestamp = session.endTimestamp,
                    safTreeUriString = safTreeUri
                )

                val bestMatch = RecordingMatcher.findBestMatch(context, session, candidates)
                if (bestMatch != null && bestMatch.isHighConfidence) {
                    matchedResult = bestMatch
                    Log.d(TAG, "[VoiceShield][Recording] FOUND_MATCH ${bestMatch.candidate.displayName} Score=${bestMatch.score}")
                    break
                }

                if (attempt < MAX_RETRIES) {
                    delay(RETRY_INTERVAL_MS)
                }
            }

            if (matchedResult == null || !matchedResult.isHighConfidence) {
                Log.w(TAG, "[VoiceShield][Recording] NOT_FOUND (No matching system recording found after $MAX_RETRIES attempts)")
                return@launch
            }

            val candidate = matchedResult.candidate
            val recordingIdentifier = candidate.displayName

            // 1. Duplicate check
            if (settingsRepository.isRecordingProcessed(recordingIdentifier)) {
                Log.d(TAG, "[VoiceShield][Recording] DUPLICATE Already processed: $recordingIdentifier")
                return@launch
            }

            // 2. Validate Audio
            val validation = AudioValidator.validateUri(context, candidate.uri)
            if (validation !is AudioValidator.ValidationResult.Valid) {
                Log.w(TAG, "[VoiceShield][Recording] VALIDATION=FAILED for ${candidate.displayName}")
                return@launch
            }

            // 3. Copy candidate audio to a temporary file in cache for streaming upload
            val tempFile = File(context.cacheDir, "call_analysis_${System.currentTimeMillis()}_${candidate.displayName}")
            var copySuccess = false

            try {
                context.contentResolver.openInputStream(candidate.uri)?.use { input: InputStream ->
                    FileOutputStream(tempFile).use { output: FileOutputStream ->
                        input.copyTo(output)
                    }
                }
                copySuccess = tempFile.exists() && tempFile.length() > 0
            } catch (e: Exception) {
                Log.e(TAG, "[VoiceShield][Recording] FAILED to read candidate audio: ${e.message}")
            }

            if (!copySuccess || tempFile.length() == 0L) {
                Log.e(TAG, "[VoiceShield][Recording] Temporary copy failed. Aborting analysis.")
                tempFile.delete()
                return@launch
            }

            Log.d(TAG, "[VoiceShield][Upload] STARTED Target=${tempFile.name} Size=${tempFile.length()} bytes")

            try {
                val callDurationSec = if (session.durationSeconds > 0) session.durationSeconds else (validation.durationMs / 1000L).toInt().coerceAtLeast(1)
                val baseReport = analysisRepository.analyzeAudioFile(
                    file = tempFile,
                    fileName = candidate.displayName,
                    durationSeconds = callDurationSec,
                    language = null,
                    onProgressUpdate = { stage, progress ->
                        Log.d(TAG, "[VoiceShield][Analysis] Stage=$stage Progress=$progress")
                    }
                )

                val report = baseReport.copy(
                    source = AnalysisSource.PHONE_CALL,
                    title = "Phone Call (${candidate.displayName})"
                )

                Log.d(TAG, "[VoiceShield][Analysis] COMPLETED ReportId=${report.id} RiskScore=${report.riskScore} RiskLevel=${report.riskLevel}")

                // Mark recording as processed
                settingsRepository.markRecordingProcessed(recordingIdentifier)

                // Ensure saved in Room
                analysisRepository.saveReport(report)
                Log.d(TAG, "[VoiceShield][Room] SAVED ReportId=${report.id}")

                // Send notification
                if (report.riskScore >= 61) {
                    notificationHelper.showRiskAlertNotification(
                        reportId = report.id,
                        riskScore = report.riskScore,
                        riskTitle = "Suspicious Voice Patterns Detected"
                    )
                } else {
                    notificationHelper.showAnalysisCompleteNotification(
                        reportId = report.id,
                        riskScore = report.riskScore,
                        riskLevelString = report.riskLevel.label
                    )
                }
                Log.d(TAG, "[VoiceShield][Notification] SENT")
            } catch (e: Exception) {
                Log.e(TAG, "[VoiceShield][Upload] Exception during analysis: ${e.message}", e)
            } finally {
                // Delete temporary copy in cache (Original system recording is NEVER deleted or modified)
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }
}
