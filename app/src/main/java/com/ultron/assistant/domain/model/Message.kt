package com.ultron.assistant.domain.model

enum class MessageRole { SYSTEM, USER, ASSISTANT, TOOL }

/**
 * Lifecycle of a message as stored on device. The UI renders a different
 * affordance for each, so these are not cosmetic.
 *
 *  PENDING    user message written locally, not yet sent
 *  SENT       accepted by the server, awaiting first token
 *  STREAMING  assistant message currently receiving deltas
 *  COMPLETE   finished normally
 *  PARTIAL    stopped by the user or by a timeout; text kept, marked partial
 *  FAILED     terminal failure; carries an error code and a retry action
 */
enum class MessageState { PENDING, SENT, STREAMING, COMPLETE, PARTIAL, FAILED }

data class Message(
    val id: String,
    val conversationId: String,
    val role: MessageRole,
    val content: String,
    val state: MessageState,
    val seq: Long,
    val modelId: String?,
    val runId: String?,
    val tokensIn: Int?,
    val tokensOut: Int?,
    val durationMs: Long?,
    val errorCode: String?,
    val errorMessage: String?,
    val toolCalls: List<ToolProposal>,
    val createdAt: Long,
    val updatedAt: Long
) {
    val isStreaming: Boolean get() = state == MessageState.STREAMING
    val isFailed: Boolean get() = state == MessageState.FAILED

    /** Tokens per second, only meaningful once a reply is finished. */
    val tokensPerSecond: Double?
        get() {
            val out = tokensOut ?: return null
            val ms = durationMs ?: return null
            if (ms <= 0) return null
            return out * 1000.0 / ms
        }
}
