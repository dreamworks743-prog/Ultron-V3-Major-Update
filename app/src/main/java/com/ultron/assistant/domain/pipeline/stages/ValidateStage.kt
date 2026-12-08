package com.ultron.assistant.domain.pipeline.stages

import com.ultron.assistant.core.json.JsonSchemaValidator
import com.ultron.assistant.domain.pipeline.PipelineContext
import com.ultron.assistant.domain.pipeline.PipelineStage
import com.ultron.assistant.domain.pipeline.StageOutcome
import com.ultron.assistant.domain.tools.ToolRegistry

/** 5. Validate — input must match the tool's declared JSON schema. */
class ValidateStage(
    private val registry: ToolRegistry,
    private val validator: JsonSchemaValidator
) : PipelineStage {
    override val name = "validate"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        val manifest = registry.get(ctx.call.toolId)!!.manifest
        val errors = validator.validate(manifest.inputSchema, ctx.call.input)
        if (errors.isNotEmpty()) {
            return StageOutcome.Stop(
                "validate.schema",
                "The tool input was not valid: ${errors.joinToString("; ")}"
            )
        }
        return StageOutcome.Continue
    }
}
