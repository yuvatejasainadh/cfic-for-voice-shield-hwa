package com.example.services.call

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.data.local.VoiceShieldDatabase
import com.example.data.local.entities.CallSessionEntity
import com.example.data.remote.WebSocketEvent
import com.example.data.remote.WebSocketManager
import com.example.data.repository.AnalysisRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AnalysisSource
import com.example.services.audio.AudioFormatDetector
import com.example.services.audio.AudioPcmDecoder
import com.example.services.audio.AudioPcmNormalizer
import com.example.services.audio.DecodingCursor
import com.example.services.audio.VoiceShieldTtsManager
import com.example.services.notification.NotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.UUID
import java.io.File

object RequestTracker {
    private val ledger = java.util.concurrent.ConcurrentHashMap<String, WindowTracker>()

    fun trackGenerated(sessionId: String, sequenceNumber: Int, durationMs: Long, bytes: Int): Pair<String, String> {
        val windowId = "W${sequenceNumber.toString().padStart(3, '0')}"
        val requestId = "REQ_${UUID.randomUUID().toString().take(8).uppercase()}"
        
        val tracker = ledger.getOrPut(sessionId) { WindowTracker() }
        tracker.expectedCount.incrementAndGet()
        tracker.generatedCount.incrementAndGet()
        RealtimeMonitor.update { it.copy(
            windowsCreatedCount = it.windowsCreatedCount + 1,
            totalWindowsCreated = it.totalWindowsCreated + 1
        ) }
        
        Log.d("VS-LEDGER", "[$sessionId] UPLOAD_CREATED rid=$requestId win=$windowId start=0 end=$durationMs bytes=$bytes")
        return requestId to windowId
    }

    fun trackStarted(sessionId: String, requestId: String) {
        ledger[sessionId]?.startedCount?.incrementAndGet()
        Log.d("VS-LEDGER", "[$sessionId] UPLOAD_STARTED rid=$requestId")
    }

    fun trackSuccess(sessionId: String, sequenceNumber: Int) {
        ledger[sessionId]?.successCount?.incrementAndGet()
        Log.d("VS-LEDGER", "[$sessionId] UPLOAD_SUCCESS seq=$sequenceNumber")
    }

    fun trackFailed(sessionId: String, requestId: String, error: String) {
        ledger[sessionId]?.failedCount?.incrementAndGet()
        Log.d("VS-LEDGER", "[$sessionId] UPLOAD_FAILED rid=$requestId error=$error")
    }

    fun printSummary(sessionId: String) {
        val t = ledger[sessionId] ?: return
        Log.i("VS-LEDGER", "[$sessionId] SUMMARY Expected: ${t.expectedCount.get()} | Generated: ${t.generatedCount.get()} | Started: ${t.startedCount.get()} | Succeeded: ${t.successCount.get()} | Failed: ${t.failedCount.get()}")
    }

    private class WindowTracker {
        val expectedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val generatedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val startedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val successCount = java.util.concurrent.atomic.AtomicInteger(0)
        val failedCount = java.util.concurrent.atomic.AtomicInteger(0)
    }
}

class RealtimeCallAnalysisService : Service() {

    companion object {
        private const val TAG = "VoiceShield"
        const val EXTRA_SESSION_ID = "extra_session_id"
        private const val NOTIFICATION_ID = 2001
        private const val MONITOR_INTERVAL_MS = 1000L
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var analysisJob: Job? = null
    private lateinit var db: VoiceShieldDatabase
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var analysisRepository: AnalysisRepository
    private lateinit var notificationHelper: NotificationHelper
    private lateinit var webSocketManager: WebSocketManager
    private var windowManager: RealtimeAudioWindowManager? = null
    private val pcmFrameDeduplicator = PcmStreamFrameDeduplicator()
    private var activeSessionId: String? = null
    private val isFinalizedAtomic = AtomicBoolean(false)
    private var liveRecorder: com.example.services.audio.CficLiveAudioRecorder? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        Log.d("VOICE_REALTIME", "[SERVICE] on_create")
        Log.d(TAG, "[VS-SERVICE] [SERVICE] on_create")
        super.onCreate()
        
        // Ensure Telephony callback is active for persistent IPC callbacks
        CallLifecycleManager.registerTelephonyListener(this)

        db = VoiceShieldDatabase.getInstance(this)
        settingsRepository = SettingsRepository(this)
        analysisRepository = AnalysisRepository(db.callAnalysisDao(), settingsRepository, this)
        notificationHelper = NotificationHelper(this)
        webSocketManager = WebSocketManager()
        
        serviceScope.launch {
            webSocketManager.events.collect { event ->
                activeSessionId?.let { handleWebSocketEvent(event, it) }
            }
        }
        
        RealtimeMonitor.update { it.copy(serviceRunning = true) }
        val initialNotification = notificationHelper.getRealtimeNotificationBuilder("Real-time protection active").build()
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val fgsType = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }
                startForeground(NOTIFICATION_ID, initialNotification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, initialNotification)
            }
        } catch (e: Exception) {
            Log.e("VOICE_REALTIME", "[SERVICE] startForeground exception=${e.javaClass.simpleName} message=${e.message}")
            try {
                startForeground(NOTIFICATION_ID, initialNotification)
            } catch (fallbackEx: Exception) {
                Log.e("VOICE_REALTIME", "[SERVICE] startForeground fallback failed: ${fallbackEx.message}")
            }
        }
        Log.d("VOICE_REALTIME", "[SERVICE] foreground_started")
        Log.d(TAG, "[VS-SERVICE] [SERVICE] foreground_started")
    }

    private fun handleWebSocketEvent(event: WebSocketEvent, currentSessionId: String) {
        when (event) {
            is WebSocketEvent.CallReportCreated -> {
                Log.d("VOICE_REALTIME", "[WS_EVENT] CALL_REPORT_CREATED session=$currentSessionId")
                if (event.sessionId != currentSessionId && event.sessionId.isNotEmpty()) return
                serviceScope.launch {
                    analysisRepository.updateReportFromSchema(event.report)
                }
            }
            is WebSocketEvent.CallReportUpdated -> {
                Log.v("VOICE_REALTIME", "[WS_EVENT] CALL_REPORT_UPDATED session=$currentSessionId seq=${event.report.chunksAnalyzed}")
                if (event.sessionId != currentSessionId && event.sessionId.isNotEmpty()) return
                
                val report = event.report
                serviceScope.launch {
                    analysisRepository.updateReportFromSchema(report)
                }

                val normalizedLabel = when (report.finalClassification.uppercase()) {
                    "PARTIALLY_SPOOFED", "PARTIALLY SPOOFED" -> "SPOOFED"
                    "BONAFIDE" -> "REAL"
                    else -> report.finalClassification
                }

                RealtimeMonitor.update { 
                    it.copy(
                        lastResult = report.riskLevel,
                        lastScore = (report.score?.let { s -> s * 100 } ?: 0.0).toInt(),
                        userLabel = normalizedLabel,
                        syntheticProbability = report.score?.toFloat() ?: 0f,
                        speakerConsistency = report.confidence?.toFloat() ?: 1f,
                        conversationRisk = report.score?.toFloat() ?: 0f,
                        windowCount = report.chunksAnalyzed
                    ) 
                }
                
                if (serviceScope.isActive) {
                    notificationHelper.updateRealtimeNotification(
                        notificationId = NOTIFICATION_ID,
                        text = "Analysis: $normalizedLabel",
                        title = "Voice Shield Protection Active"
                    )
                }
                
                event.latestWindow?.sequenceNumber?.let { seq ->
                    RequestTracker.trackSuccess(currentSessionId, seq)
                }
            }
            is WebSocketEvent.CallReportCompleted -> {
                Log.d("VOICE_REALTIME", "[WS_EVENT] CALL_REPORT_COMPLETED session=$currentSessionId")
                if (event.sessionId != currentSessionId && event.sessionId.isNotEmpty()) return
                serviceScope.launch {
                    analysisRepository.updateReportFromSchema(event.report)
                }
                
                val normalizedLabel = when (event.report.finalClassification.uppercase()) {
                    "PARTIALLY_SPOOFED", "PARTIALLY SPOOFED" -> "SPOOFED"
                    "BONAFIDE" -> "REAL"
                    else -> event.report.finalClassification
                }

                notificationHelper.updateRealtimeNotification(
                    notificationId = NOTIFICATION_ID,
                    text = "Analysis complete: $normalizedLabel",
                    title = "Voice Shield"
                )
                RequestTracker.printSummary(currentSessionId)
            }
            is WebSocketEvent.ServerFinalResult -> {
                Log.d("VOICE_REALTIME", "[WS_EVENT] FINAL_RESULT status=${event.status} session=${event.sessionId}")
            }
            is WebSocketEvent.RiskUpdate -> {
                Log.d("VOICE_REALTIME", "[WS_EVENT] RISK_UPDATE RESULT risk=${event.riskLevel} score=${event.riskScore}")
                if (event.sessionId != currentSessionId && event.sessionId.isNotEmpty()) return
                
                val now = System.currentTimeMillis()
                RealtimeMonitor.update { 
                    val firstDet = if (it.timeToFirstDetection == 0L) now - it.callStartTime else it.timeToFirstDetection
                    it.copy(
                        lastResult = event.riskLevel,
                        lastScore = event.riskScore,
                        timeToFirstDetection = firstDet,
                        syntheticProbability = event.syntheticProbability,
                        speakerConsistency = event.speakerConsistency,
                        conversationRisk = event.conversationRisk
                    ) 
                }
                
                notificationHelper.updateRealtimeNotification(
                    NOTIFICATION_ID,
                    "Call analysis: ${event.riskLevel} (${event.riskScore}/100)"
                )

                if (event.riskLevel == "HIGH" || event.riskScore >= 70) {
                    notificationHelper.showRiskAlertNotification(
                        reportId = currentSessionId,
                        riskScore = event.riskScore,
                        riskTitle = "Suspicious Voice Pattern"
                    )
                    if (settingsRepository.isTtsAlertsEnabledSync()) {
                        val lang = settingsRepository.getTtsLanguageSync()
                        VoiceShieldTtsManager.getInstance(this@RealtimeCallAnalysisService)
                            .speakAlert(language = lang, isDeepfake = false, riskScore = event.riskScore)
                    }
                }
            }
            is WebSocketEvent.DetectionResult -> {
                Log.v("VOICE_REALTIME", "[WS_EVENT] DETECTION_RESULT label=${event.userLabel} score=${event.score}")
                if (event.sessionId != currentSessionId && event.sessionId.isNotEmpty()) {
                    Log.w("VOICE_REALTIME", "[REALTIME] Discarding stale result for session=${event.sessionId}")
                    return
                }

                val normalizedLabel = when (event.userLabel.uppercase()) {
                    "PARTIALLY_SPOOFED", "PARTIALLY SPOOFED" -> "SPOOFED"
                    "BONAFIDE" -> "REAL"
                    else -> event.userLabel
                }

                val now = System.currentTimeMillis()
                RealtimeMonitor.update { 
                    val firstDet = if (it.timeToFirstDetection == 0L) now - it.callStartTime else it.timeToFirstDetection
                    val isSuspicious = event.decisionState == "suspicious" || event.decisionState == "confirmed"
                    val decisionTime = if (it.timeToDecision == 0L && (isSuspicious || it.windowCount >= 3)) now - it.callStartTime else it.timeToDecision
                    
                    it.copy(
                        lastResult = event.result.uppercase(),
                        lastScore = (event.score * 100).toInt(),
                        userLabel = normalizedLabel,
                        decisionState = event.decisionState,
                        timeToFirstDetection = firstDet,
                        timeToDecision = decisionTime,
                        syntheticProbability = event.score.toFloat(),
                        speakerConsistency = event.confidence.toFloat(),
                        conversationRisk = event.score.toFloat()
                    ) 
                }
                
                if (event.notificationRequired && (normalizedLabel == "SPOOFED" || event.score >= 0.70)) {
                    val riskScoreInt = (event.score * 100).toInt()
                    notificationHelper.showRiskAlertNotification(
                        reportId = currentSessionId,
                        riskScore = riskScoreInt,
                        riskTitle = normalizedLabel
                    )
                    if (settingsRepository.isTtsAlertsEnabledSync()) {
                        val lang = settingsRepository.getTtsLanguageSync()
                        VoiceShieldTtsManager.getInstance(this@RealtimeCallAnalysisService)
                            .speakAlert(language = lang, isDeepfake = (normalizedLabel == "SPOOFED"), riskScore = riskScoreInt)
                    }
                }
                
                RequestTracker.trackSuccess(currentSessionId, event.sequenceNumber)
            }
            is WebSocketEvent.CallStarted -> {
                Log.d("VOICE_REALTIME", "[WS_EVENT] CALL_STARTED (Server Ack)")
                RealtimeMonitor.update { it.copy(backendSessionCreated = true) }
            }
            is WebSocketEvent.SessionClosed -> {
                Log.d("VOICE_REALTIME", "[WS_EVENT] SESSION_CLOSED reason=${event.reason}")
                RealtimeMonitor.update { it.copy(backendSessionCreated = false) }
            }
            is WebSocketEvent.Error -> {
                Log.e("VOICE_REALTIME", "[WS_EVENT] ERROR code=${event.errorCode ?: "N/A"} message=${event.message} detail=${event.detail ?: "N/A"}")
                RealtimeMonitor.update { it.copy(
                    lastError = event.detail ?: event.message,
                    errorComponent = "WebSocket",
                    webSocketForensics = it.webSocketForensics.copy(lastBackendErrorCode = event.errorCode ?: "N/A")
                ) }
            }
            is WebSocketEvent.Connected -> {
                Log.d("VOICE_REALTIME", "[WS_EVENT] WS_CONNECTED (Socket Open)")
            }
            is WebSocketEvent.Disconnected -> {
                Log.d("VOICE_REALTIME", "[WS_EVENT] WS_DISCONNECTED initiator=${event.initiator} code=${event.closeCode ?: "N/A"} reason=${event.reason} at=${event.timestamp}")
            }
            is WebSocketEvent.Pong -> {
                Log.v("VOICE_REALTIME", "[WS_EVENT] PONG received")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID)
        Log.d("VOICE_REALTIME", "[SERVICE] on_start_command session=$sessionId")
        Log.d(TAG, "[VS-SERVICE] [SERVICE] on_start_command session=$sessionId")
        
        if (analysisJob == null || analysisJob?.isActive == false) {
            isFinalizedAtomic.set(false)
            analysisJob = serviceScope.launch {
                try {
                    val actualSessionId = sessionId ?: db.callSessionDao().getLastActiveSession()?.sessionId
                    if (actualSessionId != null) {
                        runAnalysisLoop(actualSessionId)
                    } else {
                        Log.w("VOICE_REALTIME", "[SERVICE] No active session found to monitor")
                        stopSelf()
                    }
                } catch (e: Exception) {
                    Log.e("VOICE_REALTIME", "[SERVICE] FATAL_ERROR exception=${e.javaClass.simpleName} message=${e.message}")
                    Log.e(TAG, "[VS-SERVICE] Fatal error in analysis loop: ${e.message}", e)
                } finally {
                    RealtimeMonitor.update { it.copy(serviceRunning = false) }
                    Log.d("VOICE_REALTIME", "[SERVICE] analysis_loop_stopped")
                    Log.d("VOICE_REALTIME", "[SERVICE] STOPPED")
                    stopSelf()
                }
            }
        }

        return START_STICKY
    }

    private suspend fun runAnalysisLoop(sessionId: String) {
        Log.d("VOICE_REALTIME", "[SERVICE] analysis_loop_started session=$sessionId")
        Log.d(TAG, "[VS-SERVICE] [SERVICE] analysis_loop_started session=$sessionId")
        
        val now = System.currentTimeMillis()
        var initialSession = db.callSessionDao().getSessionById(sessionId)
        if (initialSession == null) {
            Log.d("VOICE_REALTIME", "[SERVICE] Session $sessionId not found in DB yet. Retrying...")
            var attempts = 0
            while (initialSession == null && attempts < 10) {
                delay(500L)
                initialSession = db.callSessionDao().getSessionById(sessionId)
                attempts++
            }
            if (initialSession == null) {
                Log.w("VOICE_REALTIME", "[SERVICE] Session $sessionId still not found after 5s. Self-healing: inserting session entity into Room...")
                val entity = CallSessionEntity(
                    sessionId = sessionId,
                    startTimestamp = now,
                    direction = "UNKNOWN",
                    state = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                )
                db.callSessionDao().insertSession(entity)
                initialSession = entity
            }
        }

        val session = initialSession
        activeSessionId = sessionId
        RealtimeMonitor.beginCallSession(sessionId, now)
        
        // 1. Create initial report locally
        analysisRepository.createInitialReport(
            id = sessionId,
            title = "Active Call Analysis",
            source = AnalysisSource.PHONE_CALL
        )

        // 2. Connect WebSocket & wait for open event before sending call_start
        val baseUrl = settingsRepository.getCficWebSocketUrlSync()
        Log.d("VOICE_REALTIME", "[WS] CONNECT_REQUESTED url=$baseUrl session=$sessionId")
        Log.d(TAG, "[VS-WS] [WS] CONNECT_REQUESTED url=$baseUrl session=$sessionId")
        webSocketManager.connect(baseUrl, sessionId)

        var callStartSent = false

        try {
            val connected = webSocketManager.awaitConnected(10_000L)
            if (connected) {
                Log.d("VOICE_REALTIME", "[WS] CONNECTED session=$sessionId")
                Log.d(TAG, "[VS-WS] [WS] CONNECTED session=$sessionId")
                val selectedMode = settingsRepository.getAnalysisModeSync().value
                val startQueued = webSocketManager.sendStartMessage(sessionId, selectedMode)
                callStartSent = startQueued && webSocketManager.awaitSessionStarted(15_000L)
                if (callStartSent) {
                    Log.d("VOICE_REALTIME", "[SESSION] START_ACKNOWLEDGED session=$sessionId mode=$selectedMode")
                    Log.d(TAG, "[VS-SESSION] [SESSION] START_ACKNOWLEDGED session=$sessionId mode=$selectedMode")
                } else Log.e("VOICE_REALTIME", "[SESSION] start control was not acknowledged; audio remains disabled session=$sessionId")
            } else {
                Log.e("VOICE_REALTIME", "[WS] Timeout waiting for WebSocketEvent.Connected")
            }
        } catch (e: Exception) {
            Log.e("VOICE_REALTIME", "[WS] Exception waiting for WebSocketEvent.Connected: ${e.message}")
        }

        // 3. Discover and Monitor Recording
        val discovery = SystemRecordingDiscovery(this)
        val decoder = AudioPcmDecoder(this)
        val normalizer = AudioPcmNormalizer
        val cursor = DecodingCursor(lastProcessedTimeUs = session.lastProcessedTimeUs)
        
        windowManager = RealtimeAudioWindowManager(
            sampleRate = 16000,
            channels = 1
        )
        pcmFrameDeduplicator.reset()

        var recordingUri: Uri? = session.matchedRecordingUri?.let { Uri.parse(it) }
        var lastKnownSize = session.lastProcessedFileSize
        var lastKnownModifiedMs = 0L
        var lastRecordingIdentity = ""
        var pipelineFailure: String? = if (callStartSent) null else "Backend session start was not acknowledged"
        
        // Collect CallLifecycleManager call-end events for immediate reaction
        val callEndedLocally = java.util.concurrent.atomic.AtomicBoolean(false)
        val callEndJob = serviceScope.launch {
            CallLifecycleManager.callEndEvents.collect { endedSessionId ->
                if (endedSessionId == sessionId) {
                    Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] call_end_event_received session=$sessionId")
                    callEndedLocally.set(true)
                }
            }
        }

        try {
            while (serviceScope.isActive) {
                if (pipelineFailure != null) break
                if (webSocketManager.hasTransportFailed()) {
                    val recordedError = RealtimeMonitor.state.value.lastError
                    pipelineFailure = recordedError.takeIf { it.isNotBlank() && it != "N/A" } ?: "WebSocket closed before call end"
                    Log.e(TAG, "[VS-SERVICE] Transport failed; stopping decoder polling session=$sessionId reason=$pipelineFailure")
                    break
                }
                val currentTelephonyState = CallLifecycleManager.getLastState()
                
                val currentSession = db.callSessionDao().getSessionById(sessionId)
                if (currentSession == null) {
                    Log.w("VOICE_REALTIME", "[LOOP] Session $sessionId disappeared from DB. Aborting service.")
                    break
                }
                
                if (currentSession.state in setOf("COMPLETED", "FAILED", "ENDING")) {
                    Log.d("VOICE_REALTIME", "[LOOP] Session state is ${currentSession.state}. Finalizing and breaking loop.")
                    break
                }
                
                if (callEndedLocally.get() || currentTelephonyState == android.telephony.TelephonyManager.CALL_STATE_IDLE) {
                    Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] raw_state=IDLE")
                    Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] call_end_detected session=$sessionId")
                    Log.d(TAG, "[VS-CALL] [CALL-LIFECYCLE] call_end_detected session=$sessionId")
                    break
                }
                
                if (recordingUri == null) {
                    if (liveRecorder == null && com.example.services.audio.CficLiveAudioRecorder(this).hasRecordPermission()) {
                        Log.d("VOICE_REALTIME", "[LIVE_MIC_FALLBACK] Starting live mic capture fallback for session=$sessionId")
                        val recorder = com.example.services.audio.CficLiveAudioRecorder(this, chunkDurationMs = 2000)
                        liveRecorder = recorder
                        recorder.startRecording(
                            onChunkCaptured = { pcmChunk ->
                                val normalizedPcm = normalizer.normalize(pcmChunk, 16000, 1)
                                val windows = windowManager?.appendPcm(normalizedPcm) ?: emptyList()
                                for (window in windows) {
                                    val (requestId, windowId) = RequestTracker.trackGenerated(
                                        sessionId = sessionId,
                                        sequenceNumber = window.sequenceNumber,
                                        durationMs = window.durationMs,
                                        bytes = window.data.size
                                    )
                                    serviceScope.launch {
                                        sendAudioWindow(sessionId, window, requestId, windowId)
                                    }
                                }
                            },
                            onError = { err ->
                                Log.w(TAG, "[VS-MIC-FALLBACK] Live mic recorder error: $err")
                            }
                        )
                    }

                    val safTreeUri = settingsRepository.getCallRecordingsUriSync()
                    val profileConfig = settingsRepository.getDeviceProfileSync()

                    Log.d("VOICE_REALTIME", "[RECORDING] DISCOVERY_STARTED safTreeUri=$safTreeUri profile=${profileConfig.profile} scope=${profileConfig.searchScope}")
                    Log.d(TAG, "[VS-DISCOVERY] Using resolved recording folder mapping: safTreeUri=$safTreeUri profile=${profileConfig.profile} scope=${profileConfig.searchScope}")

                    val candidates = discovery.discoverCandidateRecordings(
                        callStartTimestamp = session.startTimestamp,
                        callEndTimestamp = System.currentTimeMillis(),
                        safTreeUriString = safTreeUri,
                        customProfileConfig = profileConfig
                    )

                    if (candidates.isEmpty()) {
                        Log.d("VOICE_REALTIME", "[DISCOVERY] NO_RECORDING_CANDIDATE")
                    } else {
                        Log.d("VOICE_REALTIME", "[DISCOVERY] RECORDING_CANDIDATE_FOUND count=${candidates.size}")
                    }
                    
                    val callSessionModel = CallSession(
                        sessionId = session.sessionId,
                        startTimestamp = session.startTimestamp,
                        direction = when (session.direction) {
                            "INCOMING" -> CallDirection.INCOMING
                            "OUTGOING" -> CallDirection.OUTGOING
                            else -> CallDirection.UNKNOWN
                        }
                    )
                    
                    val bestMatch = RecordingMatcher.findBestMatch(this, callSessionModel, candidates)
                    if (bestMatch != null && bestMatch.isHighConfidence) {
                        val foundUri = bestMatch.candidate.uri
                        recordingUri = foundUri
                        val format = AudioFormatDetector.detectFormat(this, foundUri)
                        
                        Log.d("VOICE_REALTIME", "[DISCOVERY] RECORDING_CANDIDATE_FOUND path=${bestMatch.candidate.filePath} format=${format.type} size=${bestMatch.candidate.size}")
                        Log.d("VOICE_REALTIME", "[DISCOVERY] recordingUri=${foundUri.scheme}://${foundUri.host}")
                        Log.d(TAG, "[VS-DISCOVERY] RECORDING_CANDIDATE_FOUND path=${bestMatch.candidate.filePath}")
                        
                        val updatedSession = currentSession.copy(
                            matchedRecordingUri = foundUri.toString(),
                            matchedRecordingPath = bestMatch.candidate.filePath,
                            matchedRecordingDisplayName = bestMatch.candidate.displayName,
                            recordingFormat = format.type.name,
                            state = "RECORDING_FOUND"
                        )
                        db.callSessionDao().updateSession(updatedSession)
                        
                        RealtimeMonitor.update { it.copy(
                            recordingStatus = "FOUND",
                            recordingPath = bestMatch.candidate.filePath,
                            recordingFormat = format.type.name
                        ) }
                    }
                } else if (liveRecorder != null) {
                    Log.d("VOICE_REALTIME", "[LIVE_MIC_FALLBACK] OEM recording file found; stopping live mic fallback.")
                    liveRecorder?.stopRecording()
                    liveRecorder = null
                }

                if (recordingUri != null) {
                    val snapshot = getFileSnapshot(recordingUri!!)
                    val currentSize = snapshot.size
                    val sourceRotated = lastRecordingIdentity.isNotEmpty() && snapshot.identity != lastRecordingIdentity
                    if (sourceRotated) {
                        decoder.close()
                        cursor.lastProcessedTimeUs = 0L
                        cursor.isFinalized = false
                        Log.w(TAG, "[VS-DECODER] Recording source identity changed; restarting cursor for new file segment identity=${snapshot.identity}")
                    }
                    val fileChanged = currentSize > lastKnownSize || snapshot.modifiedMs > lastKnownModifiedMs || sourceRotated
                    val isGrowing = currentSize > lastKnownSize
                    
                    RealtimeMonitor.update { it.copy(
                        fileSize = currentSize,
                        isGrowing = isGrowing,
                        recordingStatus = if (isGrowing) "GROWING" else "STABLE",
                        fileLastModifiedTimestamp = snapshot.modifiedMs,
                        decoderForensics = it.decoderForensics.copy(bytesAvailable = currentSize, fileIdentity = snapshot.identity)
                    ) }

                    if (fileChanged) {
                        Log.d("VOICE_REALTIME", "[RECORDING] source_changed identity=${snapshot.identity} size=$currentSize modifiedMs=${snapshot.modifiedMs} previousSize=$lastKnownSize")
                        
                        RealtimeMonitor.update { it.copy(decoderState = "DECODING") }
                        val formatMetadata = AudioFormatDetector.detectFormat(this, recordingUri!!)
                        val decodeResult = decoder.decodeWithResult(recordingUri!!, cursor)
                        val rawPcm = decodeResult.pcmBytes
                        if (decodeResult.status == com.example.services.audio.DecodeStatus.ERROR) {
                            pipelineFailure = decodeResult.errorMessage ?: "Decoder failed"
                            Log.e(TAG, "[VS-SERVICE] Decoder failed; ending analysis session=$sessionId reason=$pipelineFailure")
                            break
                        }
                        
                        if (rawPcm != null && rawPcm.isNotEmpty() && formatMetadata.sampleRate > 0) {
                            Log.d("VOICE_REALTIME", "[DECODER] PCM_PRODUCED samples=${rawPcm.size / 2} sample_rate=${formatMetadata.sampleRate}")
                            
                            val normalizedPcm = normalizer.normalize(
                                rawPcm, 
                                formatMetadata.sampleRate, 
                                formatMetadata.channels
                            )
                            RealtimeMonitor.update { current -> current.copy(
                                audioPipelineMetrics = current.audioPipelineMetrics.copy(
                                    normalizedPcmBytes = current.audioPipelineMetrics.normalizedPcmBytes + normalizedPcm.size
                                )
                            ) }
                            
                            RealtimeMonitor.update { it.copy(
                                pcmSampleRate = 16000,
                                pcmChannels = 1,
                                decoderState = "IDLE"
                            ) }

                            val windows = windowManager?.appendPcm(normalizedPcm) ?: emptyList()
                            for ((windowIndex, window) in windows.withIndex()) {
                                val (requestId, windowId) = RequestTracker.trackGenerated(
                                    sessionId = sessionId,
                                    sequenceNumber = window.sequenceNumber,
                                    durationMs = window.durationMs,
                                    bytes = window.data.size
                                )
                                
                                if (!sendAudioWindow(sessionId, window, requestId, windowId)) {
                                    pipelineFailure = RealtimeMonitor.state.value.lastSendError
                                    windows.drop(windowIndex + 1).forEach { unsent ->
                                        markUnsentWindow(sessionId, unsent, pipelineFailure ?: "Previous binary frame failed")
                                    }
                                    break
                                }
                            }
                        } else {
                            RealtimeMonitor.update { it.copy(decoderState = "BUFFERING") }
                        }
                        
                        lastKnownSize = currentSize
                        lastKnownModifiedMs = snapshot.modifiedMs
                        lastRecordingIdentity = snapshot.identity
                        db.callSessionDao().updateSession(currentSession.copy(
                            lastProcessedFileSize = lastKnownSize,
                            lastProcessedTimeUs = cursor.lastProcessedTimeUs
                        ))
                    }
                }

                if (pipelineFailure != null) break

                delay(MONITOR_INTERVAL_MS)
            }
        } catch (e: CancellationException) {
            pipelineFailure = pipelineFailure ?: "Analysis cancelled before backend completion"
            throw e
        } catch (e: Exception) {
            pipelineFailure = e.message ?: e.javaClass.simpleName
            throw e
        } finally {
            callEndJob.cancel()
            liveRecorder?.stopRecording()
            liveRecorder = null
            // Always execute idempotent finalization in NonCancellable context
            withContext(NonCancellable) {
                try {
                    finalizeSession(sessionId, now, recordingUri, decoder, cursor, normalizer, callStartSent, pipelineFailure)
                } finally {
                    decoder.close()
                    activeSessionId = null
                    windowManager = null
                    pcmFrameDeduplicator.reset()
                    RealtimeMonitor.update { it.copy(
                        decoderState = "IDLE",
                        decoderForensics = it.decoderForensics.copy(resourcesReleased = true),
                        serviceRunning = false,
                        backendSessionCreated = false,
                        lifecycleState = "CLEANED_UP"
                    ) }
                }
            }
        }
    }

    private suspend fun finalizeSession(
        sessionId: String,
        now: Long,
        recordingUri: Uri?,
        decoder: AudioPcmDecoder,
        cursor: DecodingCursor,
        normalizer: AudioPcmNormalizer,
        callStartSent: Boolean,
        pipelineFailure: String?
    ) {
        if (!isFinalizedAtomic.compareAndSet(false, true)) {
            Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] Finalization already executed for session=$sessionId. Skipping duplicate.")
            return
        }

        Log.d("VOICE_REALTIME", "[SERVICE] stop_requested session=$sessionId")
        Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] finalization_started session=$sessionId")
        Log.d(TAG, "[VS-SERVICE] [CALL-LIFECYCLE] finalization_started session=$sessionId")
        try {
            db.callSessionDao().getSessionById(sessionId)?.let { current ->
                if (current.state != "ENDING") db.callSessionDao().updateSession(current.copy(state = "ENDING", updatedAt = System.currentTimeMillis()))
            }
        } catch (e: Exception) {
            Log.w(TAG, "[VS-SERVICE] Could not mark session ENDING: ${e.message}")
        }

        var finalizationFailure = pipelineFailure
        if (recordingUri != null && callStartSent && !webSocketManager.hasTransportFailed()) {
            val recordingSettled = RecordingFinalizationDetector(this).waitForFinalization(
                uri = recordingUri,
                checkIntervalMs = 500L,
                requiredStableChecks = 3,
                maxWaitMs = 10_000L
            )
            if (!recordingSettled) {
                finalizationFailure = finalizationFailure ?: "OEM recording did not stabilize before final decoder drain"
                Log.w(TAG, "[VS-SERVICE] Recording stability timeout; draining current readable data session=$sessionId")
            }
        }
        cursor.isFinalized = true
        if (recordingUri != null && callStartSent) {
            try {
                val formatMetadata = AudioFormatDetector.detectFormat(this, recordingUri)
                val finalDecode = decoder.decodeWithResult(recordingUri, cursor)
                val finalRawPcm = finalDecode.pcmBytes
                if (finalDecode.status == com.example.services.audio.DecodeStatus.ERROR) {
                    finalizationFailure = finalDecode.errorMessage ?: "Final decoder drain failed"
                }
                if (finalRawPcm != null && finalRawPcm.isNotEmpty() && formatMetadata.sampleRate > 0) {
                    val normalizedFinalPcm = normalizer.normalize(
                        finalRawPcm,
                        formatMetadata.sampleRate,
                        formatMetadata.channels
                    )
                    RealtimeMonitor.update { current -> current.copy(
                        audioPipelineMetrics = current.audioPipelineMetrics.copy(
                            normalizedPcmBytes = current.audioPipelineMetrics.normalizedPcmBytes + normalizedFinalPcm.size
                        )
                    ) }
                    val finalWindows = windowManager?.appendPcm(normalizedFinalPcm).orEmpty()
                    for ((windowIndex, window) in finalWindows.withIndex()) {
                        val (requestId, windowId) = RequestTracker.trackGenerated(
                            sessionId = sessionId,
                            sequenceNumber = window.sequenceNumber,
                            durationMs = window.durationMs,
                            bytes = window.data.size
                        )
                        if (!sendAudioWindow(sessionId, window, requestId, windowId)) {
                            finalizationFailure = finalizationFailure ?: "Final audio window could not be sent"
                            finalWindows.drop(windowIndex + 1).forEach { unsent ->
                                markUnsentWindow(sessionId, unsent, finalizationFailure ?: "Previous final binary frame failed")
                            }
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("VOICE_REALTIME", "[CALL-LIFECYCLE] Final decode pass exception: ${e.message}")
            }
        }

        val lastWindow = windowManager?.flushRemainder()
        if (lastWindow != null) {
            val (requestId, windowId) = RequestTracker.trackGenerated(
                sessionId = sessionId,
                sequenceNumber = lastWindow.sequenceNumber,
                durationMs = lastWindow.durationMs,
                bytes = lastWindow.data.size
            )
            if (!sendAudioWindow(sessionId, lastWindow, requestId, windowId)) {
                RealtimeMonitor.update { it.copy(lastSendError = "Final partial audio could not be sent") }
                finalizationFailure = finalizationFailure ?: "Final partial audio could not be sent"
            }
        }

        val endTs = System.currentTimeMillis()
        var finalResultReceived = false
        var backendFinalStatus: String? = null
        if (callStartSent && !webSocketManager.hasTransportFailed()) {
            Log.d("VOICE_REALTIME", "[SESSION] END_SENT session=$sessionId")
            Log.d(TAG, "[VS-SESSION] [SESSION] END_SENT session=$sessionId")
            val endQueued = webSocketManager.sendEndMessage(sessionId)
            if (endQueued) {
                finalResultReceived = webSocketManager.awaitFinalResult(95_000L)
                backendFinalStatus = RealtimeMonitor.state.value.webSocketForensics.finalResultStatus.takeIf { it != "N/A" }
                if (!finalResultReceived) Log.w("VOICE_REALTIME", "[SESSION] timed out waiting for final_result session=$sessionId")
            }
        } else {
            Log.w("VOICE_REALTIME", "[SESSION] Skipping CALL_END_SENT because call_start was never sent session=$sessionId")
        }

        Log.d("VOICE_REALTIME", "[WS] DISCONNECT_REQUESTED session=$sessionId")
        webSocketManager.disconnect()

        val durationSec = ((endTs - now) / 1000).toInt().coerceAtLeast(1)
        analysisRepository.finalizeReport(sessionId, durationSec)
        val terminalStatus = SessionCompletionPolicy.status(
            finalResultReceived,
            backendFinalStatus,
            finalizationFailure,
            webSocketManager.hasTransportFailed()
        )
        val terminalError = when {
            terminalStatus == "COMPLETED" -> null
            finalizationFailure != null -> finalizationFailure
            backendFinalStatus?.equals("failed", ignoreCase = true) == true -> "Backend final_result reported failed"
            backendFinalStatus?.equals("partial_success", ignoreCase = true) == true -> "Backend final_result reported partial_success"
            webSocketManager.hasTransportFailed() -> "WebSocket transport failed"
            !finalResultReceived -> "Backend final_result was not received"
            else -> "Backend final_result status was not completed"
        }

        try {
            val sessionDao = db.callSessionDao()
            val existing = sessionDao.getSessionById(sessionId)
            if (existing != null) {
                sessionDao.updateSession(existing.copy(
                    endTimestamp = endTs,
                    durationSeconds = durationSec,
                    state = terminalStatus,
                    errorMessage = terminalError,
                    updatedAt = endTs
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "[VS-SERVICE] Error updating Room session to COMPLETED: ${e.message}")
        }

        notificationHelper.updateRealtimeNotification(
            notificationId = NOTIFICATION_ID,
            text = if (finalResultReceived) "Analysis complete. View report in History." else "Analysis incomplete. View diagnostics in History.",
            title = "Voice Shield"
        )

        RequestTracker.printSummary(sessionId)

        Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] finalization_completed session=$sessionId")
        Log.d(TAG, "[VS-SERVICE] [CALL-LIFECYCLE] finalization_completed session=$sessionId")
        Log.d("VOICE_REALTIME", "[SERVICE] RUN_ANALYSIS_LOOP_FINISHED session=$sessionId")
    }

    private suspend fun sendAudioWindow(sessionId: String, window: RealtimeAudioWindowManager.Window, requestId: String, windowId: String): Boolean {
        val frame = pcmFrameDeduplicator.takeNewPcm(window) ?: return true
        RealtimeMonitor.update { current -> current.copy(
            audioPipelineMetrics = current.audioPipelineMetrics.copy(
                audioWindowsQueued = current.audioPipelineMetrics.audioWindowsQueued + 1
            )
        ) }
        RequestTracker.trackStarted(sessionId, requestId)
        if (webSocketManager.sendBinaryAudioFrame(frame)) {
            pcmFrameDeduplicator.commit(window, frame)
            Log.d("VOICE_REALTIME", "[WINDOW] BINARY_AUDIO_FRAME_SENT sequence=${window.sequenceNumber} windowId=$windowId bytes=${frame.size}")
            RequestTracker.trackSuccess(sessionId, window.sequenceNumber)
            RealtimeMonitor.update { it.copy(
                windowCount = it.windowCount + 1,
                lastUploadTimestamp = System.currentTimeMillis(),
                lastSentWindowId = windowId,
                lastSentRequestId = requestId
            ) }
            return true
        } else {
            val reason = "Binary audio frame was not accepted by the active WebSocket"
            RequestTracker.trackFailed(sessionId, requestId, reason)
            RealtimeMonitor.update { it.copy(windowsFailedCount = it.windowsFailedCount + 1, lastSendError = reason) }
            Log.e("VOICE_REALTIME", "[WINDOW] $reason sequence=${window.sequenceNumber} windowId=$windowId")
            return false
        }
    }

    private fun markUnsentWindow(sessionId: String, window: RealtimeAudioWindowManager.Window, reason: String) {
        val (requestId, _) = RequestTracker.trackGenerated(
            sessionId = sessionId,
            sequenceNumber = window.sequenceNumber,
            durationMs = window.durationMs,
            bytes = window.data.size
        )
        RequestTracker.trackFailed(sessionId, requestId, reason)
        RealtimeMonitor.update { current -> current.copy(
            windowsFailedCount = current.windowsFailedCount + 1,
            audioPipelineMetrics = current.audioPipelineMetrics.copy(
                binaryAudioFramesDropped = current.audioPipelineMetrics.binaryAudioFramesDropped + 1,
                binaryAudioBytesDropped = current.audioPipelineMetrics.binaryAudioBytesDropped + window.data.size
            )
        ) }
    }

    private data class RecordingSnapshot(val size: Long, val modifiedMs: Long, val identity: String)

    private fun getFileSnapshot(uri: Uri): RecordingSnapshot {
        return try {
            if (uri.scheme == "file") {
                val file = File(uri.path ?: return RecordingSnapshot(-1L, 0L, "unknown"))
                val identity = try {
                    val stat = Os.stat(file.absolutePath)
                    "${java.lang.Long.toHexString(stat.st_dev)}:${java.lang.Long.toHexString(stat.st_ino)}"
                } catch (_: Exception) {
                    Integer.toHexString(file.canonicalPath.hashCode())
                }
                RecordingSnapshot(file.length(), file.lastModified(), identity)
            } else {
                var size = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                var modified = 0L
                try {
                    contentResolver.query(uri, arrayOf(OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val sizeIndex = c.getColumnIndex(OpenableColumns.SIZE)
                            val modifiedIndex = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                            if (sizeIndex >= 0 && c.getLong(sizeIndex) >= 0) size = c.getLong(sizeIndex)
                            if (modifiedIndex >= 0) modified = c.getLong(modifiedIndex)
                        }
                    }
                } catch (_: Exception) { }
                val stableId = try { "${uri.authority}:${DocumentsContract.getDocumentId(uri)}" } catch (_: Exception) { uri.normalizeScheme().toString() }
                RecordingSnapshot(size, modified, Integer.toHexString(stableId.hashCode()))
            }
        } catch (e: Exception) {
            RecordingSnapshot(-1L, 0L, Integer.toHexString(uri.normalizeScheme().toString().hashCode()))
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.w("VOICE_REALTIME", "[SERVICE] ON_TASK_REMOVED")
        super.onTaskRemoved(rootIntent)
    }

    override fun onTrimMemory(level: Int) {
        Log.w("VOICE_REALTIME", "[SERVICE] ON_TRIM_MEMORY level=$level")
        super.onTrimMemory(level)
    }

    override fun onDestroy() {
        Log.d("VOICE_REALTIME", "[SERVICE] on_destroy")
        Log.d(TAG, "[VS-SERVICE] [SERVICE] on_destroy")
        super.onDestroy()
        RealtimeMonitor.update { it.copy(serviceRunning = false) }
        analysisJob?.cancel()
        if (::webSocketManager.isInitialized) webSocketManager.disconnect()
        serviceScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        Log.d(TAG, "[VS-SERVICE] Service destroyed")
    }
}
