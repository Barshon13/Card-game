package com.barshon.dak.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthRetryPolicyTest {
    @Test
    fun `network and timeout failures retry up to max attempts`() {
        assertTrue(AuthRetryPolicy.shouldRetry("ERROR_NETWORK_REQUEST_FAILED", 1))
        assertTrue(AuthRetryPolicy.shouldRetry(null, 1))
        assertTrue(AuthRetryPolicy.shouldRetry(null, 2))
        assertFalse(AuthRetryPolicy.shouldRetry(null, AuthRetryPolicy.MAX_ATTEMPTS))
    }

    @Test
    fun `config errors do not retry`() {
        assertFalse(AuthRetryPolicy.shouldRetry("ERROR_OPERATION_NOT_ALLOWED", 1))
        assertFalse(AuthRetryPolicy.shouldRetry("ERROR_INVALID_API_KEY", 1))
    }

    @Test
    fun `worst case wait is capped well under a minute`() {
        val worst = AuthRetryPolicy.MAX_ATTEMPTS * AuthRetryPolicy.ATTEMPT_TIMEOUT_MS +
            AuthRetryPolicy.backoffMs(1) + AuthRetryPolicy.backoffMs(2)
        assertTrue(worst <= 30_000L)
        assertTrue(AuthRetryPolicy.OVERALL_TIMEOUT_MS <= 20_000L)
    }

    @Test
    fun `failure message keeps error code and elapsed seconds`() {
        val msg = AuthRetryPolicy.failureMessage("ERROR_NETWORK_REQUEST_FAILED", 12_400)
        assertTrue(msg.contains("ERROR_NETWORK_REQUEST_FAILED"))
        assertTrue(msg.contains("12s"))
        assertEquals(
            "Online play needs a secure guest sign-in, which failed. " +
                "Check your internet connection and try again.",
            AuthRetryPolicy.failureMessage(null),
        )
    }
}
