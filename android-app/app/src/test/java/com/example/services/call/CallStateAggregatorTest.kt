package com.example.services.call

import android.telephony.TelephonyManager
import org.junit.Assert.assertEquals
import org.junit.Test

class CallStateAggregatorTest {
    @Test
    fun `idle transition from one subscription does not end other active call`() {
        val states = CallStateAggregator()
        states.update(1, TelephonyManager.CALL_STATE_OFFHOOK)
        states.update(2, TelephonyManager.CALL_STATE_IDLE)

        assertEquals(TelephonyManager.CALL_STATE_OFFHOOK, states.aggregate())
        assertEquals(TelephonyManager.CALL_STATE_IDLE, states.update(1, TelephonyManager.CALL_STATE_IDLE))
    }

    @Test
    fun `ringing remains visible until every subscription is idle`() {
        val states = CallStateAggregator()
        states.update(1, TelephonyManager.CALL_STATE_IDLE)
        assertEquals(TelephonyManager.CALL_STATE_RINGING, states.update(2, TelephonyManager.CALL_STATE_RINGING))
        assertEquals(TelephonyManager.CALL_STATE_IDLE, states.update(2, TelephonyManager.CALL_STATE_IDLE))
    }
}
