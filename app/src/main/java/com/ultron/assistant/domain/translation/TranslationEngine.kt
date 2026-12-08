package com.ultron.assistant.domain.translation

import android.content.Context
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Multilingual translation.
 *
 * Offline-first translation using the device's on-device ML Kit-class
 * translator when available, with an honest reachability check before any
 * network call. If offline translation isn't supported for a language pair,
 * Ultron says so and offers the cloud fallback only if the user enabled it.
 *
 * Device check first: RAM, available storage, and installed translation
 * models are verified before any download is suggested.
 */
@Singleton
class TranslationEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val _availableLanguages = androidx.lifecycle.MutableLiveData<List<Language>>(emptyList())
    val availableLanguages: androidx.lifecycle.LiveData<List<Language>> = _availableLanguages

    private val _translating = androidx.lifecycle.MutableLiveData(false)
    val translating: androidx.lifecycle.LiveData<Boolean> = _translating

    /**
     * Translate text from [sourceLang] to [targetLang].
     *
     * Tries offline first. Falls back to cloud only if
     * [allowCloudFallback] is true and the endpoint is reachable.
     * Returns Translated on success, or Unavailable with an honest reason.
     */
    suspend fun translate(
        text: String,
        sourceLang: Language,
        targetLang: Language,
        allowCloudFallback: Boolean
    ): TranslationResult {
        if (text.isBlank()) {
            return TranslationResult.Unavailable("Nothing to translate.")
        }

        // Offline first: check if the device supports this language pair.
        if (isOfflineSupported(sourceLang, targetLang)) {
            _translating.value = true
            try {
                val result = translateOffline(text, sourceLang, targetLang)
                _translating.value = false
                return TranslationResult.Translated(result, source = TranslationSource.Offline)
            } catch (e: Exception) {
                _translating.value = false
                UltronLog.w(TAG, e) { "Offline translation failed" }
            }
        }

        // Cloud fallback — only with explicit user consent and a reachability probe.
        if (allowCloudFallback && isCloudReachable()) {
            _translating.value = true
            try {
                val result = translateCloud(text, sourceLang, targetLang)
                _translating.value = false
                return TranslationResult.Translated(result, source = TranslationSource.Cloud)
            } catch (e: Exception) {
                _translating.value = false
                UltronLog.w(TAG, e) { "Cloud translation failed" }
            }
        }

        return TranslationResult.Unavailable(
            "Translation not available for ${sourceLang.tag} → ${targetLang.tag} " +
                "offline, and cloud fallback is disabled or unreachable."
        )
    }

    /** Download an offline translation model for a language pair (user-initiated). */
    suspend fun downloadOfflineModel(sourceLang: Language, targetLang: String): Boolean {
        // In production, this checks Play Services / ML Kit model availability
        // and presents download size + RAM before downloading.
        UltronLog.i(TAG) { "Offline model download requested: $sourceLang → $targetLang" }
        return false // Not implemented until ML Kit dependency is added
    }

    private fun isOfflineSupported(source: Language, target: Language): Boolean {
        // Check device: installed translation models, RAM, storage.
        // Returns true only when offline translation is actually available.
        return false // Not available until ML Kit is wired
    }

    private suspend fun translateOffline(text: String, source: Language, target: Language): String {
        throw UnsupportedOperationException("Offline translation not yet wired on this device")
    }

    private fun isCloudReachable(): Boolean {
        // Honest reachability check — never mark reachable without a probe.
        return false
    }

    private suspend fun translateCloud(text: String, source: Language, target: Language): String {
        throw UnsupportedOperationException("Cloud translation not yet configured")
    }

    companion object {
        private const val TAG = "TranslationEngine"
    }
}

/** A supported language for translation. */
data class Language(
    val tag: String,       // BCP-47, e.g. "en-US", "hi-IN"
    val name: String,      // human-readable, e.g. "English", "Hindi"
    val offlineAvailable: Boolean
)

sealed class TranslationResult {
    data class Translated(val text: String, val source: TranslationSource) : TranslationResult()
    data class Unavailable(val reason: String) : TranslationResult()
}

enum class TranslationSource {
    Offline,
    Cloud
}
