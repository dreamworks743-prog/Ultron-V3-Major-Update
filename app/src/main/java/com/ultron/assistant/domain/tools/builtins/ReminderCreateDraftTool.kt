package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.data.tools.ReminderDraftStore
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

/**
 * Reversible write: creates a reminder DRAFT only. It never schedules an alarm
 * or notification in v0.1, so it cannot surprise the user. Approval is required
 * once per conversation, and the created draft id is returned as evidence so
 * the verify stage can confirm the write really happened.
 */
class ReminderCreateDraftTool @Inject constructor(
    private val drafts: ReminderDraftStore,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "reminder.create_draft",
        version = "1.0.0",
        title = "Create a reminder draft",
        description = "Saves a reminder as a draft you can review. It does not schedule anything.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("title") { put("type", "string"); put("minLength", 1); put("maxLength", 200) }
                putJsonObject("notes") { put("type", "string"); put("maxLength", 2000) }
                putJsonObject("dueIso") { put("type", "string") }
            }
            putJsonArray("required") { add("title") }
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val title = call.input["title"]!!.jsonPrimitive.content
        val notes = call.input["notes"]?.jsonPrimitive?.contentOrNull
        val dueIso = call.input["dueIso"]?.jsonPrimitive?.contentOrNull

        val draftId = drafts.create(
            conversationId = context.conversationId,
            title = title,
            notes = notes,
            dueIso = dueIso,
            createdAt = started
        )

        return ToolResult(
            callId = call.callId, toolId = manifest.id, status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("draftId", draftId)
                put("title", title)
            },
            evidence = buildJsonObject {
                put("draftId", draftId)
                put("persisted", drafts.exists(draftId))
            },
            startedAt = started, finishedAt = clock.nowMillis()
        )
    }
}
