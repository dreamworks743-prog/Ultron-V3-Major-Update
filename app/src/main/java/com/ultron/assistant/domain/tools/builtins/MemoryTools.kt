package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.repository.UserMemoryRepository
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
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

class MemorySaveTool @Inject constructor(
    private val memories: UserMemoryRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "memory.save",
        version = "1.0.0",
        title = "Save personal memory",
        description = "Stores a user fact, preference, or routine into Ultron's persistent local memory.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("content") { put("type", "string") }
                putJsonObject("category") { put("type", "string") }
                putJsonObject("key") { put("type", "string") }
                putJsonObject("importance") { put("type", "integer") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("content")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val content = call.input["content"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (content.isBlank()) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("memory.empty", "Memory content is empty", "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
        val category = call.input["category"]?.jsonPrimitive?.contentOrNull ?: "fact"
        val key = call.input["key"]?.jsonPrimitive?.contentOrNull
        val importance = call.input["importance"]?.jsonPrimitive?.intOrNull ?: 3
        val saved = memories.remember(content, category, key, importance)
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("id", saved.id)
                put("category", saved.category)
                put("key", saved.key)
                put("content", saved.content)
            },
            evidence = buildJsonObject { put("memoryId", saved.id) },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}

class MemorySearchTool @Inject constructor(
    private val memories: UserMemoryRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "memory.search",
        version = "1.0.0",
        title = "Search personal memory",
        description = "Searches facts and preferences Ultron previously remembered about the user.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string") }
            }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val query = call.input["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val hits = memories.search(query, scope = "global", limit = 15)
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("count", hits.size)
                put(
                    "memories",
                    buildJsonArray {
                        hits.forEach { m ->
                            add(
                                buildJsonObject {
                                    put("id", m.id)
                                    put("category", m.category)
                                    put("content", m.content)
                                }
                            )
                        }
                    }
                )
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}

class MemoryForgetTool @Inject constructor(
    private val memories: UserMemoryRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "memory.forget",
        version = "1.0.0",
        title = "Forget personal memory",
        description = "Deletes stored personal memories matching a keyword or key.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("query")) })
        },
        approval = ApprovalMode.ALWAYS,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val query = call.input["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val removed = memories.forgetMatching(query)
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("removedCount", removed)
                put("query", query)
            },
            evidence = buildJsonObject { put("removedCount", removed) },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
