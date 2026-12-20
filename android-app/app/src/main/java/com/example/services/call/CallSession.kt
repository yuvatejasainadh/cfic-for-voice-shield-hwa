package com.example.services.call

enum class CallDirection {
    INCOMING,
    OUTGOING,
    UNKNOWN
}

enum class RecordingSearchStatus {
    IDLE,
    WAITING_FOR_RECORDER,
    SEARCHING,
    FOUND,
    NOT_FOUND,
    INACCESSIBLE,
    INVALID,
    DUPLICATE,
    COMPLETED,
    FAILED
}

data class CallSession(
    val sessionId: String,
    val startTimestamp: Long,
    val endTimestamp: Long = 0L,
    val durationSeconds: Int = 0,
    val direction: CallDirection = CallDirection.UNKNOWN,
    val recordingSearchStatus: RecordingSearchStatus = RecordingSearchStatus.IDLE,
    val matchedRecordingUri: String? = null,
    val matchedRecordingPath: String? = null,
    val recordingMatchConfidence: Int = 0,
    val analysisStatus: String = "PENDING"
)
