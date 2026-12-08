package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.data.memory.HermesMemoryStore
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
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

/**
 * The three self-evolution tools of the Hermes memory system. All are gated by
 * the user's `autoEvolveEnabled` toggle; when it is off they refuse to write.
 *
 * These are reversible text appends, so they are REVERSIBLE_WRITE and ask once
 * per conversation under Ultron's approval policy rather than never.
 */
class LearnUserPreferenceTool @Inject constructor(
    private val hermes: HermesMemoryStore,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "hermes.learn_user_preference",
        version = "1.0.0",
        title = "Learn a user preference",
        description = "Records a durable preference about the user (language, tone, habits) into USER.md so it persists across sessions.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("preference") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("preference")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        if (!hermes.autoEvolveEnabled) return disabled(call.callId, manifest.id, started)
        val text = call.input["preference"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (text.isBlank()) return blank(call.callId, manifest.id, started, "preference")
        hermes.learnUserPreference(text)
        return ok(call.callId, manifest.id, "user", text, clock)
    }
}

class RememberFactTool @Inject constructor(
    private val hermes: HermesMemoryStore,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "hermes.remember_fact",
        version = "1.0.0",
        title = "Remember a long-term fact",
        description = "Stores a durable fact, project detail, or environment context into MEMORY.md for future sessions.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("fact") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("fact")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        if (!hermes.autoEvolveEnabled) return disabled(call.callId, manifest.id, started)
        val text = call.input["fact"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (text.isBlank()) return blank(call.callId, manifest.id, started, "fact")
        hermes.rememberFact(text)
        return ok(call.callId, manifest.id, "memory", text, clock)
    }
}

class UpdateAgentSoulTool @Inject constructor(
    private val hermes: HermesMemoryStore,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "hermes.update_agent_soul",
        version = "1.0.0",
        title = "Update Ultron's persona rule",
        description = "Adds a durable persona or relationship rule to SOUL.md so Ultron's tone evolves with the user.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("rule") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("rule")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        if (!hermes.autoEvolveEnabled) return disabled(call.callId, manifest.id, started)
        val text = call.input["rule"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (text.isBlank()) return blank(call.callId, manifest.id, started, "rule")
        hermes.updateAgentSoul(text)
        return ok(call.callId, manifest.id, "soul", text, clock)
    }
}

private fun ok(callId: String, toolId: String, file: String, text: String, clock: UltronClock) = ToolResult(
    callId = callId,
    toolId = toolId,
    status = ToolStatus.SUCCESS,
    data = buildJsonObject {
        put("status", "saved")
        put("file", "$file.md")
        put("content", text)
    },
    evidence = buildJsonObject { put("saved_to", "$file.md") },
    startedAt = clock.nowMillis(),
    finishedAt = clock.nowMillis()
)

private fun disabled(callId: String, toolId: String, started: Long) = ToolResult(
    callId = callId,
    toolId = toolId,
    status = ToolStatus.REJECTED,
    data = JsonObject(emptyMap()),
    error = ToolError("hermes.disabled", "Auto-evolve is off. Enable it in Settings → Memory.", "execute"),
    startedAt = started,
    finishedAt = started
)

private fun blank(callId: String, toolId: String, started: Long, field: String) = ToolResult(
    callId = callId,
    toolId = toolId,
    status = ToolStatus.FAILED,
    data = JsonObject(emptyMap()),
    error = ToolError("hermes.empty", "$field is empty", "execute"),
    startedAt = started,
    finishedAt = started
)
