package com.example.services.call

/** Converts overlapping display windows into an ordered, non-overlapping PCM stream. */
class PcmStreamFrameDeduplicator(
    private val sampleRate: Int = 16_000,
    private val channels: Int = 1,
    private val bytesPerSample: Int = 2
) {
    private var sentThroughByte = 0L

    @Synchronized
    fun takeNewPcm(window: RealtimeAudioWindowManager.Window): ByteArray? {
        val bytesPerSecond = sampleRate.toLong() * channels * bytesPerSample
        val absoluteStart = window.startTimeMs * bytesPerSecond / 1000L
        val absoluteEnd = absoluteStart + window.data.size
        val firstNewByte = maxOf(absoluteStart, sentThroughByte)
        if (firstNewByte >= absoluteEnd) return null
        val offset = (firstNewByte - absoluteStart).toInt()
        // PCM16 samples must stay aligned when slicing.
        val alignedOffset = offset + (offset % bytesPerSample)
        if (alignedOffset >= window.data.size) return null
        val frame = window.data.copyOfRange(alignedOffset, window.data.size)
        return frame
    }

    @Synchronized
    fun commit(window: RealtimeAudioWindowManager.Window, frame: ByteArray) {
        val bytesPerSecond = sampleRate.toLong() * channels * bytesPerSample
        val absoluteStart = window.startTimeMs * bytesPerSecond / 1000L
        sentThroughByte = maxOf(sentThroughByte, absoluteStart + window.data.size)
    }

    @Synchronized
    fun reset() {
        sentThroughByte = 0L
    }
}
