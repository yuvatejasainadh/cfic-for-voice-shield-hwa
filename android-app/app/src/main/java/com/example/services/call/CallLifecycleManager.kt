package com.example.services.call

import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.local.VoiceShieldDatabase
import com.example.data.local.entities.CallSessionEntity
import com.example.data.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

object CallLifecycleManager {

    private const val TAG = "VoiceShield"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile
    private var activeSessionId: String? = null
    @Volatile
    private var activeSessionStartMs: Long = 0L
    @Volatile
    private var isCallInProgress: Boolean = false
    @Volatile
    private var lastState: Int = TelephonyManager.CALL_STATE_IDLE
    @Volatile
    private var lastStateChangeTimestamp: Long = 0L

    @Volatile
    private var isListenerRegistered: Boolean = false

    private val _callEndEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val callEndEvents: SharedFlow<String> = _callEndEvents.asSharedFlow()
    private val subscriptionCallStates = CallStateAggregator()
    private val retainedTelephonyCallbacks = mutableListOf<TelephonyCallback>()
    private val retainedPhoneStateListeners = mutableListOf<PhoneStateListener>()

    fun getLastState(): Int = lastState
    fun getLastStateTimestamp(): Long = lastStateChangeTimestamp
    fun getActiveSessionId(): String? = activeSessionId
    fun isCallActive(): Boolean = isCallInProgress

    @Synchronized
    fun registerTelephonyListener(context: Context) {
        if (isListenerRegistered) return
        val appContext = context.applicationContext
        val telephonyManager = appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return

        try {
            val subscriptionIds = try {
                val subscriptionManager = appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                subscriptionManager?.activeSubscriptionInfoList.orEmpty().map { it.subscriptionId }.distinct()
            } catch (_: SecurityException) {
                emptyList()
            }

            if (subscriptionIds.isNotEmpty()) {
                subscriptionIds.forEach { subscriptionId ->
                    subscriptionCallStates.update(subscriptionId, TelephonyManager.CALL_STATE_IDLE)
                    val subscriptionTelephony = telephonyManager.createForSubscriptionId(subscriptionId)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                            override fun onCallStateChanged(state: Int) {
                                logRawState(state)
                                handleSubscriptionStateChange(appContext, subscriptionId, state)
                            }
                        }
                        subscriptionTelephony.registerTelephonyCallback(ContextCompat.getMainExecutor(appContext), callback)
                        retainedTelephonyCallbacks += callback
                    } else {
                        @Suppress("DEPRECATION")
                        val listener = object : PhoneStateListener() {
                            @Deprecated("Deprecated in Java")
                            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                                logRawState(state)
                                handleSubscriptionStateChange(appContext, subscriptionId, state)
                            }
                        }
                        @Suppress("DEPRECATION")
                        subscriptionTelephony.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                        retainedPhoneStateListeners += listener
                    }
                }
                isListenerRegistered = true
                Log.d(TAG, "[VS-CALL] subscription_state_listeners_registered count=${subscriptionIds.size}")
                return
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val executor = ContextCompat.getMainExecutor(appContext)
                val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        val stateStr = stateToString(state)
                        Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] raw_state=$stateStr")
                        Log.d(TAG, "[VS-CALL] [CALL-LIFECYCLE] raw_state=$stateStr")
                        handlePhoneStateChange(appContext, state)
                    }
                }
                telephonyManager.registerTelephonyCallback(executor, callback)
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        val stateStr = stateToString(state)
                        Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] raw_state=$stateStr")
                        Log.d(TAG, "[VS-CALL] [CALL-LIFECYCLE] raw_state=$stateStr")
                        handlePhoneStateChange(appContext, state, phoneNumber)
                    }
                }
                @Suppress("DEPRECATION")
                telephonyManager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            }
            isListenerRegistered = true
            Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] callback_registered")
            Log.d(TAG, "[VS-CALL] [CALL-LIFECYCLE] callback_registered")
        } catch (e: Exception) {
            Log.e("VOICE_REALTIME", "[CALL-LIFECYCLE] Failed to register telephony callback: ${e.message}")
        }
    }

    private fun logRawState(state: Int) {
        val stateStr = stateToString(state)
        Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] raw_state=$stateStr")
        Log.d(TAG, "[VS-CALL] [CALL-LIFECYCLE] raw_state=$stateStr")
    }

    @Synchronized
    private fun handleSubscriptionStateChange(context: Context, subscriptionId: Int, state: Int) {
        val aggregateState = subscriptionCallStates.update(subscriptionId, state)
        Log.d(TAG, "[VS-CALL] subscription=$subscriptionId state=${stateToString(state)} aggregate=${stateToString(aggregateState)}")
        handlePhoneStateChange(context, aggregateState)
    }

    private fun stateToString(state: Int): String {
        return when (state) {
            TelephonyManager.CALL_STATE_RINGING -> "RINGING"
            TelephonyManager.CALL_STATE_OFFHOOK -> "OFFHOOK"
            TelephonyManager.CALL_STATE_IDLE -> "IDLE"
            else -> "UNKNOWN($state)"
        }
    }

    @Synchronized
    fun handlePhoneStateChange(context: Context, state: Int, incomingNumber: String? = null) {
        val now = System.currentTimeMillis()
        val timeSinceLastChange = now - lastStateChangeTimestamp
        val prevStateStr = stateToString(lastState)
        val newStateStr = stateToString(state)

        // Deduplicate identical state events received within 1000ms
        if (state == lastState && timeSinceLastChange < 1000) {
            Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] DEDUPLICATED identical state=$newStateStr elapsed=${timeSinceLastChange}ms")
            return
        }

        Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] state_transition prev=$prevStateStr new=$newStateStr elapsed=${timeSinceLastChange}ms")
        Log.d(TAG, "[VS-CALL] [CALL-LIFECYCLE] state_transition prev=$prevStateStr new=$newStateStr elapsed=${timeSinceLastChange}ms")
        
        val prevState = lastState
        lastStateChangeTimestamp = now
        val appContext = context.applicationContext

        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                Log.d(TAG, "[VS-CALL] event=RINGING")
                lastState = TelephonyManager.CALL_STATE_RINGING
            }

            TelephonyManager.CALL_STATE_OFFHOOK -> {
                val wasRinging = (prevState == TelephonyManager.CALL_STATE_RINGING)
                val direction = if (wasRinging) CallDirection.INCOMING else CallDirection.OUTGOING
                lastState = TelephonyManager.CALL_STATE_OFFHOOK

                if (!isCallInProgress) {
                    val sessionId = UUID.randomUUID().toString()
                    activeSessionId = sessionId
                    activeSessionStartMs = now
                    isCallInProgress = true

                    Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] call_started session=$sessionId direction=$direction")
                    Log.d(TAG, "[VS-CALL] [CALL-LIFECYCLE] call_started session=$sessionId direction=$direction")

                    RealtimeMonitor.update { it.copy(
                        callState = "OFFHOOK",
                        lifecycleState = "ACTIVE",
                        callId = sessionId,
                        sessionId = sessionId,
                        callStartTime = now,
                        lastStateChangeTimestamp = now,
                        lastStateEvent = "CALL_STATE_OFFHOOK",
                        callEndDetected = false
                    ) }

                    // Persist immediately in Room database before launching service
                    scope.launch {
                        try {
                            val db = VoiceShieldDatabase.getInstance(appContext)
                            val entity = CallSessionEntity(
                                sessionId = sessionId,
                                startTimestamp = now,
                                direction = direction.name,
                                state = "ACTIVE",
                                createdAt = now,
                                updatedAt = now
                            )
                            db.callSessionDao().insertSession(entity)
                            Log.d(TAG, "[VS-ROOM] result=SAVED session=$sessionId")
                        } catch (e: Exception) {
                            Log.e(TAG, "[VS-ROOM] Failed to persist active session: ${e.message}", e)
                        }

                        // Start Realtime Analysis Service if enabled
                        val settings = SettingsRepository(appContext)
                        if (settings.isAutoAnalyzeEnabled()) {
                            startRealtimeAnalysis(appContext, sessionId)
                        }
                    }
                }
            }

            TelephonyManager.CALL_STATE_IDLE -> {
                // IGNORE extremely fast IDLE transitions after OFFHOOK (stale system events < 500ms)
                if (prevState == TelephonyManager.CALL_STATE_OFFHOOK && timeSinceLastChange < 500) {
                    Log.w("VOICE_REALTIME", "[CALL-LIFECYCLE] IGNORING STALE IDLE (received only ${timeSinceLastChange}ms after OFFHOOK)")
                    return
                }

                lastState = TelephonyManager.CALL_STATE_IDLE

                if (isCallInProgress && activeSessionId != null) {
                    val currentSessionId = activeSessionId!!
                    val startMs = activeSessionStartMs
                    val durationSec = ((now - startMs) / 1000L).toInt().coerceAtLeast(1)

                    Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] call_end_detected session=$currentSessionId duration=${durationSec}s")
                    Log.d(TAG, "[VS-CALL] [CALL-LIFECYCLE] call_end_detected session=$currentSessionId end=$now duration=$durationSec")

                    isCallInProgress = false
                    activeSessionId = null
                    activeSessionStartMs = 0L

                    RealtimeMonitor.update { it.copy(
                        callState = "IDLE",
                        lifecycleState = "ENDING",
                        lastStateChangeTimestamp = now,
                        lastStateEvent = "CALL_STATE_IDLE",
                        callEndDetected = true,
                        callEndDetectionSource = "TelephonyManager",
                        callEndTimestamp = now
                    ) }

                    scope.launch {
                        _callEndEvents.emit(currentSessionId)
                    }

                    // Update session in Room
                    scope.launch {
                        try {
                            val db = VoiceShieldDatabase.getInstance(appContext)
                            val sessionDao = db.callSessionDao()
                            val existing = sessionDao.getSessionById(currentSessionId)
                            val updatedEntity = (existing ?: CallSessionEntity(
                                sessionId = currentSessionId,
                                startTimestamp = startMs,
                                direction = CallDirection.UNKNOWN.name,
                                state = "ACTIVE"
                            )).copy(
                                endTimestamp = now,
                                durationSeconds = durationSec,
                                state = "ENDING",
                                updatedAt = now
                            )
                            sessionDao.insertSession(updatedEntity)
                        } catch (e: Exception) {
                            Log.e(TAG, "[VS-CALL] Error finalizing session in Room: ${e.message}", e)
                        }
                    }
                } else if (prevState != TelephonyManager.CALL_STATE_RINGING) {
                    // Check if there is an unfinalized ACTIVE session in Room (e.g. process died during call)
                    scope.launch {
                        try {
                            val db = VoiceShieldDatabase.getInstance(appContext)
                            val sessionDao = db.callSessionDao()
                            val lastActive = sessionDao.getLastActiveSession()
                            if (lastActive != null && (now - lastActive.startTimestamp) < 7200_000L) {
                                val durationSec = ((now - lastActive.startTimestamp) / 1000L).toInt().coerceAtLeast(1)
                                val finalized = lastActive.copy(
                                    endTimestamp = now,
                                    durationSeconds = durationSec,
                                    state = "ENDING",
                                    updatedAt = now
                                )
                                sessionDao.updateSession(finalized)
                                Log.d(TAG, "[VS-CALL] Recovered unfinalized session ${lastActive.sessionId} from Room end=$now")
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "[VS-CALL] Error recovering active session: ${e.message}", e)
                        }
                    }
                }
            }
        }
    }

    private fun startRealtimeAnalysis(context: Context, sessionId: String) {
        Log.d("VOICE_REALTIME", "[SERVICE] start_requested session=$sessionId")
        val intent = Intent(context, RealtimeCallAnalysisService::class.java).apply {
            putExtra(RealtimeCallAnalysisService.EXTRA_SESSION_ID, sessionId)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            Log.d(TAG, "[VS-SERVICE] session=$sessionId state=STARTING")
        } catch (e: Exception) {
            Log.e("VOICE_REALTIME", "[SERVICE] START_FAILED error=${e.message}")
            Log.e(TAG, "[VS-SERVICE] Failed to start analysis service: ${e.message}")
        }
    }
}
