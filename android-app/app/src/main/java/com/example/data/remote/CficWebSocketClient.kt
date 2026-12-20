package com.example.data.remote

import android.util.Log
import com.example.services.call.RealtimeMonitor
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class CficWebSocketClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    companion object {
        private const val TAG = "CficWebSocketClient"
        const val DEFAULT_PRODUCTION_WSS_URL = "wss://vacations-daughters-lanes-deposit.trycloudflare.com/ws/analyze"
        const val DEFAULT_LOCAL_WS_URL = "wss://vacations-daughters-lanes-deposit.trycloudflare.com/ws/analyze"
    }

    private var webSocket: WebSocket? = null
    private val scope = CoroutineScope(Dispatchers.IO)
    
    private val _events = MutableSharedFlow<CficWebSocketEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<CficWebSocketEvent> = _events.asSharedFlow()

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    fun buildWebSocketUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim()
        if (trimmed.isEmpty()) return DEFAULT_PRODUCTION_WSS_URL

        val schemeConverted = when {
            trimmed.startsWith("https://") -> "wss://" + trimmed.removePrefix("https://")
            trimmed.startsWith("http://") -> "ws://" + trimmed.removePrefix("http://")
            trimmed.startsWith("wss://") || trimmed.startsWith("ws://") -> trimmed
            else -> "wss://$trimmed"
        }

        // Ensure path ends with /ws/analyze if not already specified
        val uriStr = if (!schemeConverted.contains("/ws/analyze")) {
            val baseWithoutTrailingSlash = schemeConverted.trimEnd('/')
            "$baseWithoutTrailingSlash/ws/analyze"
        } else {
            schemeConverted
        }

        return uriStr
    }

    fun connect(rawUrl: String, apiKey: String? = null) {
        val wsUrl = buildWebSocketUrl(rawUrl)
        Log.d(TAG, "[CFIC_WS_CONNECTING] url=$wsUrl HAS_KEY=${!apiKey.isNullOrBlank()}")

        val requestBuilder = Request.Builder().url(wsUrl)
        if (!apiKey.isNullOrBlank()) {
            requestBuilder.header("X-API-Key", apiKey.trim())
        }

        val request = requestBuilder.build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d(TAG, "[CFIC_WS_CONNECTED] code=${response.code}")
                scope.launch {
                    _events.emit(CficWebSocketEvent.Connected)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                Log.d(TAG, "[CFIC_WS_MESSAGE] $text")
                scope.launch {
                    parseAndEmitMessage(text)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "[CFIC_WS_CLOSING] code=$code reason=$reason")
                webSocket.close(1000, null)
                scope.launch {
                    _events.emit(CficWebSocketEvent.Disconnected(reason))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "[CFIC_WS_CLOSED] code=$code reason=$reason")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "[CFIC_WS_FAILURE] error=${t.message} code=${response?.code}", t)
                scope.launch {
                    _events.emit(CficWebSocketEvent.Error(t.message ?: "WebSocket connection failed"))
                }
            }
        })
    }

    fun sendStartMessage(
        mode: String,
        sessionId: String,
        config: CficAudioConfig = CficAudioConfig()
    ): Boolean {
        val message = CficStartMessage(
            type = "start",
            mode = mode,
            sessionId = sessionId,
            config = config
        )
        val adapter = moshi.adapter(CficStartMessage::class.java)
        val json = adapter.toJson(message)
        Log.d(TAG, "[CFIC_SEND_START] mode=$mode sessionId=$sessionId json=$json")
        return webSocket?.send(json) ?: false
    }

    fun sendAudioFrame(audioPcmBytes: ByteArray): Boolean {
        if (audioPcmBytes.isEmpty()) return false
        val byteString = audioPcmBytes.toByteString()
        val sent = webSocket?.send(byteString) ?: false
        if (sent) {
            RealtimeMonitor.update { current -> current.copy(
                audioPipelineMetrics = current.audioPipelineMetrics.copy(
                    binaryAudioFramesSent = current.audioPipelineMetrics.binaryAudioFramesSent + 1,
                    binaryAudioBytesSent = current.audioPipelineMetrics.binaryAudioBytesSent + audioPcmBytes.size
                )
            ) }
        }
        return sent
    }

    fun sendEndMessage(sessionId: String): Boolean {
        val message = CficEndMessage(
            type = "end",
            sessionId = sessionId
        )
        val adapter = moshi.adapter(CficEndMessage::class.java)
        val json = adapter.toJson(message)
        Log.d(TAG, "[CFIC_SEND_END] sessionId=$sessionId json=$json")
        return webSocket?.send(json) ?: false
    }

    fun parseAndEmitMessage(text: String) {
        try {
            val jsonObject = JSONObject(text)
            val type = jsonObject.optString("type", "")
            val status = jsonObject.optString("status", "")
            val sessionId = jsonObject.optString("session_id", "")

            if (type == "session_started" || status == "session_started" || status == "started" || status == "ready") {
                scope.launch {
                    _events.emit(CficWebSocketEvent.SessionStarted(sessionId.ifEmpty { "session" }))
                }
                return
            }

            if (type == "prediction" || type == "window_received") {
                val predictionAdapter = moshi.adapter(CficPredictionEvent::class.java)
                val pred = predictionAdapter.fromJson(text)
                if (pred != null) {
                    scope.launch {
                        _events.emit(CficWebSocketEvent.IncrementalPrediction(pred))
                    }
                }
                return
            }

            if (type == "progress" || status == "processing" || status == "analyzing") {
                val msg = jsonObject.optString("message", "Processing audio stream...")
                scope.launch {
                    _events.emit(CficWebSocketEvent.Progress(sessionId, msg))
                }
                return
            }

            if (type == "error" || status == "error" || status == "failed") {
                val errMsg = jsonObject.optString("error", jsonObject.optString("message", "Audio analysis failed"))
                scope.launch {
                    _events.emit(CficWebSocketEvent.Error(errMsg))
                }
                return
            }

            // Parse full server response object (final_result, analysis_result, etc.)
            val adapter = moshi.adapter(CficServerResponse::class.java)
            val response = adapter.fromJson(text)

            if (response != null) {
                val df = response.getEffectiveDeepfakeResult()
                val risk = response.getEffectiveRiskResult()

                val isPartialSuccess = response.status == "partial_success" ||
                        (df?.error != null && risk != null && risk.error == null) ||
                        (risk?.error != null && df != null && df.error == null)

                scope.launch {
                    if (isPartialSuccess) {
                        val failedPart = if (df?.error != null) {
                            "Deepfake Detection error: ${df.error}"
                        } else {
                            "Risk Assessment error: ${risk?.error}"
                        }
                        _events.emit(CficWebSocketEvent.PartialSuccess(response, failedPart))
                    } else {
                        _events.emit(CficWebSocketEvent.AnalysisComplete(response))
                    }
                }
            } else {
                scope.launch {
                    _events.emit(CficWebSocketEvent.Error("Failed to parse server response"))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing WebSocket text message", e)
            scope.launch {
                _events.emit(CficWebSocketEvent.Error("Response parsing error: ${e.message}"))
            }
        }
    }

    fun disconnect() {
        webSocket?.close(1000, "User closed session")
        webSocket = null
    }
}
