package com.ultron.assistant.di

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.json.JsonSchemaValidator
import com.ultron.assistant.domain.approval.ApprovalStore
import com.ultron.assistant.domain.pipeline.ToolPipeline
import com.ultron.assistant.domain.pipeline.stages.ApproveStage
import com.ultron.assistant.domain.pipeline.stages.BudgetStage
import com.ultron.assistant.domain.pipeline.stages.CapableStage
import com.ultron.assistant.domain.pipeline.stages.DedupeStage
import com.ultron.assistant.domain.pipeline.stages.ExecuteStage
import com.ultron.assistant.domain.pipeline.stages.ExistsStage
import com.ultron.assistant.domain.pipeline.stages.GrantedStage
import com.ultron.assistant.domain.pipeline.stages.ObserveStage
import com.ultron.assistant.domain.pipeline.stages.ParseStage
import com.ultron.assistant.domain.pipeline.stages.RiskStage
import com.ultron.assistant.domain.pipeline.stages.ValidateStage
import com.ultron.assistant.domain.pipeline.stages.VerifyStage
import com.ultron.assistant.domain.tools.ToolRegistry
import com.ultron.assistant.domain.tools.ToolSummariser
import com.ultron.assistant.domain.run.RunBudgetTracker
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object PipelineModule {

    @Provides
    @Singleton
    fun toolPipeline(
        registry: ToolRegistry,
        validator: JsonSchemaValidator,
        approvals: ApprovalStore,
        budgets: RunBudgetTracker,
        clock: UltronClock,
        summariser: ToolSummariser
    ): ToolPipeline = ToolPipeline(
        listOf(
            ParseStage(),
            ExistsStage(registry),
            CapableStage(registry),
            GrantedStage(registry) { permission -> budgets.hasPermission(permission) },
            ValidateStage(registry, validator),
            RiskStage(registry),
            ApproveStage(registry, approvals, clock) { id, input -> summariser.summarise(id, input) },
            BudgetStage { runId -> budgets.remainingToolCalls(runId) },
            DedupeStage(
                seenHashes = { runId -> budgets.seenHashes(runId) },
                isIdempotent = { toolId -> registry.get(toolId)?.manifest?.idempotent == true }
            ),
            ExecuteStage(registry, clock),
            ObserveStage(),
            VerifyStage()
        )
    )
}
