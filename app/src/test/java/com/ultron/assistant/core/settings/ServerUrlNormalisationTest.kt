package com.ultron.assistant.core.settings

import android.content.Context
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerUrlNormalisationTest {

    private val repo = DataStoreSettingsRepository(mockk<Context>(relaxed = true))

    @Test
    fun `bare ip gets scheme and default port`() {
        assertEquals("http://192.168.1.10:11434", repo.normaliseServerUrl("192.168.1.10"))
    }

    @Test
    fun `explicit port is kept`() {
        assertEquals("http://192.168.1.10:8080", repo.normaliseServerUrl("192.168.1.10:8080"))
    }

    @Test
    fun `trailing slash and whitespace are stripped`() {
        assertEquals("http://host:11434", repo.normaliseServerUrl("  http://host:11434/  "))
    }

    @Test
    fun `https is allowed`() {
        assertEquals("https://ollama.local:443", repo.normaliseServerUrl("https://ollama.local:443"))
    }

    @Test
    fun `paths queries and userinfo are rejected`() {
        assertNull(repo.normaliseServerUrl("http://host:11434/api"))
        assertNull(repo.normaliseServerUrl("http://host:11434?x=1"))
        assertNull(repo.normaliseServerUrl("http://user:pw@host:11434"))
    }

    @Test
    fun `non http schemes are rejected`() {
        assertNull(repo.normaliseServerUrl("ftp://host"))
        assertNull(repo.normaliseServerUrl(""))
    }
}
