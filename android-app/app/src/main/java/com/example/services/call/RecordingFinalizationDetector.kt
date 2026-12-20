package com.example.services.call

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.delay

class RecordingFinalizationDetector(private val context: Context) {
    companion object {
        private const val TAG = "VoiceShield"
    }

    /**
     * Waits for the recording at the given Uri to stop growing.
     * Returns true when finalized, false if timeout or error.
     */
    suspend fun waitForFinalization(
        uri: Uri,
        checkIntervalMs: Long = 1000,
        requiredStableChecks: Int = 3,
        maxWaitMs: Long = 30000
    ): Boolean {
        var lastSize = -1L
        var stableCount = 0
        var totalWait = 0L

        Log.d(TAG, "[VS-FINALIZER] Monitoring finalization for $uri")

        while (totalWait < maxWaitMs) {
            val currentSize = getFileSize(uri)
            
            if (currentSize > 0 && currentSize == lastSize) {
                stableCount++
                if (stableCount >= requiredStableChecks) {
                    Log.d(TAG, "[VS-FINALIZER] Finalized at size=$currentSize after ${totalWait}ms")
                    return true
                }
            } else {
                stableCount = 0
                lastSize = currentSize
            }

            delay(checkIntervalMs)
            totalWait += checkIntervalMs
        }

        Log.w(TAG, "[VS-FINALIZER] Timeout waiting for finalization for $uri")
        return false
    }

    private fun getFileSize(uri: Uri): Long {
        return try {
            val descriptorSize = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
                it.length
            } ?: -1L
            if (descriptorSize >= 0L) return descriptorSize
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return -1L
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex < 0) -1L else cursor.getLong(sizeIndex)
            } ?: -1L
        } catch (e: Exception) {
            -1L
        }
    }
}
