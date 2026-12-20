package com.example.services.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.services.call.RealtimeMonitor
import java.io.ByteArrayOutputStream

enum class DecodeStatus {
    SUCCESS,
    TEMPORARY_EXHAUSTION,
    FINAL_EOF,
    NO_DATA,
    ERROR
}

data class DecodeResult(
    val pcmBytes: ByteArray?,
    val status: DecodeStatus,
    val codecEosQueued: Boolean = false,
    val errorMessage: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as DecodeResult

        if (pcmBytes != null) {
            if (other.pcmBytes == null) return false
            if (!pcmBytes.contentEquals(other.pcmBytes)) return false
        } else if (other.pcmBytes != null) return false
        if (status != other.status) return false
        if (codecEosQueued != other.codecEosQueued) return false
        if (errorMessage != other.errorMessage) return false

        return true
    }

    override fun hashCode(): Int {
        var result = pcmBytes?.contentHashCode() ?: 0
        result = 31 * result + status.hashCode()
        result = 31 * result + codecEosQueued.hashCode()
        result = 31 * result + (errorMessage?.hashCode() ?: 0)
        return result
    }
}

class DecodingCursor(
    var lastProcessedTimeUs: Long = 0,
    var isFinalized: Boolean = false
)

/** Testable boundary between extractor input and codec output. */
internal interface DecoderPumpPort {
    fun feedOne(): PumpInput
    fun queueEndOfStream()
    fun dequeueOutput(timeoutUs: Long): PumpOutput
    fun close()
}

internal enum class PumpInput { QUEUED, TRY_AGAIN, TEMPORARY_EOF, FINAL_EOF }
internal sealed interface PumpOutput {
    data object TryAgain : PumpOutput
    data object Progress : PumpOutput
    data object EndOfStream : PumpOutput
    data class Pcm(val bytes: ByteArray, val presentationTimeUs: Long, val endOfStream: Boolean = false) : PumpOutput
}

internal data class PumpResult(
    val pcmBytes: ByteArray?,
    val status: DecodeStatus,
    val codecEosQueued: Boolean,
    val discardThroughUs: Long?
)

/** Pumps available output and returns at temporary EOF without ending the codec. */
internal object IncrementalDecoderPump {
    fun decode(
        port: DecoderPumpPort,
        cursor: DecodingCursor,
        outputTimeoutUs: Long,
        discardThroughUs: Long? = null
    ): PumpResult {
        val output = ByteArrayOutputStream()
        var inputExhausted = false
        var finalEof = false
        var eosQueued = false
        var eosWaits = 0
        var idlePolls = 0
        var temporaryEofDrainPolls = 0
        var outputFilter = discardThroughUs

        while (true) {
            var inputTryAgain = false
            if (!inputExhausted) {
                when (port.feedOne()) {
                    PumpInput.QUEUED -> idlePolls = 0
                    PumpInput.TRY_AGAIN -> inputTryAgain = true
                    PumpInput.TEMPORARY_EOF -> inputExhausted = true
                    PumpInput.FINAL_EOF -> {
                        port.queueEndOfStream()
                        eosQueued = true
                        finalEof = true
                        inputExhausted = true
                    }
                }
            }

            when (val item = port.dequeueOutput(outputTimeoutUs)) {
                is PumpOutput.Pcm -> {
                    idlePolls = 0
                    temporaryEofDrainPolls = 0
                    // A reopened extractor may seek to a prior sync sample. Filter that replay once;
                    // a retained codec session can legitimately produce adjacent buffers at one PTS.
                    val isReplayed = outputFilter != null && item.presentationTimeUs <= outputFilter
                    if (item.bytes.isNotEmpty() && !isReplayed) {
                        output.write(item.bytes)
                        cursor.lastProcessedTimeUs = item.presentationTimeUs
                        outputFilter = null
                    }
                    if (item.endOfStream) {
                        port.close()
                        return PumpResult(output.toByteArray().takeIf { it.isNotEmpty() }, DecodeStatus.FINAL_EOF, eosQueued, outputFilter)
                    }
                }
                PumpOutput.EndOfStream -> {
                    port.close()
                    return PumpResult(output.toByteArray().takeIf { it.isNotEmpty() }, DecodeStatus.FINAL_EOF, eosQueued, outputFilter)
                }
                PumpOutput.Progress -> {
                    temporaryEofDrainPolls = 0
                    continue
                }
                PumpOutput.TryAgain -> {
                    if (!inputExhausted) {
                        idlePolls = if (inputTryAgain) idlePolls + 1 else 0
                        if (idlePolls >= MAX_IDLE_POLLS) {
                            return PumpResult(output.toByteArray().takeIf { it.isNotEmpty() }, DecodeStatus.TEMPORARY_EXHAUSTION, false, outputFilter)
                        }
                        continue
                    }
                    if (!finalEof) {
                        temporaryEofDrainPolls++
                        if (temporaryEofDrainPolls >= MAX_TEMP_EOF_DRAIN_POLLS) {
                            return PumpResult(output.toByteArray().takeIf { it.isNotEmpty() }, DecodeStatus.TEMPORARY_EXHAUSTION, false, outputFilter)
                        }
                        continue
                    }
                    eosWaits++
                    check(eosWaits < MAX_FINAL_EOS_WAITS) { "Decoder did not signal output EOS after final input" }
                }
            }
        }
    }

    private const val MAX_FINAL_EOS_WAITS = 500
    private const val MAX_IDLE_POLLS = 40
    private const val MAX_TEMP_EOF_DRAIN_POLLS = 5
}

class AudioPcmDecoder(private val context: Context) {
    companion object {
        private const val TAG = "VoiceShield"
        private const val TIMEOUT_US = 10000L
    }

    private data class ActiveSession(
        val uri: Uri,
        val descriptor: ParcelFileDescriptor,
        val extractor: MediaExtractor,
        val codec: MediaCodec,
        var discardThroughUs: Long?,
        val fileIdentity: String,
        val bytesAvailableAtOpen: Long
    )

    private var activeSession: ActiveSession? = null

    /**
     * Legacy/convenience wrapper returning raw PCM bytes or null.
     */
    fun decode(uri: Uri, cursor: DecodingCursor): ByteArray? {
        return decodeWithResult(uri, cursor).pcmBytes
    }

    /**
     * Decodes newly available audio data from the given Uri starting from the cursor's last position.
     * Distinguishes TEMPORARY_EXHAUSTION from FINAL_EOF to prevent decoder deadlocks.
     */
    @Synchronized
    fun decodeWithResult(uri: Uri, cursor: DecodingCursor): DecodeResult {
        val startTime = System.currentTimeMillis()
        val cursorBeforeUs = cursor.lastProcessedTimeUs
        val fileIdentity = Integer.toHexString(uri.normalizeScheme().toString().hashCode())
        Log.d("VOICE_REALTIME", "[VS-DECODER] OPEN identity=$fileIdentity cursorMs=${cursor.lastProcessedTimeUs / 1000}")
        Log.d(TAG, "[VS-DECODER] [DECODE_STARTED] cursor=${cursor.lastProcessedTimeUs}")

        RealtimeMonitor.update { it.copy(
            decoderState = "RUNNING",
            lastDecodeStartTimestamp = startTime,
            decoderForensics = it.decoderForensics.copy(cursorBeforeUs = cursorBeforeUs, fileIdentity = fileIdentity, resourcesReleased = false)
        ) }
        RealtimeMonitor.logEvent("DECODE_STARTED", "cursor=${cursor.lastProcessedTimeUs}us")

        var session: ActiveSession? = activeSession
        var framesRead = 0
        var compressedBytesRead = 0L

        try {
            if (session?.uri != uri) {
                closeActiveSession()
                session = null
            }
            if (session == null) {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: run {
                Log.e(TAG, "[VS-DECODER] ERROR Failed to open recording file descriptor identity=$fileIdentity")
                RealtimeMonitor.logError("Decoder", "Failed to open file descriptor", "FileNotFoundException")
                RealtimeMonitor.update { it.copy(decoderState = "ERROR", decoderForensics = it.decoderForensics.copy(resourcesReleased = true)) }
                return DecodeResult(null, DecodeStatus.ERROR, errorMessage = "Failed to open file descriptor")
                }
                val extractor = MediaExtractor()
                var createdCodec: MediaCodec? = null
                try {
                    extractor.setDataSource(pfd.fileDescriptor)
                    Log.d("VOICE_REALTIME", "[VS-DECODER] EXTRACTOR_READY trackCount=${extractor.trackCount}")
                    RealtimeMonitor.logEvent("EXTRACTOR_READY", "tracks=${extractor.trackCount}")
                    if (extractor.trackCount == 0) {
                        extractor.release()
                        pfd.close()
                        RealtimeMonitor.update { it.copy(decoderState = "IDLE", lastDecodeResult = "NO_DATA", decoderForensics = it.decoderForensics.copy(resourcesReleased = true)) }
                        return DecodeResult(null, DecodeStatus.NO_DATA)
                    }
                    val format = extractor.getTrackFormat(0)
                    val mime = format.getString(MediaFormat.KEY_MIME)
                        ?: throw IllegalStateException("Missing MIME type")
                    Log.d("VOICE_REALTIME", "[VS-DECODER] FORMAT mime=$mime format=$format")
                    RealtimeMonitor.logEvent("TRACK_SELECTED", "mime=$mime")
                    extractor.selectTrack(0)
                    if (cursor.lastProcessedTimeUs > 0) {
                        Log.d("VOICE_REALTIME", "[VS-DECODER] SEEK_ATTEMPT positionMs=${cursor.lastProcessedTimeUs / 1000}")
                        extractor.seekTo(cursor.lastProcessedTimeUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        Log.d("VOICE_REALTIME", "[VS-DECODER] SEEK_SUCCESS targetUs=${cursor.lastProcessedTimeUs} actualUs=${extractor.sampleTime}")
                    }
                    createdCodec = MediaCodec.createDecoderByType(mime)
                    createdCodec.configure(format, null, null, 0)
                    createdCodec.start()
                    session = ActiveSession(
                        uri = uri,
                        descriptor = pfd,
                        extractor = extractor,
                        codec = createdCodec,
                        discardThroughUs = cursor.lastProcessedTimeUs.takeIf { it > 0 },
                        fileIdentity = fileIdentity,
                        bytesAvailableAtOpen = pfd.statSize
                    )
                    activeSession = session
                    Log.d(TAG, "[VS-DECODER] source identity=$fileIdentity bytesAvailable=${pfd.statSize} cursorBeforeUs=$cursorBeforeUs")
                    RealtimeMonitor.update { it.copy(decoderForensics = it.decoderForensics.copy(bytesAvailable = pfd.statSize, fileIdentity = fileIdentity, resourcesReleased = false)) }
                } catch (e: Exception) {
                    try { createdCodec?.stop() } catch (_: Exception) {}
                    try { createdCodec?.release() } catch (_: Exception) {}
                    extractor.release()
                    pfd.close()
                    throw e
                }
            }

            Log.d("VOICE_REALTIME", "[VS-DECODER] CODEC_READY")
            RealtimeMonitor.logEvent("CODEC_READY", "incremental session resumed")
            val decoderSession = requireNotNull(session)
            val info = MediaCodec.BufferInfo()
            var pendingEosInputIndex: Int? = null
            val port = object : DecoderPumpPort {
                override fun feedOne(): PumpInput {
                    val inputIndex = decoderSession.codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex < 0) return PumpInput.TRY_AGAIN
                    val inputBuffer = decoderSession.codec.getInputBuffer(inputIndex)
                    if (inputBuffer == null) {
                        decoderSession.codec.queueInputBuffer(inputIndex, 0, 0, 0, 0)
                        return PumpInput.TRY_AGAIN
                    }
                    inputBuffer.clear()
                    val sampleSize = decoderSession.extractor.readSampleData(inputBuffer, 0)
                    if (sampleSize < 0) {
                        if (cursor.isFinalized) {
                            pendingEosInputIndex = inputIndex
                            return PumpInput.FINAL_EOF
                        }
                        decoderSession.codec.queueInputBuffer(inputIndex, 0, 0, 0, 0)
                        return PumpInput.TEMPORARY_EOF
                    }
                    val timeUs = decoderSession.extractor.sampleTime
                    compressedBytesRead += sampleSize
                    framesRead++
                    decoderSession.codec.queueInputBuffer(inputIndex, 0, sampleSize, timeUs, 0)
                    decoderSession.extractor.advance()
                    return PumpInput.QUEUED
                }

                override fun queueEndOfStream() {
                    val inputIndex = checkNotNull(pendingEosInputIndex)
                    decoderSession.codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    pendingEosInputIndex = null
                }

                override fun close() = closeActiveSession()

                override fun dequeueOutput(timeoutUs: Long): PumpOutput {
                    val outputIndex = decoderSession.codec.dequeueOutputBuffer(info, timeoutUs)
                    if (outputIndex >= 0) {
                        val isEos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        val bytes = if (info.size > 0) {
                            val buffer = decoderSession.codec.getOutputBuffer(outputIndex)
                            if (buffer == null) byteArrayOf() else ByteArray(info.size).also {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                buffer.get(it)
                            }
                        } else byteArrayOf()
                        val pts = info.presentationTimeUs
                        decoderSession.codec.releaseOutputBuffer(outputIndex, false)
                        return when {
                            isEos && bytes.isNotEmpty() -> PumpOutput.Pcm(bytes, pts, endOfStream = true)
                            isEos -> PumpOutput.EndOfStream
                            bytes.isNotEmpty() -> PumpOutput.Pcm(bytes, pts)
                            else -> PumpOutput.Progress
                        }
                    }
                    return when (outputIndex) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            Log.d(TAG, "[VS-DECODER] Format changed: ${decoderSession.codec.outputFormat}")
                            PumpOutput.Progress
                        }
                        MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> PumpOutput.Progress
                        else -> PumpOutput.TryAgain
                    }
                }
            }

            val result = IncrementalDecoderPump.decode(port, cursor, TIMEOUT_US, decoderSession.discardThroughUs)
            decoderSession.discardThroughUs = result.discardThroughUs
            val pcmBytes = result.pcmBytes
            if (result.status == DecodeStatus.TEMPORARY_EXHAUSTION) {
                // MediaExtractor may snapshot a growing descriptor's length at setDataSource().
                // Reopen it on the next poll and seek from the last emitted timestamp so newly
                // appended samples become visible without replaying already returned PCM.
                closeActiveSession()
                Log.d("VOICE_REALTIME", "[VS-DECODER] TEMPORARY_EOF bytes=${pcmBytes?.size ?: 0} cursor=${cursor.lastProcessedTimeUs}; codec/extractor released for next poll")
                RealtimeMonitor.logEvent("TEMPORARY_EOF", "cursor=${cursor.lastProcessedTimeUs}")
            } else {
                closeActiveSession()
            }
            return completeDecode(result, startTime, framesRead, compressedBytesRead, cursor)

        } catch (e: Exception) {
            Log.e(TAG, "[VS-DECODER] ERROR exception=${e.javaClass.simpleName} message=${e.message}", e)
            RealtimeMonitor.logError("Decoder", e.message ?: "Decoding error", e.javaClass.simpleName)
            RealtimeMonitor.update { it.copy(
                decoderState = "ERROR",
                lastDecodeResult = "ERROR",
                lastDecodeError = e.message ?: "Unknown error"
            ) }
            closeActiveSession()
            return DecodeResult(null, DecodeStatus.ERROR, errorMessage = e.message)
        }
    }

    @Synchronized
    fun close() = closeActiveSession()

    private fun closeActiveSession() {
        val session = activeSession ?: run {
            RealtimeMonitor.update { it.copy(decoderForensics = it.decoderForensics.copy(resourcesReleased = true)) }
            return
        }
        activeSession = null
        try { session.codec.stop() } catch (_: Exception) {}
        try { session.codec.release() } catch (_: Exception) {}
        try { session.extractor.release() } catch (_: Exception) {}
        try { session.descriptor.close() } catch (_: Exception) {}
        RealtimeMonitor.logEvent("RELEASED", "Decoder resources released")
        RealtimeMonitor.update { it.copy(decoderForensics = it.decoderForensics.copy(resourcesReleased = true)) }
    }

    private fun completeDecode(
        result: PumpResult,
        startTime: Long,
        framesRead: Int,
        compressedBytesRead: Long,
        cursor: DecodingCursor
    ): DecodeResult {
        val pcmBytes = result.pcmBytes
        val samplesProduced = (pcmBytes?.size ?: 0) / 2
        val endTime = System.currentTimeMillis()
        val durationMs = endTime - startTime

        Log.d(
            "VOICE_REALTIME",
            "[VS-DECODER] DECODE_RETURN status=${result.status} bytes=${pcmBytes?.size ?: 0} compressedBytes=$compressedBytesRead durationMs=$durationMs"
        )
        if (pcmBytes != null && pcmBytes.isNotEmpty()) {
            Log.d("VOICE_REALTIME", "[VS-DECODER] PCM_OUTPUT bytes=${pcmBytes.size} durationMs=${(pcmBytes.size * 1000L) / (16000 * 2)}")
            Log.d("VOICE_REALTIME", "[VS-DECODER] PCM_DURATION durationMs=${(pcmBytes.size * 1000L) / (16000 * 2)}")
        }

        RealtimeMonitor.update { current ->
            val totalBytes = (if (current.totalPcmBytesProducedCount > 0) current.totalPcmBytesProducedCount else 0) + (pcmBytes?.size ?: 0)
            val totalFrames = (if (current.totalFramesReadCount > 0) current.totalFramesReadCount else 0) + framesRead
            val totalSamples = (if (current.totalSamplesProducedCount > 0) current.totalSamplesProducedCount else 0) + ((pcmBytes?.size ?: 0) / 2)
            
            current.copy(
                decoderState = when {
                    result.status == DecodeStatus.TEMPORARY_EXHAUSTION -> "BUFFERING"
                    result.status == DecodeStatus.ERROR -> "ERROR"
                    result.status == DecodeStatus.FINAL_EOF -> "IDLE"
                    pcmBytes != null && pcmBytes.isNotEmpty() -> "RUNNING"
                    else -> "IDLE"
                },
                decoderCursor = cursor.lastProcessedTimeUs,
                cursorTimeSeconds = cursor.lastProcessedTimeUs / 1_000_000f,
                lastDecodeStartTimestamp = startTime,
                lastDecodeEndTimestamp = endTime,
                lastDecodeDurationMs = durationMs,
                lastDecodeResult = result.status.name,
                framesReadCount = framesRead,
                samplesProducedCount = samplesProduced,
                pcmBytesProducedCount = pcmBytes?.size ?: 0,
                pcmDurationProducedSeconds = (pcmBytes?.size ?: 0) / (16000f * 2f),
                totalFramesReadCount = totalFrames,
                totalSamplesProducedCount = totalSamples,
                totalPcmBytesProducedCount = totalBytes,
                audioPipelineMetrics = current.audioPipelineMetrics.copy(
                    compressedBytesRead = current.audioPipelineMetrics.compressedBytesRead + compressedBytesRead,
                    decoderInputBytes = current.audioPipelineMetrics.decoderInputBytes + compressedBytesRead,
                    decodedPcmBytes = current.audioPipelineMetrics.decodedPcmBytes + (pcmBytes?.size ?: 0)
                ),
                lastPcmProducedTimestamp = if (pcmBytes != null && pcmBytes.isNotEmpty()) endTime else current.lastPcmProducedTimestamp,
                timeSinceLastPcmMs = if (pcmBytes != null && pcmBytes.isNotEmpty()) 0 else (if (current.lastPcmProducedTimestamp > 0) endTime - current.lastPcmProducedTimestamp else -1L),
                decoderEof = cursor.isFinalized,
                decoderForensics = current.decoderForensics.copy(
                    cursorAfterUs = cursor.lastProcessedTimeUs,
                    bytesConsumed = current.decoderForensics.bytesConsumed + compressedBytesRead,
                    temporaryEofCount = current.decoderForensics.temporaryEofCount + if (result.status == DecodeStatus.TEMPORARY_EXHAUSTION) 1 else 0,
                    lastSuccessfulTimestamp = if (pcmBytes != null && pcmBytes.isNotEmpty()) endTime else current.decoderForensics.lastSuccessfulTimestamp
                )
            )
        }

        return DecodeResult(pcmBytes, result.status, result.codecEosQueued)
    }
}
