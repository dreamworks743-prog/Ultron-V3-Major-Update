package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.DeviceGateway
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject

class DeviceStatusTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "device.status",
        version = "1.0.0",
        title = "Device and battery status",
        description = "Reads the phone's battery level, charging state, network type, Android version, and memory usage.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val snap = device.status()
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("device", snap.deviceModel)
                put("androidVersion", snap.androidVersion)
                put("sdk", snap.sdkInt)
                put("batteryPercent", snap.batteryPercent)
                put("charging", snap.charging)
                put("network", snap.networkTransport)
                put("appUsedRamMb", snap.appUsedRamMb)
                put("appMaxRamMb", snap.appMaxRamMb)
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
