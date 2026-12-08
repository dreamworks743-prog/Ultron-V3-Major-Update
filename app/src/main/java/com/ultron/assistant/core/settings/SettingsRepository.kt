package com.ultron.assistant.core.settings

import com.ultron.assistant.domain.model.GenerationSettings
import kotlinx.coroutines.flow.Flow

/**
 * The single interface the rest of the app uses for preferences. Nothing else
 * touches DataStore directly, which keeps key names in one file and makes a
 * fake trivial for ViewModel and executor tests.
 */
interface SettingsRepository {
    val settings: Flow<UltronSettings>

    suspend fun current(): UltronSettings

    suspend fun setOllamaBaseUrl(value: String)

    suspend fun setSelectedModelId(value: String?)

    suspend fun setAutomaticModelSelection(enabled: Boolean)

    suspend fun setGeneration(generation: GenerationSettings)

    suspend fun setSpeakReplies(enabled: Boolean)

    suspend fun setSpeechLanguageTag(value: String)

    suspend fun setFetchAllowlist(hosts: List<String>)

    suspend fun setBudgets(
        maxModelCalls: Int,
        maxToolCalls: Int,
        maxRunMinutes: Int,
        maxTokens: Int
    )

    suspend fun setKeepCrashLogs(enabled: Boolean)

    suspend fun setDarkMode(mode: DarkModePreference)

    suspend fun setFastMode(enabled: Boolean)

    suspend fun setAllowCloudFallbackForLocal(enabled: Boolean)

    suspend fun setVoiceStreamingTts(enabled: Boolean)

    suspend fun setAllowVoiceFallback(enabled: Boolean)

    suspend fun setAllowHedgedRequests(enabled: Boolean)

    suspend fun setContinuousVoiceMode(enabled: Boolean)

    suspend fun setVoiceFirstTokenTimeoutMs(timeoutMs: Long)

    suspend fun setPreferredCloudOrder(order: List<String>)

    suspend fun setProactiveEnabled(enabled: Boolean)

    suspend fun setProactiveQuietHours(startHour: Int, endHour: Int)

    // v2.2 encrypted storage
    suspend fun setEncryptedStorageEnabled(enabled: Boolean)

    // v2.3 wake word & voice ID
    suspend fun setWakeWordEnabled(enabled: Boolean)
    suspend fun setWakeWordPhrase(phrase: String)
    suspend fun setVoiceIdEnrolled(enrolled: Boolean)

    // v2.3 on-device STT/TTS
    suspend fun setOnDeviceSttEnabled(enabled: Boolean)
    suspend fun setOnDeviceTtsEnabled(enabled: Boolean)
    suspend fun setBargeInEnabled(enabled: Boolean)

    // v2.4 accessibility
    suspend fun setAccessibilityServiceEnabled(enabled: Boolean)
    suspend fun setScreenSharingEnabled(enabled: Boolean)

    // v2.5 system integration
    suspend fun setDefaultAssistantRegistered(registered: Boolean)
    suspend fun setLockScreenAnswers(enabled: Boolean)
    suspend fun setShareTargetEnabled(enabled: Boolean)

    // v3.0 documents, pinning, multilingual, backup
    suspend fun setDocumentQaEnabled(enabled: Boolean)
    suspend fun setConversationPinning(enabled: Boolean)
    suspend fun setMultilingualTranslation(enabled: Boolean)
    suspend fun setBackupEnabled(enabled: Boolean)

    // Imported from old project: UX settings
    suspend fun setSendOnEnter(enabled: Boolean)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setOnboarded(onboarded: Boolean)

    // v3.1 Jarvis-inspired features
    suspend fun setContinuousListeningEnabled(enabled: Boolean)
    suspend fun setAirGesturesEnabled(enabled: Boolean)
    suspend fun setCodeBlackEnabled(enabled: Boolean)
    suspend fun setPolyglotTranslationEnabled(enabled: Boolean)
    suspend fun setMultiTaskDecouplerEnabled(enabled: Boolean)
    suspend fun setAirspaceRadarEnabled(enabled: Boolean)
    suspend fun setNetworkAuditEnabled(enabled: Boolean)
    suspend fun setSentryModeEnabled(enabled: Boolean)
    suspend fun setNotificationTriageEnabled(enabled: Boolean)
    suspend fun setMacroRecorderEnabled(enabled: Boolean)
    suspend fun setProactiveVoicePromptsEnabled(enabled: Boolean)
    suspend fun setFileManagerEnabled(enabled: Boolean)
    suspend fun setSystemDiagnosticsVoice(enabled: Boolean)
    suspend fun setTelegramBotToken(token: String)
    suspend fun setTelegramChatId(chatId: String)

    // v3.0 Universal Provider Gateway — API keys live in SecretStore (encrypted);
    // provider config JSON lives in DataStore via this repository.
    suspend fun setProviderConfigs(configs: List<String>)
    suspend fun setEnabledProviderIds(ids: List<String>)

    suspend fun reset()

    /** Validates and normalises a server URL. Returns null when it cannot be used. */
    fun normaliseServerUrl(raw: String): String?
}
