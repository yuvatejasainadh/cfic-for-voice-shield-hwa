package com.example.services.call

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class WindowLedgerEntry(
    val sequence: Int,
    val windowId: String,
    val requestId: String,
    val range: String,
    val duration: String,
    val state: String,
    val createdTimestamp: Long,
    val sentTimestamp: Long?,
    val responseStatus: String,
    val classification: String
)

data class ErrorEntry(
    val timestamp: Long,
    val component: String,
    val message: String,
    val exceptionType: String
)

data class TimelineEvent(
    val timestamp: Long,
    val event: String,
    val detail: String
)

data class AudioPipelineMetrics(
    val compressedBytesRead: Long = 0,
    val decoderInputBytes: Long = 0,
    val decodedPcmBytes: Long = 0,
    val normalizedPcmBytes: Long = 0,
    val jsonAudioMessagesSubmitted: Int = 0,
    val jsonAudioMessagesAccepted: Int = 0,
    val audioWindowsQueued: Int = 0,
    val binaryAudioFramesSent: Int = 0,
    val binaryAudioFramesAcceptedLocally: Int = 0,
    val binaryAudioBytesSent: Long = 0,
    val binaryAudioFramesFailed: Int = 0,
    val binaryAudioFramesDropped: Int = 0,
    val binaryAudioBytesFailed: Long = 0,
    val binaryAudioBytesDropped: Long = 0,
    val binaryAudioBytesPending: Long = 0,
    val controlMessagesSent: Int = 0,
    val backendAudioWindowsAcknowledged: Int = 0,
    val lastBinaryFrameSentTimestamp: Long = 0,
    val lastBackendWindowAckTimestamp: Long = 0,
    val predictionsReceived: Int = 0,
    val finalResultsReceived: Int = 0
)

data class DecoderForensicInfo(
    val cursorBeforeUs: Long = 0,
    val cursorAfterUs: Long = 0,
    val temporaryEofCount: Long = 0,
    val lastSuccessfulTimestamp: Long = 0,
    val bytesAvailable: Long = 0,
    val bytesConsumed: Long = 0,
    val fileIdentity: String = "N/A",
    val resourcesReleased: Boolean = true
)

data class WebSocketForensicInfo(
    val closeInitiator: String = "N/A",
    val lastBackendEventType: String = "N/A",
    val lastBackendEventTimestamp: Long = 0,
    val lastBackendErrorCode: String = "N/A",
    val finalResultStatus: String = "N/A"
)

data class RealtimeDiagnosticInfo(
    val audioPipelineMetrics: AudioPipelineMetrics = AudioPipelineMetrics(),
    val decoderForensics: DecoderForensicInfo = DecoderForensicInfo(),
    val webSocketForensics: WebSocketForensicInfo = WebSocketForensicInfo(),
    // Original fields required by service/worker/home screen
    val serviceRunning: Boolean = false,
    val backendSessionCreated: Boolean = false,
    val backendSessionId: String? = null,
    val recordingStatus: String = "NOT_FOUND", // NOT_FOUND, FOUND, GROWING, STABLE
    val recordingPath: String? = null,
    val recordingFormat: String? = null,
    val fileSize: Long = 0,
    val isGrowing: Boolean = false,
    val decoderState: String = "IDLE", // IDLE, BUFFERING, DECODING, ERROR
    val pcmSampleRate: Int = 0,
    val pcmChannels: Int = 0,
    val windowCount: Int = 0,
    val lastUploadTimestamp: Long = 0,
    val lastResult: String? = null,
    val lastScore: Int = 0,
    val userLabel: String? = null,
    val decisionState: String? = null,
    val lastLatencyMs: Long = 0,
    val callStartTime: Long = 0,
    val timeToFirstDetection: Long = 0,
    val timeToDecision: Long = 0,
    val syntheticProbability: Float = 0f,
    val speakerConsistency: Float = 0f,
    val conversationRisk: Float = 0f,
    val notificationSent: Boolean = false,
    val fallbackStatus: String = "PENDING", // PENDING, RUNNING, COMPLETED, FAILED

    // Call Status Additions
    val callState: String = "IDLE",
    val lifecycleState: String = "IDLE",
    val callId: String? = null,
    val sessionId: String? = null,
    val callDurationSeconds: Long = 0,
    val lastStateChangeTimestamp: Long = 0,
    val lastStateEvent: String = "N/A",
    val callEndDetected: Boolean = false,
    val callEndDetectionSource: String = "N/A",
    val stableIdleTimer: String = "NOT RUNNING",

    // Foreground Service Status Additions
    val foregroundServiceActive: Boolean = false,
    val serviceStartedTimestamp: Long = 0,
    val serviceState: String = "STOPPED",
    val serviceCoroutineState: String = "NOT_STARTED",
    val mainProcessingJobState: String = "NOT_STARTED",
    val audioProcessingJobState: String = "NOT_STARTED",
    val serviceLastEvent: String = "N/A",
    val serviceLastEventTime: Long = 0,
    val serviceDestroyed: Boolean = false,
    val serviceStopReason: String = "N/A",
    val processAlive: Boolean = true,

    // WebSocket Status Additions
    val webSocketState: String = "DISCONNECTED",
    val connectionEstablished: Boolean = false,
    val connectRequestedTimestamp: Long = 0,
    val connectedAtTimestamp: Long = 0,
    val timeToWsConnectedMs: Long = 0,
    val webSocketUrlSafe: String = "wss://cfic-api.yuvatejasainadh.me/ws/analyze",
    val sessionEstablishedAtTimestamp: Long = 0,
    val lastWebSocketEvent: String = "N/A",
    val lastWebSocketEventTime: Long = 0,
    val lastSendTimestamp: Long = 0,
    val lastSendResult: String = "N/A",
    val lastReceiveTimestamp: Long = 0,
    val lastReceiveType: String = "N/A",
    val closeRequested: Boolean = false,
    val closeRequestedAtTimestamp: Long = 0,
    val closed: Boolean = false,
    val closeCode: String = "N/A",
    val closeReason: String = "N/A",
    val connectionDurationMs: Long = 0,
    val pingHeartbeatStatus: String = "N/A",

    // Audio Recording File Additions
    val recordingFileName: String? = null,
    val previousFileSize: Long = -1L,
    val fileGrowthBytes: Long = 0,
    val lastFileGrowthTime: Long = 0,
    val fileGrowthRateBytesPerSec: Float = 0f,
    val fileLastModifiedTimestamp: Long = 0,
    val recordingFileReadable: Boolean = false,
    val recordingFileAgeMs: Long = 0,

    // Audio Decoder Forensics Additions
    val decoderType: String = "MediaCodec + MediaExtractor",
    val decoderCursor: Long = -1L,
    val cursorTimeSeconds: Float = -1f,
    val lastDecodeStartTimestamp: Long = 0,
    val lastDecodeEndTimestamp: Long = 0,
    val lastDecodeDurationMs: Long = -1L,
    val lastDecodeResult: String = "N/A", // SUCCESS, EOF, NO_DATA, ERROR
    val lastDecodeError: String = "N/A",
    val framesReadCount: Int = -1,
    val samplesProducedCount: Int = -1,
    val pcmBytesProducedCount: Int = -1,
    val pcmDurationProducedSeconds: Float = -1f,
    val totalFramesReadCount: Int = -1,
    val totalSamplesProducedCount: Int = -1,
    val totalPcmBytesProducedCount: Int = -1,
    val lastPcmProducedTimestamp: Long = 0,
    val timeSinceLastPcmMs: Long = -1L,
    val decoderEof: Boolean = false,

    // PCM Buffer Status Additions
    val pcmBufferSizeBytes: Int = -1,
    val pcmBufferDurationSeconds: Float = -1f,
    val pcmBufferSamplesCount: Int = -1,
    val bufferStartTimestamp: Long = 0,
    val bufferEndTimestamp: Long = 0,
    val bufferGrowthSinceLastUpdateBytes: Int = 0,
    val lastBufferUpdateTimestamp: Long = 0,
    val bufferState: String = "EMPTY", // GROWING, STABLE, EMPTY, FLUSHING
    val oldPcmDiscardedBytes: Long = 0,

    // Window Generation Additions
    val currentWindowCount: Int = 0,
    val windowsCreatedCount: Int = 0,
    val windowsUploadedCount: Int = 0,
    val windowsSuccessfulCount: Int = 0,
    val windowsFailedCount: Int = 0,
    val windowsPendingCount: Int = 0,
    val windowsCancelledCount: Int = 0,
    val lastWindowCreatedId: String = "N/A",
    val lastWindowRange: String = "N/A",
    val lastWindowDurationMs: Long = -1L,
    val currentWindowStartTimestamp: Long = 0,
    val currentWindowEndTimestamp: Long = 0,
    val currentWindowDurationMs: Long = -1L,
    val windowManagerState: String = "IDLE", // RUNNING, IDLE, FLUSHING, STOPPED

    // Window Ledger
    val windowLedger: List<WindowLedgerEntry> = emptyList(),

    // Request Tracker Additions
    val requestsCreatedCount: Int = 0,
    val requestsStartedCount: Int = 0,
    val requestsSentCount: Int = 0,
    val requestsSuccessfulCount: Int = 0,
    val requestsFailedCount: Int = 0,
    val requestsRetriedCount: Int = 0,
    val requestsPendingCount: Int = 0,
    val requestsCancelledCount: Int = 0,
    val currentPendingRequestsCount: Int = 0,
    val oldestPendingRequestAgeMs: Long = -1L,
    val lastRequestId: String = "N/A",
    val lastRequestState: String = "N/A",

    // WebSocket Send Pipeline Additions
    val totalWindowsCreated: Int = 0,
    val totalWsSendsAttempted: Int = 0,
    val totalWsSendsSuccessful: Int = 0,
    val totalWsSendsFailed: Int = 0,
    val lastSentWindowId: String = "N/A",
    val lastSentRequestId: String = "N/A",
    val lastSendTime: Long = 0,
    val lastSendError: String = "N/A",
    val sendQueueCount: Int = 0,

    // Detection Results Additions
    val resultsReceivedCount: Int = 0,
    val lastResultWindowId: String = "N/A",
    val lastClassification: String = "N/A",
    val rawProviderClassification: String = "N/A",
    val canonicalClassification: String = "N/A",
    val lastConfidence: Float = 0f,
    val riskLevel: String = "LOW",
    val lastDetectionTimestamp: Long = 0,
    val lastDetectionLatencyMs: Long = 0,
    val auriginRequestsCompleted: Int = 0,
    val auriginRequestsFailed: Int = 0,

    // Notification State Additions
    val notificationActive: Boolean = false,
    val notificationType: String = "REALTIME_FOREGROUND",
    val notificationTitle: String = "Voice Shield",
    val notificationBody: String = "Active protection",
    val notificationClassification: String = "N/A",
    val notificationScore: Int = 0,
    val notificationRisk: String = "LOW",
    val lastNotificationUpdateTimestamp: Long = 0,
    val notificationSourceEvent: String = "N/A",
    val lastNotificationReason: String = "N/A",
    val detectionResultAvailable: Boolean = false,
    val notificationState: String = "INITIAL",

    // UI State Additions
    val currentUiClassification: String = "N/A",
    val currentUiRisk: String = "LOW",
    val currentUiScore: Int = 0,
    val currentUiConfidence: Float = 0f,
    val uiState: String = "IDLE",
    val lastUiUpdateTimestamp: Long = 0,
    val repositoryState: String = "IDLE",
    val viewModelState: String = "IDLE",

    // Call-End / Final Flush Status Additions
    val callEndTimestamp: Long = 0,
    val finalFlushStatus: String = "N/A", // NOT_STARTED, RUNNING, COMPLETE, FAILED, N/A
    val finalWindowId: String = "N/A",
    val finalWindowRange: String = "N/A",
    val finalWindowDurationMs: Long = -1L,
    val finalWindowSent: Boolean = false,
    val callEndMessageStatus: String = "N/A", // NOT_SENT, SENT, FAILED, N/A
    val pendingUploadsAtCallEndCount: Int = 0,
    val pendingUploadsDrained: Boolean = false,
    val wsCloseRequested: Boolean = false,
    val wsClosed: Boolean = false,
    val serviceStopRequested: Boolean = false,
    val finalServiceDestroyed: Boolean = false,

    // Error / Exception Status Additions
    val lastError: String = "N/A",
    val errorComponent: String = "N/A",
    val errorTimestamp: Long = 0,
    val exceptionType: String = "N/A",
    val errorCount: Int = 0,
    val recentErrors: List<ErrorEntry> = emptyList(),

    // Timeline Events
    val timelineEvents: List<TimelineEvent> = emptyList()
)

object RealtimeMonitor {
    private val _state = MutableStateFlow(RealtimeDiagnosticInfo())
    val state: StateFlow<RealtimeDiagnosticInfo> = _state.asStateFlow()

    fun update(transform: (RealtimeDiagnosticInfo) -> RealtimeDiagnosticInfo) {
        _state.update(transform)
    }

    fun beginCallSession(sessionId: String, startedAt: Long) {
        _state.update { current -> current.copy(
            audioPipelineMetrics = AudioPipelineMetrics(),
            decoderForensics = DecoderForensicInfo(),
            webSocketForensics = WebSocketForensicInfo(),
            backendSessionId = sessionId,
            backendSessionCreated = false,
            recordingStatus = "NOT_FOUND",
            recordingPath = null,
            recordingFormat = null,
            fileSize = 0,
            isGrowing = false,
            decoderState = "IDLE",
            pcmSampleRate = 0,
            pcmChannels = 0,
            windowCount = 0,
            lastUploadTimestamp = 0,
            lastResult = null,
            lastScore = 0,
            userLabel = null,
            decisionState = null,
            callStartTime = startedAt,
            sessionId = sessionId,
            decoderCursor = 0,
            cursorTimeSeconds = 0f,
            lastDecodeStartTimestamp = 0,
            lastDecodeEndTimestamp = 0,
            lastDecodeDurationMs = -1,
            lastDecodeResult = "N/A",
            lastDecodeError = "N/A",
            framesReadCount = -1,
            samplesProducedCount = -1,
            pcmBytesProducedCount = -1,
            pcmDurationProducedSeconds = -1f,
            totalFramesReadCount = 0,
            totalSamplesProducedCount = 0,
            totalPcmBytesProducedCount = 0,
            lastPcmProducedTimestamp = 0,
            timeSinceLastPcmMs = -1,
            decoderEof = false,
            webSocketState = "DISCONNECTED",
            connectionEstablished = false,
            connectedAtTimestamp = 0,
            sessionEstablishedAtTimestamp = 0,
            lastWebSocketEvent = "N/A",
            lastWebSocketEventTime = 0,
            lastSendTimestamp = 0,
            lastSendResult = "N/A",
            lastReceiveTimestamp = 0,
            lastReceiveType = "N/A",
            closeRequested = false,
            closeRequestedAtTimestamp = 0,
            closed = false,
            closeCode = "N/A",
            closeReason = "N/A",
            windowsCreatedCount = 0,
            windowsUploadedCount = 0,
            windowsSuccessfulCount = 0,
            windowsFailedCount = 0,
            windowsPendingCount = 0,
            totalWindowsCreated = 0,
            totalWsSendsAttempted = 0,
            totalWsSendsSuccessful = 0,
            totalWsSendsFailed = 0,
            lastSentWindowId = "N/A",
            lastSentRequestId = "N/A",
            lastSendError = "N/A",
            resultsReceivedCount = 0,
            lastError = "N/A",
            errorComponent = "N/A"
        ) }
    }

    fun logEvent(event: String, detail: String = "") {
        val now = System.currentTimeMillis()
        _state.update { current ->
            val newEvents = (listOf(TimelineEvent(now, event, detail)) + current.timelineEvents).take(30)
            current.copy(
                timelineEvents = newEvents,
                serviceLastEvent = event,
                serviceLastEventTime = now
            )
        }
    }

    fun logError(component: String, message: String, exceptionType: String = "Exception") {
        val now = System.currentTimeMillis()
        _state.update { current ->
            val errs = (listOf(ErrorEntry(now, component, message, exceptionType)) + current.recentErrors).take(10)
            current.copy(
                lastError = message,
                errorComponent = component,
                errorTimestamp = now,
                exceptionType = exceptionType,
                errorCount = current.errorCount + 1,
                recentErrors = errs
            )
        }
    }

    fun reset() {
        _state.value = RealtimeDiagnosticInfo()
    }
}
