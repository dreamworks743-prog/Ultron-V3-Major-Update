package com.ultron.assistant.domain.provider

import com.ultron.assistant.domain.model.GenerationSettings
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.ToolProposal

/**
 * One turn handed to a provider. Images are base64 strings because that is what
 * every local runtime accepts; conversion happens in the data layer, never in
 * the UI.
 */
data class ChatTurn(
    val role: MessageRole,
    val content: String,
    val images: List<String> = emptyList(),
    val toolName: String? = null
)

data class ChatRequest(
    val modelId: String,
    val turns: List<ChatTurn>,
    val settings: GenerationSettings,
    val tools: List<ToolSchema> = emptyList(),
    val requestId: String,
    val voiceMode: Boolean = false
)

data class ToolSchema(
    val name: String,
    val description: String,
    val parametersJson: String
)

data class Usage(
    val tokensIn: Int,
    val tokensOut: Int,
    val totalDurationMs: Long,
    val loadDurationMs: Long,
    val evalDurationMs: Long
)

/** The normalised stream every adapter must produce, whatever the wire format. */
sealed interface ChatChunk {
    data class Text(val text: String) : ChatChunk
    data class Thinking(val text: String) : ChatChunk
    data class Tools(val proposals: List<ToolProposal>) : ChatChunk
    data class Done(val usage: Usage?, val stopReason: StopReason) : ChatChunk

    /**
     * Real-time token throughput computed during streaming: tokens / elapsed seconds.
     * Rendered as a `⚡ 24.6 tok/s` badge in the assistant bubble.
     */
    data class Speed(val tokensPerSecond: Double) : ChatChunk

    /**
     * Routing information for the run timeline, never shown as assistant text.
     * Emitted when a composite provider falls through to another backend or
     * reports which one answered, so a switch is never silent.
     */
    data class Notice(val message: String) : ChatChunk
}

enum class StopReason { STOP, LENGTH, TOOL_CALLS, CANCELLED, ERROR }
