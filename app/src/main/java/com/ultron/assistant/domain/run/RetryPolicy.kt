package com.ultron.assistant.domain.run

import com.ultron.assistant.core.common.UltronError
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Exponential backoff with full jitter.
 *
 * Full jitter (random between 0 and the computed ceiling) rather than a fixed
 * delay, because several queued messages retrying in lockstep would hit a
 * single-threaded local server at the same instant and fail together.
 *
 * The decisive rule is [shouldRetry]: a retry is allowed only when the error is
 * transport-level AND nothing has been written to the user's screen yet.
 * Re-sending a prompt that already produced half an answer would duplicate
 * output and, once tools exist, duplicate side effects.
 */
class RetryPolicy(
    private val maxAttempts: Int = 3,
    private val baseDelayMs: Long = 500,
    private val maxDelayMs: Long = 8_000,
    private val random: Random = Random.Default
) {

    fun shouldRetry(attempt: Int, error: UltronError, producedOutput: Boolean): Boolean {
        if (attempt >= maxAttempts) return false
        if (producedOutput) return false
        if (!error.retryable) return false
        if (error is UltronError.Timeout &&
            error.phase == UltronError.Timeout.Phase.IDLE
        ) {
            // A stalled stream mid-generation has already consumed server work;
            // treat it as terminal so the user sees the partial text instead of
            // waiting through another full attempt.
            return false
        }
        return true
    }

    /** Delay before attempt number [attempt] (1-based). */
    fun delayFor(attempt: Int): Long {
        val ceiling = min(maxDelayMs.toDouble(), baseDelayMs * 2.0.pow(attempt - 1)).toLong()
        return random.nextLong(0, ceiling.coerceAtLeast(1))
    }

    val attempts: Int get() = maxAttempts
}
