package com.ultron.assistant.domain.pipeline.stages

import com.ultron.assistant.domain.pipeline.PipelineContext
import com.ultron.assistant.domain.pipeline.PipelineStage
import com.ultron.assistant.domain.pipeline.StageOutcome

/** 8. Budget — the run's tool-call budget must allow one more call. */
class BudgetStage(
    private val remainingToolCalls: (String) -> Int
) : PipelineStage {
    override val name = "budget"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        if (remainingToolCalls(ctx.toolContext.runId) <= 0) {
            return StageOutcome.Stop(
                "budget.tools",
                "This run has used all of its allowed tool calls."
            )
        }
        return StageOutcome.Continue
    }
}

/**
 * 9. Dedupe — reject an identical call (same hash) already made in this run.
 * Idempotent tools are exempt: repeating time.now is harmless. This stops the
 * model looping on the same failed call forever.
 */
class DedupeStage(
    private val seenHashes: (String) -> MutableSet<String>,
    private val isIdempotent: (String) -> Boolean
) : PipelineStage {
    override val name = "dedupe"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        if (isIdempotent(ctx.call.toolId)) return StageOutcome.Continue
        val seen = seenHashes(ctx.toolContext.runId)
        val hash = ctx.approvalHash!!
        if (!seen.add(hash)) {
            return StageOutcome.Stop(
                "dedupe.repeat",
                "This exact tool call was already made in this run; refusing to repeat it."
            )
        }
        return StageOutcome.Continue
    }
}
