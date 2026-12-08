package com.ultron.assistant.core.settings

import com.ultron.assistant.domain.model.GenerationSettings

enum class DarkModePreference { SYSTEM, LIGHT, DARK }

/**
 * Everything the user can change that is not a secret. API keys live in
 * [SecretStore], never here, because DataStore is plain text on disk.
 */
data class UltronSettings(
    val ollamaBaseUrl: String = DEFAULT_OLLAMA_BASE_URL,
    val selectedModelId: String? = null,
    val automaticModelSelection: Boolean = true,
    val generation: GenerationSettings = GenerationSettings(),
    val speakReplies: Boolean = false,
    val speechLanguageTag: String = java.util.Locale.getDefault().toLanguageTag(),
    val fetchAllowlist: List<String> = emptyList(),
    val maxModelCalls: Int = 25,
    val maxToolCalls: Int = 15,
    val maxRunMinutes: Int = 20,
    val maxTokens: Int = 200_000,
    val keepCrashLogs: Boolean = true,
    val darkMode: DarkModePreference = DarkModePreference.LIGHT,
    val allowCloudFallbackForLocal: Boolean = false,
    val voiceStreamingTts: Boolean = true,
    val allowVoiceFallback: Boolean = true,
    val allowHedgedRequests: Boolean = false,
    val continuousVoiceMode: Boolean = false,
    val voiceFirstTokenTimeoutMs: Long = DEFAULT_VOICE_FIRST_TOKEN_TIMEOUT_MS,
    val preferredCloudOrder: List<String> = DEFAULT_CLOUD_ORDER,
    val proactiveEnabled: Boolean = false,
    val proactiveQuietStartHour: Int = 22,
    val proactiveQuietEndHour: Int = 7,
    // v2.2 "Voice & Trust" — encrypted at-rest storage
    val encryptedStorageEnabled: Boolean = true,
    // v2.3 "Eyes & Ears" — wake word, voice ID, on-device STT/TTS
    val wakeWordEnabled: Boolean = false,
    val wakeWordPhrase: String = "Hey Ultron",
    val voiceIdEnrolled: Boolean = false,
    val onDeviceSttEnabled: Boolean = true,
    val onDeviceTtsEnabled: Boolean = true,
    val bargeInEnabled: Boolean = false,
    // v2.4 "Hands" — accessibility phone control
    val accessibilityServiceEnabled: Boolean = false,
    val screenSharingEnabled: Boolean = false,
    // v2.5 "Routines & Modes" — system integration
    val defaultAssistantRegistered: Boolean = false,
    val lockScreenAnswers: Boolean = false,
    val shareTargetEnabled: Boolean = false,
    // v3.0 "Masterpiece" — multilingual, documents, backup, pinning
    val documentQaEnabled: Boolean = false,
    val conversationPinning: Boolean = false,
    val multilingualTranslation: Boolean = false,
    val backupEnabled: Boolean = false,
    // Imported from old project: UX settings
    val sendOnEnter: Boolean = false,
    val dynamicColor: Boolean = true,
    val onboarded: Boolean = false,

    // v3.0 Universal Provider Gateway
    val providerConfigsJson: String = "", // JSON list of ProviderConfig, stored in DataStore
    val enabledProviderIds: String = "",  // comma-separated provider IDs, stored in DataStore

    // v3.1 Jarvis-inspired features
    val continuousListeningEnabled: Boolean = false,
    val airGesturesEnabled: Boolean = false,
    val codeBlackEnabled: Boolean = false,
    val polyglotTranslationEnabled: Boolean = false,
    val multiTaskDecouplerEnabled: Boolean = false,
    val airspaceRadarEnabled: Boolean = false,
    val networkAuditEnabled: Boolean = false,
    val sentryModeEnabled: Boolean = false,
    val notificationTriageEnabled: Boolean = false,
    val macroRecorderEnabled: Boolean = false,
    val proactiveVoicePromptsEnabled: Boolean = false,
    val fileManagerEnabled: Boolean = false,
    val systemDiagnosticsVoice: Boolean = false,
    val telegramBotToken: String = "",
    val telegramChatId: String = ""
) {
    companion object {
        /**
         * Ollama running inside Termux on the same phone. The app's real
         * default comes from BuildConfig; this constant is the pure-domain
         * fallback and matches it.
         */
        const val DEFAULT_OLLAMA_BASE_URL = "http://127.0.0.1:11434"
        const val DEFAULT_VOICE_FIRST_TOKEN_TIMEOUT_MS = 4_500L
        val DEFAULT_CLOUD_ORDER = listOf(
            "groq",
            "cerebras",
            "ollama_cloud",
            "gemini",
            "nvidia",
            "openrouter"
        )
    }
}
