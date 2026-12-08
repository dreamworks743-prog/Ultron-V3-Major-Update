package com.ultron.assistant.data.provider

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * User-defined OpenAI-compatible endpoint (the blueprint's "Custom" provider).
 *
 * Only the base URL and an optional model label live here; the API key stays in
 * [com.ultron.assistant.core.settings.SecretStore]. This keeps a self-hosted
 * gateway reachable without inventing a hosted URL.
 */
@Singleton
class CustomProviderStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences("ultron_custom_provider", Context.MODE_PRIVATE)
    private val _baseUrl = MutableStateFlow(prefs.getString(KEY_BASE_URL, "").orEmpty())
    val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    fun setBaseUrl(value: String) {
        val trimmed = value.trim()
        prefs.edit().putString(KEY_BASE_URL, trimmed).apply()
        _baseUrl.value = trimmed
    }

    val isConfigured: Boolean get() = _baseUrl.value.startsWith("http")

    companion object {
        private const val KEY_BASE_URL = "base_url"
    }
}
