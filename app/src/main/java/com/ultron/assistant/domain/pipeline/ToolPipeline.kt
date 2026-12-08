package com.ultron.assistant.domain.pipeline

import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolError
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import kotlinx.serialization.json.JsonObject

/**
 * Runs a call through the ordered stages. The sealed [PipelineResult] tells the
 * executor exactly what happened: completed with a result, stopped at a named
 * stage, or paused for approval. There is no fourth outcome.
 */
class ToolPipeline(
    private val stages: List<PipelineStage>
) {
    sealed interface PipelineResult {
        data class Completed(val result: ToolResult) : PipelineResult
        data class Rejected(val stage: String, val result: ToolResult) : PipelineResult
        data class Paused(val hash: String) : PipelineResult
    }

    suspend fun run(call: ToolCall, toolContext: ToolContext, conversationId: String): PipelineResult {
        val ctx = PipelineContext(call, toolContext, conversationId)

        for (stage in stages) {
            when (val outcome = stage.evaluate(ctx)) {
                is StageOutcome.Continue -> Unit

                is StageOutcome.AwaitApproval -> {
                    UltronLog.i(TAG) { "call ${call.callId} paused for approval at ${stage.name}" }
                    return PipelineResult.Paused(outcome.hash)
                }

                is StageOutcome.Stop -> {
                    UltronLog.i(TAG) { "call ${call.callId} rejected at ${stage.name}: ${outcome.code}" }
                    return PipelineResult.Rejected(
                        stage = stage.name,
                        result = ToolResult(
                            callId = call.callId, toolId = call.toolId,
                            status = ToolStatus.REJECTED, data = JsonObject(emptyMap()),
                            error = ToolError(outcome.code, outcome.message, stage.name, outcome.retryable),
                            startedAt = toolContext.deadlineAtMillis, finishedAt = toolContext.deadlineAtMillis
                        )
                    )
                }
            }
        }

        val result = ctx.result
            ?: return PipelineResult.Rejected(
                "pipeline",
                ToolResult(
                    callId = call.callId, toolId = call.toolId, status = ToolStatus.FAILED,
                    data = JsonObject(emptyMap()),
                    error = ToolError("pipeline.no_result", "The pipeline finished without a result.", "pipeline"),
                    startedAt = 0, finishedAt = 0
                )
            )
        return PipelineResult.Completed(result)
    }

    companion object { const val TAG = "ToolPipeline" }
}
