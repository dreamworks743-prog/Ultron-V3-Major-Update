package com.ultron.assistant.domain.pipeline.stages

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.approval.ApprovalDecision
import com.ultron.assistant.domain.approval.ApprovalHash
import com.ultron.assistant.domain.approval.ApprovalRequest
import com.ultron.assistant.domain.approval.ApprovalStore
import com.ultron.assistant.domain.pipeline.PipelineContext
import com.ultron.assistant.domain.pipeline.PipelineStage
import com.ultron.assistant.domain.pipeline.StageOutcome
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.ToolRegistry

/** 6. Risk — classify and compute the approval hash the next stage uses. */
class RiskStage(private val registry: ToolRegistry) : PipelineStage {
    override val name = "risk"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        val manifest = registry.get(ctx.call.toolId)!!.manifest
        ctx.approvalHash = ApprovalHash.of(manifest.id, manifest.version, ctx.call.input)
        return StageOutcome.Continue
    }
}

/**
 * 7. Approve — pause unless the risk needs no approval, or a prior decision or
 * conversation grant already covers this exact hash.
 */
class ApproveStage(
    private val registry: ToolRegistry,
    private val approvals: ApprovalStore,
    private val clock: UltronClock,
    private val summarise: (String, kotlinx.serialization.json.JsonObject) -> String
) : PipelineStage {
    override val name = "approve"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        val manifest = registry.get(ctx.call.toolId)!!.manifest
        if (!manifest.risk.requiresApproval || manifest.approval == ApprovalMode.NEVER) {
            return StageOutcome.Continue
        }

        val hash = ctx.approvalHash!!
        val now = clock.nowMillis()
        val request = ApprovalRequest(
            runId = ctx.toolContext.runId,
            callId = ctx.call.callId,
            toolId = manifest.id,
            toolVersion = manifest.version,
            toolTitle = manifest.title,
            risk = manifest.risk,
            input = ctx.call.input,
            humanSummary = summarise(manifest.id, ctx.call.input),
            hash = hash,
            createdAtMillis = now,
            expiresAtMillis = now + ApprovalRequest.TTL_MS
        )

        // Every risky call requires an exact-invocation decision. A prior
        // approval of the same tool in this conversation does NOT cover a call
        // with different arguments, a different target, or a repeat invocation.
        return when (approvals.consume(request)) {
            ApprovalDecision.APPROVED -> StageOutcome.Continue
            ApprovalDecision.DENIED -> StageOutcome.Stop("approve.denied", "You declined this action.")
            null -> {
                approvals.request(request)
                StageOutcome.AwaitApproval(hash)
            }
        }
    }
}
