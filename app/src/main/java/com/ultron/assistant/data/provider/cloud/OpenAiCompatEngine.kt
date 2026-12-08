package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.data.provider.ToolCallAccumulator
import com.ultron.assistant.domain.model.MessageRole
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
import kotlinx.serialization.json.put

data class OpenAiCompatSpec(
    val providerName: String,
    val baseUrl: String,
    val fallbackDefaults: List<String>,
    val fallbackStatuses: Set<Int> = setOf(404, 410, 429, 500, 502, 503, 504),
    val maxTokensField: String = "max_tokens",
    val sendStreamUsage: Boolean = true,
    val extraHeaders: Map<String, String> = emptyMap(),
    val verifyAuth: (suspend (rawKey: String, rankedModels: List<String>) -> Unit)? = null,
    val rankIds: (List<String>) -> List<String>
)

/**
 * Shared OpenAI-compatible SSE client & dynamic `/models` catalog manager used across
 * Groq, Cerebras, NVIDIA NIM, and OpenRouter without duplicating transport logic.
 */
class OpenAiCompatClient(
    private val http: CloudHttp,
    private val spec: OpenAiCompatSpec,
    private val keySupplier: () -> String
) {
    @Volatile
    private var cache: Pair<String, List<String>>? = null

    val isConfigured: Boolean get() = keySupplier().isNotBlank()

    fun cachedOrEmpty(): List<String> {
        val key = keySupplier()
        if (key.isBlank()) return emptyList()
        return cache?.takeIf { it.first == key }?.second.orEmpty()
    }

    private fun headers(key: String = keySupplier()): Map<String, String> =
        buildMap {
            put("Authorization", "Bearer $key")
            putAll(spec.extraHeaders)
        }

    suspend fun rankedModels(forceRefresh: Boolean = false): List<String> {
        val key = keySupplier()
        if (key.isBlank()) {
            throw UltronError.Authorisation("No ${spec.providerName} API key is set. Add one in Settings.")
        }
        if (!forceRefresh) {
            cache?.let { if (it.first == key) return it.second }
        }
        val json = try {
            http.getJson(spec.providerName, "${spec.baseUrl}/models", headers(key))
        } catch (e: CloudHttpException) {
            throw e.toUltron()
        }
        val ids = (json["data"] as? JsonArray).orEmpty().mapNotNull {
            ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.content
        }
        return spec.rankIds(ids).ifEmpty { spec.fallbackDefaults }.also { cache = key to it }
    }

    suspend fun validateKey(rawKey: String): UltronResult<List<String>> {
        val clean = rawKey.trim()
        if (clean.isBlank()) return UltronResult.Err(UltronError.Validation("${spec.providerName} key is empty."))
        return try {
            val json = http.getJson(spec.providerName, "${spec.baseUrl}/models", headers(clean))
            val ids = (json["data"] as? JsonArray).orEmpty().mapNotNull {
                ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.content
            }
            val ranked = spec.rankIds(ids).ifEmpty { spec.fallbackDefaults }
            spec.verifyAuth?.invoke(clean, ranked)
            cache = clean to ranked
            UltronResult.Ok(ranked)
        } catch (e: CloudHttpException) {
            UltronResult.Err(e.toUltron())
        } catch (t: Throwable) {
            UltronResult.Err(UltronError.Unreachable(t.message ?: "${spec.providerName} validation failed"))
        }
    }

    suspend fun prewarm() {
        if (!isConfigured) return
        val key = keySupplier()
        if (cache?.first == key) return
        runCatching { rankedModels() }
    }

    private fun fastCandidates(): List<String> {
        val key = keySupplier()
        if (key.isBlank()) {
            throw UltronError.Authorisation("No ${spec.providerName} API key is set. Add one in Settings.")
        }
        cache?.let { if (it.first == key && it.second.isNotEmpty()) return it.second }
        return spec.fallbackDefaults
    }

    fun stream(request: ChatRequest, explicitModel: String?): Flow<ChatChunk> = flow {
        val initial = explicitModel?.let(::listOf) ?: fastCandidates()
        val wasCached = explicitModel != null || cache?.first == keySupplier()
        var emitted = false
        try {
            streamWithFallback(
                provider = spec.providerName,
                fallbackStatuses = spec.fallbackStatuses,
                candidates = { initial }
            ) { model -> streamOne(model, request) }.collect {
                emitted = true
                emit(it)
            }
        } catch (e: UltronError.Validation) {
            val staleModelError = e.message.contains("could not find that model", ignoreCase = true) ||
                e.message.contains("retired", ignoreCase = true) ||
                e.message.contains("end of life", ignoreCase = true) ||
                e.message.contains("decommissioned", ignoreCase = true)
            if (!emitted && !wasCached && staleModelError) {
                streamWithFallback(
                    provider = spec.providerName,
                    fallbackStatuses = spec.fallbackStatuses,
                    candidates = { rankedModels(forceRefresh = true) }
                ) { model -> streamOne(model, request) }.collect { emit(it) }
            } else {
                throw e
            }
        }
    }

    private fun streamOne(model: String, request: ChatRequest): Flow<ChatChunk> = flow {
        var lastUsage: Usage? = null
        var finishReason: String? = null
        var emittedContent = false
        val accumulator = ToolCallAccumulator()
        http.streamData(
            provider = spec.providerName,
            url = "${spec.baseUrl}/chat/completions",
            headers = headers() + ("Accept" to "text/event-stream"),
            body = buildBody(model, request).toString()
        ).collect { data ->
            val parsed = CloudParsers.openAiParsedDelta(data)
            parsed.streamError?.let { msg -> throw CloudHttpException(spec.providerName, 502, msg) }
            parsed.usage?.let { lastUsage = it }
            parsed.finishReason?.let { finishReason = it }
            if (parsed.thinking.isNotEmpty()) {
                emittedContent = true
                emit(ChatChunk.Thinking(parsed.thinking))
            }
            if (parsed.text.isNotEmpty()) {
                emittedContent = true
                emit(ChatChunk.Text(parsed.text))
            }
            parsed.toolCalls.forEach { tc ->
                val decodedName = tc.name?.let { CloudToolBridge.fromWireName(it, request.tools) }
                accumulator.accept(index = tc.index, name = decodedName, arguments = tc.arguments)
                emittedContent = true
            }
        }
        val hasTools = !accumulator.isEmpty()
        if (!emittedContent && !hasTools) {
            throw CloudHttpException(spec.providerName, 502, "Model $model returned an empty response")
        }
        if (hasTools) {
            emit(ChatChunk.Tools(accumulator.finish()))
        }
        val stop = when {
            hasTools || finishReason == "tool_calls" -> StopReason.TOOL_CALLS
            finishReason == "length" -> StopReason.LENGTH
            else -> StopReason.STOP
        }
        emit(ChatChunk.Done(usage = lastUsage, stopReason = stop))
    }

    private fun buildBody(model: String, request: ChatRequest): JsonObject {
        if (request.turns.any { it.images.isNotEmpty() }) {
            throw UltronError.Validation(
                "${spec.providerName} text models do not accept image attachments. Use Gemini or a vision model for images."
            )
        }
        return buildJsonObject {
            put("model", model)
            put("stream", true)
            if (spec.sendStreamUsage) {
                put(
                    "stream_options",
                    buildJsonObject { put("include_usage", true) }
                )
            }
            if (request.tools.isNotEmpty()) {
                put("tools", CloudToolBridge.openAiToolsJson(request.tools))
                put("tool_choice", "auto")
            }
            put(spec.maxTokensField, request.settings.maxOutputTokens)
            put("temperature", request.settings.temperature)
            put("top_p", request.settings.topP)
            put(
                "messages",
                buildJsonArray {
                    if (request.settings.systemPrompt.isNotBlank()) {
                        add(
                            buildJsonObject {
                                put("role", "system")
                                put("content", request.settings.systemPrompt)
                            }
                        )
                    }
                    request.turns.forEach { turn ->
                        add(
                            buildJsonObject {
                                val roleStr = when (turn.role) {
                                    MessageRole.SYSTEM -> "system"
                                    MessageRole.USER, MessageRole.TOOL -> "user"
                                    MessageRole.ASSISTANT -> "assistant"
                                }
                                val bodyText = if (turn.role == MessageRole.TOOL) {
                                    "[Tool result: ${turn.toolName ?: "tool"}]\n${turn.content}"
                                } else {
                                    turn.content
                                }
                                put("role", roleStr)
                                put("content", bodyText)
                            }
                        )
                    }
                }
            )
        }
    }
}
