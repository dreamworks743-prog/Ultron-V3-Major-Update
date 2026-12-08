package com.ultron.assistant.core.provider

/**
 * Supported provider kinds (port of PocketStrike's ProviderType).
 * Each type has a stable id, human name, default base URL, suggested models,
 * and capability hints. The id is used as the key in ProviderConfig and
 * for routing model IDs like `@groq/llama-3.3-70b-versatile`.
 */
enum class ProviderType(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String?,
    val keyOptional: Boolean = false,
    val supportsPenalties: Boolean = true
) {
    OPENAI("openai", "OpenAI", "https://api.openai.com/v1"),
    ANTHROPIC("anthropic", "Anthropic (Claude)", "https://api.anthropic.com"),
    GEMINI("gemini", "Google Gemini", "https://generativelanguage.googleapis.com"),
    GROQ("groq", "Groq — Fast Open Models", "https://api.groq.com/openai/v1"),
    OPENROUTER("openrouter", "OpenRouter — Free Models", "https://openrouter.ai/api/v1"),
    OLLAMA("ollama", "Ollama (Local)", "http://127.0.0.1:11434/v1", keyOptional = true),
    OPENCODE("opencode", "OpenCode Zen", "https://opencode.ai/zen/v1"),
    NVIDIA("nvidia", "NVIDIA NIM — Cloud", "https://integrate.api.nvidia.com/v1"),
    CUSTOM("custom", "Custom (OpenAI-compatible)", null);

    /** Suggested models shown in the picker when live fetch is unavailable. */
    val suggestedModels: List<String>
        get() = when (this) {
            OPENAI -> listOf("gpt-4o", "gpt-4o-mini", "o4-mini")
            ANTHROPIC -> listOf("claude-sonnet-4-5", "claude-opus-4-1", "claude-haiku-4-5")
            GEMINI -> listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.5-flash-lite")
            GROQ -> listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant", "openai/gpt-oss-120b")
            OPENROUTER -> listOf("openai/gpt-4o", "anthropic/claude-sonnet-4-5", "google/gemini-2.5-pro")
            OLLAMA -> listOf("llama3.2", "qwen3", "deepseek-r1")
            OPENCODE -> listOf("opencode-zen", "claude-3-5-sonnet", "deepseek-coder")
            NVIDIA -> listOf(
                "meta/llama-3.1-70b-instruct",
                "meta/llama-3.1-8b-instruct",
                "deepseek-ai/deepseek-r1",
                "nvidia/nemotron-4-340b-instruct"
            )
            CUSTOM -> emptyList()
        }

    companion object {
        fun fromId(id: String): ProviderType =
            values().firstOrNull { it.id == id } ?: OPENAI
    }
}

/**
 * One stored provider configuration. API keys are kept separately in
 * SecretStore (EncryptedSharedPreferences), never here.
 */
data class ProviderConfig(
    val id: String,
    val type: String,
    val displayName: String,
    val baseUrl: String?,
    val defaultModel: String?,
    val enabled: Boolean = false
) {
    val providerType: ProviderType get() = ProviderType.fromId(type)
    val effectiveBaseUrl: String? get() = baseUrl?.takeIf { it.isNotBlank() } ?: providerType.defaultBaseUrl
}
