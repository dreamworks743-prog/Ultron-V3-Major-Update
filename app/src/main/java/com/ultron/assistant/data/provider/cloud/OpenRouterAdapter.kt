package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.data.provider.ToolCallAccumulator
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.StopReason
import com.ultron.assistant.domain.provider.Usage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * OpenRouter (`https://openrouter.ai/api/v1`) configured strictly for free-tier models (`$0` / `:free` / `openrouter/free`).
 * Treated as a best-effort secondary fallback due to upstream RPM/RPD limits.
 */
@Singleton
class OpenRouterAdapter @Inject constructor(
    private val http: CloudHttp,
    private val secrets: SecretStore
) {
    @Volatile
    private var cache: Pair<String, List<CloudParsers.OpenRouterModelMeta>>? = null

    val isConfigured: Boolean get() = secrets.current().hasOpenRouter

    private fun headers(key: String = secrets.current().openRouter): Map<String, String> = mapOf(
        "Authorization" to "Bearer $key",
        "HTTP-Referer" to "https://github.com/ultron-assistant",
        "X-Title" to "Ultron"
    )

    suspend fun freeModelsMeta(forceRefresh: Boolean = false): List<CloudParsers.OpenRouterModelMeta> {
        val key = secrets.current().openRouter
        if (key.isBlank()) {
            throw UltronError.Authorisation("No OpenRouter API key is set. Add one in Settings.")
        }
        if (!forceRefresh) {
            cache?.let { if (it.first == key) return it.second }
        }
        val json = try {
            http.getJson("OpenRouter", "$BASE/models", headers(key))
        } catch (e: CloudHttpException) {
            throw e.toUltron()
        }
        val freeOnly = CloudParsers.parseOpenRouterModels(json).filter { it.isFree }
        cache = key to freeOnly
        return freeOnly
    }

    suspend fun rankedModels(forceRefresh: Boolean = false): List<String> =
        CloudRanking.rankOpenRouterFree(freeModelsMeta(forceRefresh))

    fun cachedFreeMeta(): List<CloudParsers.OpenRouterModelMeta> {
        val key = secrets.current().openRouter
        if (key.isBlank()) return emptyList()
        return cache?.takeIf { it.first == key }?.second.orEmpty()
    }

    suspend fun validateKey(rawKey: String): UltronResult<List<String>> {
        val clean = rawKey.trim()
        if (clean.isBlank()) return UltronResult.Err(UltronError.Validation("OpenRouter key is empty."))
        return try {
            // /models is public on OpenRouter; /key enforces Bearer authentication.
            runCatching { http.getJson("OpenRouter", "$BASE/key", headers(clean)) }.onFailure { err ->
                if (err is CloudHttpException && err.status in listOf(401, 402, 403)) throw err
            }
            val json = http.getJson("OpenRouter", "$BASE/models", headers(clean))
            val freeOnly = CloudParsers.parseOpenRouterModels(json).filter { it.isFree }
            cache = clean to freeOnly
            UltronResult.Ok(CloudRanking.rankOpenRouterFree(freeOnly))
        } catch (e: CloudHttpException) {
            UltronResult.Err(e.toUltron())
        } catch (t: Throwable) {
            UltronResult.Err(UltronError.Unreachable(t.message ?: "OpenRouter validation failed"))
        }
    }

    suspend fun prewarm() {
        if (!isConfigured) return
        val key = secrets.current().openRouter
        if (cache?.first == key) return
        runCatching { freeModelsMeta() }
    }

    fun stream(request: ChatRequest, explicitModel: String?): Flow<ChatChunk> = flow {
        val key = secrets.current().openRouter
        if (key.isBlank()) {
            throw UltronError.Authorisation("No OpenRouter API key is set. Add one in Settings.")
        }
        // Strictly refuse non-free explicit paid model IDs so free-tier keys never incur surprise charges.
        if (explicitModel != null && explicitModel != CloudRanking.OPENROUTER_FREE_ROUTER && !explicitModel.endsWith(":free")) {
            val cachedMatch = cachedFreeMeta().firstOrNull { it.id == explicitModel }
            if (cachedMatch == null) {
                throw UltronError.Validation("OpenRouter preset allows only verified \$0/free models or openrouter/free.")
            }
        }

        val candidates: List<String> = explicitModel?.let(::listOf) ?: run {
            val cached = cachedFreeMeta()
            if (cached.isNotEmpty()) CloudRanking.rankOpenRouterFree(cached) else listOf(CloudRanking.OPENROUTER_FREE_ROUTER)
        }

        streamWithFallback(
            provider = "OpenRouter",
            fallbackStatuses = setOf(404, 410, 429, 500, 502, 503, 504),
            candidates = { candidates }
        ) { model -> streamOne(model, request) }.collect { emit(it) }
    }

    private fun streamOne(model: String, request: ChatRequest): Flow<ChatChunk> = flow {
        var lastUsage: Usage? = null
        var finishReason: String? = null
        var emittedContent = false
        val accumulator = ToolCallAccumulator()
        http.streamData(
            provider = "OpenRouter",
            url = "$BASE/chat/completions",
            headers = headers() + ("Accept" to "text/event-stream"),
            body = buildBody(model, request).toString()
        ).collect { data ->
            val parsed = CloudParsers.openAiParsedDelta(data)
            parsed.streamError?.let { msg -> throw CloudHttpException("OpenRouter", 502, msg) }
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
                val decoded = tc.name?.let { CloudToolBridge.fromWireName(it, request.tools) }
                accumulator.accept(index = tc.index, name = decoded, arguments = tc.arguments)
                emittedContent = true
            }
        }
        val hasTools = !accumulator.isEmpty()
        if (!emittedContent && !hasTools) {
            throw CloudHttpException("OpenRouter", 502, "Model $model returned an empty response")
        }
        if (hasTools) emit(ChatChunk.Tools(accumulator.finish()))
        val stop = when {
            hasTools || finishReason == "tool_calls" -> StopReason.TOOL_CALLS
            finishReason == "length" -> StopReason.LENGTH
            else -> StopReason.STOP
        }
        emit(ChatChunk.Done(usage = lastUsage, stopReason = stop))
    }

    private fun buildBody(model: String, request: ChatRequest): JsonObject = buildJsonObject {
        put("model", model)
        put("stream", true)
        if (request.tools.isNotEmpty()) {
            put("tools", CloudToolBridge.openAiToolsJson(request.tools))
            put("tool_choice", "auto")
        }
        put("max_tokens", request.settings.maxOutputTokens)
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

    companion object {
        private const val BASE = "https://openrouter.ai/api/v1"
    }
}
