package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.data.intelligence.ArchKnowledgeRepository
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

/** Read-only review of verified improvements and pending self-improvement proposals. */
class SystemImprovementTool @Inject constructor(
    private val archRepo: ArchKnowledgeRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "system.improvement_review",
        version = "1.0.0",
        title = "Review Ultron improvements",
        description = "Lists verified user improvements and currently tracked improvement proposals.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {}
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val improvements = archRepo.verifiedImprovements(limit = 6)
        val proposals = archRepo.listProposals(limit = 6)
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("verifiedImprovements", buildJsonArray {
                    improvements.forEach {
                        addJsonObject {
                            put("title", it.title)
                            put("benefit", it.userBenefit)
                        }
                    }
                })
                put("plannedProposals", buildJsonArray {
                    proposals.forEach {
                        addJsonObject {
                            put("id", it.id)
                            put("status", it.status)
                            put("title", it.title)
                            put("userBenefit", it.userBenefit)
                        }
                    }
                })
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}

/**
 * Controlled self-improvement proposal recorder: requires user approval before saving
 * a proposed system change to technical memory. Never modifies live app code blindly.
 */
class SystemImprovementProposeTool @Inject constructor(
    private val archRepo: ArchKnowledgeRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "system.improvement_propose",
        version = "1.0.0",
        title = "Save controlled improvement proposal",
        description = "Saves a planned Ultron improvement proposal awaiting human review and testing.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("title") { put("type", "string"); put("minLength", 3) }
                putJsonObject("userBenefit") { put("type", "string"); put("minLength", 5) }
                putJsonObject("evidence") { put("type", "string") }
            }
            putJsonArray("required") { add("title"); add("userBenefit") }
        },
        approval = ApprovalMode.ALWAYS,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val title = call.input["title"]!!.jsonPrimitive.content.trim()
        val benefit = call.input["userBenefit"]!!.jsonPrimitive.content.trim()
        val evidence = call.input["evidence"]?.jsonPrimitive?.content?.trim().orEmpty()
        val saved = archRepo.recordProposal(title, benefit, evidence)
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("proposalId", saved.id)
                put("status", saved.status)
                put("title", saved.title)
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
