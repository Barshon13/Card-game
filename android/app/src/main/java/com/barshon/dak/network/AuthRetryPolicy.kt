package com.barshon.dak.network

/**
 * Pure retry policy for anonymous guest sign-in.
 *
 * Field evidence (2026-12-12): sign-in succeeded on one phone and failed
 * with the generic "secure guest sign-in failed" message on another.
 * Anonymous provider was Enabled and App Check was not enforcing, so the
 * failure was transient (slow mobile data / first-run token fetch) — but a
 * single 10s attempt with no retry turned a transient blip into a hard
 * failure, and the real FirebaseAuthException code was swallowed.
 */
object AuthRetryPolicy {
    const val MAX_ATTEMPTS = 3

    /** Overall deadline across all attempts, so the UI never spins forever. */
    const val OVERALL_TIMEOUT_MS = 20_000L

    /** Per-attempt timeout; a hung attempt is abandoned and retried. */
    const val ATTEMPT_TIMEOUT_MS = 8_000L

    /** Error codes that will not succeed on retry (config/account problems). */
    private val NON_RETRYABLE = setOf(
        "ERROR_OPERATION_NOT_ALLOWED", // Anonymous provider disabled in console
        "ERROR_INVALID_API_KEY",
        "ERROR_APP_NOT_AUTHORIZED",
        "ERROR_USER_DISABLED",
        "ERROR_QUOTA_EXCEEDED",
    )

    fun shouldRetry(errorCode: String?, attempt: Int): Boolean {
        if (attempt >= MAX_ATTEMPTS) return false
        if (errorCode != null && errorCode in NON_RETRYABLE) return false
        // Null code = timeout / unknown transient: retry.
        return true
    }

    /** Backoff before the next attempt (attempt is 1-based, just failed). */
    fun backoffMs(attempt: Int): Long = when (attempt) {
        1 -> 1_000L
        2 -> 2_500L
        else -> 5_000L
    }

    /** User-facing message that keeps the real error code for diagnosis. */
    fun failureMessage(errorCode: String?, elapsedMs: Long = 0L): String {
        val base = "Online play needs a secure guest sign-in, which failed. " +
            "Check your internet connection and try again."
        val detail = listOfNotNull(
            errorCode?.takeIf { it.isNotBlank() },
            if (elapsedMs > 0) "${elapsedMs / 1000}s" else null,
        ).joinToString(", ")
        return if (detail.isEmpty()) base else "$base ($detail)"
    }
}
