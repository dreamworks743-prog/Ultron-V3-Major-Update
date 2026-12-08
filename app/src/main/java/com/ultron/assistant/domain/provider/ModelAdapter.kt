package com.ultron.assistant.domain.provider

import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import kotlinx.coroutines.flow.Flow

/**
 * The only way the rest of the app talks to a model. Adding a second provider
 * later means adding one implementation; no caller changes.
 *
 * streamChat emits a cold Flow. Cancelling collection must close the underlying
 * HTTP response, which is why implementations use preparePost/execute rather
 * than buffering a body.
 */
interface ModelAdapter {

    val providerId: String

    suspend fun listModels(): UltronResult<List<ModelRef>>

    suspend fun capabilities(modelId: String): UltronResult<ModelCapabilities>

    fun streamChat(request: ChatRequest): Flow<ChatChunk>

    suspend fun embed(modelId: String, inputs: List<String>): UltronResult<List<FloatArray>>

    /** Cheap reachability probe used by Settings and by the connectivity banner. */
    suspend fun health(): UltronResult<String>

    /** Optional background pre-warm of provider caches / sockets. */
    suspend fun prewarm() {}
}
