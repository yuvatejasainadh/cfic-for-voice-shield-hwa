package com.example.services.audio

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import java.io.IOException

enum class AudioFileType {
    WAV, M4A, AAC, MP4, THREE_GP, AMR, FLAC, OGG, OPUS, UNKNOWN
}

data class AudioMetadata(
    val type: AudioFileType,
    val mimeType: String?,
    val sampleRate: Int = 0,
    val channels: Int = 0,
    val durationUs: Long = 0,
    val bitRate: Int = 0
)

object AudioFormatDetector {
    private const val TAG = "VoiceShield"

    fun detectFormat(context: Context, uri: Uri): AudioMetadata {
        val extractor = MediaExtractor()
        var metadata = AudioMetadata(AudioFileType.UNKNOWN, null)

        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                extractor.setDataSource(pfd.fileDescriptor)
                
                if (extractor.trackCount > 0) {
                    val format = extractor.getTrackFormat(0)
                    val mime = format.getString(MediaFormat.KEY_MIME)
                    
                    val type = when {
                        mime?.contains("audio/wav") == true || mime?.contains("audio/x-wav") == true -> AudioFileType.WAV
                        mime?.contains("audio/mp4a-latm") == true || mime?.contains("audio/mp4") == true -> AudioFileType.M4A
                        mime?.contains("audio/aac") == true -> AudioFileType.AAC
                        mime?.contains("video/mp4") == true -> AudioFileType.MP4
                        mime?.contains("audio/3gpp") == true || mime?.contains("video/3gpp") == true -> AudioFileType.THREE_GP
                        mime?.contains("audio/amr") == true || mime?.contains("audio/3gpp") == true -> AudioFileType.AMR
                        mime?.contains("audio/flac") == true -> AudioFileType.FLAC
                        mime?.contains("audio/ogg") == true -> AudioFileType.OGG
                        mime?.contains("audio/opus") == true -> AudioFileType.OPUS
                        else -> AudioFileType.UNKNOWN
                    }

                    metadata = AudioMetadata(
                        type = type,
                        mimeType = mime,
                        sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0,
                        channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 0,
                        durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0,
                        bitRate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) format.getInteger(MediaFormat.KEY_BIT_RATE) else 0
                    )
                    Log.d("VOICE_REALTIME", "[DECODER] FORMAT_DETECTED format=${metadata.type} rate=${metadata.sampleRate} channels=${metadata.channels}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "[VS-DETECTOR] Failed to detect format for $uri: ${e.message}")
            // Fallback to extension if MediaExtractor fails (might be growing file)
            metadata = detectByExtension(context, uri)
        } finally {
            extractor.release()
        }

        return metadata
    }

    private fun detectByExtension(context: Context, uri: Uri): AudioMetadata {
        val path = uri.path?.lowercase() ?: ""
        val type = when {
            path.endsWith(".wav") -> AudioFileType.WAV
            path.endsWith(".m4a") -> AudioFileType.M4A
            path.endsWith(".aac") -> AudioFileType.AAC
            path.endsWith(".mp4") -> AudioFileType.MP4
            path.endsWith(".3gp") -> AudioFileType.THREE_GP
            path.endsWith(".amr") -> AudioFileType.AMR
            path.endsWith(".flac") -> AudioFileType.FLAC
            path.endsWith(".ogg") -> AudioFileType.OGG
            path.endsWith(".opus") -> AudioFileType.OPUS
            else -> AudioFileType.UNKNOWN
        }
        
        // Attempt to get MIME from ContentResolver if possible
        val mime = try { context.contentResolver.getType(uri) } catch (_: Exception) { null }
        
        return AudioMetadata(type, mime)
    }
}
