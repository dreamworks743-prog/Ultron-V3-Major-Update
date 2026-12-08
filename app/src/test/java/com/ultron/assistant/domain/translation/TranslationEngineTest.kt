package com.ultron.assistant.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationEngineTest {

    @Test
    fun `language holds tag name and offlineAvailable`() {
        val lang = Language(tag = "hi-IN", name = "Hindi", offlineAvailable = false)
        assertEquals("hi-IN", lang.tag)
        assertEquals("Hindi", lang.name)
        assertFalse(lang.offlineAvailable)
    }

    @Test
    fun `translation result translated holds text and source`() {
        val result: TranslationResult = TranslationResult.Translated("नमस्ते", TranslationSource.Offline)
        assertTrue(result is TranslationResult.Translated)
        val translated = result as TranslationResult.Translated
        assertEquals("नमस्ते", translated.text)
        assertEquals(TranslationSource.Offline, translated.source)
    }

    @Test
    fun `translation result unavailable holds reason`() {
        val result: TranslationResult = TranslationResult.Unavailable("Model not installed")
        assertTrue(result is TranslationResult.Unavailable)
        assertEquals("Model not installed", (result as TranslationResult.Unavailable).reason)
    }

    @Test
    fun `translation source enum values`() {
        assertEquals(2, TranslationSource.values().size)
        assertTrue(TranslationSource.Offline != TranslationSource.Cloud)
    }
}
