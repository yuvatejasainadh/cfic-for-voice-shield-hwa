package com.example.services.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log
import com.example.services.call.CallLifecycleManager

class CallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == TelephonyManager.ACTION_PHONE_STATE_CHANGED) {
            // Register TelephonyManager callback dynamically for persistent IPC callbacks
            CallLifecycleManager.registerTelephonyListener(context)

            val stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
            Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] raw_state=$stateStr (BroadcastReceiver)")
            Log.d("VoiceShield", "[VS-CALL] [CALL-LIFECYCLE] Broadcast received: PHONE_STATE_CHANGED state=$stateStr")

            val state = when (stateStr) {
                TelephonyManager.EXTRA_STATE_RINGING -> TelephonyManager.CALL_STATE_RINGING
                TelephonyManager.EXTRA_STATE_OFFHOOK -> TelephonyManager.CALL_STATE_OFFHOOK
                TelephonyManager.CALL_STATE_IDLE.toString(), TelephonyManager.EXTRA_STATE_IDLE -> TelephonyManager.CALL_STATE_IDLE
                else -> TelephonyManager.CALL_STATE_IDLE
            }

            CallLifecycleManager.handlePhoneStateChange(context, state, null)
        }
    }
}
