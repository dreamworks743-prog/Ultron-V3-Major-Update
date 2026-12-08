package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.ApplicationScope
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.settings.SecretStore
import io.ktor.client.HttpClient
import io.ktor.client.request.request
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Python-inspired HTTP/2 + TLS connection pool warmer (`lifespan` / preconnect pattern).
 *
 * Opens or refreshes idle sockets for configured cloud endpoints before the user finishes
 * speaking or submits a message, shaving DNS + TCP + TLS handshake latency off mobile TTFT.
 */
@Singleton
class CloudPreconnectManager @Inject constructor(
    private val client: HttpClient,
    private val secrets: SecretStore,
    private val clock: UltronClock,
    @ApplicationScope private val appScope: CoroutineScope
) {
    private val lastWarmedAt = ConcurrentHashMap<String, Long>()

    fun warmActiveProvidersAsync() {
        appScope.launch {
            warmActiveProviders()
        }
    }

    suspend fun warmActiveProviders() {
        val keys = secrets.current()
        val targets = buildList {
            if (keys.hasGroq) add("groq" to "https://api.groq.com/openai/v1/models")
            if (keys.hasCerebras) add("cerebras" to "https://api.cerebras.ai/v1/models")
            if (keys.hasOllamaCloud) add("ollama_cloud" to "https://ollama.com/api/tags")
            if (keys.hasGemini) add("gemini" to "https://generativelanguage.googleapis.com/v1beta/models")
            if (keys.hasNvidia) add("nvidia" to "https://integrate.api.nvidia.com/v1/models")
            if (keys.hasOpenRouter) add("openrouter" to "https://openrouter.ai/api/v1/models")
        }
        if (targets.isEmpty()) return

        supervisorScope {
            targets.forEach { (id, url) ->
                val now = clock.nowMillis()
                val prev = lastWarmedAt[id] ?: 0L
                if (now - prev >= WARM_COOLDOWN_MS) {
                    lastWarmedAt[id] = now
                    launch {
                        runCatching {
                            client.request(url) { method = HttpMethod.Head }
                        }.onFailure { err ->
                            UltronLog.d(TAG) { "preconnect $id skipped: ${err.message}" }
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "CloudPreconnect"
        private const val WARM_COOLDOWN_MS = 45_000L
    }
}
