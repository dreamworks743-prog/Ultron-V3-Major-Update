package com.ultron.assistant.domain.policy

import com.ultron.assistant.domain.tools.RiskLevel
import kotlinx.coroutines.flow.Flow

/**
 * Blueprint 4-level security & capability governance model.
 */
enum class GovernanceLevel(
    val level: Int,
    val label: String,
    val summary: String
) {
    LEVEL_0_READ(
        level = 0,
        label = "Level 0 · Read",
        summary = "Internal state, diagnostics, search, math, and memory recall"
    ),
    LEVEL_1_OBSERVE(
        level = 1,
        label = "Level 1 · Observe",
        summary = "Authorized device status, installed app list, clipboard read, and photos"
    ),
    LEVEL_2_ACT(
        level = 2,
        label = "Level 2 · Act",
        summary = "Reversible actions: open apps, timers, alarms, clipboard copy, memory save"
    ),
    LEVEL_3_CONFIRM(
        level = 3,
        label = "Level 3 · Confirm",
        summary = "External network requests and consequential or destructive actions"
    )
}

object GovernancePolicy {
    fun classifyTool(toolId: String, risk: RiskLevel): GovernanceLevel = when {
        risk == RiskLevel.EXTERNAL || toolId == "memory.forget" || toolId == "http.fetch" ->
            GovernanceLevel.LEVEL_3_CONFIRM
        risk == RiskLevel.REVERSIBLE_WRITE ->
            GovernanceLevel.LEVEL_2_ACT
        toolId in OBSERVE_TOOL_IDS ->
            GovernanceLevel.LEVEL_1_OBSERVE
        else ->
            GovernanceLevel.LEVEL_0_READ
    }

    private val OBSERVE_TOOL_IDS = setOf(
        "device.status",
        "apps.list",
        "clipboard.read"
    )
}

data class AuditEvent(
    val id: String,
    val runId: String,
    val conversationId: String,
    val toolId: String,
    val governanceLevel: Int,
    val approvalHash: String?,
    val policyOutcome: String,
    val executionStatus: String,
    val verificationStatus: String,
    val detail: String,
    val createdAt: Long
)

data class AuditStats(
    val totalEvents: Int = 0,
    val verifiedEvents: Int = 0
)

interface AuditRepository {
    fun observeRecent(limit: Int = 100): Flow<List<AuditEvent>>
    suspend fun recent(limit: Int = 50): List<AuditEvent>
    suspend fun stats(): AuditStats
    suspend fun record(event: AuditEvent)
}
