package com.ultron.assistant.domain.pipeline

import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext

/**
 * One gate in the pipeline. A stage either lets the call continue or stops it
 * with a reason. Stages never execute the tool; only the terminal Execute stage
 * does, and it is the last one. This keeps every decision auditable: the run
 * timeline records exactly which stage stopped a call.
 */
interface PipelineStage {
    val name: String

    suspend fun evaluate(ctx: PipelineContext): StageOutcome
}

sealed interface StageOutcome {
    data object Continue : StageOutcome
    data class Stop(val code: String, val message: String, val retryable: Boolean = false) : StageOutcome
    /** Pause the run for approval; the executor persists and waits. */
    data class AwaitApproval(val hash: String) : StageOutcome
}

/** Mutable state threaded through the stages for one call. */
class PipelineContext(
    val call: ToolCall,
    val toolContext: ToolContext,
    val conversationId: String
) {
    var resolvedToolVersion: String? = null
    var approvalHash: String? = null
    var result: com.ultron.assistant.domain.tools.ToolResult? = null
}
