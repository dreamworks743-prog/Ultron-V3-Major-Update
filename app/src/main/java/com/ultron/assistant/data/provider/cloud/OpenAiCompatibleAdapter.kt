package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.core.provider.ProviderConfig
import com.ultron.assistant.core.provider.ProviderType
import com.ultron.assistant.data.provider.ToolCallAccumulator
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.StopReason
import com.ultron.assistant.domain.provider.Usage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * OpenAI-compatible chat-completions client (port of PocketStrike's
 * `OpenAiCompatibleProvider`).
 *
 * Powers OpenAI, Groq, OpenRouter, Ollama (`/v1`), OpenCode Zen, NVIDIA NIM,
 * and any user-defined custom endpoint — all share the same wire format.
 * Constructed per-provider with its own base URL and API key supplier.
 */
@Singleton
class OpenAiCompatibleAdapter(
    private val http: CloudHttp,
    private val config: ProviderConfig,
    private val keySupplier: () -> String
) {
    private val type: ProviderType = config.providerType

    val isConfigured: Boolean get() = keySupplier().isNotBlank() || type.keyOptional

    private val baseUrl: String
        get() = config.effectiveBaseUrl ?: type.defaultBaseUrl ?: ""

    private val chatUrl: String
        get() = buildString {
            append(baseUrl.trimEnd('/'))
            if (!endsWith("/chat/completions")) append("/chat/completions")
        }

    private val modelsUrl: String
        get() = buildString {
            append(baseUrl.trimEnd('/'))
            if (endsWith("/chat/completions")) {
                replaceRange(lastIndexOf("/chat/completions")..lastIndex, "/models")
            } else if (!endsWith("/models")) {
                append("/models")
            }
        }

    private fun headers(): Map<String, String> {
        val key = keySupplier().trim()
        return buildMap {
            if (key.isNotBlank()) put("Authorization", "Bearer $key")
            put("Content-Type", "application/json")
        }
    }

    @Volatile
    private var modelCache: List<String> = emptyList()

    fun cachedModels(): List<String> = modelCache

    suspend fun rankedModels(): List<String> {
        val key = keySupplier()
        if (key.isBlank() && !type.keyOptional) {
            throw UltronError.Authorisation("No ${type.displayName} API key is set. Add one in Settings.")
        }
        return try {
            val json = http.getJson(type.id, modelsUrl, headers())
            val ids = (json["data"] as? JsonArray).orEmpty().mapNotNull {
                ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.content
            }
            val result = ids.sorted().ifEmpty { type.suggestedModels }
            modelCache = result
            result
        } catch (e: CloudHttpException) {
            throw e.toUltron()
        }
    }

    suspend fun validateKey(rawKey: String): UltronResult<List<String>> {
        val clean = rawKey.trim()
        if (clean.isBlank()) {
            return UltronResult.Err(UltronError.Validation("${type.displayName} key is empty."))
        }
        return try {
            val json = http.getJson(type.id, modelsUrl, headers() + ("Authorization" to "Bearer $clean"))
            val ids = (json["data"] as? JsonArray).orEmpty().mapNotNull {
                ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.content
            }
            UltronResult.Ok(ids.sorted().ifEmpty { type.suggestedModels })
        } catch (e: CloudHttpException) {
            UltronResult.Err(e.toUltron())
        } catch (t: Throwable) {
            UltronResult.Err(UltronError.Unreachable(t.message ?: "${type.displayName} validation failed"))
        }
    }

    fun stream(request: ChatRequest, explicitModel: String?): Flow<ChatChunk> = flow {
        val model = explicitModel ?: config.defaultModel ?: type.suggestedModels.firstOrNull() ?: ""
        if (model.isBlank()) {
            throw UltronError.Validation("${type.displayName} has no usable chat model for this key.")
        }

        var emittedContent = false
        val accumulator = ToolCallAccumulator()
        var finishReason: String? = null
        var lastUsage: Usage? = null
        var tokenStart: Long? = null
        var tokenCount = 0

        http.streamData(
            provider = type.displayName,
            url = chatUrl,
            headers = headers() + ("Accept" to "text/event-stream"),
            body = buildBody(model, request).toString()
        ).collect { data ->
            val trimmed = data.trim()
            if (trimmed.isEmpty() || trimmed == "[DONE]") return@collect
            if (!trimmed.startsWith("{")) return@collect

            val root = try {
                UltronJson.parseToJsonElement(trimmed) as? JsonObject
            } catch (_: Exception) {
                return@collect
            } ?: return@collect

            CloudParsers.extractEmbeddedError(trimmed)?.let { err ->
                throw CloudHttpException(type.displayName, 502, err)
            }

            val usageObj = root["usage"] as? JsonObject
            usageObj?.let {
                val promptTokens = (it["prompt_tokens"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
                val completionTokens = (it["completion_tokens"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
                if (promptTokens > 0 || completionTokens > 0) {
                    lastUsage = Usage(promptTokens, completionTokens, 0, 0, 0)
                }
            }

            val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
                ?: return@collect
            finishReason = (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull
            val delta = choice["delta"] as? JsonObject
                ?: return@collect

            val text = (delta["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val thinking = ((delta["reasoning_content"] ?: delta["reasoning"] ?: delta["thinking"]) as? JsonPrimitive)?.contentOrNull.orEmpty()

            if (thinking.isNotEmpty()) {
                emittedContent = true
                emit(ChatChunk.Thinking(thinking))
            }
            if (text.isNotEmpty()) {
                emittedContent = true
                tokenCount += text.length
                if (tokenStart == null) tokenStart = java.lang.System.currentTimeMillis()
                emit(ChatChunk.Text(text))
                val elapsedSec = (java.lang.System.currentTimeMillis() - tokenStart!!).coerceAtLeast(1) / 1000.0
                if (elapsedSec > 0.5) {
                    emit(ChatChunk.Speed(tokenCount.toDouble() / elapsedSec))
                }
            }

            val toolCalls = (delta["tool_calls"] as? JsonArray).orEmpty().mapIndexedNotNull { pos, el ->
                val obj = el as? JsonObject ?: return@mapIndexedNotNull null
                val fn = obj["function"] as? JsonObject ?: return@mapIndexedNotNull null
                val idx = (obj["index"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: pos
                val name = (fn["name"] as? JsonPrimitive)?.contentOrNull ?: ""
                val args = fn["arguments"]
                com.ultron.assistant.domain.model.ToolProposal(
                    index = idx,
                    toolName = name,
                    arguments = when (args) {
                        is JsonObject -> args
                        else -> buildJsonObject { put("raw", args.toString()) }
                    },
                    argumentsRaw = args.toString()
                )
            }
            toolCalls.forEach { proposal ->
                accumulator.accept(index = proposal.index, name = proposal.toolName, arguments = proposal.arguments)
                emittedContent = true
            }
        }

        if (!emittedContent && accumulator.isEmpty()) {
            throw CloudHttpException(type.displayName, 502, "Model $model returned an empty response")
        }
        if (!accumulator.isEmpty()) {
            emit(ChatChunk.Tools(accumulator.finish()))
        }
        val stop = when {
            !accumulator.isEmpty() || finishReason == "tool_calls" -> StopReason.TOOL_CALLS
            finishReason == "length" -> StopReason.LENGTH
            else -> StopReason.STOP
        }
        emit(ChatChunk.Done(usage = lastUsage, stopReason = stop))
    }

    private fun buildBody(model: String, request: ChatRequest): JsonObject {
        return buildJsonObject {
            put("model", model)
            put("stream", true)
            put(
                "stream_options",
                buildJsonObject { put("include_usage", true) }
            )
            put("temperature", request.settings.temperature.toDouble())
            put("top_p", request.settings.topP.toDouble())
            put("max_tokens", request.settings.maxOutputTokens)
            put("frequency_penalty", request.settings.frequencyPenalty.toDouble())
            put("presence_penalty", request.settings.presencePenalty.toDouble())
            if (request.settings.seed != null) put("seed", request.settings.seed)
            if (request.tools.isNotEmpty()) {
                put("tools", CloudToolBridge.openAiToolsJson(request.tools))
                put("tool_choice", "auto")
            }
            put(
                "messages",
                buildJsonArray {
                    if (request.settings.systemPrompt.isNotBlank()) {
                        add(buildJsonObject { put("role", "system"); put("content", request.settings.systemPrompt) })
                    }
                    request.turns.forEach { turn ->
                        add(buildJsonObject {
                            val roleStr = when (turn.role) {
                                MessageRole.SYSTEM -> "system"
                                MessageRole.USER, MessageRole.TOOL -> "user"
                                MessageRole.ASSISTANT -> "assistant"
                            }
                            val bodyText = if (turn.role == MessageRole.TOOL) {
                                "[Tool result: ${turn.toolName ?: "tool"}]\n${turn.content}"
                            } else turn.content
                            put("role", roleStr)
                            put("content", bodyText)
                        })
                    }
                }
            )
        }
    }

    suspend fun listModels(): UltronResult<List<ModelRef>> {
        return try {
            val ids = rankedModels()
            UltronResult.Ok(ids.map {
                ModelRef(
                    id = it,
                    displayName = it,
                    family = type.id,
                    parameterSize = null,
                    quantization = null,
                    sizeBytes = 0,
                    modifiedAt = null,
                    capabilities = ModelCapabilities(
                        textInput = true,
                        imageInput = false,
                        toolCalling = true,
                        thinking = false,
                        embedding = false,
                        contextTokens = 32_768,
                        verified = false
                    )
                )
            })
        } catch (e: UltronError) {
            UltronResult.Err(e)
        }
    }

    suspend fun capabilities(modelId: String): UltronResult<ModelCapabilities> {
        return UltronResult.Ok(ModelCapabilities(
            textInput = true,
            imageInput = false,
            toolCalling = true,
            thinking = false,
            embedding = false,
            contextTokens = 32_768,
            verified = false
        ))
    }

    suspend fun embed(modelId: String, inputs: List<String>): UltronResult<List<FloatArray>> {
        return UltronResult.Err(UltronError.Validation("${type.displayName} does not provide embeddings."))
    }

    suspend fun health(): UltronResult<String> {
        return try {
            val first = rankedModels().firstOrNull()
            if (first == null) {
                UltronResult.Err(UltronError.Validation("${type.displayName} returned no models"))
            } else {
                UltronResult.Ok("OK (${type.displayName})")
            }
        } catch (e: UltronError) {
            UltronResult.Err(e)
        }
    }

    suspend fun prewarm() {
        if (!isConfigured) return
        runCatching { rankedModels() }
    }
}
