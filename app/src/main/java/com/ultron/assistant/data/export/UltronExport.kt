package com.ultron.assistant.data.export

import kotlinx.serialization.Serializable

@Serializable
data class UltronExport(
    val schemaVersion: Int = 1,
    val exportedAt: Long,
    val appVersion: String,
    val conversations: List<ExportConversation>,
    val messages: List<ExportMessage>,
    val reminderDrafts: List<ExportReminderDraft>,
    val runs: List<ExportRun>,
    val runEvents: List<ExportRunEvent>,
    val settings: ExportSettings,
    val userMemories: List<ExportUserMemory> = emptyList()
)

@Serializable
data class ExportUserMemory(
    val id: String,
    val category: String,
    val key: String,
    val content: String,
    val importance: Int,
    val updatedAt: Long
)

@Serializable
data class ExportConversation(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class ExportMessage(
    val id: String,
    val conversationId: String,
    val role: String,
    val content: String,
    val state: String,
    val createdAt: Long,
    val attachments: List<ExportAttachment>
)

@Serializable
data class ExportAttachment(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int
)

@Serializable
data class ExportReminderDraft(
    val id: String,
    val conversationId: String,
    val title: String,
    val notes: String?,
    val dueIso: String?,
    val createdAt: Long
)

@Serializable
data class ExportRun(
    val id: String,
    val conversationId: String,
    val state: String,
    val modelId: String?,
    val startedAt: Long,
    val finishedAt: Long?
)

@Serializable
data class ExportRunEvent(
    val runId: String,
    val sequence: Long,
    val type: String,
    val payloadJson: String,
    val createdAt: Long
)

@Serializable
data class ExportSettings(
    val ollamaBaseUrl: String,
    val selectedModelId: String?,
    val automaticModelSelection: Boolean,
    val speakReplies: Boolean,
    val speechLanguageTag: String,
    val fetchAllowlist: List<String>,
    val maxModelCalls: Int,
    val maxToolCalls: Int,
    val maxRunMinutes: Int,
    val maxTokens: Int
)
