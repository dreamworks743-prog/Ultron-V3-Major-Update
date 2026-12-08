package com.ultron.assistant.data.export

import com.ultron.assistant.core.database.entity.ConversationEntity
import com.ultron.assistant.core.database.entity.MessageEntity
import com.ultron.assistant.core.database.entity.RunEntity
import com.ultron.assistant.core.database.entity.RunEventEntity
import com.ultron.assistant.core.database.entity.UserMemoryEntity
import com.ultron.assistant.core.settings.UltronSettings
import com.ultron.assistant.data.attachment.AttachmentEntity
import com.ultron.assistant.data.tools.ReminderDraftEntity

/**
 * Plain in-memory read of the database, taken before the export is serialised.
 * Keeping it separate from [UltronExport] means the JSON shape can stay stable
 * while the tables keep evolving.
 */
data class DatabaseSnapshot(
    val conversations: List<ConversationEntity>,
    val messages: List<MessageEntity>,
    val attachments: List<AttachmentEntity>,
    val reminderDrafts: List<ReminderDraftEntity>,
    val runs: List<RunEntity>,
    val runEvents: List<RunEventEntity>,
    val userMemories: List<UserMemoryEntity> = emptyList()
)

fun DatabaseSnapshot.toExport(
    exportedAt: Long,
    appVersion: String,
    settings: UltronSettings
): UltronExport {
    val attachmentsByMessage = attachments
        .mapNotNull { entity -> entity.messageId?.let { it to entity } }
        .groupBy({ it.first }, { it.second })

    return UltronExport(
        exportedAt = exportedAt,
        appVersion = appVersion,
        conversations = conversations.map {
            ExportConversation(
                id = it.id,
                title = it.title,
                createdAt = it.createdAt,
                updatedAt = it.updatedAt
            )
        },
        messages = messages.map { message ->
            ExportMessage(
                id = message.id,
                conversationId = message.conversationId,
                role = message.role,
                content = message.content,
                state = message.state,
                createdAt = message.createdAt,
                attachments = attachmentsByMessage[message.id].orEmpty().map { it.toExport() }
            )
        },
        reminderDrafts = reminderDrafts.map {
            ExportReminderDraft(
                id = it.id,
                conversationId = it.conversationId,
                title = it.title,
                notes = it.notes,
                dueIso = it.dueIso,
                createdAt = it.createdAt
            )
        },
        runs = runs.map {
            ExportRun(
                id = it.id,
                conversationId = it.conversationId,
                state = it.state,
                modelId = it.modelId,
                startedAt = it.startedAt,
                finishedAt = it.finishedAt
            )
        },
        runEvents = runEvents.map {
            ExportRunEvent(
                runId = it.runId,
                sequence = it.seq,
                type = it.type,
                payloadJson = it.payloadJson,
                createdAt = it.createdAt
            )
        },
        settings = ExportSettings(
            ollamaBaseUrl = settings.ollamaBaseUrl,
            selectedModelId = settings.selectedModelId,
            automaticModelSelection = settings.automaticModelSelection,
            speakReplies = settings.speakReplies,
            speechLanguageTag = settings.speechLanguageTag,
            fetchAllowlist = settings.fetchAllowlist,
            maxModelCalls = settings.maxModelCalls,
            maxToolCalls = settings.maxToolCalls,
            maxRunMinutes = settings.maxRunMinutes,
            maxTokens = settings.maxTokens
        ),
        userMemories = userMemories.map {
            ExportUserMemory(
                id = it.id,
                category = it.category,
                key = it.factKey,
                content = it.content,
                importance = it.importance,
                updatedAt = it.updatedAt
            )
        }
    )
}

private fun AttachmentEntity.toExport() = ExportAttachment(
    id = id,
    displayName = displayName,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    width = width,
    height = height
)
