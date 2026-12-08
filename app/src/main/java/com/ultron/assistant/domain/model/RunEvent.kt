package com.ultron.assistant.domain.model

enum class RunState {
    RECEIVED, CLASSIFIED, PLANNED, AWAITING_APPROVAL,
    EXECUTING, OBSERVING, REPLANNING, VERIFYING,
    COMPLETED, FAILED, CANCELLED;

    val isTerminal: Boolean get() = this == COMPLETED || this == FAILED || this == CANCELLED
}

enum class RunTrigger { USER, SCHEDULE, RETRY, SYSTEM }

data class Run(
    val id: String,
    val conversationId: String,
    val messageId: String?,
    val state: RunState,
    val trigger: RunTrigger,
    val modelId: String?,
    val modelCalls: Int,
    val toolCalls: Int,
    val tokensIn: Int,
    val tokensOut: Int,
    val startedAt: Long,
    val finishedAt: Long?,
    val cancelRequestedAt: Long?,
    val errorCode: String?,
    val errorMessage: String?
)

enum class RunEventType {
    RUN_STARTED, RUN_STATE_CHANGED,
    MESSAGE_DELTA, MESSAGE_COMPLETED,
    TOOL_PROPOSED, TOOL_AWAITING_APPROVAL, TOOL_DECISION, TOOL_STARTED,
    TOOL_OBSERVED, TOOL_FAILED,
    RUN_VERIFYING, RUN_COMPLETED, RUN_FAILED, RUN_CANCELLED,
    DEGRADED, BUDGET_WARNING
}

/**
 * One durable step in a run. [seq] increases by exactly one per run; a gap is
 * data loss and fails a test rather than being smoothed over.
 */
data class RunEvent(
    val runId: String,
    val seq: Long,
    val type: RunEventType,
    val payloadJson: String,
    val createdAt: Long
)
