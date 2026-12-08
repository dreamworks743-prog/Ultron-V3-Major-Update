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
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

class SystemCapabilitiesTool @Inject constructor(
    private val engine: SelfKnowledgeEngine,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "system.capability_audit",
        version = "1.0.0",
        title = "Audit Ultron capabilities",
        description = "Inspects verified capability availability (voice, vision, memory, tools, AI providers).",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {}
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 15,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val snapshot = engine.verifyAllAndSnapshot()
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("capabilities", buildJsonArray {
                    snapshot.capabilities.forEach { cap ->
                        addJsonObject {
                            put("id", cap.id)
                            put("title", cap.title)
                            put("availability", cap.availability.name)
                            put("summary", cap.plainSummary)
                            put("details", cap.progressDetail)
                        }
                    }
                })
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
