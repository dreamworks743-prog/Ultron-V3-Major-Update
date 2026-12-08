package com.ultron.assistant.domain.memory

import com.ultron.assistant.domain.repository.ConversationRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import javax.inject.Singleton

/**
 * Conversation pinning + summarization.
 *
 * Pinned conversations stay at the top of the drawer. Summarization creates
 * a compact summary of long conversations so context fits the window.
 */
@Singleton
class ConversationPinner @Inject constructor(
    private val conversations: ConversationRepository
) {

    suspend fun pin(conversationId: String, pinned: Boolean) {
        conversations.setPinned(conversationId, pinned)
    }

    suspend fun listPinned(): List<String> {
        return conversations.observeAll().first().filter { it.pinned }.map { it.id }
    }

    suspend fun summarize(conversationId: String): String? {
        // Placeholder: produce a bounded summary of the conversation.
        return null
    }

    companion object {
        private val TAG = "ConversationPinner"
    }
}
