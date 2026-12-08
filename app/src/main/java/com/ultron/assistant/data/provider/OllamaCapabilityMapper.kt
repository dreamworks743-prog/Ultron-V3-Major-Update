package com.ultron.assistant.data.provider

import com.ultron.assistant.core.network.dto.ShowResponse
import com.ultron.assistant.domain.model.ModelCapabilities
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Turns an /api/show response into capabilities.
 *
 * Deliberate rule: if the server does not report a capability list, everything
 * optional is false and [ModelCapabilities.verified] stays false. The app then
 * shows "unverified" instead of letting a model be routed a tool call it cannot
 * make. Guessing from the model name was considered and rejected: a wrong guess
 * produces a confident broken run, which is the failure mode this whole design
 * exists to prevent.
 */
object OllamaCapabilityMapper {

    private const val DEFAULT_CONTEXT = 4096
    private const val MAX_SANE_CONTEXT = 1_048_576

    fun map(show: ShowResponse): ModelCapabilities {
        val caps = show.capabilities.map { it.lowercase() }.toSet()
        val reported = caps.isNotEmpty()

        return ModelCapabilities(
            textInput = true,
            imageInput = caps.contains("vision"),
            toolCalling = caps.contains("tools"),
            thinking = caps.contains("thinking"),
            embedding = caps.contains("embedding"),
            contextTokens = contextLength(show),
            verified = reported
        )
    }

    /**
     * model_info keys are namespaced by architecture: "llama.context_length",
     * "qwen2.context_length", "gemma3.context_length" and so on. Matching on the
     * suffix survives new architectures without a code change.
     */
    private fun contextLength(show: ShowResponse): Int {
        val entry = show.modelInfo.entries.firstOrNull { it.key.endsWith(".context_length") }
            ?: return DEFAULT_CONTEXT
        val value = (entry.value as? JsonPrimitive)?.intOrNull ?: return DEFAULT_CONTEXT
        return value.coerceIn(512, MAX_SANE_CONTEXT)
    }
}
