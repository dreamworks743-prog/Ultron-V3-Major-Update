package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Groq LPU inference via OpenAI-compatible SSE (`https://api.groq.com/openai/v1`).
 * Zero local model downloads; model identifiers are discovered dynamically via `/models`.
 */
@Singleton
class GroqAdapter @Inject constructor(
    http: CloudHttp,
    private val secrets: SecretStore
) {
    private val client = OpenAiCompatClient(
        http = http,
        spec = OpenAiCompatSpec(
            providerName = "Groq",
            baseUrl = BASE,
            fallbackDefaults = FAST_DEFAULTS,
            maxTokensField = "max_tokens",
            sendStreamUsage = true,
            rankIds = CloudRanking::rankGroq
        ),
        keySupplier = { secrets.current().groq }
    )

    val isConfigured: Boolean get() = client.isConfigured

    suspend fun rankedModels(): List<String> = client.rankedModels()

    fun cachedModels(): List<String> = client.cachedOrEmpty()

    suspend fun validateKey(rawKey: String): UltronResult<List<String>> = client.validateKey(rawKey)

    suspend fun prewarm() = client.prewarm()

    fun stream(request: ChatRequest, explicitModel: String?): Flow<ChatChunk> =
        client.stream(request, explicitModel)

    companion object {
        private const val BASE = "https://api.groq.com/openai/v1"
        private val FAST_DEFAULTS = listOf(
            "llama-3.1-8b-instant",
            "llama-3.3-70b-versatile",
            "openai/gpt-oss-120b",
            "qwen/qwen3.8-27b"
        )
    }
}
