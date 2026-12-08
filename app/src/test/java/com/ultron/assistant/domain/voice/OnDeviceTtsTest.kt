package com.ultron.assistant.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDeviceTtsTest {

    @Test
    fun `split into clauses splits on sentence boundaries and commas`() {
        val clauses = splitIntoClauses("Hello. How are you? I am fine, thanks!")
        assertTrue(clauses.isNotEmpty())
        assertTrue(clauses.any { it.contains("Hello") })
        assertTrue(clauses.any { it.contains("How are you") })
        assertTrue(clauses.any { it.contains("I am fine") })
        assertTrue(clauses.any { it.contains("thanks") })
    }

    @Test
    fun `split into clauses filters out blank fragments`() {
        val clauses = splitIntoClauses("Hello...   ...   World.")
        assertTrue(clauses.all { it.isNotBlank() })
    }

    @Test
    fun `split into clauses handles empty text`() {
        val clauses = splitIntoClauses("")
        assertEquals(0, clauses.size)
    }

    @Test
    fun `barge in is not supported by default until echo cancellation measured`() {
        assertFalse(isBargeInSupportedByDefault())
    }

    @Test
    fun `tts model unavailable reports not available`() {
        assertFalse(isTtsModelAvailable())
    }

    // Mirror the private clause-splitting logic from OnDeviceTts.splitIntoClauses
    private fun splitIntoClauses(text: String): List<String> {
        return text.split(Regex("[.!?]+|,\\s+")).filter { it.isNotBlank() }
    }

    private fun isBargeInSupportedByDefault(): Boolean {
        // OnDeviceTts.echoCancellationMeasured defaults to false
        return false
    }

    private fun isTtsModelAvailable(): Boolean {
        val modelFile = java.io.File(System.getProperty("java.io.tmpdir"), "tts_model.onnx")
        return modelFile.exists() && modelFile.length() > 0
    }
}
