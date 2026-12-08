package com.ultron.assistant.domain.tools

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * A proposed call as it arrives from the model, before any validation.
 * [callId] is the provider's own index-derived id, used to match the
 * observation back to the proposal when it is returned to the model.
 */
@Serializable
data class ToolCall(
    val callId: String,
    val toolId: String,
    val input: JsonObject
)

/**
 * The outcome of executing one tool. Status, data, evidence and error are
 * separate on purpose: a transport success is not an outcome success, and the
 * verifier checks [evidence], never the model's narration.
 */
@Serializable
data class ToolResult(
    val callId: String,
    val toolId: String,
    val status: ToolStatus,
    val data: JsonObject,
    /** Independently checkable proof the action occurred, e.g. a created id. */
    val evidence: JsonObject = JsonObject(emptyMap()),
    val error: ToolError? = null,
    val startedAt: Long,
    val finishedAt: Long
) {
    val durationMs: Long get() = finishedAt - startedAt
}

@Serializable
enum class ToolStatus { SUCCESS, FAILED, REJECTED, TIMED_OUT, CANCELLED }

@Serializable
data class ToolError(
    val code: String,
    val message: String,
    val stage: String? = null,
    val retryable: Boolean = false
)
