package com.ultron.assistant.domain.planner

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
enum class PlanStepStatus {
    PENDING,
    RUNNING,
    VERIFIED,
    FAILED,
    BLOCKED,
    SKIPPED
}

@Serializable
enum class PlanStatus {
    PLANNED,
    RUNNING,
    VERIFIED,
    PARTIAL,
    FAILED,
    CANCELLED
}

enum class FailureCategory(
    val recoveryGuidance: String
) {
    TEMPORARY_NETWORK("Retry within configured limit or check connectivity."),
    RATE_LIMIT("Back off briefly or switch to backup provider."),
    TIMEOUT("Retry with faster model or simplify query."),
    MISSING_INFO("Ask user for missing details or clarification."),
    INVALID_ARGUMENTS("Replan tool call with corrected schema inputs."),
    TOOL_UNAVAILABLE("Select an available registered capability instead."),
    PERMISSION_DENIED("Stop and ask user to grant the required Android permission."),
    APPROVAL_DENIED("Respect user decline or timeout; do not run action."),
    CANCELLED("Stop dependent steps and preserve partial output."),
    VERIFICATION_FAILED("Result lacked verifiable evidence; inspect and avoid claiming success."),
    INTERNAL_FAILURE("Record diagnostic error and halt dependent work.")
}

@Serializable
data class PlanStep(
    val id: String,
    val title: String,
    val toolId: String? = null,
    val dependsOn: List<String> = emptyList(),
    val governanceLevel: Int = 0,
    val status: PlanStepStatus = PlanStepStatus.PENDING,
    val attemptCount: Int = 0,
    val detail: String = "",
    val verificationNote: String? = null
)

data class TaskPlan(
    val id: String,
    val runId: String,
    val conversationId: String,
    val goal: String,
    val status: PlanStatus,
    val failureCategory: FailureCategory? = null,
    val verificationSummary: String? = null,
    val steps: List<PlanStep>,
    val createdAt: Long,
    val updatedAt: Long
)

interface PlanRepository {
    fun observeRecent(limit: Int = 30): Flow<List<TaskPlan>>
    fun observeForConversation(conversationId: String, limit: Int = 15): Flow<List<TaskPlan>>
    suspend fun getByRunId(runId: String): TaskPlan?
    suspend fun save(plan: TaskPlan)
}
