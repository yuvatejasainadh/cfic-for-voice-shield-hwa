package com.example.services.call

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionCompletionPolicyTest {
    @Test
    fun `completed requires a backend final result`() {
        assertEquals("COMPLETED", SessionCompletionPolicy.status(true, "completed", null, false))
        assertEquals("INCOMPLETE", SessionCompletionPolicy.status(false, null, null, false))
    }

    @Test
    fun `transport and pipeline failures are not reported as completed`() {
        assertEquals("FAILED", SessionCompletionPolicy.status(false, null, null, true))
        assertEquals("FAILED", SessionCompletionPolicy.status(true, "completed", "decoder failure", false))
    }

    @Test
    fun `a received final result remains completed if close follows`() {
        assertEquals("COMPLETED", SessionCompletionPolicy.status(true, "completed", null, true))
    }

    @Test
    fun `partial or unknown final result is not marked complete`() {
        assertEquals("INCOMPLETE", SessionCompletionPolicy.status(true, "partial_success", null, false))
        assertEquals("INCOMPLETE", SessionCompletionPolicy.status(true, "unknown", null, false))
        assertEquals("FAILED", SessionCompletionPolicy.status(true, "failed", null, false))
    }
}
