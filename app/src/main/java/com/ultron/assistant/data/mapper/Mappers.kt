package com.ultron.assistant.data.mapper

import com.ultron.assistant.core.database.entity.ConversationEntity
import com.ultron.assistant.core.database.entity.MessageEntity
import com.ultron.assistant.core.database.entity.ModelCacheEntity
import com.ultron.assistant.core.database.entity.RunEntity
import com.ultron.assistant.core.database.entity.RunEventEntity
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.domain.model.Conversation
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.model.Run
import com.ultron.assistant.domain.model.RunEvent
import com.ultron.assistant.domain.model.RunEventType
import com.ultron.assistant.domain.model.RunState
import com.ultron.assistant.domain.model.RunTrigger
import com.ultron.assistant.domain.model.ToolProposal
import kotlinx.serialization.builtins.ListSerializer

/**
 * Entity <-> domain mapping lives in one file so a schema change has exactly
 * one place to update.
 *
 * Enums are stored by name. An unknown name means the database was written by a
 * newer build; it degrades to a safe value rather than throwing, because a
 * downgrade must not make the app unopenable.
 */

fun ConversationEntity.toDomain(messageCount: Int = 0) = Conversation(
    id = id,
    title = title,
    modelId = modelId,
    systemPrompt = systemPrompt,
    createdAt = createdAt,
    updatedAt = updatedAt,
    lastMessagePreview = lastMessagePreview,
    messageCount = messageCount,
    pinned = pinned
)

fun Conversation.toEntity(deletedAt: Long? = null) = ConversationEntity(
    id = id,
    title = title,
    modelId = modelId,
    systemPrompt = systemPrompt,
    createdAt = createdAt,
    updatedAt = updatedAt,
    lastMessagePreview = lastMessagePreview,
    pinned = pinned,
    deletedAt = deletedAt
)

fun MessageEntity.toDomain(): Message = Message(
    id = id,
    conversationId = conversationId,
    role = enumOrDefault(role, MessageRole.ASSISTANT),
    content = content,
    state = enumOrDefault(state, MessageState.COMPLETE),
    seq = seq,
    modelId = modelId,
    runId = runId,
    tokensIn = tokensIn,
    tokensOut = tokensOut,
    durationMs = durationMs,
    errorCode = errorCode,
    errorMessage = errorMessage,
    toolCalls = decodeProposals(toolCallsJson),
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun Message.toEntity(): MessageEntity = MessageEntity(
    id = id,
    conversationId = conversationId,
    role = role.name,
    content = content,
    state = state.name,
    seq = seq,
    modelId = modelId,
    runId = runId,
    tokensIn = tokensIn,
    tokensOut = tokensOut,
    durationMs = durationMs,
    errorCode = errorCode,
    errorMessage = errorMessage,
    toolCallsJson = encodeProposals(toolCalls),
    attachmentsJson = null,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun RunEntity.toDomain(): Run = Run(
    id = id,
    conversationId = conversationId,
    messageId = messageId,
    state = enumOrDefault(state, RunState.FAILED),
    trigger = enumOrDefault(trigger, RunTrigger.USER),
    modelId = modelId,
    modelCalls = modelCalls,
    toolCalls = toolCalls,
    tokensIn = tokensIn,
    tokensOut = tokensOut,
    startedAt = startedAt,
    finishedAt = finishedAt,
    cancelRequestedAt = cancelRequestedAt,
    errorCode = errorCode,
    errorMessage = errorMessage
)

fun RunEventEntity.toDomain(): RunEvent = RunEvent(
    runId = runId,
    seq = seq,
    type = enumOrDefault(type, RunEventType.DEGRADED),
    payloadJson = payloadJson,
    createdAt = createdAt
)

fun ModelCacheEntity.toDomain(): ModelRef = ModelRef(
    id = id,
    displayName = displayName,
    family = family,
    parameterSize = parameterSize,
    quantization = quantization,
    sizeBytes = sizeBytes,
    modifiedAt = modifiedAt,
    capabilities = ModelCapabilities(
        textInput = true,
        imageInput = capImage,
        toolCalling = capTools,
        thinking = capThinking,
        embedding = capEmbedding,
        contextTokens = contextTokens,
        verified = verified
    )
)

fun ModelRef.toEntity(refreshedAt: Long) = ModelCacheEntity(
    id = id,
    displayName = displayName,
    family = family,
    parameterSize = parameterSize,
    quantization = quantization,
    sizeBytes = sizeBytes,
    modifiedAt = modifiedAt,
    capImage = capabilities.imageInput,
    capTools = capabilities.toolCalling,
    capThinking = capabilities.thinking,
    capEmbedding = capabilities.embedding,
    contextTokens = capabilities.contextTokens,
    verified = capabilities.verified,
    refreshedAt = refreshedAt
)

private inline fun <reified T : Enum<T>> enumOrDefault(name: String, fallback: T): T =
    runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)

private fun decodeProposals(json: String?): List<ToolProposal> {
    if (json.isNullOrBlank()) return emptyList()
    return runCatching {
        UltronJson.decodeFromString(ListSerializer(ToolProposal.serializer()), json)
    }.getOrDefault(emptyList())
}

private fun encodeProposals(proposals: List<ToolProposal>): String? {
    if (proposals.isEmpty()) return null
    return UltronJson.encodeToString(ListSerializer(ToolProposal.serializer()), proposals)
}
