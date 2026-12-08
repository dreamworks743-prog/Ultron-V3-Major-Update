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

class AppsListTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "apps.list",
        version = "1.0.0",
        title = "List installed apps",
        description = "Lists launchable apps installed on this Android phone.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("limit") { put("type", "integer") }
            }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val limit = (call.input["limit"]?.jsonPrimitive?.intOrNull ?: 50).coerceIn(1, 200)
        val apps = device.listApps(limit)
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("count", apps.size)
                put(
                    "apps",
                    buildJsonArray {
                        apps.forEach { app ->
                            add(
                                buildJsonObject {
                                    put("label", app.label)
                                    put("package", app.packageName)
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

class AppsLaunchTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "apps.launch",
        version = "1.0.0",
        title = "Open an installed app",
        description = "Opens an app on the phone by app name or package name.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("app") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("app")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val app = call.input["app"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val res = device.launchApp(app)
        return if (res.ok) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject {
                    put("message", res.message)
                    res.detail?.let { put("package", it) }
                },
                evidence = buildJsonObject { put("launched", res.detail ?: app) },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("apps.not_found", listOfNotNull(res.message, res.detail).joinToString(" "), "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }
}
