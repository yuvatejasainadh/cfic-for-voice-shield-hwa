package com.example.services.call

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmStreamFrameDeduplicatorTest {
    @Test
    fun `overlapping rolling windows yield each PCM byte once and in order`() {
        val slicer = PcmStreamFrameDeduplicator()
        val source = ByteArray(240_000) { (it % 127).toByte() }
        val firstData = source.copyOfRange(0, 80_000)
        val secondData = source.copyOfRange(0, 160_000)
        val thirdData = source.copyOfRange(80_000, 240_000)
        val first = RealtimeAudioWindowManager.Window(1, firstData, 0L, 2500L)
        val second = RealtimeAudioWindowManager.Window(2, secondData, 0L, 5000L)
        val third = RealtimeAudioWindowManager.Window(3, thirdData, 2500L, 5000L)

        val firstFrame = slicer.takeNewPcm(first)!!
        assertArrayEquals(firstData, firstFrame)
        slicer.commit(first, firstFrame)

        val secondFrame = slicer.takeNewPcm(second)!!
        assertArrayEquals(secondData.copyOfRange(80_000, 160_000), secondFrame)
        slicer.commit(second, secondFrame)

        val thirdFrame = slicer.takeNewPcm(third)!!
        assertArrayEquals(thirdData.copyOfRange(80_000, 160_000), thirdFrame)
        slicer.commit(third, thirdFrame)
        assertNull(slicer.takeNewPcm(third))
        assertEquals(240_000, firstFrame.size + secondFrame.size + thirdFrame.size)
        assertArrayEquals(source, firstFrame + secondFrame + thirdFrame)
    }

    @Test
    fun `failed frame remains available for retry and reset starts a new stream`() {
        val slicer = PcmStreamFrameDeduplicator()
        val pcm = ByteArray(80_000) { it.toByte() }
        val window = RealtimeAudioWindowManager.Window(1, pcm, 0L, 2500L)
        assertArrayEquals(pcm, slicer.takeNewPcm(window))
        val retry = slicer.takeNewPcm(window)!!
        assertArrayEquals(pcm, retry)
        slicer.commit(window, retry)
        assertNull(slicer.takeNewPcm(window))
        slicer.reset()
        assertArrayEquals(pcm, slicer.takeNewPcm(window))
    }
}
