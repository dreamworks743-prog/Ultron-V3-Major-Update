package com.ultron.assistant.data.repository

import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.Ids
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.database.dao.ConversationDao
import com.ultron.assistant.core.database.dao.MessageDao
import com.ultron.assistant.data.mapper.toDomain
import com.ultron.assistant.data.mapper.toEntity
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.model.ToolProposal
import com.ultron.assistant.domain.repository.MessageRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MessageRepositoryImpl @Inject constructor(
    private val dao: MessageDao,
    private val conversationDao: ConversationDao,
    private val clock: UltronClock,
    @IoDispatcher private val io: CoroutineDispatcher
) : MessageRepository {

    /**
     * Guards sequence assignment. Two coroutines appending to the same
     * conversation at the same moment would otherwise both read the same max
     * and violate the unique (conversation_id, seq) index.
     */
    private val seqMutex = Mutex()

    override fun observe(conversationId: String): Flow<List<Message>> =
        dao.observeByConversation(conversationId).map { list -> list.map { it.toDomain() } }

    override suspend fun recent(conversationId: String, limit: Int): List<Message> =
        withContext(io) { dao.recent(conversationId, limit).map { it.toDomain() }.reversed() }

    override suspend fun get(id: String): Message? = withContext(io) { dao.getById(id)?.toDomain() }

    override suspend fun append(
        conversationId: String,
        role: MessageRole,
        content: String,
        state: MessageState,
        modelId: String?,
        runId: String?
    ): Message = withContext(io) {
        val now = clock.nowMillis()
        val message = seqMutex.withLock {
            val seq = dao.maxSeq(conversationId) + 1
            Message(
                id = Ids.message(),
                conversationId = conversationId,
                role = role,
                content = content,
                state = state,
                seq = seq,
                modelId = modelId,
                runId = runId,
                tokensIn = null,
                tokensOut = null,
                durationMs = null,
                errorCode = null,
                errorMessage = null,
                toolCalls = emptyList(),
                createdAt = now,
                updatedAt = now
            ).also { dao.insert(it.toEntity()) }
        }
        if (role == MessageRole.USER || role == MessageRole.ASSISTANT) {
            conversationDao.touch(conversationId, preview(content), now)
        }
        message
    }

    override suspend fun appendDelta(messageId: String, delta: String) = withContext(io) {
        dao.appendDelta(messageId, delta, clock.nowMillis())
    }

    override suspend fun setState(messageId: String, state: MessageState) = withContext(io) {
        dao.setState(messageId, state.name, clock.nowMillis())
    }

    override suspend fun markFinished(
        messageId: String,
        state: MessageState,
        tokensIn: Int?,
        tokensOut: Int?,
        durationMs: Long?
    ): Unit = withContext(io) {
        val now = clock.nowMillis()
        dao.markFinished(messageId, state.name, tokensIn, tokensOut, durationMs, now)
        dao.getById(messageId)?.let { entity ->
            conversationDao.touch(entity.conversationId, preview(entity.content), now)
        }
        Unit
    }

    override suspend fun markFailed(messageId: String, code: String, message: String) =
        withContext(io) { dao.markFailed(messageId, code, message, clock.nowMillis()) }

    override suspend fun setToolProposals(messageId: String, proposals: List<ToolProposal>) =
        withContext(io) {
            val entity = dao.getById(messageId) ?: return@withContext
            val updated = entity.toDomain().copy(toolCalls = proposals, updatedAt = clock.nowMillis())
            dao.update(updated.toEntity())
        }

    override suspend fun delete(messageId: String) = withContext(io) { dao.delete(messageId) }

    override suspend fun truncateAfter(conversationId: String, afterSeq: Long) =
        withContext(io) { dao.deleteAfter(conversationId, afterSeq) }

    override suspend fun search(query: String, limit: Int): List<Message> = withContext(io) {
        if (query.isBlank()) emptyList()
        else dao.search(escapeLike(query.trim()), limit).map { it.toDomain() }
    }

    /** LIKE treats % and _ as wildcards; a search for "50%" must find "50%", not everything. */
    private fun escapeLike(raw: String): String =
        raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private fun preview(content: String): String =
        content.replace(Regex("\\s+"), " ").trim().take(120)
}
