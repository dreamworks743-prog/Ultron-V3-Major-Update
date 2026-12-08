package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.domain.provider.Usage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Pure parsing of cloud stream frames and error bodies. No network, no Android. */
object CloudParsers {

    data class ToolCallDelta(
        val index: Int,
        val name: String?,
        val arguments: JsonElement?
    )

    data class GeminiFrame(
        val text: String,
        val usage: Usage?,
        val finishReason: String?,
        val thinking: String = "",
        val toolCalls: List<ToolCallDelta> = emptyList()
    )

    data class OpenAiDelta(
        val text: String,
        val thinking: String = "",
        val usage: Usage? = null,
        val finishReason: String? = null,
        val streamError: String? = null,
        val toolCalls: List<ToolCallDelta> = emptyList()
    )

    data class OpenRouterModelMeta(
        val id: String,
        val displayName: String,
        val isFree: Boolean,
        val contextTokens: Int,
        val supportsVision: Boolean,
        val supportsTools: Boolean
    )

    data class OllamaCloudModelMeta(
        val id: String,
        val displayName: String,
        val contextTokens: Int,
        val supportsVision: Boolean,
        val supportsTools: Boolean,
        val defaultReasoningLevel: String? = null,
        val supportedReasoningLevels: Set<String> = emptySet()
    )

    data class OllamaCloudFrame(
        val text: String = "",
        val thinking: String = "",
        val usage: Usage? = null,
        val finishReason: String? = null,
        val done: Boolean = false,
        val errorMessage: String? = null,
        val toolCalls: List<ToolCallDelta> = emptyList()
    )

    /**
     * One Gemini SSE data frame. A blocked prompt is a typed validation error:
     * returning an empty string would show the user a blank answer with no
     * explanation, which is the silent failure this app refuses.
     */
    fun geminiFrame(json: String): GeminiFrame {
        val root = UltronJson.parseToJsonElement(json) as? JsonObject
            ?: throw UltronError.ProviderContract("Gemini sent a frame that is not a JSON object")

        val block = (root["promptFeedback"] as? JsonObject)
            ?.get("blockReason").asString()
        if (!block.isNullOrEmpty()) {
            throw UltronError.Validation("Gemini blocked this prompt ($block). Rephrase it and try again.")
        }

        val candidate = (root["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
        val parts = ((candidate?.get("content") as? JsonObject)?.get("parts") as? JsonArray).orEmpty()
        val textBuilder = StringBuilder()
        val thinkingBuilder = StringBuilder()
        val toolCalls = mutableListOf<ToolCallDelta>()
        parts.forEach { part ->
            val obj = part as? JsonObject ?: return@forEach
            val fnCall = obj["functionCall"] as? JsonObject
            if (fnCall != null) {
                val fnName = fnCall["name"].asString()
                val fnArgs = fnCall["args"]
                toolCalls += ToolCallDelta(index = toolCalls.size, name = fnName, arguments = fnArgs)
                return@forEach
            }
            val partText = obj["text"].asString().orEmpty()
            if (partText.isEmpty()) return@forEach
            val thought = (obj["thought"] as? JsonPrimitive)?.booleanOrNull == true
            if (thought) thinkingBuilder.append(partText) else textBuilder.append(partText)
        }

        val usageObject = root["usageMetadata"] as? JsonObject
        val usage = usageObject?.let {
            val tokensIn = (it["promptTokenCount"] as? JsonPrimitive)?.intOrNull ?: 0
            val tokensOut = (it["candidatesTokenCount"] as? JsonPrimitive)?.intOrNull ?: 0
            if (tokensIn == 0 && tokensOut == 0) null else Usage(tokensIn, tokensOut, 0, 0, 0)
        }

        return GeminiFrame(
            text = textBuilder.toString(),
            usage = usage,
            finishReason = candidate?.get("finishReason").asString(),
            thinking = thinkingBuilder.toString(),
            toolCalls = toolCalls
        )
    }

    /** One OpenAI-compatible SSE data payload. [DONE] and empty frames yield empty text. */
    fun openAiDelta(data: String): String = openAiParsedDelta(data).text

    /** Extracts visible content, reasoning deltas, usage, finishReason, and embedded stream errors. */
    fun openAiParsedDelta(data: String): OpenAiDelta {
        if (data.isEmpty() || data == "[DONE]") return OpenAiDelta("")
        val root = runCatching { UltronJson.parseToJsonElement(data) }.getOrNull() as? JsonObject
            ?: return OpenAiDelta("")
        extractEmbeddedErrorFromObject(root)?.let { err ->
            return OpenAiDelta(text = "", streamError = err)
        }
        val usageObj = root["usage"] as? JsonObject
        val usage = usageObj?.let {
            val promptTokens = (it["prompt_tokens"] as? JsonPrimitive)?.intOrNull ?: 0
            val completionTokens = (it["completion_tokens"] as? JsonPrimitive)?.intOrNull ?: 0
            val totalTimeSec = (it["total_time"] as? JsonPrimitive)?.doubleOrNull
            val completionTimeSec = (it["completion_time"] as? JsonPrimitive)?.doubleOrNull
            val evalMs = ((completionTimeSec ?: 0.0) * 1000.0).toLong()
            val totalMs = ((totalTimeSec ?: 0.0) * 1000.0).toLong()
            if (promptTokens == 0 && completionTokens == 0) null
            else Usage(promptTokens, completionTokens, totalMs, 0L, evalMs)
        }
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
            ?: return OpenAiDelta("", usage = usage)
        val finishReason = choice["finish_reason"].asString()
        val delta = choice["delta"] as? JsonObject
            ?: return OpenAiDelta("", usage = usage, finishReason = finishReason)
        val text = delta["content"].asString().orEmpty()
        val thinking = (delta["reasoning_content"] ?: delta["reasoning"] ?: delta["thinking"]).asString().orEmpty()
        val toolCalls = parseOpenAiToolCalls(delta["tool_calls"] as? JsonArray)
        return OpenAiDelta(
            text = text,
            thinking = thinking,
            usage = usage,
            finishReason = finishReason,
            toolCalls = toolCalls
        )
    }

    private fun parseOpenAiToolCalls(arr: JsonArray?): List<ToolCallDelta> {
        if (arr == null || arr.isEmpty()) return emptyList()
        return arr.mapIndexedNotNull { pos, el ->
            val obj = el as? JsonObject ?: return@mapIndexedNotNull null
            val idx = (obj["index"] as? JsonPrimitive)?.intOrNull ?: pos
            val fn = obj["function"] as? JsonObject ?: return@mapIndexedNotNull null
            ToolCallDelta(
                index = idx,
                name = fn["name"].asString(),
                arguments = fn["arguments"]
            )
        }
    }

    /**
     * Parses Ollama Cloud `/v1/models` (which includes both `models` metadata and `data` list)
     * as well as native `/api/tags` (`models` array). Excludes hidden or API-unsupported entries.
     */
    fun parseOllamaCloudModels(root: JsonObject): List<OllamaCloudModelMeta> {
        val modelsArr = root["models"] as? JsonArray
        val dataArr = root["data"] as? JsonArray
        val richList = modelsArr.orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val supportedInApi = (obj["supported_in_api"] as? JsonPrimitive)?.booleanOrNull
            if (supportedInApi == false) return@mapNotNull null
            val visibility = obj["visibility"].asString()
            if (visibility == "hide") return@mapNotNull null

            val id = (obj["slug"] ?: obj["model"] ?: obj["name"]).asString()
                ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val displayName = obj["display_name"].asString()?.takeIf { it.isNotBlank() } ?: id
            val caps = (obj["capabilities"] as? JsonArray).orEmpty().mapNotNull { it.asString() }
            val modalities = (obj["input_modalities"] as? JsonArray).orEmpty().mapNotNull { it.asString() }
            val contextLen = (obj["context_window"] as? JsonPrimitive)?.intOrNull ?: 128_000
            val defaultReasoning = obj["default_reasoning_level"].asString()
            val supportedLevels = (obj["supported_reasoning_levels"] as? JsonArray).orEmpty().mapNotNull { lvl ->
                (lvl as? JsonObject)?.get("effort").asString()?.lowercase()
            }.toSet()

            OllamaCloudModelMeta(
                id = id,
                displayName = displayName,
                contextTokens = contextLen,
                supportsVision = modalities.any { it.equals("image", ignoreCase = true) } ||
                    caps.any { it.equals("vision", ignoreCase = true) },
                supportsTools = caps.any { it.equals("tools", ignoreCase = true) },
                defaultReasoningLevel = defaultReasoning,
                supportedReasoningLevels = supportedLevels
            )
        }
        if (richList.isNotEmpty()) return richList

        return dataArr.orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].asString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            OllamaCloudModelMeta(
                id = id,
                displayName = id,
                contextTokens = 128_000,
                supportsVision = false,
                supportsTools = false
            )
        }
    }

    /**
     * Tolerant parser for Ollama Cloud `/api/chat` NDJSON lines (also tolerating SSE `data:` framing
     * or object-shaped `"error"` envelopes without throwing SerializationException).
     */
    fun parseOllamaCloudLine(rawLine: String): OllamaCloudFrame? {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || trimmed.startsWith(":")) return null
        val payload = if (trimmed.startsWith("data:")) trimmed.removePrefix("data:").trim() else trimmed
        if (payload.isEmpty() || payload == "[DONE]") return null

        val root = runCatching { UltronJson.parseToJsonElement(payload) }.getOrNull() as? JsonObject
            ?: return OllamaCloudFrame(errorMessage = "Unexpected non-JSON stream frame: ${payload.take(180)}")

        extractEmbeddedErrorFromObject(root)?.let { err ->
            return OllamaCloudFrame(errorMessage = err)
        }

        // Handle OpenAI-style delta payload seamlessly if an upstream route wraps chunks in `choices`.
        if (root["choices"] is JsonArray) {
            val delta = openAiParsedDelta(payload)
            return OllamaCloudFrame(
                text = delta.text,
                thinking = delta.thinking,
                usage = delta.usage,
                finishReason = delta.finishReason,
                done = delta.finishReason != null,
                errorMessage = delta.streamError,
                toolCalls = delta.toolCalls
            )
        }

        val messageObj = root["message"] as? JsonObject
        val text = (messageObj?.get("content") ?: root["response"]).asString().orEmpty()
        val thinking = (messageObj?.get("thinking") ?: messageObj?.get("reasoning") ?: root["thinking"])
            .asString().orEmpty()
        val toolCalls = (messageObj?.get("tool_calls") as? JsonArray).orEmpty().mapIndexedNotNull { pos, el ->
            val obj = el as? JsonObject ?: return@mapIndexedNotNull null
            val fn = obj["function"] as? JsonObject ?: return@mapIndexedNotNull null
            val idx = (fn["index"] as? JsonPrimitive)?.intOrNull
                ?: (obj["index"] as? JsonPrimitive)?.intOrNull
                ?: pos
            ToolCallDelta(
                index = idx,
                name = fn["name"].asString(),
                arguments = fn["arguments"]
            )
        }
        val done = (root["done"] as? JsonPrimitive)?.booleanOrNull == true
        val doneReason = root["done_reason"].asString()

        val promptEval = (root["prompt_eval_count"] as? JsonPrimitive)?.intOrNull
        val evalCount = (root["eval_count"] as? JsonPrimitive)?.intOrNull
        val totalNs = (root["total_duration"] as? JsonPrimitive)?.longOrNull ?: 0L
        val loadNs = (root["load_duration"] as? JsonPrimitive)?.longOrNull ?: 0L
        val evalNs = (root["eval_duration"] as? JsonPrimitive)?.longOrNull ?: 0L
        val usage = if (done && (promptEval != null || evalCount != null)) {
            Usage(
                tokensIn = promptEval ?: 0,
                tokensOut = evalCount ?: 0,
                totalDurationMs = totalNs / 1_000_000L,
                loadDurationMs = loadNs / 1_000_000L,
                evalDurationMs = evalNs / 1_000_000L
            )
        } else null

        return OllamaCloudFrame(
            text = text,
            thinking = thinking,
            usage = usage,
            finishReason = doneReason,
            done = done,
            toolCalls = toolCalls
        )
    }

    fun extractEmbeddedError(jsonLine: String): String? {
        val root = runCatching { UltronJson.parseToJsonElement(jsonLine) }.getOrNull() as? JsonObject
            ?: return null
        return extractEmbeddedErrorFromObject(root)
    }

    private fun extractEmbeddedErrorFromObject(root: JsonObject): String? {
        val error = root["error"] ?: return null
        return when (error) {
            is JsonPrimitive -> error.contentOrNull?.takeIf { it.isNotBlank() }
            is JsonObject -> error["message"].asString()?.takeIf { it.isNotBlank() } ?: error.toString()
            else -> error.toString()
        }
    }

    fun parseOpenRouterModels(root: JsonObject): List<OpenRouterModelMeta> {
        val data = root["data"] as? JsonArray ?: return emptyList()
        return data.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].asString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = obj["name"].asString()?.takeIf { it.isNotBlank() } ?: id
            val pricing = obj["pricing"] as? JsonObject
            val promptPrice = pricing?.get("prompt").asString()?.toDoubleOrNull()
            val compPrice = pricing?.get("completion").asString()?.toDoubleOrNull()
            val isFree = id == "openrouter/free" ||
                id.endsWith(":free") ||
                (promptPrice != null && compPrice != null && promptPrice == 0.0 && compPrice == 0.0)
            val contextLen = (obj["context_length"] as? JsonPrimitive)?.intOrNull ?: 16_384
            val modalities = ((obj["architecture"] as? JsonObject)?.get("input_modalities") as? JsonArray)
                .orEmpty().mapNotNull { it.asString() }
            val params = (obj["supported_parameters"] as? JsonArray)
                .orEmpty().mapNotNull { it.asString() }
            OpenRouterModelMeta(
                id = id,
                displayName = name,
                isFree = isFree,
                contextTokens = contextLen,
                supportsVision = modalities.any { it.equals("image", ignoreCase = true) },
                supportsTools = params.any { it.equals("tools", ignoreCase = true) }
            )
        }
    }

    /** Extracts a readable message from the many error body shapes cloud APIs return. */
    fun apiError(body: String): String {
        if (body.isBlank()) return "empty error body"
        val root = runCatching { UltronJson.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return body.take(300)

        val error = root["error"]
        if (error is JsonObject) {
            error["message"].asString()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        if (error is JsonPrimitive) error.contentOrNull?.takeIf { it.isNotEmpty() }?.let { return it }
        root["message"].asString()?.takeIf { it.isNotEmpty() }?.let { return it }
        root["detail"].asString()?.takeIf { it.isNotEmpty() }?.let { return it }
        root["title"].asString()?.takeIf { it.isNotEmpty() }?.let { return it }
        val errorsArr = root["errors"] as? JsonArray
        val firstErr = (errorsArr?.firstOrNull() as? JsonObject)?.get("message")?.asString()
            ?: (errorsArr?.firstOrNull() as? JsonPrimitive)?.contentOrNull
        if (!firstErr.isNullOrEmpty()) return firstErr
        return body.take(300)
    }

    private fun JsonElement?.asString(): String? = when (this) {
        null, JsonNull -> null
        is JsonPrimitive -> contentOrNull
        else -> null
    }
}
