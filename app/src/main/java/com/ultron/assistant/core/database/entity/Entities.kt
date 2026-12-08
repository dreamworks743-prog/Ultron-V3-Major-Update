package com.ultron.assistant.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "conversations",
    indices = [Index("updated_at"), Index("deleted_at")]
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(name = "model_id") val modelId: String?,
    @ColumnInfo(name = "system_prompt") val systemPrompt: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "last_message_preview") val lastMessagePreview: String?,
    @ColumnInfo(name = "pinned") val pinned: Boolean = false,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversation_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["conversation_id", "seq"], unique = true),
        Index("state"),
        Index("run_id")
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    val role: String,
    val content: String,
    val state: String,
    val seq: Long,
    @ColumnInfo(name = "model_id") val modelId: String?,
    @ColumnInfo(name = "run_id") val runId: String?,
    @ColumnInfo(name = "tokens_in") val tokensIn: Int?,
    @ColumnInfo(name = "tokens_out") val tokensOut: Int?,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "error_code") val errorCode: String?,
    @ColumnInfo(name = "error_message") val errorMessage: String?,
    @ColumnInfo(name = "tool_calls_json") val toolCallsJson: String?,
    @ColumnInfo(name = "attachments_json") val attachmentsJson: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(
    tableName = "runs",
    indices = [Index("conversation_id"), Index("state")]
)
data class RunEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    @ColumnInfo(name = "message_id") val messageId: String?,
    val state: String,
    val trigger: String,
    @ColumnInfo(name = "model_id") val modelId: String?,
    @ColumnInfo(name = "model_calls") val modelCalls: Int = 0,
    @ColumnInfo(name = "tool_calls") val toolCalls: Int = 0,
    @ColumnInfo(name = "tokens_in") val tokensIn: Int = 0,
    @ColumnInfo(name = "tokens_out") val tokensOut: Int = 0,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "finished_at") val finishedAt: Long?,
    @ColumnInfo(name = "cancel_requested_at") val cancelRequestedAt: Long?,
    @ColumnInfo(name = "error_code") val errorCode: String?,
    @ColumnInfo(name = "error_message") val errorMessage: String?
)

@Entity(
    tableName = "run_events",
    primaryKeys = ["run_id", "seq"],
    indices = [Index("run_id")]
)
data class RunEventEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    val seq: Long,
    val type: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(
    tableName = "outbox",
    indices = [
        Index(value = ["idempotency_key"], unique = true),
        Index("next_attempt_at")
    ]
)
data class OutboxEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "idempotency_key") val idempotencyKey: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    @ColumnInfo(name = "message_id") val messageId: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    val attempts: Int = 0,
    @ColumnInfo(name = "next_attempt_at") val nextAttemptAt: Long,
    @ColumnInfo(name = "last_error") val lastError: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(tableName = "model_cache")
data class ModelCacheEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    val family: String?,
    @ColumnInfo(name = "parameter_size") val parameterSize: String?,
    val quantization: String?,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "modified_at") val modifiedAt: String?,
    @ColumnInfo(name = "cap_image") val capImage: Boolean,
    @ColumnInfo(name = "cap_tools") val capTools: Boolean,
    @ColumnInfo(name = "cap_thinking") val capThinking: Boolean,
    @ColumnInfo(name = "cap_embedding") val capEmbedding: Boolean,
    @ColumnInfo(name = "context_tokens") val contextTokens: Int,
    val verified: Boolean,
    @ColumnInfo(name = "refreshed_at") val refreshedAt: Long
)
