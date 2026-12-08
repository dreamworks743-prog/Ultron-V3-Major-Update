package com.ultron.assistant.data.repository

import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.common.map
import com.ultron.assistant.core.database.dao.ModelCacheDao
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.data.mapper.toDomain
import com.ultron.assistant.data.mapper.toEntity
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.provider.ModelAdapter
import com.ultron.assistant.domain.repository.ModelRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cache-first model list.
 *
 * The UI always reads from Room, so the model picker opens instantly and works
 * with the server unreachable. refresh() is the only network path and it
 * replaces the cache in one transaction, preserving capabilities already
 * verified for models that still exist.
 */
@Singleton
class ModelRepositoryImpl @Inject constructor(
    private val adapter: ModelAdapter,
    private val dao: ModelCacheDao,
    private val settings: SettingsRepository,
    private val clock: UltronClock,
    @IoDispatcher private val io: CoroutineDispatcher
) : ModelRepository {

    override fun observeAll(): Flow<List<ModelRef>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun get(modelId: String): ModelRef? =
        withContext(io) { dao.getById(modelId)?.toDomain() }

    override suspend fun refresh(): UltronResult<List<ModelRef>> = withContext(io) {
        adapter.prewarm()
        adapter.listModels().map { fresh ->
            val now = clock.nowMillis()
            val existing = dao.observeAll().first().associateBy { it.id }
            val merged = fresh.map { model ->
                val cached = existing[model.id]
                // Keep verified capabilities unless the model file changed on
                // the server; a re-pull can change context length or add vision.
                val keepVerified = cached != null &&
                    cached.verified &&
                    cached.modifiedAt == model.modifiedAt
                if (keepVerified) {
                    model.copy(capabilities = cached!!.toDomain().capabilities).toEntity(now)
                } else {
                    model.toEntity(now)
                }
            }
            dao.replaceAll(merged)
            UltronLog.i(TAG) { "model cache refreshed: ${merged.size} models" }
            merged.map { it.toDomain() }
        }
    }

    override suspend fun verifyCapabilities(modelId: String): UltronResult<ModelRef> =
        withContext(io) {
            adapter.capabilities(modelId).map { caps ->
                dao.applyVerifiedCapabilities(
                    id = modelId,
                    image = caps.imageInput,
                    tools = caps.toolCalling,
                    thinking = caps.thinking,
                    embedding = caps.embedding,
                    contextTokens = caps.contextTokens,
                    now = clock.nowMillis()
                )
                dao.getById(modelId)?.toDomain()
                    ?: throw IllegalStateException("Model $modelId vanished during verification")
            }
        }

    override suspend fun health(): UltronResult<String> = adapter.health()

    override suspend fun resolveModelId(conversationModelId: String?): String? = withContext(io) {
        conversationModelId
            ?: settings.current().selectedModelId
            ?: dao.observeAll().first().singleOrNull()?.id
    }

    companion object {
        const val TAG = "ModelRepository"
    }
}
