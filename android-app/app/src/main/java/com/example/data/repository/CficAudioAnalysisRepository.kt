package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.local.CallAnalysisDao
import com.example.data.local.entities.AnalysisEntity
import com.example.data.remote.CficAnalysisMode
import com.example.data.remote.CficAudioConfig
import com.example.data.remote.CficDeepfakeResult
import com.example.data.remote.CficRiskResult
import com.example.data.remote.CficServerResponse
import com.example.data.remote.CficWebSocketClient
import com.example.data.remote.CficWebSocketEvent
import com.example.domain.model.AnalysisReport
import com.example.domain.model.AnalysisSource
import com.example.domain.model.RiskLevel
import com.example.domain.model.SuspiciousIndicator
import com.example.domain.model.TranscriptSegment
import com.example.services.audio.CficLiveAudioRecorder
import com.example.services.audio.VoiceShieldTtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

enum class CficSessionState {
    IDLE,
    CONNECTING,
    CONNECTED_WAITING_START,
    RECORDING_STREAMING,
    STOPPING_WAITING_FINAL,
    COMPLETED,
    PARTIAL_SUCCESS,
    ERROR
}

class CficAudioAnalysisRepository(
    private val context: Context,
    private val dao: CallAnalysisDao,
    private val settingsRepository: SettingsRepository,
    private val client: CficWebSocketClient = CficWebSocketClient()
) {
    companion object {
        private const val TAG = "CficAudioAnalysisRepo"
    }

    private val recorder = CficLiveAudioRecorder(context)
    private val scope = CoroutineScope(Dispatchers.IO)
    private var eventCollectorJob: Job? = null

    private val _sessionState = MutableStateFlow(CficSessionState.IDLE)
    val sessionState: StateFlow<CficSessionState> = _sessionState.asStateFlow()

    private val _currentMode = MutableStateFlow(CficAnalysisMode.COMBINED)
    val currentMode: StateFlow<CficAnalysisMode> = _currentMode.asStateFlow()

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    private val _latestReport = MutableStateFlow<AnalysisReport?>(null)
    val latestReport: StateFlow<AnalysisReport?> = _latestReport.asStateFlow()

    private val _latestServerResponse = MutableStateFlow<CficServerResponse?>(null)
    val latestServerResponse: StateFlow<CficServerResponse?> = _latestServerResponse.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _partialSuccessWarning = MutableStateFlow<String?>(null)
    val partialSuccessWarning: StateFlow<String?> = _partialSuccessWarning.asStateFlow()

    val amplitudeLevel: StateFlow<Float> = recorder.amplitudeLevel
    val isRecording: StateFlow<Boolean> = recorder.isRecording

    fun hasMicPermission(): Boolean = recorder.hasRecordPermission()

    fun startAnalysisSession(
        mode: CficAnalysisMode = settingsRepository.getAnalysisModeSync(),
        customUrl: String? = null,
        customApiKey: String? = null
    ) {
        if (_sessionState.value != CficSessionState.IDLE && _sessionState.value != CficSessionState.COMPLETED && _sessionState.value != CficSessionState.ERROR && _sessionState.value != CficSessionState.PARTIAL_SUCCESS) {
            Log.w(TAG, "Session already active: ${_sessionState.value}")
            return
        }

        _errorMessage.value = null
        _partialSuccessWarning.value = null
        _latestReport.value = null
        _latestServerResponse.value = null
        _currentMode.value = mode

        val sessionId = "android-session-" + UUID.randomUUID().toString().take(8)
        _activeSessionId.value = sessionId

        val rawUrl = customUrl ?: settingsRepository.getCficWebSocketUrlSync()
        val apiKey = customApiKey ?: settingsRepository.getCficApiKeySync()

        _sessionState.value = CficSessionState.CONNECTING
        Log.d(TAG, "Starting session $sessionId in mode ${mode.value}")

        // Start listening to WebSocket events
        eventCollectorJob?.cancel()
        eventCollectorJob = scope.launch {
            client.events.collect { event ->
                handleWebSocketEvent(event, sessionId, mode)
            }
        }

        // Connect to WebSocket
        client.connect(rawUrl, apiKey)
    }

    private fun handleWebSocketEvent(event: CficWebSocketEvent, sessionId: String, mode: CficAnalysisMode) {
        Log.d(TAG, "Received WSS Event: $event")
        when (event) {
            is CficWebSocketEvent.Connected -> {
                _sessionState.value = CficSessionState.CONNECTED_WAITING_START
                // Send Start message
                val sent = client.sendStartMessage(
                    mode = mode.value,
                    sessionId = sessionId,
                    config = CficAudioConfig(
                        language = "auto",
                        sampleRate = 16000,
                        chunkDurationMs = 1000,
                        audioFormat = "pcm_s16le",
                        channels = 1
                    )
                )
                if (!sent) {
                    _sessionState.value = CficSessionState.ERROR
                    _errorMessage.value = "Failed to send start message over WebSocket"
                }
            }

            is CficWebSocketEvent.SessionStarted -> {
                _sessionState.value = CficSessionState.RECORDING_STREAMING
                // Start capturing audio & streaming
                recorder.startRecording(
                    onChunkCaptured = { pcmChunk ->
                        client.sendAudioFrame(pcmChunk)
                    },
                    onError = { recErr ->
                        _sessionState.value = CficSessionState.ERROR
                        _errorMessage.value = recErr
                        client.disconnect()
                    }
                )
            }

            is CficWebSocketEvent.IncrementalPrediction -> {
                val pred = event.prediction
                Log.d(TAG, "Incremental prediction: result=${pred.result ?: pred.label} conf=${pred.confidence}")
                if (pred.isDeepfake == true || (pred.confidence ?: 0f) >= 0.70f) {
                    if (settingsRepository.isTtsAlertsEnabledSync()) {
                        val lang = settingsRepository.getTtsLanguageSync()
                        VoiceShieldTtsManager.getInstance(context).speakAlert(
                            language = lang,
                            isDeepfake = (pred.isDeepfake == true),
                            riskScore = ((pred.confidence ?: 0.7f) * 100).toInt()
                        )
                    }
                }
            }

            is CficWebSocketEvent.Progress -> {
                Log.d(TAG, "Server progress: ${event.message}")
            }

            is CficWebSocketEvent.AnalysisComplete -> {
                processServerResponse(event.response, mode, sessionId, isPartial = false)
            }

            is CficWebSocketEvent.PartialSuccess -> {
                _partialSuccessWarning.value = event.errorMessage
                processServerResponse(event.response, mode, sessionId, isPartial = true)
            }

            is CficWebSocketEvent.Error -> {
                recorder.stopRecording()
                _sessionState.value = CficSessionState.ERROR
                _errorMessage.value = event.message
                client.disconnect()
            }

            is CficWebSocketEvent.Disconnected -> {
                if (_sessionState.value == CficSessionState.RECORDING_STREAMING || _sessionState.value == CficSessionState.STOPPING_WAITING_FINAL) {
                    recorder.stopRecording()
                    if (_latestReport.value == null) {
                        _sessionState.value = CficSessionState.ERROR
                        _errorMessage.value = "WebSocket disconnected before analysis completed: ${event.reason}"
                    }
                }
            }
        }
    }

    fun stopAnalysisSession() {
        val current = _sessionState.value
        if (current != CficSessionState.RECORDING_STREAMING) return

        Log.d(TAG, "Stopping session")
        _sessionState.value = CficSessionState.STOPPING_WAITING_FINAL
        recorder.stopRecording()

        val sessionId = _activeSessionId.value
        if (sessionId != null) {
            client.sendEndMessage(sessionId)
        }
    }

    private fun processServerResponse(
        response: CficServerResponse,
        mode: CficAnalysisMode,
        sessionId: String,
        isPartial: Boolean
    ) {
        recorder.stopRecording()
        _latestServerResponse.value = response

        val report = mapResponseToDomainReport(response, mode, sessionId, isPartial)
        _latestReport.value = report

        // Save report to Room database
        scope.launch {
            try {
                dao.insertAnalysis(AnalysisEntity.fromDomain(report))
                Log.d(TAG, "Report saved to local database: ${report.id}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save report to database", e)
            }
        }

        _sessionState.value = if (isPartial) CficSessionState.PARTIAL_SUCCESS else CficSessionState.COMPLETED
        client.disconnect()
    }

    fun mapResponseToDomainReport(
        response: CficServerResponse,
        mode: CficAnalysisMode,
        sessionId: String,
        isPartial: Boolean
    ): AnalysisReport {
        val deepfake = response.getEffectiveDeepfakeResult()
        val risk = response.getEffectiveRiskResult()

        // Determine Risk Score & Level
        val rawRiskScore = risk?.riskScore
            ?: (deepfake?.score?.let { (it * 100).toInt() })
            ?: (if (deepfake?.isDeepfake == true) 85 else 15)

        val riskScore = rawRiskScore.coerceIn(0, 100)

        val riskLevel = when (risk?.riskLevel?.uppercase()) {
            "LOW" -> RiskLevel.LOW
            "MEDIUM" -> RiskLevel.MEDIUM
            "HIGH" -> RiskLevel.HIGH
            "CRITICAL" -> RiskLevel.CRITICAL
            else -> RiskLevel.fromScore(riskScore)
        }

        val classification = deepfake?.finalVerdict
            ?: deepfake?.label
            ?: (if (riskLevel == RiskLevel.HIGH || riskLevel == RiskLevel.CRITICAL) "LIKELY_AI_GENERATED" else "LIKELY_GENUINE")

        val title = when (mode) {
            CficAnalysisMode.DEEPFAKE_DETECTION -> "Deepfake Audio Analysis"
            CficAnalysisMode.RISK_ASSESSMENT -> "Voice Risk & Fraud Assessment"
            CficAnalysisMode.COMBINED -> "Combined Deepfake & Risk Analysis"
        }

        val indicators = mutableListOf<SuspiciousIndicator>()

        // Add segment summary indicators if present
        deepfake?.summary?.let { sum ->
            if (sum.fakeSegments != null && sum.fakeSegments > 0) {
                indicators.add(
                    SuspiciousIndicator(
                        title = "${sum.fakeSegments} Fake Segment(s) Identified",
                        severity = RiskLevel.HIGH,
                        description = "Detected ${sum.fakeSegments} synthetic deepfake segment(s) out of ${sum.totalSegments ?: sum.processedSegments ?: 1} total segments.",
                        category = "Segment Timeline"
                    )
                )
            }
        }

        // Add deepfake indicators
        deepfake?.reasons?.forEach { reason ->
            indicators.add(
                SuspiciousIndicator(
                    title = reason,
                    severity = riskLevel,
                    description = "Deepfake Detector: $reason",
                    category = "Deepfake Detection"
                )
            )
        }

        // Add risk indicators
        risk?.indicators?.forEach { indicator ->
            indicators.add(
                SuspiciousIndicator(
                    title = indicator,
                    severity = riskLevel,
                    description = "Risk Engine: $indicator",
                    category = "Risk Assessment"
                )
            )
        }
        risk?.reasons?.forEach { reason ->
            indicators.add(
                SuspiciousIndicator(
                    title = reason,
                    severity = riskLevel,
                    description = "Risk Reason: $reason",
                    category = "Risk Assessment"
                )
            )
        }

        // Partial success indicators
        if (deepfake?.error != null) {
            indicators.add(
                SuspiciousIndicator(
                    title = "Deepfake Pipeline Failed",
                    severity = RiskLevel.MEDIUM,
                    description = "Error: ${deepfake.error}",
                    category = "Pipeline Error"
                )
            )
        }
        if (risk?.error != null) {
            indicators.add(
                SuspiciousIndicator(
                    title = "Risk Assessment Pipeline Failed",
                    severity = RiskLevel.MEDIUM,
                    description = "Error: ${risk.error}",
                    category = "Pipeline Error"
                )
            )
        }

        val summaryText = buildString {
            if (isPartial) append("[PARTIAL SUCCESS] ")
            when (mode) {
                CficAnalysisMode.DEEPFAKE_DETECTION -> {
                    append("Deepfake Detection: ${deepfake?.finalVerdict ?: deepfake?.label ?: "Analyzed"}")
                    if (deepfake?.confidence != null) append(" (${(deepfake.confidence * 100).toInt()}% confidence)")
                }
                CficAnalysisMode.RISK_ASSESSMENT -> {
                    append("Risk Level: ${riskLevel.label} (Score: $riskScore/100)")
                }
                CficAnalysisMode.COMBINED -> {
                    append("Deepfake: ${deepfake?.finalVerdict ?: deepfake?.label ?: "N/A"} | Risk Level: ${riskLevel.label} ($riskScore/100)")
                }
            }
        }

        // Parse canonical segment list from deepfake.segments
        val canonicalSegments = deepfake?.segments ?: emptyList()
        val transcriptSegments = mutableListOf<TranscriptSegment>()

        if (canonicalSegments.isNotEmpty()) {
            canonicalSegments.forEachIndexed { idx, seg ->
                val startSec = seg.start ?: (idx * 5.0)
                val endSec = seg.end ?: (startSec + (seg.duration ?: 5.0))
                val isFake = seg.isDeepfake == true || seg.displayLabel.contains("FAKE") || seg.displayLabel.contains("SPOOFED")
                val statusInfo = if (seg.error != null) "Error: ${seg.error}" else "Confidence: ${(seg.displayConfidence * 100).toInt()}%"

                transcriptSegments.add(
                    TranscriptSegment(
                        speaker = "Segment ${idx + 1} (${String.format(java.util.Locale.US, "%.1fs - %.1fs", startSec, endSec)})",
                        text = "Result: ${seg.displayLabel} | $statusInfo",
                        timestamp = startSec,
                        isSuspicious = isFake
                    )
                )
            }
        } else if (!risk?.transcript.isNullOrBlank()) {
            transcriptSegments.add(
                TranscriptSegment(
                    speaker = "Speaker 1",
                    text = risk.transcript,
                    timestamp = 0.0,
                    isSuspicious = riskLevel == RiskLevel.HIGH || riskLevel == RiskLevel.CRITICAL
                )
            )
        }

        val recommendations = when (riskLevel) {
            RiskLevel.LOW -> listOf(
                "Acoustic signatures appear authentic.",
                "Standard vigilance is advised for any financial transactions."
            )
            RiskLevel.MEDIUM -> listOf(
                "Suspicious elements identified in speech or risk patterns.",
                "Verify caller identity through an independent channel before proceeding."
            )
            RiskLevel.HIGH, RiskLevel.CRITICAL -> listOf(
                "High risk of AI voice clone or social engineering fraud detected.",
                "Do NOT transfer funds or disclose passwords / OTPs.",
                "Hang up and call the contact back on their verified official number."
            )
        }

        val formattedDate = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(java.util.Date())

        return AnalysisReport(
            id = sessionId,
            title = title,
            source = AnalysisSource.LIVE_STREAM,
            timestamp = System.currentTimeMillis(),
            durationSeconds = 10,
            riskScore = riskScore,
            riskLevel = riskLevel,
            syntheticProbability = deepfake?.score ?: (riskScore / 100f),
            speakerConsistency = deepfake?.confidence ?: 0.9f,
            conversationRisk = (riskScore / 100f),
            prosodicAnomaly = if (riskLevel == RiskLevel.HIGH) 0.85f else 0.15f,
            acousticAnomaly = if (riskLevel == RiskLevel.HIGH) 0.80f else 0.10f,
            summaryText = summaryText,
            suspiciousIndicators = indicators,
            transcriptSegments = transcriptSegments,
            safetyRecommendations = recommendations,
            recommendedAction = if (riskLevel == RiskLevel.HIGH || riskLevel == RiskLevel.CRITICAL) "VERIFY CALLER IMMEDIATELY" else "PROCEED WITH NORMAL VIGILANCE",
            classification = classification,
            confidence = deepfake?.confidence ?: 0.9f,
            aiProbability = deepfake?.score,
            segmentsAnalyzed = 1,
            processingTimeMs = 500L,
            detectorVersion = "CFIC-v2.0",
            reasons = indicators.map { it.title },
            createdAt = formattedDate,
            detectedLanguage = risk?.language ?: "auto",
            fullTranscript = risk?.transcript
        )
    }

    fun resetSession() {
        recorder.stopRecording()
        client.disconnect()
        _sessionState.value = CficSessionState.IDLE
        _activeSessionId.value = null
        _latestReport.value = null
        _latestServerResponse.value = null
        _errorMessage.value = null
        _partialSuccessWarning.value = null
    }
}
