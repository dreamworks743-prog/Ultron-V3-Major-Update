package com.ultron.assistant.domain.pipeline.stages

import com.ultron.assistant.domain.pipeline.PipelineContext
import com.ultron.assistant.domain.pipeline.PipelineStage
import com.ultron.assistant.domain.pipeline.StageOutcome
import com.ultron.assistant.domain.tools.ToolRegistry

/** 1. Parse — the call arrived as a decoded ToolCall already; reject empties. */
class ParseStage : PipelineStage {
    override val name = "parse"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        if (ctx.call.toolId.isBlank()) {
            return StageOutcome.Stop("parse.empty", "The model proposed a tool call with no tool id.")
        }
        return StageOutcome.Continue
    }
}

/** 2. Exists — the tool must be registered. */
class ExistsStage(private val registry: ToolRegistry) : PipelineStage {
    override val name = "exists"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        val tool = registry.get(ctx.call.toolId)
            ?: return StageOutcome.Stop(
                "exists.unknown",
                "The model asked for a tool that does not exist: ${ctx.call.toolId}."
            )
        ctx.resolvedToolVersion = tool.manifest.version
        return StageOutcome.Continue
    }
}
