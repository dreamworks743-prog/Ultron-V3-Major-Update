package com.ultron.assistant.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactionTest {

    @Test
    fun `bearer tokens are masked`() {
        val out = UltronLog.redact("Authorization: Bearer sk-abcdefghijklmnop")
        assertFalse(out.contains("sk-abcdefghijklmnop"))
        assertTrue(out.contains("<redacted:token>"))
    }

    @Test
    fun `json api keys are masked`() {
        val out = UltronLog.redact("""{"api_key":"abcd1234efgh","model":"x"}""")
        assertFalse(out.contains("abcd1234efgh"))
        assertTrue(out.contains("\"model\":\"x\""))
    }

    @Test
    fun `emails are masked`() {
        assertEquals("mail <redacted:email> now", UltronLog.redact("mail a.b@example.com now"))
    }

    @Test
    fun `long values are truncated with length marker`() {
        val out = UltronLog.redact("x".repeat(5000))
        assertTrue(out.length < 2100)
        assertTrue(out.endsWith("(5000 chars)"))
    }

    @Test
    fun `ordinary text is untouched`() {
        assertEquals("hello world 42", UltronLog.redact("hello world 42"))
    }
}
