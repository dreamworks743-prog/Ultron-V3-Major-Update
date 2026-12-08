package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.repository.MessageRepository
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

/** Read-only search over the user's own stored messages. No approval. */
class ConversationSearchTool @Inject constructor(
    private val messages: MessageRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "conversation.search",
        version = "1.0.0",
        title = "Search conversations",
        description = "Searches your saved conversations for messages matching a query.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string"); put("minLength", 2) }
                putJsonObject("limit") { put("type", "integer"); put("minimum", 1); put("maximum", 20) }
            }
            putJsonArray("required") { add("query") }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val query = call.input["query"]!!.jsonPrimitive.content
        val limit = call.input["limit"]?.jsonPrimitive?.intOrNull ?: 5

        val hits = messages.search(query, limit)

        return ToolResult(
            callId = call.callId, toolId = manifest.id, status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("query", query)
                put("count", hits.size)
                putJsonArray("results") {
                    hits.forEach { hit ->
                        addJsonObject {
                            put("conversationId", hit.conversationId)
                            put("role", hit.role.name)
                            put("snippet", hit.content.replace(Regex("\\s+"), " ").trim().take(240))
                            put("createdAt", hit.createdAt)
                        }
                    }
                }
            },
            startedAt = started, finishedAt = clock.nowMillis()
        )
    }
}
