package com.ultron.assistant.domain.model

sealed interface OllamaHealth {
    data class Reachable(
        val modelCount: Int,
        val latencyMillis: Long
    ) : OllamaHealth

    data class Unreachable(
        val message: String
    ) : OllamaHealth
}
