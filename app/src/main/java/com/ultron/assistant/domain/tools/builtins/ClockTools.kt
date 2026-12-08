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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

class ClockTimerTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "clock.timer",
        version = "1.0.0",
        title = "Set Android timer",
        description = "Sets a countdown timer on the device clock app in seconds.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("seconds") { put("type", "integer") }
                putJsonObject("label") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("seconds")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val seconds = call.input["seconds"]?.jsonPrimitive?.intOrNull ?: 0
        val label = call.input["label"]?.jsonPrimitive?.contentOrNull ?: "Ultron timer"
        val res = device.setTimer(seconds, label)
        return if (res.ok) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject {
                    put("message", res.message)
                    put("seconds", seconds)
                },
                evidence = buildJsonObject { put("timerSeconds", seconds) },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("clock.timer_failed", res.message, "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }
}

class ClockAlarmTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "clock.alarm",
        version = "1.0.0",
        title = "Set Android alarm",
        description = "Sets a daily alarm on the device clock app using 24-hour hour (0-23) and minute (0-59).",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("hour") { put("type", "integer") }
                putJsonObject("minute") { put("type", "integer") }
                putJsonObject("label") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("hour")); add(JsonPrimitive("minute")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val hour = call.input["hour"]?.jsonPrimitive?.intOrNull ?: -1
        val minute = call.input["minute"]?.jsonPrimitive?.intOrNull ?: -1
        val label = call.input["label"]?.jsonPrimitive?.contentOrNull ?: "Ultron alarm"
        val res = device.setAlarm(hour, minute, label)
        return if (res.ok) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject {
                    put("message", res.message)
                    res.detail?.let { put("time", it) }
                },
                evidence = buildJsonObject { put("alarmTime", res.detail ?: "") },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("clock.alarm_failed", res.message, "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }
}
