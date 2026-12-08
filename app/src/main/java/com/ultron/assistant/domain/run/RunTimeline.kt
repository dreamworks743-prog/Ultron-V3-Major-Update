package com.ultron.assistant.domain.run

import com.ultron.assistant.domain.model.RunEventType
import com.ultron.assistant.domain.model.RunState

data class RunSummary(
    val id: String,
    val conversationId: String,
    val state: RunState,
    val modelId: String?,
    val startedAt: Long,
    val finishedAt: Long?,
    val modelCalls: Int,
    val toolCalls: Int,
    val inputTokens: Long,
    val outputTokens: Long,
    val failureMessage: String?
)

data class RunTimelineEntry(
    val id: Long,
    val runId: String,
    val sequence: Long,
    val type: RunEventType,
    val createdAt: Long,
    val summary: String,
    val detail: String?,
    val stage: String?,
    val severity: TimelineSeverity
)

enum class TimelineSeverity {
    INFO,
    WARNING,
    ERROR,
    SUCCESS
}
