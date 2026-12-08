package com.ultron.assistant.domain.run

import com.ultron.assistant.core.common.UltronClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Separately records client-measured latencies (first-token time & total round-trip)
 * from provider-reported token counts and eval/load durations.
 */
data class ProviderPerfRecord(
    val providerLabel: String,
    val modelId: String,
    val clientTtftMs: Long?,
    val clientTotalMs: Long,
    val tokensIn: Int,
    val tokensOut: Int,
    val providerLoadMs: Long?,
    val providerEvalMs: Long?,
    val tokensPerSec: Double?,
    val isProviderReportedSpeed: Boolean,
    val succeeded: Boolean,
    val recordedAt: Long
)

@Singleton
class ProviderMetricsStore @Inject constructor(
    private val clock: UltronClock
) {
    private val _records = MutableStateFlow<Map<String, ProviderPerfRecord>>(emptyMap())
    val records: StateFlow<Map<String, ProviderPerfRecord>> = _records.asStateFlow()

    fun snapshot(): Map<String, ProviderPerfRecord> = _records.value

    fun recordRun(
        modelId: String,
        providerNotice: String?,
        clientTtftMs: Long?,
        clientTotalMs: Long,
        tokensIn: Int,
        tokensOut: Int,
        providerLoadMs: Long?,
        providerEvalMs: Long?,
        succeeded: Boolean
    ) {
        val provider = inferProvider(modelId, providerNotice)
        val genMs = providerEvalMs?.takeIf { it > 0L }
            ?: if (clientTtftMs != null && clientTotalMs > clientTtftMs) {
                clientTotalMs - clientTtftMs
            } else {
                null
            }
        val speed = if (tokensOut > 0 && genMs != null && genMs > 0L) {
            tokensOut * 1000.0 / genMs
        } else {
            null
        }
        val record = ProviderPerfRecord(
            providerLabel = provider,
            modelId = modelId,
            clientTtftMs = clientTtftMs,
            clientTotalMs = clientTotalMs,
            tokensIn = tokensIn,
            tokensOut = tokensOut,
            providerLoadMs = providerLoadMs?.takeIf { it > 0L },
            providerEvalMs = providerEvalMs?.takeIf { it > 0L },
            tokensPerSec = speed,
            isProviderReportedSpeed = providerEvalMs != null && providerEvalMs > 0L,
            succeeded = succeeded,
            recordedAt = clock.nowMillis()
        )
        _records.update { it + (provider to record) }
    }

    private fun inferProvider(modelId: String, notice: String?): String {
        notice?.lowercase()?.let {
            if (it.contains("groq")) return "Groq"
            if (it.contains("cerebras")) return "Cerebras"
            if (it.contains("ollama cloud")) return "Ollama Cloud"
            if (it.contains("openrouter")) return "OpenRouter"
            if (it.contains("gemini")) return "Gemini"
            if (it.contains("nvidia")) return "NVIDIA"
            if (it.contains("ollama")) return "Ollama (Local)"
        }
        return when {
            modelId == "@groq" || modelId.startsWith("@groq/") -> "Groq"
            modelId == "@cerebras" || modelId.startsWith("@cerebras/") -> "Cerebras"
            modelId == "@ollama_cloud" || modelId.startsWith("@ollama_cloud/") -> "Ollama Cloud"
            modelId == "@openrouter" || modelId.startsWith("@openrouter/") -> "OpenRouter"
            modelId == "@gemini" || modelId.startsWith("@gemini/") -> "Gemini"
            modelId == "@nvidia" || modelId.startsWith("@nvidia/") -> "NVIDIA"
            modelId == "@auto" -> "Auto"
            else -> "Ollama (Local)"
        }
    }
}
