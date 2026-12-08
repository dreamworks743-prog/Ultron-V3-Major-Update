package com.ultron.assistant.domain.settings

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsValidatorTest {

    private val validator = SettingsValidator()

    @Test
    fun `local Ollama URL is accepted`() {
        assertNull(
            validator.ollamaBaseUrl("http://192.168.1.50:11434")
        )
    }

    @Test
    fun `URL credentials are rejected`() {
        assertNotNull(
            validator.ollamaBaseUrl(
                "http://user:password@host:11434"
            )
        )
    }

    @Test
    fun `allowlist accepts a host`() {
        assertNull(validator.allowlistHost("docs.example.com"))
    }

    @Test
    fun `allowlist rejects a full URL`() {
        assertNotNull(
            validator.allowlistHost("https://example.com/page")
        )
    }

    @Test
    fun `budget boundaries are enforced`() {
        assertNull(validator.budgets(25, 15, 20, 200_000))
        assertNotNull(validator.budgets(101, 15, 20, 200_000))
        assertNotNull(validator.budgets(25, 51, 20, 200_000))
        assertNotNull(validator.budgets(25, 15, 61, 200_000))
    }
}
