package com.example.data.remote

import android.util.Log
import com.example.services.call.RealtimeMonitor
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class WebSocketManager(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
) {
    private var webSocket: WebSocket? = null
    @Volatile private var socketGeneration = 0L
    private val _events = MutableSharedFlow<WebSocketEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<WebSocketEvent> = _events.asSharedFlow()

    private val scope = CoroutineScope(Dispatchers.IO)
    @Volatile private var protocolSession = BackgroundAudioProtocolSession()
    @Volatile private var connectedSignal = CompletableDeferred<Boolean>()
    @Volatile private var sessionStartedSignal = CompletableDeferred<Boolean>()
    @Volatile private var finalResultSignal = CompletableDeferred<Boolean>()
    @Volatile private var transportFailed = false
    @Volatile private var localCloseRequested = false

    fun hasTransportFailed(): Boolean = transportFailed

    fun buildWebSocketUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim()
        if (trimmed.isEmpty()) return "wss://vacations-daughters-lanes-deposit.trycloudflare.com/ws/analyze"
        val schemeConverted = when {
            trimmed.startsWith("https://") -> "wss://" + trimmed.removePrefix("https://").trimEnd('/')
            trimmed.startsWith("http://") -> "ws://" + trimmed.removePrefix("http://").trimEnd('/')
            trimmed.startsWith("wss://") || trimmed.startsWith("ws://") -> trimmed.trimEnd('/')
            else -> "wss://" + trimmed.trimEnd('/')
        }
        return if (!schemeConverted.contains("/ws/analyze")) {
            "$schemeConverted/ws/analyze"
        } else {
            schemeConverted
        }
    }

    @Synchronized
    fun connect(baseUrl: String, sessionId: String) {
        if (webSocket != null) {
            transportFailed = true
            RealtimeMonitor.update { it.copy(lastError = "A background WebSocket is already attached", errorComponent = "WebSocket") }
            Log.e("VOICE_REALTIME", "[WS] Refusing duplicate background connection session=$sessionId")
            return
        }
        val generation = ++socketGeneration
        connectedSignal = CompletableDeferred()
        sessionStartedSignal = CompletableDeferred()
        finalResultSignal = CompletableDeferred()
        protocolSession = BackgroundAudioProtocolSession()
        transportFailed = false
        localCloseRequested = false
        val wsUrl = buildWebSocketUrl(baseUrl)
        val hostName = wsUrl.substringAfter("://").substringBefore("/")
        val schemeName = wsUrl.substringBefore("://")

        Log.d("CficWebSocketClient", "[CFIC_WS_CONNECTING] path=/ws/analyze url=$wsUrl sessionId=$sessionId")
        Log.d("VOICE_REALTIME", "[REALTIME_ENDPOINT] scheme=$schemeName host=$hostName url=$wsUrl")

        RealtimeMonitor.update { it.copy(
            webSocketState = "CONNECTING",
            webSocketUrlSafe = wsUrl,
            connectRequestedTimestamp = System.currentTimeMillis()
        ) }
        RealtimeMonitor.logEvent("WS_CONNECTING", "host=$hostName")

        val apiKey = "cfic-for-voice-shield-hack-with-aditya-2026"
        val requestBuilder = Request.Builder().url(wsUrl)
        if (apiKey.isNotBlank()) {
            requestBuilder.header("X-API-Key", apiKey.trim())
        }
        val request = requestBuilder.build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (generation != socketGeneration) { webSocket.close(1000, "Stale background session"); return }
                protocolSession.onSocketOpen()
                connectedSignal.complete(true)
                val now = System.currentTimeMillis()
                Log.d("VOICE_REALTIME", "[WS_CONNECTED] sessionId=$sessionId code=${response.code}")
                Log.d("VoiceShield", "[VS-WS] [WS_CONNECTED] sessionId=$sessionId code=${response.code}")

                RealtimeMonitor.update { current ->
                    val connectLatency = if (current.callStartTime > 0) now - current.callStartTime else 0L
                    current.copy(
                        webSocketState = "CONNECTED",
                        connectionEstablished = true,
                        connectedAtTimestamp = now,
                        timeToWsConnectedMs = connectLatency
                    )
                }
                RealtimeMonitor.logEvent("WS_CONNECTED", "sessionId=$sessionId")

                scope.launch {
                    _events.emit(WebSocketEvent.Connected(sessionId))
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (generation != socketGeneration) return
                Log.v("VOICE_REALTIME", "[WS] ON_MESSAGE bytes=${text.length}")
                RealtimeMonitor.update { it.copy(
                    lastReceiveTimestamp = System.currentTimeMillis(),
                    lastWebSocketEventTime = System.currentTimeMillis()
                ) }
                scope.launch {
                    parseAndEmitMessage(text)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (generation != socketGeneration) return
                protocolSession.onFailure()
                transportFailed = true
                val initiator = if (localCloseRequested) "LOCAL" else "REMOTE"
                connectedSignal.complete(false)
                sessionStartedSignal.complete(false)
                finalResultSignal.complete(false)
                Log.d("VOICE_REALTIME", "[WS_CLOSING] code=$code reason=$reason")
                Log.d("VoiceShield", "[VS-WS] [WS_CLOSING] code=$code reason=$reason")

                RealtimeMonitor.update { it.copy(
                    webSocketState = "CLOSING",
                    connectionEstablished = false,
                    closeRequested = localCloseRequested,
                    closeRequestedAtTimestamp = if (localCloseRequested) System.currentTimeMillis() else it.closeRequestedAtTimestamp,
                    closeCode = code.toString(),
                    closeReason = reason,
                    lastError = if (localCloseRequested) it.lastError else "Remote WebSocket close code=$code reason=${reason.ifBlank { "(empty)" }}",
                    webSocketForensics = it.webSocketForensics.copy(closeInitiator = initiator)
                ) }
                RealtimeMonitor.logEvent("WS_CLOSING", "initiator=$initiator code=$code reason=$reason")

                webSocket.close(1000, null)
                scope.launch {
                    _events.emit(WebSocketEvent.Disconnected(reason, code, initiator))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (generation != socketGeneration) return
                Log.d("VOICE_REALTIME", "[WS_CLOSED] code=$code reason=$reason")
                Log.d("VoiceShield", "[VS-WS] [WS_CLOSED] code=$code reason=$reason")

                RealtimeMonitor.update { it.copy(
                    webSocketState = "CLOSED",
                    closed = true,
                    closeCode = code.toString(),
                    closeReason = reason,
                    connectionEstablished = false,
                    webSocketForensics = it.webSocketForensics.copy(closeInitiator = if (localCloseRequested) "LOCAL" else "REMOTE")
                ) }
                RealtimeMonitor.logEvent("WS_CLOSED", "code=$code reason=$reason")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (generation != socketGeneration) return
                protocolSession.onFailure()
                transportFailed = true
                connectedSignal.complete(false)
                sessionStartedSignal.complete(false)
                finalResultSignal.complete(false)
                Log.e("VOICE_REALTIME", "[WS_ERROR] exception=${t.javaClass.simpleName} message=${t.message} httpCode=${response?.code}")
                Log.e("VoiceShield", "[VS-WS] [WS_ERROR] exception=${t.javaClass.simpleName} message=${t.message} httpCode=${response?.code}")

                RealtimeMonitor.update { it.copy(
                    webSocketState = "ERROR",
                    connectionEstablished = false,
                    closed = true,
                    lastError = t.message ?: "WebSocket connection failed",
                    errorComponent = "WebSocket",
                    webSocketForensics = it.webSocketForensics.copy(closeInitiator = "NETWORK")
                ) }
                RealtimeMonitor.logError("WebSocket", t.message ?: "WebSocket connection failed", t.javaClass.simpleName)

                scope.launch {
                    _events.emit(WebSocketEvent.Error(t.message ?: "WebSocket connection failed"))
                }
            }
        })
    }

    fun sendMessage(type: String, sessionId: String, data: Map<String, Any>): Boolean {
        val json = JSONObject()
        json.put("type", type)
        json.put("callSessionId", sessionId)
        data.forEach { (key, value) ->
            if (value is Map<*, *>) {
                @Suppress("UNCHECKED_CAST")
                json.put(key, JSONObject(value as Map<String, Any>))
            } else {
                json.put(key, value)
            }
        }
        val text = json.toString()
        Log.d("VOICE_REALTIME", "[WS_SENDING] type=$type text=$text")
        Log.d("VoiceShield", "[VS-WS] [WS_SENDING] type=$type text=$text")

        RealtimeMonitor.update { current ->
            current.copy(
                lastSendTimestamp = System.currentTimeMillis(),
                lastSendResult = if (webSocket != null) "SUCCESS" else "FAILURE",
                totalWsSendsAttempted = current.totalWsSendsAttempted + 1
            )
        }

        val sent = if (type == "audio_window") false else (webSocket?.send(text) ?: false)
        if (sent) {
            RealtimeMonitor.update { current ->
                current.copy(
                    totalWsSendsSuccessful = current.totalWsSendsSuccessful + 1,
                    audioPipelineMetrics = current.audioPipelineMetrics.copy(
                        controlMessagesSent = current.audioPipelineMetrics.controlMessagesSent + 1
                    )
                )
            }
        } else {
            RealtimeMonitor.update { current ->
                current.copy(
                    totalWsSendsFailed = current.totalWsSendsFailed + 1,
                    lastSendResult = "FAILURE"
                )
            }
        }
        return sent
    }

    suspend fun awaitConnected(timeoutMs: Long = 10_000L): Boolean =
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { connectedSignal.await() } == true

    suspend fun awaitSessionStarted(timeoutMs: Long = 15_000L): Boolean =
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { sessionStartedSignal.await() } == true

    suspend fun awaitFinalResult(timeoutMs: Long = 60_000L): Boolean =
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { finalResultSignal.await() } == true

    fun sendStartMessage(sessionId: String, mode: String): Boolean = protocolSession.sendStart {
        sendMessage(
            "start", sessionId,
            mapOf(
                "session_id" to sessionId,
                "mode" to mode,
                "config" to mapOf(
                    "sample_rate" to 16000,
                    "channels" to 1,
                    "chunk_duration_ms" to 2000,
                    "audio_format" to "pcm_s16le",
                    "language" to "auto"
                )
            )
        )
    }

    fun sendEndMessage(sessionId: String): Boolean = protocolSession.sendEnd {
        sendMessage("end", sessionId, mapOf("session_id" to sessionId))
    }

    suspend fun sendBinaryAudioFrame(pcm16le: ByteArray, timeoutMs: Long = 10_000L): Boolean {
        if (pcm16le.isEmpty()) return false
        fun failed(reason: String): Boolean {
            RealtimeMonitor.update { current -> current.copy(
                totalWsSendsAttempted = current.totalWsSendsAttempted + 1,
                totalWsSendsFailed = current.totalWsSendsFailed + 1,
                lastSendTimestamp = System.currentTimeMillis(),
                lastSendResult = "FAILURE",
                lastSendError = reason,
                audioPipelineMetrics = current.audioPipelineMetrics.copy(
                    binaryAudioFramesFailed = current.audioPipelineMetrics.binaryAudioFramesFailed + 1,
                    binaryAudioBytesFailed = current.audioPipelineMetrics.binaryAudioBytesFailed + pcm16le.size
                )
            ) }
            return false
        }
        if (pcm16le.size > BackgroundAudioProtocolSession.MAX_AUDIO_FRAME_BYTES) return failed("Binary PCM frame exceeds five-second capacity")
        if (transportFailed || protocolSession.state != BackgroundAudioProtocolSession.State.READY) {
            return failed(if (transportFailed) "WebSocket transport is closed" else "WebSocket session is not ready")
        }

        RealtimeMonitor.update { current -> current.copy(
            totalWsSendsAttempted = current.totalWsSendsAttempted + 1,
            audioPipelineMetrics = current.audioPipelineMetrics.copy(
                binaryAudioBytesPending = current.audioPipelineMetrics.binaryAudioBytesPending + pcm16le.size
            )
        ) }
        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            while (System.currentTimeMillis() < deadline) {
                val socket = webSocket ?: return failed("WebSocket is unavailable")
                if (protocolSession.sendAudio(pcm16le) { socket.send(it.toByteString()) }) {
                    val now = System.currentTimeMillis()
                    RealtimeMonitor.update { current -> current.copy(
                        totalWsSendsSuccessful = current.totalWsSendsSuccessful + 1,
                        lastSendTimestamp = now,
                        lastSendResult = "ACCEPTED_LOCALLY",
                        audioPipelineMetrics = current.audioPipelineMetrics.copy(
                            binaryAudioFramesSent = current.audioPipelineMetrics.binaryAudioFramesSent + 1,
                            binaryAudioFramesAcceptedLocally = current.audioPipelineMetrics.binaryAudioFramesAcceptedLocally + 1,
                            binaryAudioBytesSent = current.audioPipelineMetrics.binaryAudioBytesSent + pcm16le.size,
                            lastBinaryFrameSentTimestamp = now
                        )
                    ) }
                    return true
                }
                if (transportFailed) return failed("WebSocket transport closed while queuing binary PCM")
                delay(100L)
            }
            return failed("Binary audio send queue remained unavailable")
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            RealtimeMonitor.update { current -> current.copy(
                totalWsSendsFailed = current.totalWsSendsFailed + 1,
                lastSendResult = "FAILURE",
                lastSendError = "Binary audio send cancelled before local acceptance",
                audioPipelineMetrics = current.audioPipelineMetrics.copy(
                    binaryAudioFramesFailed = current.audioPipelineMetrics.binaryAudioFramesFailed + 1,
                    binaryAudioBytesFailed = current.audioPipelineMetrics.binaryAudioBytesFailed + pcm16le.size
                )
            ) }
            throw cancelled
        } finally {
            RealtimeMonitor.update { current -> current.copy(audioPipelineMetrics = current.audioPipelineMetrics.copy(
                binaryAudioBytesPending = (current.audioPipelineMetrics.binaryAudioBytesPending - pcm16le.size).coerceAtLeast(0)
            )) }
        }
    }

    private suspend fun parseAndEmitMessage(text: String) {
        try {
            val json = JSONObject(text)
            val type = json.optString("type")

            val now = System.currentTimeMillis()
            RealtimeMonitor.update { it.copy(
                lastReceiveType = type,
                lastReceiveTimestamp = now,
                webSocketForensics = it.webSocketForensics.copy(lastBackendEventType = type, lastBackendEventTimestamp = now)
            ) }
            val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

            val status = json.optString("status")
            
            when {
                type == "session_started" || status == "session_started" || status == "started" || status == "ready" -> {
                    protocolSession.onSessionStarted()
                    sessionStartedSignal.complete(true)
                    RealtimeMonitor.update { it.copy(sessionEstablishedAtTimestamp = System.currentTimeMillis()) }
                    _events.emit(
                        WebSocketEvent.CallStarted(
                            sessionId = json.optString("session_id", json.optString("callSessionId", "")),
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }
                type == "window_received" -> {
                    RealtimeMonitor.update { current -> current.copy(
                        audioPipelineMetrics = current.audioPipelineMetrics.copy(
                            backendAudioWindowsAcknowledged = current.audioPipelineMetrics.backendAudioWindowsAcknowledged + 1,
                            lastBackendWindowAckTimestamp = System.currentTimeMillis()
                        )
                    ) }
                }
                type == "prediction" || type == "detection_result" -> {
                    RealtimeMonitor.update { current -> current.copy(
                        resultsReceivedCount = current.resultsReceivedCount + 1,
                        audioPipelineMetrics = current.audioPipelineMetrics.copy(
                            predictionsReceived = current.audioPipelineMetrics.predictionsReceived + 1
                        )
                    ) }
                    val resultStr = json.optString("result", json.optString("label", "unknown"))
                    val conf = json.optDouble("confidence", 0.0)
                    _events.emit(
                        WebSocketEvent.DetectionResult(
                            sessionId = json.optString("session_id", json.optString("callSessionId", "")),
                            sequenceNumber = json.optInt("sequenceNumber", 0),
                            windowStartMs = json.optLong("windowStartMs", 0),
                            windowEndMs = json.optLong("windowEndMs", 0),
                            result = resultStr,
                            score = json.optDouble("score", 0.0),
                            confidence = conf,
                            decisionState = json.optString("decisionState", "observing"),
                            userLabel = json.optString("userLabel", resultStr.uppercase()),
                            notificationRequired = json.optBoolean("notificationRequired", false),
                            stateChanged = json.optBoolean("stateChanged", false),
                            isEarlyDetection = json.optBoolean("isEarlyDetection", false),
                            reason = if (json.isNull("reason")) null else json.optString("reason"),
                            processingTimeMs = json.optLong("processingTimeMs", 0),
                            metrics = null,
                            serverTimestampMs = json.optLong("serverTimestampMs", 0)
                        )
                    )
                }
                type == "call_started" -> {
                    _events.emit(
                        WebSocketEvent.CallStarted(
                            sessionId = json.optString("callSessionId", ""),
                            timestamp = json.optLong("timestamp", 0)
                        )
                    )
                }
                type == "call_report_created" -> {
                    val reportJson = json.optJSONObject("report")?.toString()
                    if (reportJson != null) {
                        val adapter = moshi.adapter(CallReportSchema::class.java)
                        val report = adapter.fromJson(reportJson)
                        if (report != null) {
                            _events.emit(
                                WebSocketEvent.CallReportCreated(
                                    sessionId = json.optString("callSessionId", ""),
                                    report = report
                                )
                            )
                        }
                    }
                }
                type == "call_report_updated" -> {
                    val reportJson = json.optJSONObject("report")?.toString()
                    val windowJson = json.optJSONObject("latestWindow")?.toString()
                    if (reportJson != null) {
                        val reportAdapter = moshi.adapter(CallReportSchema::class.java)
                        val report = reportAdapter.fromJson(reportJson)
                        
                        val windowAdapter = moshi.adapter(WindowEvidenceSchema::class.java)
                        val window = windowJson?.let { windowAdapter.fromJson(it) }
                        
                        if (report != null) {
                            _events.emit(
                                WebSocketEvent.CallReportUpdated(
                                    sessionId = json.optString("callSessionId", ""),
                                    report = report,
                                    latestWindow = window
                                )
                            )
                        }
                    }
                }
                type == "final_result" -> {
                    if (!protocolSession.onFinalResult()) {
                        Log.w("VOICE_REALTIME", "[WS] Ignoring final_result outside END_SENT state")
                        return
                    }
                    RealtimeMonitor.update { current -> current.copy(
                        webSocketForensics = current.webSocketForensics.copy(finalResultStatus = json.optString("status", "unknown")),
                        audioPipelineMetrics = current.audioPipelineMetrics.copy(
                            finalResultsReceived = current.audioPipelineMetrics.finalResultsReceived + 1
                        )
                    ) }
                    _events.emit(WebSocketEvent.ServerFinalResult(
                        json.optString("session_id", json.optString("callSessionId", "")),
                        json.optString("status", "unknown"),
                        json.toString()
                    ))
                    finalResultSignal.complete(true)
                }
                type == "call_report_completed" -> {
                    val reportJson = json.optJSONObject("report")?.toString()
                    if (reportJson != null) {
                        val adapter = moshi.adapter(CallReportSchema::class.java)
                        val report = adapter.fromJson(reportJson)
                        if (report != null) {
                            _events.emit(
                                WebSocketEvent.CallReportCompleted(
                                    sessionId = json.optString("callSessionId", ""),
                                    report = report
                                )
                            )
                        }
                    }
                }
                type == "risk_update" -> {
                    val reportJson = json.optJSONObject("report")?.toString()
                    if (reportJson != null) {
                        val adapter = moshi.adapter(CallReportSchema::class.java)
                        val report = adapter.fromJson(reportJson)
                        if (report != null) {
                            _events.emit(
                                WebSocketEvent.RiskUpdate(
                                    sessionId = json.optString("callSessionId", ""),
                                    riskScore = (report.score?.let { it * 100 } ?: 0.0).toInt(),
                                    riskLevel = report.riskLevel,
                                    syntheticProbability = report.score?.toFloat() ?: 0f,
                                    speakerConsistency = report.confidence?.toFloat() ?: 1f,
                                    conversationRisk = report.score?.toFloat() ?: 0f
                                )
                            )
                        }
                    }
                }
                type == "session_closed" -> {
                    _events.emit(
                        WebSocketEvent.SessionClosed(
                            sessionId = json.optString("callSessionId", ""),
                            reason = if (json.isNull("reason")) null else json.optString("reason")
                        )
                    )
                }
                type == "pong" -> {
                    _events.emit(WebSocketEvent.Pong)
                }
                type == "error" || status == "error" || status == "failed" -> {
                    val errorEvent = BackendErrorMapper.parse(
                        type = type,
                        status = status,
                        error = json.optString("error").takeIf { it.isNotBlank() },
                        message = json.optString("message").takeIf { it.isNotBlank() },
                        errorCode = json.optString("error_code").takeIf { it.isNotBlank() },
                        detail = json.optString("detail").takeIf { it.isNotBlank() }
                    ) ?: return
                    RealtimeMonitor.update { it.copy(webSocketForensics = it.webSocketForensics.copy(lastBackendErrorCode = errorEvent.errorCode ?: "N/A")) }
                    RealtimeMonitor.logEvent("WS_BACKEND_ERROR", "code=${errorEvent.errorCode ?: "N/A"} detail=${errorEvent.detail ?: errorEvent.message}")
                    _events.emit(errorEvent)
                }
            }
        } catch (e: Exception) {
            _events.emit(WebSocketEvent.Error("Failed to parse event: ${e.message}"))
        }
    }

    fun disconnect() {
        localCloseRequested = true
        protocolSession.onFailure()
        sessionStartedSignal.complete(false)
        connectedSignal.complete(false)
        webSocket?.close(1000, "User ended session")
        webSocket = null
    }
}
