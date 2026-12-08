package com.ultron.assistant.domain.pipeline.stages

import com.ultron.assistant.domain.pipeline.PipelineContext
import com.ultron.assistant.domain.pipeline.PipelineStage
import com.ultron.assistant.domain.pipeline.StageOutcome
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolRegistry

/** 3. Capable — PROHIBITED tools can never run, even if registered. */
class CapableStage(private val registry: ToolRegistry) : PipelineStage {
    override val name = "capable"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        val manifest = registry.get(ctx.call.toolId)!!.manifest
        if (manifest.risk == RiskLevel.PROHIBITED) {
            return StageOutcome.Stop("capable.prohibited", "${manifest.id} is prohibited and will never run.")
        }
        return StageOutcome.Continue
    }
}

/**
 * 4. Granted — the required device/app permissions are held. In v0.1 the
 * built-in tools need none, so this passes; it is here so adding a tool that
 * needs a permission cannot bypass the check.
 */
class GrantedStage(
    private val registry: ToolRegistry,
    private val permissions: suspend (String) -> Boolean
) : PipelineStage {
    override val name = "granted"
    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
        val manifest = registry.get(ctx.call.toolId)!!.manifest
        manifest.requiredPermissions.forEach { permission ->
            if (!permissions(permission)) {
                return StageOutcome.Stop(
                    "granted.missing",
                    "${manifest.id} needs the '$permission' permission, which has not been granted."
                )
            }
        }
        return StageOutcome.Continue
    }
}
