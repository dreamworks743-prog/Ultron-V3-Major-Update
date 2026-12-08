package com.ultron.assistant.data.repository

import com.ultron.assistant.core.common.Ids
import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.database.dao.UserMemoryDao
import com.ultron.assistant.core.database.entity.UserMemoryEntity
import com.ultron.assistant.domain.repository.MemoryCategory
import com.ultron.assistant.domain.repository.UserMemory
import com.ultron.assistant.domain.repository.UserMemoryRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserMemoryRepositoryImpl @Inject constructor(
    private val dao: UserMemoryDao,
    private val clock: UltronClock,
    @IoDispatcher private val io: CoroutineDispatcher
) : UserMemoryRepository {

    override fun observeAll(): Flow<List<UserMemory>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun listAll(limit: Int): List<UserMemory> = withContext(io) {
        dao.topRecent(limit).map { it.toDomain() }
    }

    override suspend fun search(query: String, scope: String, limit: Int): List<UserMemory> = withContext(io) {
        val clean = query.trim()
        if (clean.isBlank()) listAll(limit)
        else dao.search(clean, scope, limit).map { it.toDomain() }
    }

    override suspend fun topForContext(query: String?, scope: String, limit: Int): List<UserMemory> = withContext(io) {
        val all = dao.topRecentForScope(scope, 80)
            .map { it.toDomain() }
            .filter { it.category != MemoryCategory.LEARNED_RULE }
        if (all.isEmpty()) return@withContext emptyList()
        val tokens = query.orEmpty()
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
            .toSet()

        if (tokens.isEmpty()) return@withContext all.take(limit)

        all.sortedByDescending { mem ->
            val hay = "${mem.key} ${mem.category} ${mem.content}".lowercase()
            val hits = tokens.count { hay.contains(it) }
            hits * 10 + mem.importance * 2
        }.take(limit)
    }

    override suspend fun learnedRules(limit: Int): List<UserMemory> = withContext(io) {
        dao.topRecent(80)
            .map { it.toDomain() }
            .filter { it.category == MemoryCategory.LEARNED_RULE }
            .take(limit)
    }

    override suspend fun getById(id: String): UserMemory? = withContext(io) {
        dao.findById(id)?.toDomain()
    }

    override suspend fun remember(
        content: String,
        category: String,
        key: String?,
        importance: Int,
        provenance: String,
        confidence: Int,
        scope: String
    ): UserMemory = withContext(io) {
        val cleanContent = content.trim().take(500)
        val cleanCat = category.trim().lowercase().ifBlank { MemoryCategory.FACT }
        val normalizedKey = normalizeKey(key?.takeIf { it.isNotBlank() } ?: cleanContent)
        val now = clock.nowMillis()
        val existing = dao.findByKey(normalizedKey, scope)
        val entity = UserMemoryEntity(
            id = existing?.id ?: Ids.prefixed("mem"),
            category = cleanCat,
            factKey = normalizedKey,
            content = cleanContent,
            importance = importance.coerceIn(1, 5),
            provenance = provenance.trim().ifBlank { "user" },
            confidence = confidence.coerceIn(0, 100),
            scope = scope.trim().ifBlank { "global" },
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        dao.upsert(entity)
        entity.toDomain()
    }

    override suspend fun forgetById(id: String): Boolean = withContext(io) {
        dao.deleteById(id) > 0
    }

    override suspend fun forgetMatching(query: String): Int = withContext(io) {
        val clean = query.trim()
        if (clean.isBlank()) 0 else dao.deleteMatching(clean)
    }

    private fun normalizeKey(raw: String): String =
        raw.lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(64)
            .ifBlank { "fact_${clock.nowMillis()}" }

    private fun UserMemoryEntity.toDomain() = UserMemory(
        id = id,
        category = category,
        key = factKey,
        content = content,
        importance = importance,
        provenance = provenance,
        confidence = confidence,
        scope = scope,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}
