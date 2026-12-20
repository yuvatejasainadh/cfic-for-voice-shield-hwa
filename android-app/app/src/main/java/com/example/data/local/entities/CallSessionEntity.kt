package com.example.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "call_sessions")
data class CallSessionEntity(
    @PrimaryKey
    val sessionId: String,
    val startTimestamp: Long,
    val endTimestamp: Long = 0L,
    val durationSeconds: Int = 0,
    val direction: String = "UNKNOWN", // INCOMING, OUTGOING, UNKNOWN
    val state: String = "ACTIVE", // RINGING, ACTIVE, ENDING, WAITING_FOR_RECORDING, RECORDING_FOUND, VALIDATING, UPLOADING, ANALYZING, COMPLETED, FAILED, RECORDING_NOT_FOUND
    val backendSessionId: String? = null,
    val currentRisk: String = "UNKNOWN",
    val peakRisk: String = "UNKNOWN",
    val currentScore: Int = 0,
    val peakScore: Int = 0,
    val chunksAnalyzed: Int = 0,
    val lastSequenceNumber: Int = -1,
    val notificationTriggered: Boolean = false,
    val processed: Boolean = false,
    val matchedRecordingUri: String? = null,
    val matchedRecordingPath: String? = null,
    val matchedRecordingDisplayName: String? = null,
    val recordingMatchScore: Int = 0,
    val resultReportId: String? = null,
    val errorMessage: String? = null,
    val recordingFormat: String? = null,
    val lastProcessedFileSize: Long = 0L,
    val lastProcessedTimeUs: Long = 0L,
    val lastUploadedSequence: Int = -1,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
