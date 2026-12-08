package com.ultron.assistant.data.mcp

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolError
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Adapts one remote MCP tool to Ultron's tool contract.
 *
 * Risk is classified from the tool name and description using PocketStrike's
 * keyword rule: destructive verbs require confirmation, read verbs run
 * silently, everything else is treated as an external call that asks once per
 * conversation.
 */
class McpToolBridge(
    private val server: McpServerConfig,
    private val tool: McpToolDef,
    private val clock: UltronClock,
    private val invoke: suspend (JsonObject) -> JsonObject
) : UltronTool {

    private val risk: RiskLevel = classify("${tool.name} ${tool.description}")

    override val manifest: ToolManifest = ToolManifest(
        id = toolId(server.id, tool.name),
        version = "1.0.0",
        title = tool.name.replace('_', ' ').replaceFirstChar { it.uppercase() },
        description = tool.description.ifBlank { "MCP tool ${tool.name} from ${server.name}" },
        risk = risk,
        inputSchema = tool.inputSchema,
        approval = when (risk) {
            RiskLevel.READ_ONLY -> ApprovalMode.NEVER
            RiskLevel.DESTRUCTIVE, RiskLevel.SENSITIVE -> ApprovalMode.ALWAYS
            else -> ApprovalMode.ONCE_PER_CONVERSATION
        },
        timeoutSeconds = 60,
        idempotent = risk == RiskLevel.READ_ONLY
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        return runCatching { invoke(call.input) }
            .fold(
                onSuccess = { data ->
                    val isError = (data["isError"] as? JsonPrimitive)?.contentOrNull == "true"
                    if (isError) {
                        ToolResult(
                            callId = call.callId,
                            toolId = manifest.id,
                            status = ToolStatus.FAILED,
                            data = data,
                            error = ToolError(
                                "mcp.remote_error",
                                (data["text"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifBlank { "Remote tool reported an error" },
                                "execute"
                            ),
                            startedAt = started,
                            finishedAt = clock.nowMillis()
                        )
                    } else {
                        ToolResult(
                            callId = call.callId,
                            toolId = manifest.id,
                            status = ToolStatus.SUCCESS,
                            data = data,
                            evidence = kotlinx.serialization.json.buildJsonObject {
                                put("mcp_server", server.id)
                                put("mcp_tool", tool.name)
                            },
                            startedAt = started,
                            finishedAt = clock.nowMillis()
                        )
                    }
                },
                onFailure = { error ->
                    ToolResult(
                        callId = call.callId,
                        toolId = manifest.id,
                        status = ToolStatus.FAILED,
                        data = JsonObject(emptyMap()),
                        error = ToolError(
                            "mcp.call_failed",
                            error.message ?: "MCP call failed",
                            "execute",
                            retryable = true
                        ),
                        startedAt = started,
                        finishedAt = clock.nowMillis()
                    )
                }
            )
    }

    companion object {
        fun sanitize(raw: String): String {
            val cleaned = raw.lowercase().map {
                if (it.isLetterOrDigit() && it.code < 128 || it == '_') it else '_'
            }.joinToString("").trim('_').ifBlank { "x" }
            return if (cleaned.first().isLetter()) cleaned else "t_$cleaned"
        }

        fun toolId(serverId: String, toolName: String): String =
            "mcp.${sanitize(serverId)}.${sanitize(toolName)}"

        fun prefix(serverId: String): String = "mcp.${sanitize(serverId)}."

        fun classify(text: String): RiskLevel {
            val lower = text.lowercase()
            val destructive = listOf(
                "delete", "remove", "kill", "shutdown", "restart", "format",
                "drop", "clear", "irreversible", "destroy", "erase", "wipe"
            )
            val safe = listOf(
                "get", "list", "read", "search", "fetch", "query", "calc",
                "status", "info", "find", "check", "lookup", "weather"
            )
            return when {
                destructive.any { lower.contains(it) } -> RiskLevel.DESTRUCTIVE
                safe.any { lower.contains(it) } -> RiskLevel.READ_ONLY
                else -> RiskLevel.EXTERNAL
            }
        }
    }
}
