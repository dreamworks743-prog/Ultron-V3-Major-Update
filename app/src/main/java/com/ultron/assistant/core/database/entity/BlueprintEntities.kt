package com.ultron.assistant.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Immutable 4-level governance audit event recording every capability evaluation,
 * approval decision, execution status, and postcondition verification result.
 */
@Entity(
    tableName = "audit_events",
    indices = [
        Index("run_id"),
        Index("created_at"),
        Index("tool_id")
    ]
)
data class AuditEventEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    @ColumnInfo(name = "tool_id") val toolId: String,
    @ColumnInfo(name = "governance_level") val governanceLevel: Int,
    @ColumnInfo(name = "approval_hash") val approvalHash: String?,
    @ColumnInfo(name = "policy_outcome") val policyOutcome: String,
    @ColumnInfo(name = "execution_status") val executionStatus: String,
    @ColumnInfo(name = "verification_status") val verificationStatus: String,
    val detail: String,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

/**
 * Persistent Brahma-class multi-step DAG execution plan with failure taxonomy
 * and postcondition verification outcome.
 */
@Entity(
    tableName = "task_plans",
    indices = [
        Index("run_id"),
        Index("conversation_id"),
        Index("updated_at")
    ]
)
data class TaskPlanEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    val goal: String,
    val status: String,
    @ColumnInfo(name = "failure_category") val failureCategory: String?,
    @ColumnInfo(name = "verification_summary") val verificationSummary: String?,
    @ColumnInfo(name = "steps_json") val stepsJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/**
 * Proactive observation queued within configured quiet-hours and battery budgets.
 */
@Entity(
    tableName = "proactive_insights",
    indices = [
        Index("status"),
        Index("updated_at")
    ]
)
data class ProactiveInsightEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val title: String,
    val summary: String,
    @ColumnInfo(name = "recommended_action") val recommendedAction: String?,
    val status: String,
    val source: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)
