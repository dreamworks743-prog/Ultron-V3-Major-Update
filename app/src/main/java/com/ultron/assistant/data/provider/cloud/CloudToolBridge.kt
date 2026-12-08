package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.domain.provider.ToolSchema
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Shared helpers to bridge Ultron's dot-namespaced tool IDs (e.g. `time.now`)
 * across OpenAI-compatible, Ollama Cloud, and Gemini function-calling schemas.
 */
object CloudToolBridge {

    fun toWireName(toolId: String): String = toolId.replace('.', '_')
        .let { if (toolId.contains('.')) toolId.replace(".", "__") else it }

    fun fromWireName(wireName: String, offered: List<ToolSchema>): String {
        val exact = offered.firstOrNull { it.name == wireName }?.name
        if (exact != null) return exact
        return offered.firstOrNull { toWireName(it.name) == wireName }?.name
            ?: wireName.replace("__", ".")
    }

    fun openAiToolsJson(tools: List<ToolSchema>): JsonArray = buildJsonArray {
        tools.forEach { schema ->
            val params = runCatching {
                UltronJson.parseToJsonElement(schema.parametersJson) as? JsonObject
            }.getOrNull() ?: buildJsonObject { put("type", "object") }

            add(
                buildJsonObject {
                    put("type", "function")
                    put(
                        "function",
                        buildJsonObject {
                            put("name", toWireName(schema.name))
                            put("description", schema.description)
                            put("parameters", params)
                        }
                    )
                }
            )
        }
    }

    fun geminiToolsJson(tools: List<ToolSchema>): JsonArray = buildJsonArray {
        add(
            buildJsonObject {
                put(
                    "functionDeclarations",
                    buildJsonArray {
                        tools.forEach { schema ->
                            val rawParams = runCatching {
                                UltronJson.parseToJsonElement(schema.parametersJson) as? JsonObject
                            }.getOrNull() ?: buildJsonObject { put("type", "object") }
                            val cleaned = sanitizeSchemaForGemini(rawParams)
                            add(
                                buildJsonObject {
                                    put("name", toWireName(schema.name))
                                    put("description", schema.description)
                                    val props = cleaned["properties"] as? JsonObject
                                    if (props != null && props.isNotEmpty()) {
                                        put("parameters", cleaned)
                                    }
                                }
                            )
                        }
                    }
                )
            }
        )
    }

    fun sanitizeSchemaForGemini(obj: JsonObject): JsonObject = buildJsonObject {
        obj.forEach { (k, v) ->
            if (k in GEMINI_UNSUPPORTED_SCHEMA_KEYS) return@forEach
            put(k, sanitizeElement(v))
        }
    }

    private fun sanitizeElement(el: JsonElement): JsonElement = when (el) {
        is JsonObject -> sanitizeSchemaForGemini(el)
        is JsonArray -> buildJsonArray { el.forEach { add(sanitizeElement(it)) } }
        else -> el
    }

    private val GEMINI_UNSUPPORTED_SCHEMA_KEYS = setOf(
        "additionalProperties",
        "pattern",
        "\$schema",
        "minLength",
        "maxLength",
        "minimum",
        "maximum"
    )
}
