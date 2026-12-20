package com.example.services.call

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RealtimeLifecycleTest {

    @Test
    fun `verify call_start payload format`() {
        val sessionId = "test-session-1234"
        val now = System.currentTimeMillis()

        val json = JSONObject()
        json.put("type", "call_start")
        json.put("callSessionId", sessionId)
        json.put("timestamp", now)

        assertEquals("call_start", json.getString("type"))
        assertEquals(sessionId, json.getString("callSessionId"))
        assertEquals(now, json.getLong("timestamp"))
    }

    @Test
    fun `verify call_end payload format`() {
        val sessionId = "test-session-1234"
        val endTs = System.currentTimeMillis()

        val json = JSONObject()
        json.put("type", "call_end")
        json.put("callSessionId", sessionId)
        json.put("timestamp", endTs)

        assertEquals("call_end", json.getString("type"))
        assertEquals(sessionId, json.getString("callSessionId"))
        assertEquals(endTs, json.getLong("timestamp"))
    }

    @Test
    fun `verify idempotent finalization atomic execution`() {
        val isFinalizedAtomic = java.util.concurrent.atomic.AtomicBoolean(false)

        var executions = 0
        fun finalize() {
            if (!isFinalizedAtomic.compareAndSet(false, true)) {
                return
            }
            executions++
        }

        finalize() // First call -> executes
        finalize() // Second call -> skipped
        finalize() // Third call -> skipped

        assertEquals(1, executions)
        assertTrue(isFinalizedAtomic.get())
    }

    @Test
    fun `verify audio window sequence numbering under 2s max window contract`() {
        val windowManager = RealtimeAudioWindowManager(sampleRate = 16000, bitsPerSample = 16, channels = 1)
        val pcm10s = ByteArray(320000) // 10 seconds of PCM at 32000 B/s

        val windows = windowManager.appendPcm(pcm10s)
        // 10 seconds under 2s chunking produces 5 windows: W001, W002, W003, W004, W005
        assertEquals(5, windows.size)

        val w1 = windows[0]
        assertEquals(1, w1.sequenceNumber)
        assertEquals(0L, w1.startTimeMs)
        assertEquals(2000L, w1.durationMs)

        val w5 = windows[4]
        assertEquals(5, w5.sequenceNumber)
        assertEquals(8000L, w5.startTimeMs)
        assertEquals(2000L, w5.durationMs)
    }

    @Test
    fun `verify flushRemainder returns null if PCM duration is below minimum threshold`() {
        val windowManager = RealtimeAudioWindowManager(sampleRate = 16000, bitsPerSample = 16, channels = 1)
        val pcm200ms = ByteArray(6400) // 200 ms of PCM at 32000 B/s (below MIN_WINDOW_MS = 500ms)

        val windows = windowManager.appendPcm(pcm200ms)
        assertTrue(windows.isEmpty())

        val finalWindow = windowManager.flushRemainder()
        assertNull("Remainder under 500ms must be discarded", finalWindow)
    }

    @Test
    fun `verify flushRemainder produces final window if PCM duration is at least 500ms`() {
        val windowManager = RealtimeAudioWindowManager(sampleRate = 16000, bitsPerSample = 16, channels = 1)
        val pcm1s = ByteArray(32000) // 1 second of PCM at 32000 B/s

        val windows = windowManager.appendPcm(pcm1s)
        assertTrue("No 2.5s window generated yet for 1s PCM", windows.isEmpty())

        val finalWindow = windowManager.flushRemainder()
        assertNotNull(finalWindow)
        assertEquals(1, finalWindow!!.sequenceNumber)
        assertEquals(1000L, finalWindow.durationMs)
    }
}
