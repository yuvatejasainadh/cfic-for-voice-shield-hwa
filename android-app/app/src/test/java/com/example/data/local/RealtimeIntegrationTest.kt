package com.example.data.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.entities.CallChunkEntity
import com.example.data.local.entities.CallSessionEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RealtimeIntegrationTest {

    @Test
    fun `verify CallChunk persistence and retrieval`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = VoiceShieldDatabase.getInstance(context)
        val sessionDao = db.callSessionDao()
        val chunkDao = db.callChunkDao()

        val sessionId = "test-session-chunks"
        sessionDao.insertSession(CallSessionEntity(
            sessionId = sessionId,
            startTimestamp = System.currentTimeMillis()
        ))

        val idempotencyKey = UUID.randomUUID().toString()
        val chunk = CallChunkEntity(
            idempotencyKey = idempotencyKey,
            sessionId = sessionId,
            sequenceNumber = 1,
            startMs = 0,
            endMs = 10000,
            uploadStatus = "SUCCESS",
            riskState = "LOW",
            score = 15
        )

        chunkDao.insertChunk(chunk)

        val retrieved = chunkDao.getChunkByIdempotencyKey(idempotencyKey)
        assertNotNull(retrieved)
        assertEquals(1, retrieved?.sequenceNumber)
        assertEquals("LOW", retrieved?.riskState)

        val sessionChunks = chunkDao.getChunksForSession(sessionId)
        assertEquals(1, sessionChunks.size)
        assertEquals(idempotencyKey, sessionChunks[0].idempotencyKey)
    }
}
