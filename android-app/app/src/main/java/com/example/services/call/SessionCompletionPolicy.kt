package com.example.services.call

internal object SessionCompletionPolicy {
    fun status(finalResultReceived: Boolean, backendStatus: String?, failureReason: String?, transportFailed: Boolean): String = when {
        failureReason != null -> "FAILED"
        backendStatus?.equals("failed", ignoreCase = true) == true -> "FAILED"
        finalResultReceived && backendStatus?.equals("completed", ignoreCase = true) == true -> "COMPLETED"
        transportFailed -> "FAILED"
        else -> "INCOMPLETE"
    }
}
