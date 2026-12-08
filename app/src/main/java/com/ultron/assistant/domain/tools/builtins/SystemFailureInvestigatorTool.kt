package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.data.intelligence.SelfKnowledgeEngine
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

class SystemFailureInvestigatorTool @Inject constructor(
    private val engine: SelfKnowledgeEngine,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "system.failure_investigate",
        version = "1.0.0",
        title = "Investigate Ultron failures and performance",
        description = "Inspects recent failed runs, redacted crash records, provider latency metrics, and AntiGem status.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("focus") { put("type", "string") }
            }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 15,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val focus = call.input["focus"]?.jsonPrimitive?.content.orEmpty().ifBlank { "recent failure diagnosis" }
        val report = engine.investigateForChat(focus)
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("evidence", report)
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
