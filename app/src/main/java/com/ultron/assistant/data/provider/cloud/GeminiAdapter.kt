package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.settings.SecretStore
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
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Google Gemini over the public REST API with server-sent events.
 *
 * Chat and image input only. Tool calling is intentionally not offered through
 * Gemini in this version: the model catalogue reports toolCalling=false for it
 * so the router never sends a tool run here and never pretends it could.
 */
@Singleton
class GeminiAdapter @Inject constructor(
    private val http: CloudHttp,
    private val secrets: SecretStore
) {

    @Volatile
    private var cache: Pair<String, List<String>>? = null

    val isConfigured: Boolean get() = secrets.current().hasGemini

    private fun headers(): Map<String, String> =
        mapOf("x-goog-api-key" to secrets.current().gemini)

    /** Ranked models this key can use. Cached per key for the process lifetime. */
    suspend fun rankedModels(): List<String> {
        val key = secrets.current().gemini
        if (key.isBlank()) {
            throw UltronError.Authorisation("No Gemini API key is set. Add one in Settings.")
        }
        cache?.let { if (it.first == key) return it.second }

        val json = try {
            http.getJson("Gemini", "$BASE/models?pageSize=200", headers())
        } catch (e: CloudHttpException) {
            throw e.toUltron()
        }
        val models = (json["models"] as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                ?: return@mapNotNull null
            val methods = (obj["supportedGenerationMethods"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
            CloudRanking.GeminiModel(name, methods)
        }
        return CloudRanking.rankGemini(models).also { cache = key to it }
    }

    fun cachedModels(): List<String> {
        val key = secrets.current().gemini
        if (key.isBlank()) return emptyList()
        return cache?.takeIf { it.first == key }?.second.orEmpty()
    }

    suspend fun validateKey(rawKey: String): com.ultron.assistant.core.common.UltronResult<List<String>> {
        val clean = rawKey.trim()
        if (clean.isBlank()) {
            return com.ultron.assistant.core.common.UltronResult.Err(UltronError.Validation("Gemini key is empty."))
        }
        return try {
            val json = http.getJson("Gemini", "$BASE/models?pageSize=200", mapOf("x-goog-api-key" to clean))
            val models = (json["models"] as? JsonArray).orEmpty().mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val name = (obj["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: return@mapNotNull null
                val methods = (obj["supportedGenerationMethods"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                CloudRanking.GeminiModel(name, methods)
            }
            val ranked = CloudRanking.rankGemini(models)
            cache = clean to ranked
            com.ultron.assistant.core.common.UltronResult.Ok(ranked)
        } catch (e: CloudHttpException) {
            com.ultron.assistant.core.common.UltronResult.Err(e.toUltron())
        } catch (t: Throwable) {
            com.ultron.assistant.core.common.UltronResult.Err(UltronError.Unreachable(t.message ?: "Gemini validation failed"))
        }
    }

    /** Pre-warms the TLS/HTTP2 socket and model ranking off the critical send path. */
    suspend fun prewarm() {
        if (!isConfigured) return
        val key = secrets.current().gemini
        if (cache?.first == key) return
        runCatching { rankedModels() }
    }

    private fun fastCandidates(): List<String> {
        val key = secrets.current().gemini
        if (key.isBlank()) {
            throw UltronError.Authorisation("No Gemini API key is set. Add one in Settings.")
        }
        cache?.let { if (it.first == key) return it.second }
        return FAST_DEFAULTS
    }

    /** [explicitModel] null means "best available, with fallback". */
    fun stream(request: ChatRequest, explicitModel: String?): Flow<ChatChunk> = flow {
        val initial = explicitModel?.let(::listOf) ?: fastCandidates()
        val wasCached = explicitModel != null || cache?.first == secrets.current().gemini
        var emitted = false
        try {
            streamWithFallback(
                provider = "Gemini",
                fallbackStatuses = setOf(404, 410, 429, 500, 503, 504),
                candidates = { initial }
            ) { model -> streamOne(model, request) }.collect {
                emitted = true
                emit(it)
            }
        } catch (e: UltronError.Validation) {
            // If fast defaults were all 404 before cache warmed, discover live models once.
            if (!emitted && !wasCached && e.message.contains("could not find that model")) {
                streamWithFallback(
                    provider = "Gemini",
                    fallbackStatuses = setOf(404, 410, 429, 500, 503, 504),
                    candidates = { rankedModels() }
                ) { model -> streamOne(model, request) }.collect { emit(it) }
            } else {
                throw e
            }
        }
    }

    private fun streamOne(model: String, request: ChatRequest): Flow<ChatChunk> = flow {
        var usage: Usage? = null
        var finish: String? = null
        var emittedContent = false
        val accumulator = ToolCallAccumulator()

        http.streamData(
            provider = "Gemini",
            url = "$BASE/models/$model:streamGenerateContent?alt=sse",
            headers = headers(),
            body = buildBody(model, request).toString()
        ).collect { data ->
            if (data.isEmpty()) return@collect
            val frame = CloudParsers.geminiFrame(data)
            if (frame.usage != null) usage = frame.usage
            if (frame.finishReason != null) finish = frame.finishReason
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
        }

        val hasTools = !accumulator.isEmpty()
        if (!emittedContent && !hasTools) {
            throw CloudHttpException("Gemini", 502, "Model $model returned an empty response")
        }
        if (hasTools) emit(ChatChunk.Tools(accumulator.finish()))
        emit(
            ChatChunk.Done(
                usage = usage,
                stopReason = when {
                    hasTools -> StopReason.TOOL_CALLS
                    finish == "MAX_TOKENS" -> StopReason.LENGTH
                    else -> StopReason.STOP
                }
            )
        )
    }

    private fun buildBody(model: String, request: ChatRequest): JsonObject {
        val contentsArray = contents(request)
        if (contentsArray.isEmpty()) {
            throw UltronError.Validation("Gemini requires at least one user message.")
        }
        return buildBodyChecked(model, request, contentsArray)
    }

    private fun buildBodyChecked(model: String, request: ChatRequest, contentsArray: JsonArray): JsonObject = buildJsonObject {
        if (request.settings.systemPrompt.isNotBlank()) {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", request.settings.systemPrompt) })
                }
            }
        }
        put("contents", contentsArray)
        if (request.tools.isNotEmpty()) {
            put("tools", CloudToolBridge.geminiToolsJson(request.tools))
        }
        putJsonObject("generationConfig") {
            put("temperature", request.settings.temperature)
            put("topP", request.settings.topP)
            put("maxOutputTokens", request.settings.maxOutputTokens)
            if (model.contains("2.5")) {
                putJsonObject("thinkingConfig") {
                    if (request.settings.fastMode) {
                        put("thinkingBudget", if (model.contains("pro")) 128 else 0)
                    } else {
                        put("includeThoughts", true)
                    }
                }
            }
        }
    }

    /**
     * Gemini wants alternating user/model turns, so adjacent turns with the
     * same role are merged into one content block. TOOL and SYSTEM turns are
     * not representable here and are skipped.
     */
    private fun contents(request: ChatRequest): JsonArray {
        data class Block(val role: String, val parts: MutableList<JsonObject>)

        val blocks = mutableListOf<Block>()
        for (turn in request.turns) {
            val role = when (turn.role) {
                MessageRole.USER, MessageRole.TOOL -> "user"
                MessageRole.ASSISTANT -> "model"
                else -> continue
            }
            val parts = mutableListOf<JsonObject>()
            val textContent = if (turn.role == MessageRole.TOOL) {
                "[Tool result: ${turn.toolName ?: "tool"}]\n${turn.content}"
            } else {
                turn.content
            }
            if (textContent.isNotEmpty()) parts += buildJsonObject { put("text", textContent) }
            turn.images.forEach { base64 ->
                parts += buildJsonObject {
                    putJsonObject("inlineData") {
                        put("mimeType", "image/jpeg")
                        put("data", base64)
                    }
                }
            }
            if (parts.isEmpty()) continue
            val last = blocks.lastOrNull()
            if (last != null && last.role == role) last.parts += parts else blocks += Block(role, parts)
        }
        return buildJsonArray {
            blocks.forEach { block ->
                add(
                    buildJsonObject {
                        put("role", block.role)
                        put("parts", JsonArray(block.parts))
                    }
                )
            }
        }
    }

    companion object {
        const val BASE = "https://generativelanguage.googleapis.com/v1beta"
        private val FAST_DEFAULTS = listOf(
            "gemini-2.5-flash",
            "gemini-2.0-flash",
            "gemini-flash-latest"
        )
    }
}
