package com.ultron.assistant.domain.planner

import com.ultron.assistant.core.common.Ids
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.domain.model.ToolProposal
import com.ultron.assistant.domain.policy.GovernancePolicy
import com.ultron.assistant.domain.repository.UserMemoryRepository
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolRegistry
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

data class VerificationOutcome(
    val verified: Boolean,
    val status: String,
    val note: String
)

/**
 * Classifies runtime and tool failures cleanly so orchestration knows whether to
 * retry, replan, ask the user, or stop dependent steps.
 */
object FailureClassifier {

    fun classifyError(error: UltronError): FailureCategory = when (error) {
        is UltronError.Unreachable -> FailureCategory.TEMPORARY_NETWORK
        is UltronError.Timeout -> FailureCategory.TIMEOUT
        is UltronError.Authorisation -> FailureCategory.PERMISSION_DENIED
        is UltronError.Validation -> FailureCategory.INVALID_ARGUMENTS
        is UltronError.TransientProvider -> {
            if (error.message.contains("429") || error.message.contains("rate", ignoreCase = true)) {
                FailureCategory.RATE_LIMIT
            } else {
                FailureCategory.TEMPORARY_NETWORK
            }
        }
        is UltronError.Budget -> FailureCategory.CANCELLED
        is UltronError.Cancelled -> FailureCategory.CANCELLED
        is UltronError.Device -> FailureCategory.PERMISSION_DENIED
        is UltronError.ModelBehaviour -> FailureCategory.INVALID_ARGUMENTS
        is UltronError.ProviderContract -> FailureCategory.INTERNAL_FAILURE
        is UltronError.Internal -> FailureCategory.INTERNAL_FAILURE
    }

    fun classifyToolError(code: String?, message: String?): FailureCategory {
        val norm = code.orEmpty().lowercase()
        val msg = message.orEmpty().lowercase()
        return when {
            norm.startsWith("approve.denied") || norm.startsWith("approve.expired") ->
                FailureCategory.APPROVAL_DENIED
            norm.startsWith("granted.") || msg.contains("permission") ->
                FailureCategory.PERMISSION_DENIED
            norm.startsWith("exists.") || norm.startsWith("capable.") ->
                FailureCategory.TOOL_UNAVAILABLE
            norm.startsWith("validate.") || norm.startsWith("parse.") ->
                FailureCategory.INVALID_ARGUMENTS
            norm.startsWith("execute.timeout") ->
                FailureCategory.TIMEOUT
            norm.startsWith("verify.") ->
                FailureCategory.VERIFICATION_FAILED
            msg.contains("empty") || msg.contains("missing") ->
                FailureCategory.MISSING_INFO
            else -> FailureCategory.INTERNAL_FAILURE
        }
    }
}

/**
 * Verifies postconditions after tool execution instead of trusting a blind "done" response.
 */
@Singleton
class ActionVerifier @Inject constructor(
    private val userMemories: UserMemoryRepository
) {
    suspend fun verify(result: ToolResult): VerificationOutcome {
        if (result.status != ToolStatus.SUCCESS) {
            return VerificationOutcome(
                verified = false,
                status = if (result.status == ToolStatus.REJECTED) "BLOCKED" else "FAILED",
                note = result.error?.message ?: "Tool status was ${result.status.name}"
            )
        }
        if (result.data.isEmpty() && result.evidence.isEmpty()) {
            return VerificationOutcome(
                verified = false,
                status = "FAILED",
                note = "No result payload or execution evidence produced."
            )
        }

        return when (result.toolId) {
            "memory.save" -> {
                // Verify the EXACT row by the id the write emitted, not a content substring.
                val memoryId = result.evidence["memoryId"]?.jsonPrimitive?.content
                    ?: result.data["id"]?.jsonPrimitive?.content.orEmpty()
                val savedContent = result.data["content"]?.jsonPrimitive?.content.orEmpty()
                val exact = if (memoryId.isBlank()) null else userMemories.getById(memoryId)
                if (exact != null && exact.content == savedContent) {
                    VerificationOutcome(
                        verified = true,
                        status = "VERIFIED",
                        note = "Confirmed saved in local memory by exact id $memoryId."
                    )
                } else {
                    VerificationOutcome(
                        verified = false,
                        status = "FAILED",
                        note = "Memory row was not found on follow-up check by exact id."
                    )
                }
            }
            "http.fetch" -> {
                // A transport success is verified only when the status is 2xx; report
                // completeness honestly (truncated) rather than treating any body as proof.
                val status = result.data["status"]?.jsonPrimitive?.content.orEmpty()
                val truncated = result.data["truncated"]?.jsonPrimitive?.content?.toBoolean() ?: false
                val ok = (status.toIntOrNull() ?: 0) in 200..299
                if (ok) {
                    VerificationOutcome(
                        verified = true,
                        status = if (truncated) "OBSERVED" else "VERIFIED",
                        note = "HTTP $status${if (truncated) " (body truncated)" else ""}."
                    )
                } else {
                    VerificationOutcome(
                        verified = false,
                        status = "FAILED",
                        note = "HTTP fetch did not return a successful status ($status)."
                    )
                }
            }
            else -> {
                // Any other successful tool: execution happened and output was observed,
                // but there is no independent postcondition check unless one is registered.
                // Do not claim VERIFIED merely because non-empty data exists.
                val hasEvidence = result.evidence.isNotEmpty()
                VerificationOutcome(
                    verified = false,
                    status = if (hasEvidence) "OBSERVED" else "EXECUTED",
                    note = if (hasEvidence) "Execution output observed; postcondition not independently verified."
                        else "Read/observation output recorded."
                )
            }
        }
    }
}

/**
 * Dependency-aware Brahma DAG planner that partitions independent safe read steps into
 * concurrent waves while preserving strict order for mutating or confirmation-gated tools.
 */
@Singleton
class BrahmaPlanEngine @Inject constructor(
    private val clock: UltronClock
) {

    fun createInitialPlan(
        runId: String,
        conversationId: String,
        goal: String,
        useTools: Boolean
    ): TaskPlan {
        val now = clock.nowMillis()
        val reasonStep = PlanStep(
            id = "step_understand",
            title = if (useTools) "Analyze goal & plan tool capabilities" else "Synthesize grounded response",
            governanceLevel = 0,
            status = PlanStepStatus.RUNNING
        )
        return TaskPlan(
            id = Ids.prefixed("plan"),
            runId = runId,
            conversationId = conversationId,
            goal = goal.trim().ifBlank { "Respond to user request" }.take(180),
            status = PlanStatus.RUNNING,
            steps = listOf(reasonStep),
            createdAt = now,
            updatedAt = now
        )
    }

    /**
     * Partitions a round of model-proposed tool calls into topological execution waves:
     * independent Level 0/1 READ_ONLY calls share a parallel wave; writes/Level 2+ serialize.
     */
    fun partitionRoundIntoWaves(
        proposals: List<ToolProposal>,
        registry: ToolRegistry
    ): List<List<ToolProposal>> {
        if (proposals.size <= 1) return if (proposals.isEmpty()) emptyList() else listOf(proposals)

        val waves = mutableListOf<List<ToolProposal>>()
        val currentParallelBatch = mutableListOf<ToolProposal>()

        for (proposal in proposals) {
            val manifest = registry.get(proposal.toolName)?.manifest
            val canRunConcurrently = manifest != null &&
                manifest.risk == RiskLevel.READ_ONLY &&
                manifest.idempotent &&
                GovernancePolicy.classifyTool(manifest.id, manifest.risk).level <= 1

            if (canRunConcurrently) {
                currentParallelBatch += proposal
            } else {
                if (currentParallelBatch.isNotEmpty()) {
                    waves += currentParallelBatch.toList()
                    currentParallelBatch.clear()
                }
                waves += listOf(proposal)
            }
        }
        if (currentParallelBatch.isNotEmpty()) {
            waves += currentParallelBatch.toList()
        }
        return waves
    }

    fun appendRoundSteps(
        plan: TaskPlan,
        round: Int,
        proposals: List<ToolProposal>,
        registry: ToolRegistry
    ): TaskPlan {
        val previousTailIds = plan.steps.lastOrNull()?.id?.let(::listOf) ?: emptyList()
        val newSteps = proposals.map { p ->
            val manifest = registry.get(p.toolName)?.manifest
            val level = manifest?.let { GovernancePolicy.classifyTool(it.id, it.risk).level } ?: 0
            PlanStep(
                id = "step_r${round}_${p.index}",
                title = manifest?.title ?: p.toolName,
                toolId = p.toolName,
                dependsOn = previousTailIds,
                governanceLevel = level,
                status = PlanStepStatus.RUNNING,
                attemptCount = 1
            )
        }
        val updatedInitial = plan.steps.map { step ->
            if (step.id == "step_understand" && step.status == PlanStepStatus.RUNNING) {
                step.copy(status = PlanStepStatus.VERIFIED)
            } else {
                step
            }
        }
        return plan.copy(
            steps = updatedInitial + newSteps,
            updatedAt = clock.nowMillis()
        )
    }

    fun updateStepOutcome(
        plan: TaskPlan,
        stepId: String,
        verified: Boolean,
        blocked: Boolean,
        note: String
    ): TaskPlan {
        val updated = plan.steps.map { step ->
            if (step.id != stepId) step
            else step.copy(
                status = when {
                    blocked -> PlanStepStatus.BLOCKED
                    verified -> PlanStepStatus.VERIFIED
                    else -> PlanStepStatus.FAILED
                },
                verificationNote = note
            )
        }
        return plan.copy(steps = updated, updatedAt = clock.nowMillis())
    }

    fun finishPlan(
        plan: TaskPlan,
        status: PlanStatus,
        failureCategory: FailureCategory? = null,
        verificationSummary: String? = null
    ): TaskPlan {
        val finalizedSteps = plan.steps.map { step ->
            when {
                step.id == "step_understand" && step.status == PlanStepStatus.RUNNING ->
                    step.copy(
                        status = if (status == PlanStatus.VERIFIED) PlanStepStatus.VERIFIED else PlanStepStatus.FAILED
                    )
                step.status == PlanStepStatus.PENDING || step.status == PlanStepStatus.RUNNING ->
                    step.copy(status = if (status == PlanStatus.CANCELLED) PlanStepStatus.SKIPPED else PlanStepStatus.BLOCKED)
                else -> step
            }
        }
        return plan.copy(
            status = status,
            failureCategory = failureCategory,
            verificationSummary = verificationSummary,
            steps = finalizedSteps,
            updatedAt = clock.nowMillis()
        )
    }
}
