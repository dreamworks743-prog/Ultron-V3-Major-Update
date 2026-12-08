package com.ultron.assistant.data.provider

import com.ultron.assistant.core.network.dto.ShowResponse
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OllamaCapabilityMapperTest {

    @Test
    fun `reported capabilities are mapped and marked verified`() {
        val caps = OllamaCapabilityMapper.map(
            ShowResponse(
                capabilities = listOf("completion", "tools", "vision"),
                modelInfo = mapOf("llama.context_length" to JsonPrimitive(131072))
            )
        )
        assertTrue(caps.toolCalling)
        assertTrue(caps.imageInput)
        assertFalse(caps.thinking)
        assertEquals(131072, caps.contextTokens)
        assertTrue(caps.verified)
    }

    @Test
    fun `no capability list means nothing optional and unverified`() {
        val caps = OllamaCapabilityMapper.map(ShowResponse())
        assertFalse(caps.toolCalling)
        assertFalse(caps.imageInput)
        assertFalse(caps.verified)
        assertEquals(4096, caps.contextTokens)
    }

    @Test
    fun `context length key matches any architecture prefix`() {
        val caps = OllamaCapabilityMapper.map(
            ShowResponse(
                capabilities = listOf("completion"),
                modelInfo = mapOf("gemma3.context_length" to JsonPrimitive(32768))
            )
        )
        assertEquals(32768, caps.contextTokens)
    }

    @Test
    fun `absurd context values are clamped`() {
        val caps = OllamaCapabilityMapper.map(
            ShowResponse(
                capabilities = listOf("completion"),
                modelInfo = mapOf("x.context_length" to JsonPrimitive(99_999_999))
            )
        )
        assertEquals(1_048_576, caps.contextTokens)
    }
}
