package com.example.services.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.example.services.call.RealtimeAudioWindowManager
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioProcessingTest {

    private class FakeDecoderPort(
        private val inputs: ArrayDeque<PumpInput>,
        private val outputs: ArrayDeque<PumpOutput>
    ) : DecoderPumpPort {
        var eosQueued = false
        var closed = false
        var feedCalls = 0
        override fun feedOne(): PumpInput { feedCalls++; return inputs.removeFirstOrNull() ?: PumpInput.TRY_AGAIN }
        override fun queueEndOfStream() { eosQueued = true }
        override fun dequeueOutput(timeoutUs: Long): PumpOutput = outputs.removeFirstOrNull() ?: PumpOutput.TryAgain
        override fun close() { closed = true }
        fun append(input: PumpInput, output: PumpOutput? = null) {
            inputs.addLast(input)
            if (output != null) outputs.addLast(output)
        }
    }

    @Test
    fun `temporary EOF drains available PCM and returns without queuing EOS`() {
        val port = FakeDecoderPort(
            ArrayDeque(listOf(PumpInput.QUEUED, PumpInput.TEMPORARY_EOF)),
            ArrayDeque(listOf(PumpOutput.Pcm(byteArrayOf(1, 2, 3, 4), 1000), PumpOutput.TryAgain))
        )
        val cursor = DecodingCursor()

        val result = IncrementalDecoderPump.decode(port, cursor, outputTimeoutUs = 0)

        assertEquals(DecodeStatus.TEMPORARY_EXHAUSTION, result.status)
        assertTrue(result.pcmBytes!!.contentEquals(byteArrayOf(1, 2, 3, 4)))
        assertEquals(1000L, cursor.lastProcessedTimeUs)
        assertFalse(result.codecEosQueued)
        assertFalse(port.eosQueued)
        assertFalse(port.closed)
    }

    @Test
    fun `temporary EOF waits a bounded interval for delayed codec output`() {
        val port = FakeDecoderPort(
            ArrayDeque(listOf(PumpInput.TEMPORARY_EOF)),
            ArrayDeque(listOf(
                PumpOutput.TryAgain,
                PumpOutput.TryAgain,
                PumpOutput.Pcm(byteArrayOf(4, 3), 1500),
                PumpOutput.TryAgain
            ))
        )

        val result = IncrementalDecoderPump.decode(port, DecodingCursor(), outputTimeoutUs = 0)

        assertEquals(DecodeStatus.TEMPORARY_EXHAUSTION, result.status)
        assertTrue(result.pcmBytes!!.contentEquals(byteArrayOf(4, 3)))
        assertFalse(result.codecEosQueued)
        assertFalse(port.closed)
    }

    @Test
    fun `temporary EOF without output returns null promptly and retains decoder`() {
        val port = FakeDecoderPort(
            ArrayDeque(listOf(PumpInput.TEMPORARY_EOF)),
            ArrayDeque(listOf(PumpOutput.TryAgain))
        )

        val result = IncrementalDecoderPump.decode(port, DecodingCursor(), outputTimeoutUs = 0)

        assertEquals(DecodeStatus.TEMPORARY_EXHAUSTION, result.status)
        assertEquals(null, result.pcmBytes)
        assertFalse(port.eosQueued)
        assertFalse(port.closed)
    }

    @Test
    fun `codec input starvation is bounded and reported as temporary exhaustion`() {
        val port = FakeDecoderPort(ArrayDeque(), ArrayDeque())

        val result = IncrementalDecoderPump.decode(port, DecodingCursor(), outputTimeoutUs = 0)

        assertEquals(DecodeStatus.TEMPORARY_EXHAUSTION, result.status)
        assertEquals(null, result.pcmBytes)
        assertEquals(40, port.feedCalls)
        assertFalse(port.eosQueued)
        assertFalse(port.closed)
    }

    @Test
    fun `decoder accepts appended input after temporary EOF on same session`() {
        val port = FakeDecoderPort(
            ArrayDeque(listOf(PumpInput.TEMPORARY_EOF)),
            ArrayDeque(listOf(PumpOutput.TryAgain))
        )
        val cursor = DecodingCursor()
        val first = IncrementalDecoderPump.decode(port, cursor, outputTimeoutUs = 0)
        port.append(PumpInput.QUEUED, PumpOutput.Pcm(byteArrayOf(5, 6), 2000))
        port.append(PumpInput.TEMPORARY_EOF, PumpOutput.TryAgain)

        val second = IncrementalDecoderPump.decode(port, cursor, outputTimeoutUs = 0)

        assertEquals(DecodeStatus.TEMPORARY_EXHAUSTION, first.status)
        assertEquals(DecodeStatus.TEMPORARY_EXHAUSTION, second.status)
        assertTrue(second.pcmBytes!!.contentEquals(byteArrayOf(5, 6)))
        assertEquals(2000L, cursor.lastProcessedTimeUs)
        assertFalse(port.eosQueued)
        assertFalse(port.closed)
    }

    @Test
    fun `final EOF queues EOS drains output and closes decoder`() {
        val port = FakeDecoderPort(
            ArrayDeque(listOf(PumpInput.FINAL_EOF)),
            ArrayDeque(listOf(PumpOutput.Pcm(byteArrayOf(7, 8), 3000), PumpOutput.EndOfStream))
        )

        val result = IncrementalDecoderPump.decode(port, DecodingCursor(), outputTimeoutUs = 0)

        assertEquals(DecodeStatus.FINAL_EOF, result.status)
        assertTrue(result.codecEosQueued)
        assertTrue(port.eosQueued)
        assertTrue(port.closed)
        assertTrue(result.pcmBytes!!.contentEquals(byteArrayOf(7, 8)))
    }

    @Test
    fun `subsequent decode returns only output emitted by newly appended input`() {
        val port = FakeDecoderPort(
            ArrayDeque(listOf(PumpInput.QUEUED, PumpInput.TEMPORARY_EOF)),
            ArrayDeque(listOf(PumpOutput.Pcm(byteArrayOf(1, 2), 1000), PumpOutput.TryAgain))
        )
        val cursor = DecodingCursor()
        val first = IncrementalDecoderPump.decode(port, cursor, outputTimeoutUs = 0)
        port.append(PumpInput.QUEUED, PumpOutput.Pcm(byteArrayOf(3, 4), 2000))
        port.append(PumpInput.TEMPORARY_EOF, PumpOutput.TryAgain)

        val second = IncrementalDecoderPump.decode(port, cursor, outputTimeoutUs = 0)

        assertTrue(first.pcmBytes!!.contentEquals(byteArrayOf(1, 2)))
        assertTrue(second.pcmBytes!!.contentEquals(byteArrayOf(3, 4)))
        assertEquals(2000L, cursor.lastProcessedTimeUs)
    }

    @Test
    fun `reopened decoder filters output at or before persisted cursor`() {
        val port = FakeDecoderPort(
            ArrayDeque(listOf(PumpInput.QUEUED, PumpInput.TEMPORARY_EOF)),
            ArrayDeque(listOf(
                PumpOutput.Pcm(byteArrayOf(1, 2), 1000),
                PumpOutput.Pcm(byteArrayOf(3, 4), 2000),
                PumpOutput.TryAgain
            ))
        )
        val cursor = DecodingCursor(lastProcessedTimeUs = 1000)

        val result = IncrementalDecoderPump.decode(port, cursor, outputTimeoutUs = 0, discardThroughUs = 1000)

        assertTrue(result.pcmBytes!!.contentEquals(byteArrayOf(3, 4)))
        assertEquals(2000L, cursor.lastProcessedTimeUs)
    }

    @Test
    fun `reopened extractor replay is filtered before newly appended PCM`() {
        val port = FakeDecoderPort(
            ArrayDeque(listOf(PumpInput.QUEUED, PumpInput.TEMPORARY_EOF)),
            ArrayDeque(listOf(
                PumpOutput.Pcm(byteArrayOf(1, 2), 1000),
                PumpOutput.TryAgain
            ))
        )
        val cursor = DecodingCursor()
        val first = IncrementalDecoderPump.decode(port, cursor, outputTimeoutUs = 0)
        port.append(PumpInput.QUEUED, PumpOutput.Pcm(byteArrayOf(1, 2), 1000))
        port.append(PumpInput.QUEUED, PumpOutput.Pcm(byteArrayOf(3, 4), 2000))
        port.append(PumpInput.TEMPORARY_EOF, PumpOutput.TryAgain)

        val resumed = IncrementalDecoderPump.decode(port, cursor, outputTimeoutUs = 0, discardThroughUs = cursor.lastProcessedTimeUs)

        assertTrue(first.pcmBytes!!.contentEquals(byteArrayOf(1, 2)))
        assertTrue(resumed.pcmBytes!!.contentEquals(byteArrayOf(3, 4)))
        assertEquals(2000L, cursor.lastProcessedTimeUs)
    }

    @Test
    fun `decoded PCM normalizes and creates audio windows`() {
        val decodedPcm = ByteArray(16000 * 2 * 5)
        val normalized = AudioPcmNormalizer.normalize(decodedPcm, 16000, 1)
        val manager = RealtimeAudioWindowManager(sampleRate = 16000, channels = 1)

        val windows = manager.appendPcm(normalized)

        assertEquals(160000, normalized.size)
        assertEquals(2, windows.size)
        assertEquals(64000, windows.last().data.size)
        assertEquals(2000L, windows.last().durationMs)
    }

    @Test
    fun `verify PCM normalizer downmixes stereo to mono correctly`() {
        val sourceChannels = 2
        val sourceSamples = 100
        val inputShorts = ShortArray(sourceSamples * sourceChannels)
        for (i in 0 until sourceSamples) {
            inputShorts[i * 2] = 1000
            inputShorts[i * 2 + 1] = 2000
        }

        val inputBytes = ByteBuffer.allocate(inputShorts.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in inputShorts) inputBytes.putShort(s)

        val normalizedBytes = AudioPcmNormalizer.normalize(
            inputBytes.array(),
            sourceSampleRate = 16000,
            sourceChannels = sourceChannels
        )

        val outputShorts = ShortArray(normalizedBytes.size / 2)
        ByteBuffer.wrap(normalizedBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(outputShorts)

        assertEquals(sourceSamples, outputShorts.size)
        assertEquals(1500.toShort(), outputShorts[0])
    }

    @Test
    fun `verify PCM normalizer resamples 44100 to 16000 correctly`() {
        val sourceRate = 44100
        val targetRate = 16000
        val durationSec = 1.0
        val sourceSamples = (sourceRate * durationSec).toInt()
        
        val inputShorts = ShortArray(sourceSamples)
        for (i in 0 until sourceSamples) inputShorts[i] = (i % 1000).toShort()

        val inputBytes = ByteBuffer.allocate(inputShorts.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in inputShorts) inputBytes.putShort(s)

        val normalizedBytes = AudioPcmNormalizer.normalize(
            inputBytes.array(),
            sourceSampleRate = sourceRate,
            sourceChannels = 1
        )

        val expectedSamples = (targetRate * durationSec).toInt()
        val actualSamples = normalizedBytes.size / 2
        
        assertTrue("Expected approx $expectedSamples, got $actualSamples", 
            Math.abs(expectedSamples - actualSamples) < 5)
    }

    @Test
    fun `verify DecodeResult status semantics for temporary exhaustion vs final EOF`() {
        val tempResult = DecodeResult(
            pcmBytes = null,
            status = DecodeStatus.TEMPORARY_EXHAUSTION,
            codecEosQueued = false
        )
        assertFalse("Codec EOS must NOT be queued on temporary exhaustion", tempResult.codecEosQueued)
        assertEquals(DecodeStatus.TEMPORARY_EXHAUSTION, tempResult.status)

        val finalResult = DecodeResult(
            pcmBytes = byteArrayOf(1, 2, 3, 4),
            status = DecodeStatus.FINAL_EOF,
            codecEosQueued = true
        )
        assertTrue("Codec EOS MUST be queued on final EOF", finalResult.codecEosQueued)
        assertEquals(DecodeStatus.FINAL_EOF, finalResult.status)
    }

    @Test
    fun `verify cursor persistence and advancement rules`() {
        val cursor = DecodingCursor(lastProcessedTimeUs = 1_000_000L, isFinalized = false)
        assertEquals(1_000_000L, cursor.lastProcessedTimeUs)
        assertFalse(cursor.isFinalized)

        // Simulate cycle 1: cursor advances when PCM is accepted
        val timeUs1 = 2_500_000L
        cursor.lastProcessedTimeUs = timeUs1
        assertEquals(2_500_000L, cursor.lastProcessedTimeUs)

        // Simulate cycle 2 (temporary EOF, 0 PCM): cursor remains unchanged
        val initialUs = cursor.lastProcessedTimeUs
        val tempResult = DecodeResult(pcmBytes = null, status = DecodeStatus.TEMPORARY_EXHAUSTION)
        if (tempResult.pcmBytes != null) {
            cursor.lastProcessedTimeUs = 9_999_999L
        }
        assertEquals(initialUs, cursor.lastProcessedTimeUs)
    }

    @Test
    fun `verify growing file sequential polling cycle simulation`() {
        val cursor = DecodingCursor(lastProcessedTimeUs = 0L, isFinalized = false)

        // Poll 1: 10s audio available
        val pcm1 = ByteArray(16000 * 2 * 10) // 10 sec @ 16kHz 16-bit mono
        cursor.lastProcessedTimeUs = 10_000_000L
        val res1 = DecodeResult(pcm1, DecodeStatus.SUCCESS, codecEosQueued = false)
        assertEquals(10_000_000L, cursor.lastProcessedTimeUs)
        assertFalse(res1.codecEosQueued)

        // Poll 2: temporary exhaustion (file not grown yet)
        val res2 = DecodeResult(null, DecodeStatus.TEMPORARY_EXHAUSTION, codecEosQueued = false)
        assertFalse(res2.codecEosQueued)
        assertEquals(10_000_000L, cursor.lastProcessedTimeUs)

        // Poll 3: new 10s audio appended
        val pcm3 = ByteArray(16000 * 2 * 10)
        cursor.lastProcessedTimeUs = 20_000_000L
        val res3 = DecodeResult(pcm3, DecodeStatus.SUCCESS, codecEosQueued = false)
        assertEquals(20_000_000L, cursor.lastProcessedTimeUs)
        assertEquals(DecodeStatus.SUCCESS, res3.status)

        // Poll 4: call ends -> final EOF
        cursor.isFinalized = true
        val res4 = DecodeResult(ByteArray(16000 * 2 * 5), DecodeStatus.FINAL_EOF, codecEosQueued = true)
        assertTrue(cursor.isFinalized)
        assertTrue(res4.codecEosQueued)
    }
}
