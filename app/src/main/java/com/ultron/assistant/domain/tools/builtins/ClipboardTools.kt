package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.DeviceGateway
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

class ClipboardReadTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "clipboard.read",
        version = "1.0.0",
        title = "Read clipboard",
        description = "Reads the current text stored in the device clipboard.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 5,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val res = device.readClipboard()
        return if (res.ok) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject { put("text", res.message) },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("clipboard.read_failed", res.message, "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }
}

class ClipboardWriteTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "clipboard.write",
        version = "1.0.0",
        title = "Copy text to clipboard",
        description = "Copies text onto the device clipboard.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("text") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("text")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 5,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val text = call.input["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val res = device.copyClipboard(text)
        return if (res.ok) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject { put("message", res.message) },
                evidence = buildJsonObject { put("copiedChars", text.length) },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("clipboard.write_failed", res.message, "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }
}
