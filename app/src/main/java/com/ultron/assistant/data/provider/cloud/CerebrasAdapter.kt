package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cerebras Cloud inference via OpenAI-compatible SSE (`https://api.cerebras.ai/v1`).
 * Discovers live supported models dynamically from `/models` and separates TTFT from tok/s.
 */
@Singleton
class CerebrasAdapter @Inject constructor(
    http: CloudHttp,
    private val secrets: SecretStore
) {
    private val client = OpenAiCompatClient(
        http = http,
        spec = OpenAiCompatSpec(
            providerName = "Cerebras",
            baseUrl = BASE,
            fallbackDefaults = FAST_DEFAULTS,
            maxTokensField = "max_completion_tokens",
            sendStreamUsage = true,
            rankIds = CloudRanking::rankCerebras
        ),
        keySupplier = { secrets.current().cerebras }
    )

    val isConfigured: Boolean get() = client.isConfigured

    suspend fun rankedModels(): List<String> = client.rankedModels()

    fun cachedModels(): List<String> = client.cachedOrEmpty()

    suspend fun validateKey(rawKey: String): UltronResult<List<String>> = client.validateKey(rawKey)

    suspend fun prewarm() = client.prewarm()

    fun stream(request: ChatRequest, explicitModel: String?): Flow<ChatChunk> =
        client.stream(request, explicitModel)

    companion object {
        private const val BASE = "https://api.cerebras.ai/v1"
        private val FAST_DEFAULTS = listOf(
            "llama3.1-8b",
            "qwen-3.8-27b",
            "llama-3.3-70b",
            "qwen-3-32b",
            "gpt-oss-120b"
        )
    }
}
