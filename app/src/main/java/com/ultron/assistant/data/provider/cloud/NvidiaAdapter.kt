package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * NVIDIA NIM through its OpenAI-compatible cloud endpoint (`https://integrate.api.nvidia.com/v1`).
 */
@Singleton
class NvidiaAdapter @Inject constructor(
    http: CloudHttp,
    private val secrets: SecretStore
) {
    private val client = OpenAiCompatClient(
        http = http,
        spec = OpenAiCompatSpec(
            providerName = "NVIDIA",
            baseUrl = BASE,
            fallbackDefaults = FAST_DEFAULTS,
            maxTokensField = "max_tokens",
            sendStreamUsage = false,
            verifyAuth = { rawKey, ranked ->
                val probeModel = ranked.firstOrNull() ?: FAST_DEFAULTS.first()
                http.verifyPostAuth(
                    provider = "NVIDIA",
                    url = "$BASE/chat/completions",
                    headers = mapOf("Authorization" to "Bearer $rawKey"),
                    body = """{"model":"$probeModel","messages":[{"role":"user","content":"hi"}],"max_tokens":1,"stream":false}"""
                )
            },
            rankIds = CloudRanking::rankNvidia
        ),
        keySupplier = { secrets.current().nvidia }
    )

    val isConfigured: Boolean get() = client.isConfigured

    suspend fun rankedModels(): List<String> = client.rankedModels()

    fun cachedModels(): List<String> = client.cachedOrEmpty()

    suspend fun validateKey(rawKey: String): UltronResult<List<String>> = client.validateKey(rawKey)

    suspend fun prewarm() = client.prewarm()

    fun stream(request: ChatRequest, explicitModel: String?): Flow<ChatChunk> =
        client.stream(request, explicitModel)

    companion object {
        private const val BASE = "https://integrate.api.nvidia.com/v1"
        private val FAST_DEFAULTS = listOf(
            "nvidia/nemotron-3.5-lightning-30b-a3b",
            "nvidia/nemotron-3.5-bolt-e4b",
            "minimaxai/minimax-m3.1-flash",
            "z-ai/glm-5.3-flash",
            "google/gemma-3-12b-it",
            "mistralai/mistral-large-4-1t-a52b"
        )
    }
}
