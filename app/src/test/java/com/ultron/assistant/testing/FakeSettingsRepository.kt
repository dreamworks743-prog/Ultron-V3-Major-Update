package com.ultron.assistant.testing

import com.ultron.assistant.core.settings.DarkModePreference
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.core.settings.UltronSettings
import com.ultron.assistant.domain.model.GenerationSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** In-memory settings for tests. Setters really change the value, so tests can observe them. */
class FakeSettingsRepository(initial: UltronSettings = UltronSettings()) : SettingsRepository {

    private val state = MutableStateFlow(initial)

    override val settings: Flow<UltronSettings> = state
    override suspend fun current(): UltronSettings = state.value

    override suspend fun setOllamaBaseUrl(value: String) = state.update { it.copy(ollamaBaseUrl = value) }
    override suspend fun setSelectedModelId(value: String?) = state.update { it.copy(selectedModelId = value) }
    override suspend fun setAutomaticModelSelection(enabled: Boolean) =
        state.update { it.copy(automaticModelSelection = enabled) }
    override suspend fun setGeneration(generation: GenerationSettings) = state.update { it.copy(generation = generation) }
    override suspend fun setSpeakReplies(enabled: Boolean) = state.update { it.copy(speakReplies = enabled) }
    override suspend fun setSpeechLanguageTag(value: String) = state.update { it.copy(speechLanguageTag = value) }
    override suspend fun setFetchAllowlist(hosts: List<String>) = state.update { it.copy(fetchAllowlist = hosts) }
    override suspend fun setBudgets(maxModelCalls: Int, maxToolCalls: Int, maxRunMinutes: Int, maxTokens: Int) =
        state.update {
            it.copy(
                maxModelCalls = maxModelCalls, maxToolCalls = maxToolCalls,
                maxRunMinutes = maxRunMinutes, maxTokens = maxTokens
            )
        }
    override suspend fun setKeepCrashLogs(enabled: Boolean) = state.update { it.copy(keepCrashLogs = enabled) }
    override suspend fun setDarkMode(mode: DarkModePreference) = state.update { it.copy(darkMode = mode) }
    override suspend fun setFastMode(enabled: Boolean) =
        state.update { it.copy(generation = it.generation.copy(fastMode = enabled)) }
    override suspend fun setAllowCloudFallbackForLocal(enabled: Boolean) =
        state.update { it.copy(allowCloudFallbackForLocal = enabled) }
    override suspend fun setVoiceStreamingTts(enabled: Boolean) =
        state.update { it.copy(voiceStreamingTts = enabled) }
    override suspend fun setAllowVoiceFallback(enabled: Boolean) =
        state.update { it.copy(allowVoiceFallback = enabled) }
    override suspend fun setAllowHedgedRequests(enabled: Boolean) =
        state.update { it.copy(allowHedgedRequests = enabled) }
    override suspend fun setContinuousVoiceMode(enabled: Boolean) =
        state.update { it.copy(continuousVoiceMode = enabled) }
    override suspend fun setVoiceFirstTokenTimeoutMs(timeoutMs: Long) =
        state.update { it.copy(voiceFirstTokenTimeoutMs = timeoutMs) }
    override suspend fun setPreferredCloudOrder(order: List<String>) =
        state.update { it.copy(preferredCloudOrder = order) }
    override suspend fun setProactiveEnabled(enabled: Boolean) =
        state.update { it.copy(proactiveEnabled = enabled) }
    override suspend fun setProactiveQuietHours(startHour: Int, endHour: Int) =
        state.update { it.copy(proactiveQuietStartHour = startHour.coerceIn(0, 23), proactiveQuietEndHour = endHour.coerceIn(0, 23)) }
    override suspend fun setEncryptedStorageEnabled(enabled: Boolean) =
        state.update { it.copy(encryptedStorageEnabled = enabled) }
    override suspend fun setWakeWordEnabled(enabled: Boolean) =
        state.update { it.copy(wakeWordEnabled = enabled) }
    override suspend fun setWakeWordPhrase(phrase: String) =
        state.update { it.copy(wakeWordPhrase = phrase) }
    override suspend fun setVoiceIdEnrolled(enrolled: Boolean) =
        state.update { it.copy(voiceIdEnrolled = enrolled) }
    override suspend fun setOnDeviceSttEnabled(enabled: Boolean) =
        state.update { it.copy(onDeviceSttEnabled = enabled) }
    override suspend fun setOnDeviceTtsEnabled(enabled: Boolean) =
        state.update { it.copy(onDeviceTtsEnabled = enabled) }
    override suspend fun setBargeInEnabled(enabled: Boolean) =
        state.update { it.copy(bargeInEnabled = enabled) }
    override suspend fun setAccessibilityServiceEnabled(enabled: Boolean) =
        state.update { it.copy(accessibilityServiceEnabled = enabled) }
    override suspend fun setScreenSharingEnabled(enabled: Boolean) =
        state.update { it.copy(screenSharingEnabled = enabled) }
    override suspend fun setDefaultAssistantRegistered(registered: Boolean) =
        state.update { it.copy(defaultAssistantRegistered = registered) }
    override suspend fun setLockScreenAnswers(enabled: Boolean) =
        state.update { it.copy(lockScreenAnswers = enabled) }
    override suspend fun setShareTargetEnabled(enabled: Boolean) =
        state.update { it.copy(shareTargetEnabled = enabled) }
    override suspend fun setDocumentQaEnabled(enabled: Boolean) =
        state.update { it.copy(documentQaEnabled = enabled) }
    override suspend fun setConversationPinning(enabled: Boolean) =
        state.update { it.copy(conversationPinning = enabled) }
    override suspend fun setMultilingualTranslation(enabled: Boolean) =
        state.update { it.copy(multilingualTranslation = enabled) }
    override suspend fun setBackupEnabled(enabled: Boolean) =
        state.update { it.copy(backupEnabled = enabled) }
    override suspend fun setSendOnEnter(enabled: Boolean) =
        state.update { it.copy(sendOnEnter = enabled) }
    override suspend fun setDynamicColor(enabled: Boolean) =
        state.update { it.copy(dynamicColor = enabled) }
    override suspend fun setOnboarded(onboarded: Boolean) =
        state.update { it.copy(onboarded = onboarded) }
    override suspend fun setContinuousListeningEnabled(enabled: Boolean) =
        state.update { it.copy(continuousListeningEnabled = enabled) }
    override suspend fun setAirGesturesEnabled(enabled: Boolean) =
        state.update { it.copy(airGesturesEnabled = enabled) }
    override suspend fun setCodeBlackEnabled(enabled: Boolean) =
        state.update { it.copy(codeBlackEnabled = enabled) }
    override suspend fun setPolyglotTranslationEnabled(enabled: Boolean) =
        state.update { it.copy(polyglotTranslationEnabled = enabled) }
    override suspend fun setMultiTaskDecouplerEnabled(enabled: Boolean) =
        state.update { it.copy(multiTaskDecouplerEnabled = enabled) }
    override suspend fun setAirspaceRadarEnabled(enabled: Boolean) =
        state.update { it.copy(airspaceRadarEnabled = enabled) }
    override suspend fun setNetworkAuditEnabled(enabled: Boolean) =
        state.update { it.copy(networkAuditEnabled = enabled) }
    override suspend fun setSentryModeEnabled(enabled: Boolean) =
        state.update { it.copy(sentryModeEnabled = enabled) }
    override suspend fun setNotificationTriageEnabled(enabled: Boolean) =
        state.update { it.copy(notificationTriageEnabled = enabled) }
    override suspend fun setMacroRecorderEnabled(enabled: Boolean) =
        state.update { it.copy(macroRecorderEnabled = enabled) }
    override suspend fun setProactiveVoicePromptsEnabled(enabled: Boolean) =
        state.update { it.copy(proactiveVoicePromptsEnabled = enabled) }
    override suspend fun setFileManagerEnabled(enabled: Boolean) =
        state.update { it.copy(fileManagerEnabled = enabled) }
    override suspend fun setSystemDiagnosticsVoice(enabled: Boolean) =
        state.update { it.copy(systemDiagnosticsVoice = enabled) }
    override suspend fun setTelegramBotToken(token: String) =
        state.update { it.copy(telegramBotToken = token) }
    override suspend fun setTelegramChatId(chatId: String) =
        state.update { it.copy(telegramChatId = chatId) }

    override suspend fun reset() = state.update { UltronSettings() }
    override fun normaliseServerUrl(raw: String): String? = raw
}
