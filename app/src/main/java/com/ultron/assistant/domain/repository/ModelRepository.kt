package com.ultron.assistant.domain.repository

import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.domain.model.ModelRef
import kotlinx.coroutines.flow.Flow

interface ModelRepository {

    /** Cached models. Emits immediately from the database, never blocks on network. */
    fun observeAll(): Flow<List<ModelRef>>

    suspend fun get(modelId: String): ModelRef?

    /** Pulls /api/tags, replaces the cache atomically, returns the fresh list. */
    suspend fun refresh(): UltronResult<List<ModelRef>>

    /**
     * Verifies one model's capabilities through /api/show and persists them.
     * Called lazily the first time a model is selected, not for every model on
     * refresh: a 40-model server would otherwise fire 40 requests at startup.
     */
    suspend fun verifyCapabilities(modelId: String): UltronResult<ModelRef>

    /** Reachability probe used by Settings and the connection banner. */
    suspend fun health(): UltronResult<String>

    /**
     * Resolves the model a run should use: the conversation's model, else the
     * global selection, else the only cached model. Null means "ask the user".
     */
    suspend fun resolveModelId(conversationModelId: String?): String?
}
