package com.example.services.audio

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

class CficLiveAudioRecorder(
    private val context: Context,
    val sampleRate: Int = 16000,
    val channelConfig: Int = AudioFormat.CHANNEL_IN_MONO,
    val audioEncoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    val chunkDurationMs: Int = 2000
) {
    companion object {
        private const val TAG = "CficLiveAudioRecorder"
    }

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _amplitudeLevel = MutableStateFlow(0f)
    val amplitudeLevel: StateFlow<Float> = _amplitudeLevel.asStateFlow()

    fun hasRecordPermission(): Boolean {
        return context.checkSelfPermission(
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun startRecording(
        onChunkCaptured: (ByteArray) -> Unit,
        onError: (String) -> Unit
    ) {
        if (_isRecording.value) {
            Log.w(TAG, "Recording already in progress")
            return
        }

        if (!hasRecordPermission()) {
            onError("RECORD_AUDIO permission not granted")
            return
        }

        val minBufferSize = AudioRecord.getMinBufferSize(
            sampleRate,
            channelConfig,
            audioEncoding
        )

        if (minBufferSize == AudioRecord.ERROR || minBufferSize == AudioRecord.ERROR_BAD_VALUE) {
            onError("Failed to determine minimum audio buffer size")
            return
        }

        // 1 second of 16kHz 16-bit mono PCM is 16000 samples * 2 bytes = 32000 bytes
        val bytesPerSecond = sampleRate * 2 // mono 16-bit
        val targetChunkSizeBytes = (bytesPerSecond * (chunkDurationMs / 1000.0)).toInt()
        val internalBufferSize = maxOf(minBufferSize * 2, targetChunkSizeBytes * 2)

        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                channelConfig,
                audioEncoding,
                internalBufferSize
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord?.release()
                audioRecord = null
                onError("AudioRecord failed to initialize")
                return
            }

            audioRecord?.startRecording()
            _isRecording.value = true
            Log.d(TAG, "AudioRecord started: sampleRate=$sampleRate chunkSizeBytes=$targetChunkSizeBytes")

            recordingJob = scope.launch {
                val readBuffer = ByteArray(4096)
                val chunkBuffer = ByteArray(targetChunkSizeBytes)
                var chunkOffset = 0

                while (isActive && _isRecording.value) {
                    val record = audioRecord ?: break
                    val bytesRead = record.read(readBuffer, 0, readBuffer.size)

                    if (bytesRead > 0) {
                        // Calculate RMS amplitude for UI feedback
                        val rms = calculateRms(readBuffer, bytesRead)
                        _amplitudeLevel.value = (rms / 32767f).coerceIn(0f, 1f)

                        // Accumulate chunk
                        var remaining = bytesRead
                        var srcOffset = 0

                        while (remaining > 0) {
                            val spaceInChunk = targetChunkSizeBytes - chunkOffset
                            val toCopy = minOf(remaining, spaceInChunk)

                            System.arraycopy(readBuffer, srcOffset, chunkBuffer, chunkOffset, toCopy)
                            chunkOffset += toCopy
                            srcOffset += toCopy
                            remaining -= toCopy

                            if (chunkOffset >= targetChunkSizeBytes) {
                                // Full chunk ready, emit copy
                                val chunkCopy = chunkBuffer.copyOf()
                                onChunkCaptured(chunkCopy)
                                chunkOffset = 0
                            }
                        }
                    } else if (bytesRead < 0) {
                        Log.e(TAG, "AudioRecord read error: $bytesRead")
                        withContext(Dispatchers.Main) {
                            onError("Microphone read error: $bytesRead")
                        }
                        break
                    }
                }

                // If recording stops with leftover audio samples, flush remainder
                if (chunkOffset > 0) {
                    val remainder = chunkBuffer.copyOf(chunkOffset)
                    onChunkCaptured(remainder)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error starting AudioRecord", e)
            _isRecording.value = false
            onError("Microphone recording error: ${e.message}")
        }
    }

    fun stopRecording() {
        if (!_isRecording.value) return
        Log.d(TAG, "Stopping AudioRecord")
        _isRecording.value = false
        _amplitudeLevel.value = 0f

        try {
            recordingJob?.cancel()
            recordingJob = null

            audioRecord?.apply {
                if (recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    stop()
                }
                release()
            }
            audioRecord = null
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping AudioRecord", e)
        }
    }

    private fun calculateRms(buffer: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        var sum = 0.0
        val shortsCount = length / 2
        val shortBuffer = ByteBuffer.wrap(buffer, 0, length).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        
        for (i in 0 until shortsCount) {
            val sample = shortBuffer.get(i).toDouble()
            sum += sample * sample
        }
        val mean = sum / shortsCount
        return sqrt(mean).toFloat()
    }
}
