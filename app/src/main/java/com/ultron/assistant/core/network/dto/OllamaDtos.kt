package com.ultron.assistant.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/* ---------- GET /api/tags ---------- */

@Serializable
data class TagsResponse(
    val models: List<TagModel> = emptyList()
)

@Serializable
data class TagModel(
    val name: String,
    val model: String? = null,
    @SerialName("modified_at") val modifiedAt: String? = null,
    val size: Long = 0,
    val digest: String? = null,
    val details: ModelDetails? = null
)

@Serializable
data class ModelDetails(
    val format: String? = null,
    val family: String? = null,
    val families: List<String>? = null,
    @SerialName("parameter_size") val parameterSize: String? = null,
    @SerialName("quantization_level") val quantizationLevel: String? = null
)

/* ---------- POST /api/show ---------- */

@Serializable
data class ShowRequest(
    val model: String,
    val verbose: Boolean = false
)

@Serializable
data class ShowResponse(
    val details: ModelDetails? = null,
    @SerialName("model_info") val modelInfo: Map<String, JsonElement> = emptyMap(),
    val capabilities: List<String> = emptyList(),
    val template: String? = null,
    val parameters: String? = null
)

/* ---------- POST /api/chat ---------- */

@Serializable
data class ChatRequestDto(
    val model: String,
    val messages: List<ChatMessageDto>,
    val stream: Boolean = true,
    /**
     * Ollama's reasoning switch (thinking-capable models only; ignored by the
     * rest). Fast mode sends false, High-Effort sends true.
     */
    val think: Boolean? = null,
    val tools: List<ToolDto>? = null,
    val options: OptionsDto? = null,
    @SerialName("keep_alive") val keepAlive: String? = null
)

@Serializable
data class ChatMessageDto(
    val role: String,
    val content: String,
    val images: List<String>? = null,
    @SerialName("tool_name") val toolName: String? = null,
    @SerialName("tool_calls") val toolCalls: List<ToolCallDto>? = null
)

@Serializable
data class ToolCallDto(
    val function: ToolCallFunctionDto
)

@Serializable
data class ToolCallFunctionDto(
    val name: String,
    /**
     * Ollama sends a JSON object here. OpenAI-compatible servers send a string
     * containing JSON. JsonElement accepts both and the accumulator normalises.
     */
    val arguments: JsonElement? = null,
    val index: Int? = null
)

@Serializable
data class ToolDto(
    val type: String = "function",
    val function: ToolFunctionDto
)

@Serializable
data class ToolFunctionDto(
    val name: String,
    val description: String,
    val parameters: JsonObject
)

@Serializable
data class OptionsDto(
    val temperature: Float? = null,
    @SerialName("top_p") val topP: Float? = null,
    @SerialName("num_ctx") val numCtx: Int? = null,
    @SerialName("num_predict") val numPredict: Int? = null,
    @SerialName("repeat_penalty") val repeatPenalty: Float? = null,
    val seed: Int? = null
)

@Serializable
data class ChatStreamChunkDto(
    val model: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val message: ChatStreamMessageDto? = null,
    val done: Boolean = false,
    @SerialName("done_reason") val doneReason: String? = null,
    @SerialName("total_duration") val totalDuration: Long? = null,
    @SerialName("load_duration") val loadDuration: Long? = null,
    @SerialName("prompt_eval_count") val promptEvalCount: Int? = null,
    @SerialName("prompt_eval_duration") val promptEvalDuration: Long? = null,
    @SerialName("eval_count") val evalCount: Int? = null,
    @SerialName("eval_duration") val evalDuration: Long? = null,
    val error: String? = null
)

@Serializable
data class ChatStreamMessageDto(
    val role: String? = null,
    val content: String? = null,
    val thinking: String? = null,
    @SerialName("tool_calls") val toolCalls: List<ToolCallDto>? = null
)

/* ---------- POST /api/pull ---------- */

@Serializable
data class PullRequestDto(
    val model: String,
    val stream: Boolean = true
)

@Serializable
data class PullProgressDto(
    val status: String = "",
    val digest: String? = null,
    val total: Long? = null,
    val completed: Long? = null,
    val error: String? = null
)

/* ---------- POST /api/embed ---------- */

@Serializable
data class EmbedRequestDto(
    val model: String,
    val input: List<String>
)

@Serializable
data class EmbedResponseDto(
    val embeddings: List<List<Float>> = emptyList()
)

/* ---------- GET /api/version ---------- */

@Serializable
data class VersionResponse(val version: String)

/* ---------- GET /api/ps (running / loaded models) ---------- */

@Serializable
data class PsResponse(
    val models: List<RunningModelDto> = emptyList()
)

@Serializable
data class RunningModelDto(
    val name: String,
    val model: String? = null,
    val size: Long = 0,
    @SerialName("size_vram") val sizeVram: Long = 0,
    @SerialName("expires_at") val expiresAt: String? = null
)

/* ---------- error envelope ---------- */

@Serializable
data class OllamaErrorDto(val error: String? = null)
