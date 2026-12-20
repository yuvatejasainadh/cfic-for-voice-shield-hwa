package com.example.services.call

class RealtimeAudioWindowManager(
    val sampleRate: Int = 16000,
    val bitsPerSample: Int = 16,
    val channels: Int = 1
) {
    companion object {
        const val INITIAL_STEP_MS = 2000L
        const val MAX_WINDOW_MS = 2000L
        const val ROLLING_STEP_MS = 2000L
        const val MIN_WINDOW_MS = 500L
    }

    private val bytesPerSecond = sampleRate * (bitsPerSample / 8) * channels
    private var pcmBuffer = ByteArray(0)
    private var sequenceNumber = 1
    
    // Offset of the start of pcmBuffer relative to call start
    private var bufferStartTimeMs = 0L
    
    // The end time of the last window emitted
    private var lastWindowEndTimeMs = 0L

    @Synchronized
    fun appendPcm(data: ByteArray): List<Window> {
        pcmBuffer += data
        val windows = mutableListOf<Window>()

        while (true) {
            val bufferDurationMs = (pcmBuffer.size * 1000L / bytesPerSecond)
            val currentAbsoluteEndTimeMs = bufferStartTimeMs + bufferDurationMs
            
            // Determine the next target end time
            val nextTargetEndTimeMs = if (lastWindowEndTimeMs < MAX_WINDOW_MS) {
                lastWindowEndTimeMs + INITIAL_STEP_MS
            } else {
                lastWindowEndTimeMs + ROLLING_STEP_MS
            }

            if (currentAbsoluteEndTimeMs >= nextTargetEndTimeMs) {
                // Determine window start
                val windowDurationMs = nextTargetEndTimeMs.coerceAtMost(MAX_WINDOW_MS)
                val windowStartMs = (nextTargetEndTimeMs - windowDurationMs)
                
                // Extract data
                val relativeStart = (windowStartMs - bufferStartTimeMs).toInt()
                val relativeEnd = (nextTargetEndTimeMs - bufferStartTimeMs).toInt()
                
                val startBytes = (relativeStart.toLong() * bytesPerSecond / 1000).toInt()
                val endBytes = (relativeEnd.toLong() * bytesPerSecond / 1000).toInt()

                if (startBytes >= 0 && endBytes <= pcmBuffer.size) {
                    val windowData = pcmBuffer.copyOfRange(startBytes, endBytes)
                    val win = Window(
                        sequenceNumber = sequenceNumber++,
                        data = windowData,
                        startTimeMs = windowStartMs,
                        durationMs = (endBytes - startBytes) * 1000L / bytesPerSecond
                    )
                    windows.add(win)
                    lastWindowEndTimeMs = nextTargetEndTimeMs
                } else {
                    break
                }
            } else {
                break
            }
        }
        
        // Maintenance: discard data that will never be used again.
        // We need data from (currentAbsoluteEndTimeMs - MAX_WINDOW_MS) to support 
        // a 5s window ending at NOW in flushRemainder.
        // Also need to account for the next scheduled window which starts at
        // (lastWindowEndTimeMs + ROLLING_STEP_MS - MAX_WINDOW_MS)
        val bufferDurationMs = (pcmBuffer.size * 1000L / bytesPerSecond)
        val currentAbsoluteEndTimeMs = bufferStartTimeMs + bufferDurationMs
        val nextScheduledWindowStartMs = (lastWindowEndTimeMs + ROLLING_STEP_MS - MAX_WINDOW_MS).coerceAtLeast(0)
        val flushRequiredStartMs = (currentAbsoluteEndTimeMs - MAX_WINDOW_MS).coerceAtLeast(0)
        
        val keepFromMs = nextScheduledWindowStartMs.coerceAtMost(flushRequiredStartMs)
        
        if (keepFromMs > bufferStartTimeMs) {
            val discardBytes = ((keepFromMs - bufferStartTimeMs) * bytesPerSecond / 1000).toInt()
            if (discardBytes > 0 && discardBytes < pcmBuffer.size) {
                pcmBuffer = pcmBuffer.copyOfRange(discardBytes, pcmBuffer.size)
                bufferStartTimeMs = keepFromMs
            }
        }
        
        return windows
    }

    @Synchronized
    fun flushRemainder(): Window? {
        val bufferDurationMs = (pcmBuffer.size * 1000L / bytesPerSecond)
        val currentAbsoluteEndTimeMs = bufferStartTimeMs + bufferDurationMs
        
        // Only flush if it's past the last window we sent and meets minimum duration
        if (currentAbsoluteEndTimeMs <= lastWindowEndTimeMs) return null
        
        val durationMs = currentAbsoluteEndTimeMs - lastWindowEndTimeMs
        if (durationMs < MIN_WINDOW_MS) return null

        // Final window is a rolling window ending at current end, max 5s
        val windowDurationMs = bufferDurationMs.coerceAtMost(MAX_WINDOW_MS)
        val windowStartMs = (currentAbsoluteEndTimeMs - windowDurationMs).coerceAtLeast(0)
        
        val relativeStart = (windowStartMs - bufferStartTimeMs).toInt()
        val startBytes = (relativeStart.toLong() * bytesPerSecond / 1000).toInt()
        
        if (startBytes >= 0 && startBytes < pcmBuffer.size) {
            val windowData = pcmBuffer.copyOfRange(startBytes, pcmBuffer.size)
            return Window(
                sequenceNumber = sequenceNumber++,
                data = windowData,
                startTimeMs = windowStartMs,
                durationMs = (pcmBuffer.size - startBytes) * 1000L / bytesPerSecond
            )
        }
        
        return null
    }

    data class Window(
        val sequenceNumber: Int,
        val data: ByteArray,
        val startTimeMs: Long,
        val durationMs: Long
    )
}
