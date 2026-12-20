package com.example.data.remote

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundAudioProtocolSessionTest {
    @Test
    fun `start acknowledgement gates exact binary PCM and end final lifecycle`() {
        val session = BackgroundAudioProtocolSession()
        val frames = mutableListOf<ByteArray>()
        val wireTypes = mutableListOf<String>()
        session.onSocketOpen()

        assertFalse(session.sendAudio(byteArrayOf(9, 8)) { frames += it; true })
        assertTrue(session.sendStart { wireTypes += "start"; true })
        assertEquals(BackgroundAudioProtocolSession.State.START_SENT, session.state)
        assertFalse(session.sendAudio(byteArrayOf(9, 8)) { frames += it; true })

        session.onSessionStarted()
        val pcmWindow1 = byteArrayOf(0, 1, -1, 2)
        val pcmWindow2 = byteArrayOf(3, 4, 5, 6)
        assertTrue(session.sendAudio(pcmWindow1) { frames += it.copyOf(); wireTypes += "binary"; true })
        assertTrue(session.sendAudio(pcmWindow2) { frames += it.copyOf(); wireTypes += "binary"; true })
        assertArrayEquals(pcmWindow1, frames[0])
        assertArrayEquals(pcmWindow2, frames[1])
        assertEquals(listOf("start", "binary", "binary"), wireTypes)
        assertFalse(wireTypes.any { it == "audio_window" })

        assertTrue(session.sendEnd { wireTypes += "end"; true })
        assertEquals(BackgroundAudioProtocolSession.State.END_SENT, session.state)
        session.onFinalResult()
        assertEquals(BackgroundAudioProtocolSession.State.FINAL_RESULT, session.state)
        assertEquals("end", wireTypes.last())
    }

    @Test
    fun `connection failure and rejected enqueue do not falsely advance lifecycle`() {
        val session = BackgroundAudioProtocolSession()
        session.onSocketOpen()
        assertFalse(session.sendStart { false })
        assertEquals(BackgroundAudioProtocolSession.State.CONNECTED, session.state)
        assertTrue(session.sendStart { true })
        session.onSessionStarted()
        assertFalse(session.sendAudio(byteArrayOf(1, 2)) { false })
        assertEquals(BackgroundAudioProtocolSession.State.READY, session.state)
        session.onFailure()
        assertEquals(BackgroundAudioProtocolSession.State.FAILED, session.state)
        assertFalse(session.sendAudio(byteArrayOf(3)) { true })
        assertFalse(session.sendEnd { true })
    }

    @Test
    fun `final result is rejected until the end control was accepted`() {
        val session = BackgroundAudioProtocolSession()
        session.onSocketOpen()
        assertTrue(session.sendStart { true })
        session.onSessionStarted()

        assertFalse(session.onFinalResult())
        assertEquals(BackgroundAudioProtocolSession.State.READY, session.state)
        assertTrue(session.sendEnd { true })
        assertTrue(session.onFinalResult())
        assertEquals(BackgroundAudioProtocolSession.State.FINAL_RESULT, session.state)
    }

    @Test
    fun `final partial PCM payload uses the same binary frame path`() {
        val session = BackgroundAudioProtocolSession()
        val frames = mutableListOf<ByteArray>()
        session.onSocketOpen()
        assertTrue(session.sendStart { true })
        session.onSessionStarted()
        val finalPartial = byteArrayOf(10, 0, 11, 0)
        assertTrue(session.sendAudio(finalPartial) { frames += it.copyOf(); true })
        assertArrayEquals(finalPartial, frames.single())
    }

    @Test
    fun `outgoing PCM buffer capacity is one five second window`() {
        val session = BackgroundAudioProtocolSession()
        session.onSocketOpen()
        assertTrue(session.sendStart { true })
        session.onSessionStarted()
        var transmitted = false

        assertFalse(session.sendAudio(ByteArray(BackgroundAudioProtocolSession.MAX_AUDIO_FRAME_BYTES + 1)) {
            transmitted = true
            true
        })
        assertFalse(transmitted)
        assertEquals(BackgroundAudioProtocolSession.State.READY, session.state)
    }
}
