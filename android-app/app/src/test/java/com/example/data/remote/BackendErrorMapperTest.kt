package com.example.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackendErrorMapperTest {
    @Test
    fun `backend error code and detail are retained`() {
        val event = BackendErrorMapper.parse(
            type = "error",
            status = "",
            error = null,
            message = null,
            errorCode = "IDLE_TIMEOUT",
            detail = "Stream idle timeout exceeded."
        )

        assertEquals("IDLE_TIMEOUT", event?.errorCode)
        assertEquals("Stream idle timeout exceeded.", event?.detail)
        assertEquals("Stream idle timeout exceeded.", event?.message)
    }

    @Test
    fun `non error backend events are ignored`() {
        assertNull(BackendErrorMapper.parse("prediction", "completed", null, null, null, null))
    }
}
