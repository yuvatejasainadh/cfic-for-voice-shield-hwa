package com.example.services.call

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.local.VoiceShieldDatabase
import com.example.data.local.entities.CallSessionEntity
import com.example.data.repository.AnalysisRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AnalysisSource
import com.example.services.notification.NotificationHelper
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

class CallAnalysisWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val TAG = "VoiceShield"
        const val KEY_SESSION_ID = "KEY_SESSION_ID"
        private const val MAX_DISCOVERY_ATTEMPTS = 5
        private const val INITIAL_FINALIZATION_DELAY_MS = 2500L
        private const val RETRY_DISCOVERY_INTERVAL_MS = 2500L
    }

    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID)
        if (sessionId.isNullOrEmpty()) {
            Log.e(TAG, "[VS-WORK] Missing session ID input parameter")
            return Result.failure()
        }

        Log.d(TAG, "[VS-WORK] [POST_CALL_FALLBACK_STARTED] session=$sessionId attempt=$runAttemptCount")
        RealtimeMonitor.update { it.copy(fallbackStatus = "RUNNING") }

        val context = applicationContext
        val db = VoiceShieldDatabase.getInstance(context)
        val sessionDao = db.callSessionDao()
        val settingsRepository = SettingsRepository(context)
        val analysisRepository = AnalysisRepository(db.callAnalysisDao(), settingsRepository, context)
        val notificationHelper = NotificationHelper(context)
        val discovery = SystemRecordingDiscovery(context)

        // 1. Fetch persistent session from Room
        var session = sessionDao.getSessionById(sessionId)
        if (session == null) {
            Log.e(TAG, "[VS-WORK] Session $sessionId not found in local database")
            return Result.failure()
        }

        if (session.processed) {
            Log.d(TAG, "[VS-WORK] Session $sessionId already processed. Skipping.")
            return Result.success()
        }

        if (!settingsRepository.isAutoAnalyzeEnabled()) {
            Log.d(TAG, "[VS-WORK] Auto Analyze Calls is disabled in settings. Skipping.")
            return Result.success()
        }

        // 2. State: WAITING_FOR_RECORDING
        session = session.copy(
            state = "WAITING_FOR_RECORDING",
            updatedAt = System.currentTimeMillis()
        )
        sessionDao.updateSession(session)

        Log.d(TAG, "[VS-DISCOVERY] started session=$sessionId")
        delay(INITIAL_FINALIZATION_DELAY_MS)

        val safTreeUri = settingsRepository.getCallRecordingsUriSync()
        var matchedResult: MatchResult? = null

        val callSessionModel = CallSession(
            sessionId = session.sessionId,
            startTimestamp = session.startTimestamp,
            endTimestamp = session.endTimestamp,
            durationSeconds = session.durationSeconds,
            direction = when (session.direction) {
                "INCOMING" -> CallDirection.INCOMING
                "OUTGOING" -> CallDirection.OUTGOING
                else -> CallDirection.UNKNOWN
            }
        )

        // 3. Search bounded attempts for OEM recording finalization
        for (attempt in 1..MAX_DISCOVERY_ATTEMPTS) {
            Log.d(TAG, "[VS-DISCOVERY] attempt=$attempt searching...")
            val candidates = discovery.discoverCandidateRecordings(
                callStartTimestamp = session.startTimestamp,
                callEndTimestamp = session.endTimestamp,
                safTreeUriString = safTreeUri
            )
            
            val bestMatch = RecordingMatcher.findBestMatch(context, callSessionModel, candidates)
            if (bestMatch != null && bestMatch.isHighConfidence) {
                matchedResult = bestMatch
                Log.d(TAG, "[VS-MATCH] [RECORDING_CANDIDATE_FOUND] name=${bestMatch.candidate.displayName} score=${bestMatch.score}")
                break
            }

            if (attempt < MAX_DISCOVERY_ATTEMPTS) {
                delay(RETRY_DISCOVERY_INTERVAL_MS)
            }
        }

        if (matchedResult == null || !matchedResult.isHighConfidence) {
            Log.w(TAG, "[VS-MATCH] selected=false reason=NO_MATCHING_CANDIDATE_FOUND attempts=$MAX_DISCOVERY_ATTEMPTS")
            session = session.copy(
                state = "RECORDING_NOT_FOUND",
                errorMessage = "No matching recording found after call finalization",
                updatedAt = System.currentTimeMillis()
            )
            sessionDao.updateSession(session)
            return Result.success()
        }

        val candidate = matchedResult.candidate
        val recordingIdentifier = candidate.displayName

        // 4. State: RECORDING_FOUND
        session = session.copy(
            state = "RECORDING_FOUND",
            matchedRecordingDisplayName = candidate.displayName,
            matchedRecordingUri = candidate.uri.toString(),
            matchedRecordingPath = candidate.filePath,
            recordingMatchScore = matchedResult.score,
            updatedAt = System.currentTimeMillis()
        )
        sessionDao.updateSession(session)

        // 5. Duplicate Check
        if (settingsRepository.isRecordingProcessed(recordingIdentifier)) {
            Log.d(TAG, "[VS-MATCH] Candidate recording $recordingIdentifier was already analyzed earlier.")
            session = session.copy(
                state = "COMPLETED",
                processed = true,
                errorMessage = "Already analyzed in a previous session",
                updatedAt = System.currentTimeMillis()
            )
            sessionDao.updateSession(session)
            return Result.success()
        }

        // 6. State: VALIDATING
        session = session.copy(state = "VALIDATING", updatedAt = System.currentTimeMillis())
        sessionDao.updateSession(session)

        val validation = AudioValidator.validateUri(context, candidate.uri)
        if (validation !is AudioValidator.ValidationResult.Valid) {
            Log.w(TAG, "[VS-VALIDATION] result=FAILED reason=${(validation as? AudioValidator.ValidationResult.Invalid)?.reason}")
            session = session.copy(
                state = "FAILED",
                errorMessage = "Audio validation failed",
                updatedAt = System.currentTimeMillis()
            )
            sessionDao.updateSession(session)
            return Result.failure()
        }
        Log.d(TAG, "[VS-VALIDATION] result=PASSED durationMs=${validation.durationMs} mime=${validation.mimeType}")

        // 7. Temporary copy for streaming upload (original recording is NEVER modified or deleted)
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
            Log.e(TAG, "[VS-WORK] Failed reading recording URI: ${e.message}", e)
        }

        if (!copySuccess || tempFile.length() == 0L) {
            Log.e(TAG, "[VS-UPLOAD] result=FAILED reason=CACHE_COPY_FAILED")
            if (tempFile.exists()) tempFile.delete()
            session = session.copy(
                state = "FAILED",
                errorMessage = "Could not copy audio file for analysis",
                updatedAt = System.currentTimeMillis()
            )
            sessionDao.updateSession(session)
            return Result.failure()
        }

        // 8. State: UPLOADING & ANALYZING
        session = session.copy(state = "UPLOADING", updatedAt = System.currentTimeMillis())
        sessionDao.updateSession(session)

        try {
            val callDurationSec = if (session.durationSeconds > 0) {
                session.durationSeconds
            } else {
                (validation.durationMs / 1000L).toInt().coerceAtLeast(1)
            }

            session = session.copy(state = "ANALYZING", updatedAt = System.currentTimeMillis())
            sessionDao.updateSession(session)

            Log.d(TAG, "[VS-ANALYSIS] [DECODER_STARTED] target=${tempFile.name}")
            
            val baseReport = analysisRepository.analyzeAudioFile(
                file = tempFile,
                fileName = candidate.displayName,
                durationSeconds = callDurationSec,
                language = null,
                onProgressUpdate = { stage, progress ->
                    Log.d(TAG, "[VS-ANALYSIS] Stage=$stage Progress=$progress")
                }
            )

            Log.d(TAG, "[VS-UPLOAD] result=SUCCESS")

            val report = baseReport.copy(
                source = AnalysisSource.PHONE_CALL,
                title = "Phone Call (${candidate.displayName})"
            )

            Log.d(TAG, "[VS-ANALYSIS] [REALTIME_RESULT_RECEIVED] reportId=${report.id} riskScore=${report.riskScore} riskLevel=${report.riskLevel}")

            // 9. Save to Room database
            analysisRepository.saveReport(report)
            Log.d(TAG, "[VS-ROOM] result=SAVED reportId=${report.id}")
            RealtimeMonitor.update { it.copy(fallbackStatus = "COMPLETED") }

            // 10. Mark session as COMPLETED
            settingsRepository.markRecordingProcessed(recordingIdentifier)
            session = session.copy(
                state = "COMPLETED",
                processed = true,
                resultReportId = report.id,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            sessionDao.updateSession(session)

            // 11. Dispatch Notification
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
            Log.d(TAG, "[VS-NOTIFICATION] result=SENT reportId=${report.id}")

            return Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "[VS-ANALYSIS] result=FAILED error=${e.message}", e)
            RealtimeMonitor.update { it.copy(fallbackStatus = "FAILED") }
            session = session.copy(
                state = "FAILED",
                errorMessage = "Analysis error: ${e.message}",
                updatedAt = System.currentTimeMillis()
            )
            sessionDao.updateSession(session)

            if (runAttemptCount < 3) {
                return Result.retry()
            }
            return Result.failure()
        } finally {
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
    }
}
