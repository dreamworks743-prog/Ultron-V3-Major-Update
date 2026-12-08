package com.ultron.assistant.domain.repository

import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.model.ToolProposal
import kotlinx.coroutines.flow.Flow

interface MessageRepository {

    fun observe(conversationId: String): Flow<List<Message>>

    suspend fun recent(conversationId: String, limit: Int = 100): List<Message>

    suspend fun get(id: String): Message?

    /** Appends a message and returns it. Sequence numbers are assigned here. */
    suspend fun append(
        conversationId: String,
        role: MessageRole,
        content: String,
        state: MessageState,
        modelId: String? = null,
        runId: String? = null
    ): Message

    /** SQL-level concatenation; safe to call at token rate. */
    suspend fun appendDelta(messageId: String, delta: String)

    suspend fun setState(messageId: String, state: MessageState)

    suspend fun markFinished(
        messageId: String,
        state: MessageState,
        tokensIn: Int?,
        tokensOut: Int?,
        durationMs: Long?
    )

    suspend fun markFailed(messageId: String, code: String, message: String)

    suspend fun setToolProposals(messageId: String, proposals: List<ToolProposal>)

    suspend fun delete(messageId: String)

    /** Removes everything after [afterSeq]; used by "retry from here". */
    suspend fun truncateAfter(conversationId: String, afterSeq: Long)

    suspend fun search(query: String, limit: Int = 50): List<Message>
}
