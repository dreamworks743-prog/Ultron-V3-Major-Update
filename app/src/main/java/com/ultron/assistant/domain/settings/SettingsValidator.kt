package com.ultron.assistant.domain.settings

import java.net.URI
import javax.inject.Inject

class SettingsValidator @Inject constructor() {

    fun ollamaBaseUrl(value: String): String? {
        val uri = runCatching { URI(value.trim()) }.getOrNull()
            ?: return "Enter a valid URL."

        if (uri.scheme !in setOf("http", "https")) {
            return "The Ollama URL must use http or https."
        }

        if (uri.host.isNullOrBlank()) {
            return "The Ollama URL must include a host."
        }

        if (uri.userInfo != null) {
            return "Credentials are not allowed in the Ollama URL."
        }

        return null
    }

    fun allowlistHost(value: String): String? {
        val host = value.trim().lowercase().removeSuffix(".")

        if (host.contains("://") || host.contains("/") || host.contains(":")) {
            return "Enter a host only, such as example.com."
        }

        if (!HOST.matches(host)) {
            return "That host is not valid."
        }

        return null
    }

    fun budgets(
        modelCalls: Int,
        toolCalls: Int,
        minutes: Int,
        tokens: Int
    ): String? = when {
        modelCalls !in 1..100 -> "Model calls must be between 1 and 100."
        toolCalls !in 0..50 -> "Tool calls must be between 0 and 50."
        minutes !in 1..60 -> "Run duration must be between 1 and 60 minutes."
        tokens !in 1_000..1_000_000 ->
            "Token budget must be between 1,000 and 1,000,000."
        else -> null
    }

    companion object {
        private val HOST = Regex(
            "^(?=.{1,253}$)([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)*" +
                "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$"
        )
    }
}
