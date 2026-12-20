package com.example.services.call

/** Aggregates per-subscription telephony state so one idle SIM cannot end another SIM's call. */
internal class CallStateAggregator {
    private val states = mutableMapOf<Int, Int>()

    @Synchronized
    fun update(subscriptionId: Int, state: Int): Int {
        states[subscriptionId] = state
        return aggregate()
    }

    @Synchronized
    fun aggregate(): Int = when {
        states.values.any { it == android.telephony.TelephonyManager.CALL_STATE_OFFHOOK } -> android.telephony.TelephonyManager.CALL_STATE_OFFHOOK
        states.values.any { it == android.telephony.TelephonyManager.CALL_STATE_RINGING } -> android.telephony.TelephonyManager.CALL_STATE_RINGING
        else -> android.telephony.TelephonyManager.CALL_STATE_IDLE
    }
}
