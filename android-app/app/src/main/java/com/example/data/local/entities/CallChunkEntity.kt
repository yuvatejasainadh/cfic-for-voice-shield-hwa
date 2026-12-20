package com.example.data.local.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "call_chunks",
    foreignKeys = [
        ForeignKey(
            entity = CallSessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class CallChunkEntity(
    @PrimaryKey
    val idempotencyKey: String,
    val sessionId: String,
    val sequenceNumber: Int,
    val startMs: Long,
    val endMs: Long,
    val uploadStatus: String = "PENDING", // PENDING, UPLOADING, SUCCESS, FAILED
    val riskState: String? = null,
    val score: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)
