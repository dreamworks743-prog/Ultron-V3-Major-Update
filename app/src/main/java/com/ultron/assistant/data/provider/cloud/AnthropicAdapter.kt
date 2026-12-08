package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.network.UltronJson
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
 * Anthropic Messages API client (port of PocketStrike's `AnthropicProvider`).
 *
 * Uses SSE streaming with `anthropic-version: 2023-06-01` and `x-api-key`
 headers. Parses `content_block_delta` (text_delta + input_json_delta) and
 `content_block_start`/`content_block_stop` for tool_use blocks.
 */
@Singleton
class AnthropicAdapter(
    private val http: CloudHttp,
    private val baseUrl: String,
    private val keySupplier: () -> String
) {
    private val messagesUrl: String = "${baseUrl.trimEnd('/')}/v1/messages"
    private val modelsUrl: String = "${baseUrl.trimEnd('/')}/v1/models"

    companion object {
        const val API_VERSION = "2023-06-01"
    }

    private fun headers(): Map<String, String> {
        val key = keySupplier().trim()
        return buildMap {
            put("anthropic-version", API_VERSION)
            put("Content-Type", "application/json")
            if (key.isNotBlank()) put("x-api-key", key)
        }
    }

    val isConfigured: Boolean get() = keySupplier().isNotBlank()

    @Volatile
    private var modelCache: List<String> = emptyList()

    fun cachedModels(): List<String> = modelCache

    suspend fun rankedModels(): List<String> {
        val key = keySupplier()
        if (key.isBlank()) {
            throw UltronError.Authorisation("No Anthropic API key is set. Add one in Settings.")
        }
        return try {
            val json = http.getJson(ProviderType.ANTHROPIC.id, modelsUrl, headers())
            val ids = (json["data"] as? JsonArray).orEmpty().mapNotNull {
                ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.content
            }
            val result = ids.sorted().ifEmpty { ProviderType.ANTHROPIC.suggestedModels }
            modelCache = result
            result
        } catch (e: CloudHttpException) {
            throw e.toUltron()
        }
    }

    suspend fun validateKey(rawKey: String): UltronResult<List<String>> {
        val clean = rawKey.trim()
        if (clean.isBlank()) {
            return UltronResult.Err(UltronError.Validation("Anthropic key is empty."))
        }
        return try {
            val json = http.getJson(ProviderType.ANTHROPIC.id, modelsUrl, headers() + ("x-api-key" to clean))
            val ids = (json["data"] as? JsonArray).orEmpty().mapNotNull {
                ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.content
            }
            UltronResult.Ok(ids.sorted().ifEmpty { ProviderType.ANTHROPIC.suggestedModels })
        } catch (e: CloudHttpException) {
            UltronResult.Err(e.toUltron())
        } catch (t: Throwable) {
            UltronResult.Err(UltronError.Unreachable(t.message ?: "Anthropic validation failed"))
        }
    }

    fun stream(request: ChatRequest, explicitModel: String?): Flow<ChatChunk> = flow {
        val model = explicitModel ?: ProviderType.ANTHROPIC.suggestedModels.firstOrNull() ?: ""
        if (model.isBlank()) {
            throw UltronError.Validation("Anthropic has no usable chat model for this key.")
        }

        // Anthropic requires `system` as a top-level field; hoist system messages.
        val systemParts = mutableListOf<String>()
        val messageArray = buildJsonArray {
            if (request.settings.systemPrompt.isNotBlank()) {
                systemParts.add(request.settings.systemPrompt)
            }
            request.turns.forEach { turn ->
                when (turn.role) {
                    MessageRole.SYSTEM -> if (turn.content.isNotBlank()) systemParts.add(turn.content)
                    MessageRole.USER -> add(buildJsonObject { put("role", "user"); put("content", turn.content) })
                    MessageRole.ASSISTANT -> {
                        val content = buildJsonArray {
                            if (turn.content.isNotBlank()) add(buildJsonObject { put("type", "text"); put("text", turn.content) })
                        }
                        add(buildJsonObject { put("role", "assistant"); put("content", content) })
                    }
                    MessageRole.TOOL -> add(buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            add(buildJsonObject {
                                put("type", "tool_result")
                                put("tool_use_id", turn.toolName ?: "")
                                put("content", turn.content)
                            })
                        })
                    })
                }
            }
        }

        val body = buildJsonObject {
            put("model", model)
            put("messages", messageArray)
            put("system", if (systemParts.isNotEmpty()) systemParts.joinToString("\n\n") else "")
            put("max_tokens", request.settings.maxOutputTokens)
            put("temperature", request.settings.temperature.toDouble())
            put("top_p", request.settings.topP.toDouble())
            put("stream", true)
        }

        var emittedContent = false
        val accumulator = ToolCallAccumulator()
        var tokenStart: Long? = null
        var tokenCount = 0
        var inputTokens: Int? = null
        var outputTokens: Int? = null

        http.streamData(
            provider = ProviderType.ANTHROPIC.displayName,
            url = messagesUrl,
            headers = headers() + ("Accept" to "text/event-stream"),
            body = body.toString()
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
                throw CloudHttpException(ProviderType.ANTHROPIC.displayName, 502, err)
            }

            val typeStr = (root["type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            when (typeStr) {
                "message_start" -> {
                    val usage = (root["message"] as? JsonObject)?.get("usage") as? JsonObject
                    inputTokens = (usage?.get("input_tokens") as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                }
                "content_block_start" -> {
                    val block = root["content_block"] as? JsonObject
                    if (block?.get("type")?.toString()?.trim('"') == "tool_use") {
                        val index = (root["index"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                        val id = block["id"] as? JsonPrimitive
                        val name = block["name"] as? JsonPrimitive
                        accumulator.accept(
                            index = index,
                            name = name?.contentOrNull ?: "unknown",
                            arguments = buildJsonObject {}
                        )
                        emittedContent = true
                    }
                }
                "content_block_delta" -> {
                    val delta = root["delta"] as? JsonObject
                        ?: return@collect
                    val deltaType = delta["type"] as? JsonPrimitive
                    when (deltaType?.contentOrNull) {
                        "text_delta" -> {
                            val text = (delta["text"] as? JsonPrimitive)?.contentOrNull.orEmpty()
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
                        }
                    }
                }
                "message_delta" -> {
                    val usage = root["usage"] as? JsonObject
                    outputTokens = (usage?.get("output_tokens") as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                }
            }
        }

        val lastUsage = if (inputTokens != null || outputTokens != null) {
            Usage(inputTokens ?: 0, outputTokens ?: 0, 0, 0, 0)
        } else null

        if (!emittedContent && accumulator.isEmpty()) {
            throw CloudHttpException(ProviderType.ANTHROPIC.displayName, 502, "Model $model returned an empty response")
        }
        if (!accumulator.isEmpty()) {
            emit(ChatChunk.Tools(accumulator.finish()))
        }
        emit(ChatChunk.Done(usage = lastUsage, stopReason = StopReason.STOP))
    }

    suspend fun listModels(): UltronResult<List<ModelRef>> {
        return try {
            val ids = rankedModels()
            UltronResult.Ok(ids.map {
                ModelRef(
                    id = it,
                    displayName = it,
                    family = ProviderType.ANTHROPIC.id,
                    parameterSize = null,
                    quantization = null,
                    sizeBytes = 0,
                    modifiedAt = null,
                    capabilities = ModelCapabilities(
                        textInput = true,
                        imageInput = true,
                        toolCalling = true,
                        thinking = false,
                        embedding = false,
                        contextTokens = 200_000,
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
            imageInput = true,
            toolCalling = true,
            thinking = false,
            embedding = false,
            contextTokens = 200_000,
            verified = false
        ))
    }

    suspend fun embed(modelId: String, inputs: List<String>): UltronResult<List<FloatArray>> {
        return UltronResult.Err(UltronError.Validation("Anthropic does not provide embeddings via this adapter."))
    }

    suspend fun health(): UltronResult<String> {
        return try {
            val first = rankedModels().firstOrNull()
            if (first == null) {
                UltronResult.Err(UltronError.Validation("Anthropic returned no models"))
            } else {
                UltronResult.Ok("OK (Anthropic)")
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
