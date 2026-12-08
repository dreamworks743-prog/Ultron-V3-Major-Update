package com.ultron.assistant.domain.run

import com.ultron.assistant.core.common.UltronError
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RetryPolicyTest {

    private val policy = RetryPolicy(maxAttempts = 3, baseDelayMs = 500, maxDelayMs = 8_000, random = Random(42))

    @Test
    fun `transient error before any output is retried`() {
        val e = UltronError.TransientProvider("503", 503)
        assertTrue(policy.shouldRetry(1, e, producedOutput = false))
    }

    @Test
    fun `nothing is retried once output reached the user`() {
        val e = UltronError.TransientProvider("503", 503)
        assertFalse(policy.shouldRetry(1, e, producedOutput = true))
    }

    @Test
    fun `non retryable errors are never retried`() {
        assertFalse(policy.shouldRetry(1, UltronError.Validation("bad"), false))
        assertFalse(policy.shouldRetry(1, UltronError.ModelBehaviour("bad json"), false))
        assertFalse(policy.shouldRetry(1, UltronError.Budget("x", UltronError.Budget.Dimension.TOKENS), false))
    }

    @Test
    fun `idle timeout is terminal even with no output`() {
        val e = UltronError.Timeout("stalled", UltronError.Timeout.Phase.IDLE)
        assertFalse(policy.shouldRetry(1, e, false))
    }

    @Test
    fun `first token timeout is retried`() {
        val e = UltronError.Timeout("slow", UltronError.Timeout.Phase.FIRST_TOKEN)
        assertTrue(policy.shouldRetry(1, e, false))
    }

    @Test
    fun `attempt ceiling is respected`() {
        val e = UltronError.Unreachable("down")
        assertTrue(policy.shouldRetry(2, e, false))
        assertFalse(policy.shouldRetry(3, e, false))
    }

    @Test
    fun `delay grows but stays under the cap and is jittered`() {
        repeat(50) {
            assertTrue(policy.delayFor(1) in 0..500)
            assertTrue(policy.delayFor(2) in 0..1000)
            assertTrue(policy.delayFor(10) in 0..8000)
        }
    }
}
