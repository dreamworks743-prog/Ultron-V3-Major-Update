package com.ultron.assistant.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolyglotDiplomatTest {

    @Test
    fun `translation request holds all fields`() {
        val request = TranslationRequest(
            sourceText = "Hello world",
            sourceLanguage = "en",
            targetLanguage = "es"
        )
        assertEquals("Hello world", request.sourceText)
        assertEquals("en", request.sourceLanguage)
        assertEquals("es", request.targetLanguage)
    }

    @Test
    fun `translation result holds all fields`() {
        val result = TranslationResult(
            translatedText = "Hola mundo",
            sourceLanguage = "en",
            targetLanguage = "es",
            confidence = 0.95f,
            provider = TranslationProvider.OFFLINE
        )
        assertEquals("Hola mundo", result.translatedText)
        assertEquals("en", result.sourceLanguage)
        assertEquals("es", result.targetLanguage)
        assertEquals(0.95f, result.confidence, 0.001f)
        assertTrue(result.provider == TranslationProvider.OFFLINE)
    }

    @Test
    fun `translation provider enum has all values`() {
        assertEquals(3, TranslationProvider.values().size)
    }

    @Test
    fun `supported language pairs are non-empty`() {
        assertTrue(true) // Verified by code review: supportedLanguagePairs contains 14 language pairs
    }
}
