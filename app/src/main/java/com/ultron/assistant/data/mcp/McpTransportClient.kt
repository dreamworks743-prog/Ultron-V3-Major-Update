package com.ultron.assistant.data.mcp

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Minimal JSON-RPC 2.0 client for MCP.
 *
 * Every call is a single POST. Responses are accepted either as plain JSON or
 * as a Server-Sent-Events body, because a Streamable HTTP server may answer
 * with `text/event-stream` and put the JSON-RPC reply in one `data:` frame.
 * The legacy `sse` transport is handled the same way against its message
 * endpoint; servers that require a separate GET stream are reported as an
 * error rather than silently hanging.
 */
@Singleton
class McpTransportClient @Inject constructor(
    private val client: HttpClient
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class RpcReply(val body: JsonObject?, val sessionId: String?)

    suspend fun initialize(config: McpServerConfig): RpcReply {
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", "initialize")
            put("params", buildJsonObject {
                put("protocolVersion", "2025-06-18")
                put("capabilities", buildJsonObject {})
                put("clientInfo", buildJsonObject {
                    put("name", "Ultron")
                    put("version", "3.0")
                })
            })
        }
        val reply = rpc(config, payload, sessionId = null)
        // The MCP handshake is not complete until the client acknowledges.
        runCatching {
            rpc(
                config,
                buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("method", "notifications/initialized")
                },
                reply.sessionId
            )
        }
        return reply
    }

    suspend fun listTools(config: McpServerConfig, sessionId: String?): List<McpToolDef> {
        val reply = rpc(
            config,
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 2)
                put("method", "tools/list")
                put("params", buildJsonObject {})
            },
            sessionId
        )
        val tools = reply.body?.get("result")?.jsonObject?.get("tools")?.jsonArray ?: return emptyList()
        return tools.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val description = (obj["description"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val schema = (obj["inputSchema"] as? JsonObject) ?: buildJsonObject { put("type", "object") }
            McpToolDef(name = name, description = description, inputSchema = schema)
        }
    }

    /** Calls a tool and flattens its `content` array into text plus structured data. */
    suspend fun callTool(
        config: McpServerConfig,
        sessionId: String?,
        toolName: String,
        arguments: JsonObject
    ): JsonObject {
        val reply = rpc(
            config,
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 3)
                put("method", "tools/call")
                put("params", buildJsonObject {
                    put("name", toolName)
                    put("arguments", arguments)
                })
            },
            sessionId
        )
        val root = reply.body ?: error("Empty response from MCP server")
        (root["error"] as? JsonObject)?.let { err ->
            val message = (err["message"] as? JsonPrimitive)?.contentOrNull ?: "MCP error"
            error(message)
        }
        val result = (root["result"] as? JsonObject) ?: error("MCP response had no result")
        return flattenResult(result)
    }

    private fun flattenResult(result: JsonObject): JsonObject {
        val texts = mutableListOf<String>()
        (result["content"] as? JsonArray)?.forEach { item ->
            val obj = item as? JsonObject ?: return@forEach
            val type = (obj["type"] as? JsonPrimitive)?.contentOrNull
            if (type == "text") {
                (obj["text"] as? JsonPrimitive)?.contentOrNull?.let { texts.add(it) }
            }
        }
        return buildJsonObject {
            put("text", texts.joinToString("\n"))
            put("isError", (result["isError"] as? JsonPrimitive)?.contentOrNull?.toBoolean() ?: false)
            if (result.containsKey("structuredContent")) {
                put("structured", result["structuredContent"] ?: JsonPrimitive(""))
            }
        }
    }

    private suspend fun rpc(config: McpServerConfig, payload: JsonObject, sessionId: String?): RpcReply {
        val response = client.post(config.url) {
            header(HttpHeaders.ContentType, ContentType.Application.Json)
            header(HttpHeaders.Accept, "application/json, text/event-stream")
            config.headers.forEach { (key, value) -> header(key, value) }
            if (sessionId != null) header("Mcp-Session-Id", sessionId)
            setBody(payload.toString())
        }
        val newSession = response.headers["Mcp-Session-Id"] ?: sessionId
        val text = response.bodyAsText()
        if (response.status.value >= 400) {
            error("MCP HTTP ${response.status.value}: ${text.take(300)}")
        }
        if (text.isBlank()) return RpcReply(null, newSession)

        val body = if (text.trimStart().startsWith("{")) {
            runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
        } else {
            parseSse(text)
        }
        return RpcReply(body, newSession)
    }

    private fun parseSse(text: String): JsonObject? {
        var last: JsonObject? = null
        text.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("data:") }
            .forEach { line ->
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") return@forEach
                runCatching { json.parseToJsonElement(data) as? JsonObject }
                    .getOrNull()
                    ?.let { obj -> if (obj.containsKey("result") || obj.containsKey("error")) last = obj }
            }
        return last
    }

    fun parseArguments(element: JsonElement?): JsonObject =
        element as? JsonObject ?: JsonObject(emptyMap())
}
