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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

class WebSearchOpenTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "web.search_open",
        version = "1.0.0",
        title = "Open web search",
        description = "Opens the device browser with a web search for the given query.",
        risk = RiskLevel.EXTERNAL,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("query")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val query = call.input["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val res = device.openWebSearch(query)
        return if (res.ok) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject { put("message", res.message) },
                evidence = buildJsonObject { put("url", res.detail ?: "") },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("web.open_failed", res.message, "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }
}

class UrlOpenTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "url.open",
        version = "1.0.0",
        title = "Open URL in browser",
        description = "Opens a web URL in the phone's browser.",
        risk = RiskLevel.EXTERNAL,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("url") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("url")) })
        },
        approval = ApprovalMode.ALWAYS,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val url = call.input["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val res = device.openUrl(url)
        return if (res.ok) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject { put("message", res.message) },
                evidence = buildJsonObject { put("url", res.detail ?: "") },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("url.open_failed", res.message, "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }
}

class DeviceFlashlightTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "device.flashlight",
        version = "1.0.0",
        title = "Toggle flashlight",
        description = "Turns the phone's camera flashlight torch on or off.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("enabled") { put("type", "boolean") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("enabled")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val enabled = call.input["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
        val res = device.setFlashlight(enabled)
        return if (res.ok) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject { put("message", res.message); put("enabled", enabled) },
                evidence = buildJsonObject { put("flashlightEnabled", enabled) },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("device.flashlight_failed", res.message, "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }
}

class DeviceSettingsOpenTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "device.settings",
        version = "1.0.0",
        title = "Open device settings",
        description = "Opens Android settings (main, wifi, bluetooth, sound, display, or battery).",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("section") { put("type", "string") }
            }
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val section = call.input["section"]?.jsonPrimitive?.contentOrNull
        val res = device.openSettings(section)
        return if (res.ok) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject { put("message", res.message) },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("device.settings_failed", res.message, "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }
}
