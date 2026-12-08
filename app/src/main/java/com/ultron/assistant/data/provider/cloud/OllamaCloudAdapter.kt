package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.network.NdjsonReader
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.core.network.dto.TagsResponse
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.data.provider.ToolCallAccumulator
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.StopReason
import com.ultron.assistant.domain.provider.Usage
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct Official Ollama Cloud adapter (`https://ollama.com/api` & `https://ollama.com/v1`).
 *
 * Strictly zero-download cloud inference: never requires local Ollama, localhost:11434,
 * AntiGem Termux, or multi-GB weight downloads.
 *
 * - Validates credentials against authenticated `/api/usage` (unlike `/api/tags`, which is public).
 * - Discovers live capabilities (`supported_in_api`, vision modalities, context length, reasoning levels)
 *   from `/v1/models` with fallback to `/api/tags`.
 * - Uses resilient JSON line parsing on `/api/chat` with automatic pre-output fallback to OpenAI-compatible
 *   `/v1/chat/completions` SSE if an upstream model/route fails native format handling.
 */
@Singleton
class OllamaCloudAdapter @Inject constructor(
    private val client: HttpClient,
    private val secrets: SecretStore
) {
    private data class CachedCatalog(
        val key: String,
        val rankedIds: List<String>,
        val metaById: Map<String, CloudParsers.OllamaCloudModelMeta>
    )

    @Volatile
    private var cache: CachedCatalog? = null

    val isConfigured: Boolean get() = secrets.current().hasOllamaCloud

    fun cachedModels(): List<String> {
        val key = secrets.current().ollamaCloud
        if (key.isBlank()) return emptyList()
        return cache?.takeIf { it.key == key }?.rankedIds.orEmpty()
    }

    fun cachedMeta(): Map<String, CloudParsers.OllamaCloudModelMeta> {
        val key = secrets.current().ollamaCloud
        if (key.isBlank()) return emptyMap()
        return cache?.takeIf { it.key == key }?.metaById.orEmpty()
    }

    suspend fun rankedModels(forceRefresh: Boolean = false): List<String> {
        val key = secrets.current().ollamaCloud
        if (key.isBlank()) {
            throw UltronError.Authorisation("No Ollama Cloud API key is set. Add one in Settings.")
        }
        if (!forceRefresh) {
            cache?.let { if (it.key == key && it.rankedIds.isNotEmpty()) return it.rankedIds }
        }
        return fetchAndCacheCatalog(key).rankedIds
    }

    suspend fun validateKey(rawKey: String): UltronResult<List<String>> {
        val clean = rawKey.trim()
        if (clean.isBlank()) {
            return UltronResult.Err(UltronError.Validation("Ollama Cloud key is empty."))
        }
        return try {
            verifyKeyAuth(clean)
            val catalog = fetchAndCacheCatalog(clean)
            UltronResult.Ok(catalog.rankedIds)
        } catch (e: CloudHttpException) {
            UltronResult.Err(e.toUltron())
        } catch (e: UltronError) {
            UltronResult.Err(e)
        } catch (t: Throwable) {
            UltronResult.Err(UltronError.Unreachable(t.message ?: "Ollama Cloud validation failed"))
        }
    }

    suspend fun prewarm() {
        if (!isConfigured) return
        val key = secrets.current().ollamaCloud
        if (cache?.key == key) return
        runCatching { rankedModels() }
    }

    fun stream(request: ChatRequest, explicitModel: String?): Flow<ChatChunk> = flow {
        val key = secrets.current().ollamaCloud
        if (key.isBlank()) {
            throw UltronError.Authorisation("No Ollama Cloud API key is set. Add one in Settings.")
        }

        val candidates = explicitModel?.let(::listOf) ?: rankedModels()
        if (candidates.isEmpty()) {
            throw UltronError.Validation("No Ollama Cloud models were returned for this account.")
        }

        streamWithFallback(
            provider = "Ollama Cloud",
            fallbackStatuses = setOf(400, 404, 410, 422, 429, 500, 502, 503, 504),
            candidates = { candidates }
        ) { model -> streamWithEndpointFallback(key, model, request) }.collect { emit(it) }
    }

    private fun streamWithEndpointFallback(
        key: String,
        model: String,
        request: ChatRequest
    ): Flow<ChatChunk> = flow {
        var emittedAny = false
        try {
            streamNativeChat(key, model, request).collect { chunk ->
                if (chunk is ChatChunk.Text || chunk is ChatChunk.Thinking || chunk is ChatChunk.Tools) emittedAny = true
                emit(chunk)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudHttpException) {
            if (emittedAny || e.status in setOf(401, 402, 403, 413, 429)) throw e
            // Retry pre-output on OpenAI-compatible SSE endpoint for format/model-route quirks.
            streamOpenAiCompat(key, model, request).collect { emit(it) }
        } catch (e: UltronError.ProviderContract) {
            if (emittedAny) throw e
            streamOpenAiCompat(key, model, request).collect { emit(it) }
        }
    }

    private fun streamNativeChat(
        key: String,
        model: String,
        request: ChatRequest
    ): Flow<ChatChunk> = flow {
        val body = buildNativeChatBody(model, request).toString()
        var emittedDone = false
        var emittedContent = false
        val accumulator = ToolCallAccumulator()

        client.preparePost("$API_BASE/chat") {
            header("Authorization", "Bearer $key")
            header("Accept", "application/x-ndjson, application/json")
            header("Accept-Encoding", "identity")
            header("Cache-Control", "no-cache")
            contentType(ContentType.Application.Json)
            setBody(body)
        }.execute { response ->
            if (response.status.value !in 200..299) {
                val text = runCatching { response.bodyAsText() }.getOrDefault("")
                throw CloudHttpException("Ollama Cloud", response.status.value, CloudParsers.apiError(text))
            }
            val channel = response.bodyAsChannel()
            NdjsonReader.forEachLine(channel) { line ->
                val frame = CloudParsers.parseOllamaCloudLine(line) ?: return@forEachLine true
                frame.errorMessage?.let { msg ->
                    val status = when {
                        msg.contains("rate", ignoreCase = true) || msg.contains("limit", ignoreCase = true) -> 429
                        msg.contains("unauthorized", ignoreCase = true) -> 401
                        msg.contains("payment", ignoreCase = true) || msg.contains("credit", ignoreCase = true) -> 402
                        else -> 502
                    }
                    throw CloudHttpException("Ollama Cloud", status, msg)
                }
                if (frame.thinking.isNotEmpty()) {
                    emittedContent = true
                    emit(ChatChunk.Thinking(frame.thinking))
                }
                if (frame.text.isNotEmpty()) {
                    emittedContent = true
                    emit(ChatChunk.Text(frame.text))
                }
                frame.toolCalls.forEach { tc ->
                    val decoded = tc.name?.let { CloudToolBridge.fromWireName(it, request.tools) }
                    accumulator.accept(index = tc.index, name = decoded, arguments = tc.arguments)
                    emittedContent = true
                }
                if (frame.done) {
                    val hasTools = !accumulator.isEmpty()
                    if (!emittedContent && !hasTools) {
                        throw CloudHttpException("Ollama Cloud", 502, "Model $model ended without output")
                    }
                    if (hasTools) emit(ChatChunk.Tools(accumulator.finish()))
                    val stop = when {
                        hasTools -> StopReason.TOOL_CALLS
                        frame.finishReason == "length" -> StopReason.LENGTH
                        else -> StopReason.STOP
                    }
                    emit(ChatChunk.Done(usage = frame.usage, stopReason = stop))
                    emittedDone = true
                    false
                } else {
                    true
                }
            }
        }
        if (!emittedDone) {
            val hasTools = !accumulator.isEmpty()
            if (!emittedContent && !hasTools) {
                throw CloudHttpException("Ollama Cloud", 502, "Model $model returned an empty stream")
            }
            if (hasTools) emit(ChatChunk.Tools(accumulator.finish()))
            emit(ChatChunk.Done(usage = null, stopReason = if (hasTools) StopReason.TOOL_CALLS else StopReason.STOP))
        }
    }

    private fun streamOpenAiCompat(
        key: String,
        model: String,
        request: ChatRequest
    ): Flow<ChatChunk> = flow {
        val body = buildOpenAiCompatBody(model, request).toString()
        var lastUsage: Usage? = null
        var finishReason: String? = null
        var emittedContent = false
        val accumulator = ToolCallAccumulator()

        client.preparePost("$V1_BASE/chat/completions") {
            header("Authorization", "Bearer $key")
            header("Accept", "text/event-stream")
            header("Accept-Encoding", "identity")
            header("Cache-Control", "no-cache")
            contentType(ContentType.Application.Json)
            setBody(body)
        }.execute { response ->
            if (response.status.value !in 200..299) {
                val text = runCatching { response.bodyAsText() }.getOrDefault("")
                throw CloudHttpException("Ollama Cloud", response.status.value, CloudParsers.apiError(text))
            }
            val channel = response.bodyAsChannel()
            NdjsonReader.forEachLine(channel) { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith(":")) return@forEachLine true
                val data = if (trimmed.startsWith("data:")) {
                    trimmed.removePrefix("data:").trim()
                } else if (trimmed.startsWith("{")) {
                    val err = CloudParsers.extractEmbeddedError(trimmed)
                    if (err != null) throw CloudHttpException("Ollama Cloud", 502, err)
                    trimmed
                } else {
                    return@forEachLine true
                }
                val parsed = CloudParsers.openAiParsedDelta(data)
                parsed.streamError?.let { msg -> throw CloudHttpException("Ollama Cloud", 502, msg) }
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
                true
            }
        }
        val hasTools = !accumulator.isEmpty()
        if (!emittedContent && !hasTools) {
            throw CloudHttpException("Ollama Cloud", 502, "Model $model returned an empty response")
        }
        if (hasTools) emit(ChatChunk.Tools(accumulator.finish()))
        val stop = when {
            hasTools || finishReason == "tool_calls" -> StopReason.TOOL_CALLS
            finishReason == "length" -> StopReason.LENGTH
            else -> StopReason.STOP
        }
        emit(ChatChunk.Done(usage = lastUsage, stopReason = stop))
    }

    private fun buildNativeChatBody(model: String, request: ChatRequest): JsonObject {
        val meta = cachedMeta()[model]
        val fastTurn = request.settings.fastMode || request.voiceMode
        return buildJsonObject {
            put("model", model)
            put("stream", true)
            if (fastTurn && meta != null) {
                when {
                    "none" in meta.supportedReasoningLevels -> put("think", false)
                    "low" in meta.supportedReasoningLevels -> put("think", "low")
                }
            }
            if (request.tools.isNotEmpty()) {
                put("tools", CloudToolBridge.openAiToolsJson(request.tools))
            }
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
                                val roleStr = if (turn.role == MessageRole.TOOL) "user" else wireRole(turn.role)
                                val contentText = if (turn.role == MessageRole.TOOL) {
                                    "[Tool result: ${turn.toolName ?: "tool"}]\n${turn.content}"
                                } else {
                                    turn.content
                                }
                                put("role", roleStr)
                                put("content", contentText)
                                if (turn.images.isNotEmpty()) {
                                    put(
                                        "images",
                                        buildJsonArray {
                                            turn.images.forEach { b64 -> add(kotlinx.serialization.json.JsonPrimitive(b64)) }
                                        }
                                    )
                                }
                            }
                        )
                    }
                }
            )
            put(
                "options",
                buildJsonObject {
                    put("temperature", request.settings.temperature)
                    put("top_p", request.settings.topP)
                    put("num_predict", request.settings.maxOutputTokens.coerceAtLeast(1024))
                }
            )
        }
    }

    private fun buildOpenAiCompatBody(model: String, request: ChatRequest): JsonObject {
        val meta = cachedMeta()[model]
        val fastTurn = request.settings.fastMode || request.voiceMode
        return buildJsonObject {
            put("model", model)
            put("stream", true)
            put("stream_options", buildJsonObject { put("include_usage", true) })
            put("max_tokens", request.settings.maxOutputTokens.coerceAtLeast(1024))
            put("temperature", request.settings.temperature)
            put("top_p", request.settings.topP)
            if (request.tools.isNotEmpty()) {
                put("tools", CloudToolBridge.openAiToolsJson(request.tools))
                put("tool_choice", "auto")
            }
            if (fastTurn && meta != null) {
                when {
                    "none" in meta.supportedReasoningLevels -> put("reasoning_effort", "none")
                    "low" in meta.supportedReasoningLevels -> put("reasoning_effort", "low")
                }
            }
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
                                val roleStr = if (turn.role == MessageRole.TOOL) "user" else wireRole(turn.role)
                                val contentText = if (turn.role == MessageRole.TOOL) {
                                    "[Tool result: ${turn.toolName ?: "tool"}]\n${turn.content}"
                                } else {
                                    turn.content
                                }
                                put("role", roleStr)
                                if (turn.images.isNotEmpty()) {
                                    put(
                                        "content",
                                        buildJsonArray {
                                            if (contentText.isNotEmpty()) {
                                                add(
                                                    buildJsonObject {
                                                        put("type", "text")
                                                        put("text", contentText)
                                                    }
                                                )
                                            }
                                            turn.images.forEach { b64 ->
                                                add(
                                                    buildJsonObject {
                                                        put("type", "image_url")
                                                        put(
                                                            "image_url",
                                                            buildJsonObject { put("url", "data:image/jpeg;base64,$b64") }
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    )
                                } else {
                                    put("content", contentText)
                                }
                            }
                        )
                    }
                }
            )
        }
    }

    private fun wireRole(role: MessageRole): String = when (role) {
        MessageRole.SYSTEM -> "system"
        MessageRole.USER -> "user"
        MessageRole.ASSISTANT -> "assistant"
        MessageRole.TOOL -> "tool"
    }

    /** `/api/tags` & `/v1/models` are public catalogs on ollama.com; `/api/usage` verifies auth. */
    private suspend fun verifyKeyAuth(key: String) {
        val response = client.get("$API_BASE/usage?range=24h") {
            header("Authorization", "Bearer $key")
        }
        val status = response.status.value
        if (status in listOf(401, 402, 403)) {
            val text = runCatching { response.bodyAsText() }.getOrDefault("")
            throw CloudHttpException("Ollama Cloud", status, CloudParsers.apiError(text))
        }
    }

    private suspend fun fetchAndCacheCatalog(key: String): CachedCatalog {
        val v1Meta = fetchV1Models(key)
        val metaMap: Map<String, CloudParsers.OllamaCloudModelMeta>
        val rankedIds: List<String>

        if (v1Meta.isNotEmpty()) {
            metaMap = v1Meta.associateBy { it.id }
            rankedIds = CloudRanking.rankOllamaCloud(v1Meta.map { it.id })
        } else {
            val tagIds = fetchCloudTagIds(key)
            metaMap = tagIds.associateWith { id ->
                CloudParsers.OllamaCloudModelMeta(
                    id = id,
                    displayName = id,
                    contextTokens = 128_000,
                    supportsVision = false,
                    supportsTools = false
                )
            }
            rankedIds = CloudRanking.rankOllamaCloud(tagIds)
        }
        return CachedCatalog(key = key, rankedIds = rankedIds, metaById = metaMap).also { cache = it }
    }

    private suspend fun fetchV1Models(key: String): List<CloudParsers.OllamaCloudModelMeta> {
        val response = runCatching {
            client.get("$V1_BASE/models") {
                header("Authorization", "Bearer $key")
            }
        }.getOrNull() ?: return emptyList()

        val status = response.status.value
        if (status in listOf(401, 403)) {
            val text = runCatching { response.bodyAsText() }.getOrDefault("")
            throw CloudHttpException("Ollama Cloud", status, CloudParsers.apiError(text))
        }
        if (status !in 200..299) return emptyList()
        val text = runCatching { response.bodyAsText() }.getOrDefault("")
        val root = runCatching { UltronJson.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return emptyList()
        return CloudParsers.parseOllamaCloudModels(root)
    }

    private suspend fun fetchCloudTagIds(key: String): List<String> {
        val response = client.get("$API_BASE/tags") {
            header("Authorization", "Bearer $key")
        }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw CloudHttpException("Ollama Cloud", response.status.value, CloudParsers.apiError(text))
        }
        val tags = UltronJson.decodeFromString<TagsResponse>(text)
        return tags.models.map { it.model ?: it.name }.filter { it.isNotBlank() }.distinct()
    }

    companion object {
        const val API_BASE = "https://ollama.com/api"
        const val V1_BASE = "https://ollama.com/v1"
    }
}
