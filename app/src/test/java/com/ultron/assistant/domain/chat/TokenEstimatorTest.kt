package com.ultron.assistant.domain.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenEstimatorTest {

    @Test
    fun `empty text is zero tokens`() {
        assertEquals(0, TokenEstimator.estimate(""))
    }

    @Test
    fun `english is about four characters per token`() {
        val text = "a".repeat(400)
        val tokens = TokenEstimator.estimate(text)
        // 400/4 = 100, plus the 10% safety margin
        assertTrue("got $tokens", tokens in 105..115)
    }

    @Test
    fun `estimate is biased high never low`() {
        val text = "The quick brown fox jumps over the lazy dog. ".repeat(10)
        val naive = text.length / 4
        assertTrue(TokenEstimator.estimate(text) >= naive)
    }

    @Test
    fun `cjk counts roughly one token per character`() {
        val tokens = TokenEstimator.estimate("日本語のテキストです")
        assertTrue("got $tokens", tokens in 10..13)
    }

    @Test
    fun `message overhead is added once`() {
        val plain = TokenEstimator.estimate("hello")
        assertEquals(plain + TokenEstimator.MESSAGE_OVERHEAD_TOKENS, TokenEstimator.estimateMessage("hello"))
    }
}
