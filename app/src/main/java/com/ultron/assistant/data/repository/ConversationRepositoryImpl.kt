package com.ultron.assistant.data.repository

import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.Ids
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.common.defaultErrorMapper
import com.ultron.assistant.core.common.runCatchingUltron
import com.ultron.assistant.core.database.dao.ConversationDao
import com.ultron.assistant.core.database.entity.ConversationEntity
import com.ultron.assistant.data.mapper.toDomain
import com.ultron.assistant.domain.model.Conversation
import com.ultron.assistant.domain.repository.ConversationRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ConversationRepositoryImpl @Inject constructor(
    private val dao: ConversationDao,
    private val clock: UltronClock,
    @IoDispatcher private val io: CoroutineDispatcher
) : ConversationRepository {

    override fun observeAll(): Flow<List<Conversation>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observe(id: String): Flow<Conversation?> =
        dao.observeById(id).map { it?.toDomain() }

    override suspend fun get(id: String): Conversation? = withContext(io) {
        dao.getById(id)?.takeIf { it.deletedAt == null }?.toDomain(dao.messageCount(id))
    }

    override suspend fun create(
        modelId: String?,
        systemPrompt: String?
    ): UltronResult<String> = withContext(io) {
        runCatchingUltron(::defaultErrorMapper) {
            val now = clock.nowMillis()
            val id = Ids.conversation()
            dao.insert(
                ConversationEntity(
                    id = id,
                    title = ConversationRepository.DEFAULT_TITLE,
                    modelId = modelId,
                    systemPrompt = systemPrompt,
                    createdAt = now,
                    updatedAt = now,
                    lastMessagePreview = null,
                    pinned = false,
                    deletedAt = null
                )
            )
            id
        }
    }

    override suspend fun rename(id: String, title: String) = withContext(io) {
        val clean = title.trim().take(ConversationRepository.TITLE_MAX_CHARS * 2)
        if (clean.isNotEmpty()) dao.rename(id, clean, clock.nowMillis())
    }

    override suspend fun setModel(id: String, modelId: String?) = withContext(io) {
        dao.setModel(id, modelId, clock.nowMillis())
    }

    override suspend fun setPinned(id: String, pinned: Boolean) = withContext(io) {
        dao.setPinned(id, pinned, clock.nowMillis())
    }

    override suspend fun delete(id: String) = withContext(io) {
        dao.softDelete(id, clock.nowMillis())
    }

    override suspend fun deleteAll() = withContext(io) {
        val now = clock.nowMillis()
        dao.observeAll().let { } // no-op: the flow is not used here
        // Soft-delete every visible conversation one by one. The list is small
        // (hundreds at most) and this keeps a single code path for deletion,
        // including the vector cleanup that batch 8 hangs off softDelete.
        val all = dao.observeAll()
        all.collectOnce { list -> list.forEach { dao.softDelete(it.id, now) } }
    }

    override suspend fun autoTitleFrom(id: String, firstUserMessage: String) = withContext(io) {
        val existing = dao.getById(id) ?: return@withContext
        if (existing.title != ConversationRepository.DEFAULT_TITLE) return@withContext
        val title = deriveTitle(firstUserMessage)
        if (title.isNotBlank()) dao.rename(id, title, clock.nowMillis())
    }

    /**
     * Deterministic title: first sentence or first N characters of the opening
     * message, collapsed whitespace, no trailing punctuation. A model call was
     * considered and rejected: it doubles latency on the very first exchange
     * and the result is rarely better than the user's own words.
     */
    private fun deriveTitle(raw: String): String {
        val collapsed = raw.replace(Regex("\\s+"), " ").trim()
        if (collapsed.isEmpty()) return ""
        val sentenceEnd = collapsed.indexOfFirst { it == '.' || it == '?' || it == '!' || it == '\n' }
        val candidate =
            if (sentenceEnd in 12 until ConversationRepository.TITLE_MAX_CHARS) {
                collapsed.substring(0, sentenceEnd)
            } else {
                collapsed.take(ConversationRepository.TITLE_MAX_CHARS)
            }
        return candidate.trimEnd(' ', ',', ';', ':', '-').let {
            if (collapsed.length > it.length) "$it…" else it
        }
    }
}

/** Collects the first emission of a Flow and returns. */
private suspend fun <T> Flow<T>.collectOnce(action: suspend (T) -> Unit) {
    this.first().let { action(it) }
}
