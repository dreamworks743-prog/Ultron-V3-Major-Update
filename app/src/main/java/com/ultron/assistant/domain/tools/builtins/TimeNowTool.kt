package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** Read-only, idempotent, no approval. The simplest honest tool. */
class TimeNowTool @Inject constructor(
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "time.now",
        version = "1.0.0",
        title = "Current time",
        description = "Returns the current date and time in the device time zone.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 5,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val now = clock.nowMillis()
        val zone = ZoneId.systemDefault()
        val iso = DateTimeFormatter.ISO_OFFSET_DATE_TIME
            .format(Instant.ofEpochMilli(now).atZone(zone))

        return ToolResult(
            callId = call.callId, toolId = manifest.id, status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("epochMillis", now)
                put("iso8601", iso)
                put("zone", zone.id)
            },
            startedAt = now, finishedAt = clock.nowMillis()
        )
    }
}
