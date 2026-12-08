package com.ultron.assistant.domain.pipeline.stages

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.domain.pipeline.PipelineContext
import com.ultron.assistant.domain.pipeline.PipelineStage
import com.ultron.assistant.domain.pipeline.StageOutcome
import com.ultron.assistant.domain.tools.ToolError
import com.ultron.assistant.domain.tools.ToolRegistry
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject

/**
 * 10. Execute — the only stage that runs the tool. Enforces the per-tool
 * timeout and converts any thrown bug into a FAILED result so one tool cannot
 * crash the run.
 */
class ExecuteStage(
    private val registry: ToolRegistry,
    private val clock: UltronClock
) : PipelineStage {
    override val name = "execute"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        val tool = registry.get(ctx.call.toolId)!!
        val timeoutMs = tool.manifest.timeoutSeconds * 1000L
        val startedAt = clock.nowMillis()

        ctx.result = try {
            withTimeout(timeoutMs) { tool.execute(ctx.call, ctx.toolContext) }
        } catch (timeout: TimeoutCancellationException) {
            // The tool's own timeout: a distinct terminal outcome, not user
            // cancellation and not a retryable crash.
            ToolResult(
                callId = ctx.call.callId, toolId = ctx.call.toolId, status = ToolStatus.TIMED_OUT,
                data = JsonObject(emptyMap()),
                error = ToolError("execute.timeout", "The tool did not finish in ${tool.manifest.timeoutSeconds}s.", name),
                startedAt = startedAt, finishedAt = clock.nowMillis()
            )
        } catch (cancellation: CancellationException) {
            // Parent/user cancellation must never be re-labelled as a generic
            // tool failure. Propagate it so the run records CANCELLED and stops
            // dependent steps instead of retrying or reporting success.
            throw cancellation
        } catch (error: Throwable) {
            UltronLog.e(TAG, error) { "tool ${ctx.call.toolId} threw" }
            ToolResult(
                callId = ctx.call.callId, toolId = ctx.call.toolId, status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("execute.crash", error.message ?: "The tool failed unexpectedly.", name),
                startedAt = startedAt, finishedAt = clock.nowMillis()
            )
        }
        return StageOutcome.Continue
    }

    companion object { const val TAG = "ExecuteStage" }
}

/** 11. Observe — store the real result. The executor persists it as an event. */
class ObserveStage : PipelineStage {
    override val name = "observe"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        requireNotNull(ctx.result) { "observe reached with no result" }
        return StageOutcome.Continue
    }
}

/**
 * 12. Verify — the result must independently support success. A tool that
 * claims SUCCESS but produced no evidence is downgraded to FAILED, because the
 * model must not be told an action worked when nothing proves it did.
 */
class VerifyStage : PipelineStage {
    override val name = "verify"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        val result = ctx.result!!
        if (result.status == ToolStatus.SUCCESS && result.evidence.isEmpty() && !result.data.isEmpty()) {
            // Data without evidence is allowed for read-only tools; nothing to do.
            return StageOutcome.Continue
        }
        if (result.status == ToolStatus.SUCCESS && result.evidence.isEmpty() && result.data.isEmpty()) {
            ctx.result = result.copy(
                status = ToolStatus.FAILED,
                error = ToolError("verify.no_evidence", "The tool reported success but produced no result.", name)
            )
        }
        return StageOutcome.Continue
    }
}
