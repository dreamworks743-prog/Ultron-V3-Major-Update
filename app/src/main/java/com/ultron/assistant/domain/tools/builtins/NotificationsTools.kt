package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.notifications.ActiveNotificationStore
import com.ultron.assistant.domain.notifications.NotificationTriageService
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

/**
 * Reads the live notification shade and replies inline through RemoteInput.
 * Everything stays on device; the notification listener must be enabled by the
 * user in system Settings, and Ultron says so instead of pretending it can see.
 */
class NotificationsReadReplyTool @Inject constructor(
    private val activeNotifications: ActiveNotificationStore,
    private val triage: NotificationTriageService,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "notifications.read_reply",
        version = "1.0.0",
        title = "Read or reply to notifications",
        description = "Lists the current notifications, reads one aloud, or sends an inline reply to a messaging notification without opening the app.",
        risk = RiskLevel.EXTERNAL,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("action") {
                    put("type", "string")
                    put("description", "list, read, or reply")
                }
                putJsonObject("target") {
                    put("type", "string")
                    put("description", "Sender name, app name, or notification key, used by read and reply")
                }
                putJsonObject("message") { put("type", "string") }
                putJsonObject("limit") { put("type", "integer") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("action")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 15,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val action = call.input["action"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
        val target = call.input["target"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val message = call.input["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val limit = (call.input["limit"]?.jsonPrimitive?.intOrNull ?: 8).coerceIn(1, 25)

        fun fail(code: String, text: String): ToolResult = ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.FAILED,
            data = buildJsonObject { put("message", text) },
            error = ToolError(code, text, "execute"),
            startedAt = started,
            finishedAt = clock.nowMillis()
        )

        return when (action) {
            "list", "read", "summary" -> {
                val items = activeNotifications.summary(limit)
                if (items.isEmpty()) {
                    return fail(
                        "notifications.empty",
                        "There are no active notifications to read. If notification access is off, enable it in Settings → " +
                            "Apps → Special access → Notification access → Ultron."
                    )
                }
                ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.SUCCESS,
                    data = buildJsonObject {
                        put("count", items.size)
                        put(
                            "notifications",
                            buildJsonArray {
                                items.forEach { n ->
                                    add(buildJsonObject {
                                        put("key", n.key)
                                        put("app", n.appLabel)
                                        put("title", n.title)
                                        put("text", n.text)
                                        put("can_reply", n.canReply)
                                    })
                                }
                            }
                        )
                    },
                    evidence = buildJsonObject { put("count", items.size) },
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            }
            "reply" -> {
                if (target.isBlank() || message.isBlank()) {
                    return fail("notifications.bad_request", "A reply needs both a target (sender or app) and a message.")
                }
                val res = triage.replyInline(target, message)
                res.fold(
                    onSuccess = { text ->
                        ToolResult(
                            callId = call.callId,
                            toolId = manifest.id,
                            status = ToolStatus.SUCCESS,
                            data = buildJsonObject { put("message", text) },
                            evidence = buildJsonObject { put("target", target) },
                            startedAt = started,
                            finishedAt = clock.nowMillis()
                        )
                    },
                    onFailure = { err ->
                        fail("notifications.reply_failed", err.message ?: "Could not send the reply.")
                    }
                )
            }
            else -> fail(
                "notifications.unknown_action",
                "Unknown action '$action'. Use list, read, or reply."
            )
        }
    }
}
