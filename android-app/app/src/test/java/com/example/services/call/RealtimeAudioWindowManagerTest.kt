package com.example.services.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class RealtimeAudioWindowManagerTest {

    private val bytesPerSecond = 16000 * 2 // 32,000 bytes per second

    @Test
    fun `Test A - 2,0 seconds input produces W001 (0 to 2,0s)`() {
        val manager = RealtimeAudioWindowManager(sampleRate = 16000, channels = 1, bitsPerSample = 16)
        
        val pcm2s = ByteArray((2.0 * bytesPerSecond).toInt()) // 64,000 bytes
        val windows = manager.appendPcm(pcm2s)

        assertEquals(1, windows.size)
        val w1 = windows[0]
        assertEquals(1, w1.sequenceNumber)
        assertEquals(0L, w1.startTimeMs)
        assertEquals(2000L, w1.durationMs)
        assertEquals(64000, w1.data.size)
    }

    @Test
    fun `Test B - 4,0 seconds input produces W001 and W002`() {
        val manager = RealtimeAudioWindowManager(sampleRate = 16000, channels = 1, bitsPerSample = 16)
        
        // Step 1: append 2s
        val windows1 = manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt()))
        assertEquals(1, windows1.size)
        assertEquals(1, windows1[0].sequenceNumber)

        // Step 2: append another 2s (total 4s)
        val windows2 = manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt()))
        assertEquals(1, windows2.size)
        val w2 = windows2[0]
        assertEquals(2, w2.sequenceNumber)
        assertEquals(2000L, w2.startTimeMs)
        assertEquals(2000L, w2.durationMs)
        assertEquals(64000, w2.data.size)
    }

    @Test
    fun `Test C - 6,0 seconds input produces W003`() {
        val manager = RealtimeAudioWindowManager(sampleRate = 16000, channels = 1, bitsPerSample = 16)
        
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W001
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W002

        val windows3 = manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // 6.0s -> W003
        assertEquals(1, windows3.size)
        val w3 = windows3[0]
        assertEquals(3, w3.sequenceNumber)
        assertEquals(4000L, w3.startTimeMs)
        assertEquals(2000L, w3.durationMs)
        assertEquals(64000, w3.data.size)
    }

    @Test
    fun `Test D - 8,0 seconds input produces W004`() {
        val manager = RealtimeAudioWindowManager(sampleRate = 16000, channels = 1, bitsPerSample = 16)
        
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W001
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W002
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W003

        val windows4 = manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // 8.0s -> W004
        assertEquals(1, windows4.size)
        val w4 = windows4[0]
        assertEquals(4, w4.sequenceNumber)
        assertEquals(6000L, w4.startTimeMs)
        assertEquals(2000L, w4.durationMs)
        assertEquals(64000, w4.data.size)
    }

    @Test
    fun `Test E - 10,0 seconds input produces W005`() {
        val manager = RealtimeAudioWindowManager(sampleRate = 16000, channels = 1, bitsPerSample = 16)
        
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W001
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W002
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W003
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W004

        val windows5 = manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // 10.0s -> W005
        assertEquals(1, windows5.size)
        val w5 = windows5[0]
        assertEquals(5, w5.sequenceNumber)
        assertEquals(8000L, w5.startTimeMs)
        assertEquals(2000L, w5.durationMs)
        assertEquals(64000, w5.data.size)
    }

    @Test
    fun `Test F - Final partial window flush at 7,0 seconds`() {
        val manager = RealtimeAudioWindowManager(sampleRate = 16000, channels = 1, bitsPerSample = 16)
        
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W001 = 0-2.0s
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W002 = 2-4.0s
        manager.appendPcm(ByteArray((2.0 * bytesPerSecond).toInt())) // W003 = 4-6.0s

        // Append 1.0s remaining audio (total 7.0s)
        manager.appendPcm(ByteArray((1.0 * bytesPerSecond).toInt()))

        val finalWindow = manager.flushRemainder()
        assertNotNull(finalWindow)
        assertEquals(4, finalWindow!!.sequenceNumber)
        assertEquals(5000L, finalWindow.startTimeMs)
        assertEquals(2000L, finalWindow.durationMs)
        assertEquals(64000, finalWindow.data.size)
    }
}
