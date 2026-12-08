package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.provider.ProviderConfig
import com.ultron.assistant.core.provider.ProviderType
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.data.provider.CustomProviderStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds the universal OpenAI-compatible and Anthropic adapters on demand.
 *
 * The adapters need per-provider base URLs and encrypted API keys that live in
 * [SecretStore], so they cannot be plain Hilt singletons. This factory keeps one
 * lazily-created instance per provider and always reads the latest key, meaning
 * a freshly-pasted key works without restarting the app.
 */
@Singleton
class UniversalProviderFactory @Inject constructor(
    private val http: CloudHttp,
    private val secrets: SecretStore,
    private val custom: CustomProviderStore
) {
    private fun openAiConfig(type: ProviderType): ProviderConfig = ProviderConfig(
        id = type.id,
        type = type.id,
        displayName = type.displayName,
        baseUrl = type.defaultBaseUrl,
        defaultModel = type.suggestedModels.firstOrNull()
    )

    val openAi: OpenAiCompatibleAdapter by lazy {
        OpenAiCompatibleAdapter(
            http = http,
            config = openAiConfig(ProviderType.OPENAI),
            keySupplier = { secrets.current().openai }
        )
    }

    val anthropic: AnthropicAdapter by lazy {
        AnthropicAdapter(
            http = http,
            baseUrl = ProviderType.ANTHROPIC.defaultBaseUrl ?: "https://api.anthropic.com",
            keySupplier = { secrets.current().anthropic }
        )
    }

    val opencode: OpenAiCompatibleAdapter by lazy {
        OpenAiCompatibleAdapter(
            http = http,
            config = openAiConfig(ProviderType.OPENCODE),
            keySupplier = { secrets.current().opencode }
        )
    }

    /**
     * The custom endpoint's base URL can change at runtime, so a fresh adapter
     * is built per call instead of caching a stale URL.
     */
    fun customProvider(): OpenAiCompatibleAdapter? {
        if (!custom.isConfigured) return null
        return OpenAiCompatibleAdapter(
            http = http,
            config = ProviderConfig(
                id = "custom",
                type = ProviderType.CUSTOM.id,
                displayName = ProviderType.CUSTOM.displayName,
                baseUrl = custom.baseUrl.value,
                defaultModel = null
            ),
            keySupplier = { secrets.current().custom }
        )
    }
}
