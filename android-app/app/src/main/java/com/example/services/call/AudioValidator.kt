package com.example.services.call

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import java.io.File

object AudioValidator {

    private const val TAG = "VoiceShield"

    sealed class ValidationResult {
        data class Valid(val durationMs: Long, val mimeType: String) : ValidationResult()
        data class Invalid(val reason: String) : ValidationResult()
    }

    fun validateFile(context: Context, file: File): ValidationResult {
        if (!file.exists()) {
            Log.w(TAG, "[VoiceShield][Recording] VALIDATION=FAILED Reason=File does not exist: ${file.name}")
            return ValidationResult.Invalid("File does not exist")
        }
        if (file.length() < 512) {
            Log.w(TAG, "[VoiceShield][Recording] VALIDATION=FAILED Reason=File too small (${file.length()} bytes)")
            return ValidationResult.Invalid("File too small")
        }

        return validateUri(context, Uri.fromFile(file))
    }

    fun validateUri(context: Context, uri: Uri): ValidationResult {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val mimeType = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: "audio/aac"
            val durationMs = durationStr?.toLongOrNull() ?: 0L

            if (durationMs < 500) {
                Log.w(TAG, "[VoiceShield][Recording] VALIDATION=FAILED Reason=Duration too short ($durationMs ms)")
                return ValidationResult.Invalid("Audio duration too short")
            }

            Log.d(TAG, "[VoiceShield][Recording] VALIDATION=PASSED Mime=$mimeType Duration=${durationMs}ms")
            ValidationResult.Valid(durationMs = durationMs, mimeType = mimeType)
        } catch (e: Exception) {
            Log.w(TAG, "[VoiceShield][Recording] VALIDATION=FAILED Reason=${e.message}")
            ValidationResult.Invalid("Invalid or unreadable audio format: ${e.message}")
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }
    }
}
