package com.ultron.assistant.domain.repository

import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.domain.model.Conversation
import kotlinx.coroutines.flow.Flow

interface ConversationRepository {

    fun observeAll(): Flow<List<Conversation>>

    fun observe(id: String): Flow<Conversation?>

    suspend fun get(id: String): Conversation?

    /** Creates an empty conversation and returns its id. */
    suspend fun create(modelId: String?, systemPrompt: String? = null): UltronResult<String>

    suspend fun rename(id: String, title: String)

    suspend fun setModel(id: String, modelId: String?)

    suspend fun setPinned(id: String, pinned: Boolean)

    /** Soft delete; rows are purged by the maintenance job after the grace period. */
    suspend fun delete(id: String)

    suspend fun deleteAll()

    /**
     * Derives a title from the first user message when the conversation is
     * still called "New conversation". Called once per conversation, from the
     * executor, after the first exchange completes.
     */
    suspend fun autoTitleFrom(id: String, firstUserMessage: String)

    companion object {
        const val DEFAULT_TITLE = "New conversation"
        const val TITLE_MAX_CHARS = 48
    }
}
