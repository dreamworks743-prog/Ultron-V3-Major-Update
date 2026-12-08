package com.ultron.assistant.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.ultron.assistant.BuildConfig
import com.ultron.assistant.domain.model.GenerationSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

private val Context.ultronPrefs: DataStore<Preferences> by preferencesDataStore(name = "ultron_settings")

/**
 * DataStore-backed settings.
 *
 * The server URL is the only value that resembles a secret in v0.1 (it reveals
 * the LAN layout); it is kept in plain DataStore because backup is disabled
 * app-wide and the file is private to the app sandbox. When API keys for cloud
 * providers arrive, they go into a separate Keystore-encrypted store, not here.
 *
 * An IOException while reading yields empty preferences rather than a crash:
 * a corrupt settings file must not brick the app, and defaults are always safe.
 */
@Singleton
class DataStoreSettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) : SettingsRepository {

    private val store: DataStore<Preferences> get() = context.ultronPrefs

    override val settings: Flow<UltronSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toSettings() }

    override suspend fun current(): UltronSettings = settings.first()

    override suspend fun setOllamaBaseUrl(value: String) {
        val normalised = normaliseServerUrl(value) ?: return
        store.edit { it[SettingsKeys.OLLAMA_BASE_URL] = normalised }
    }

    override suspend fun setSelectedModelId(value: String?) {
        store.edit {
            if (value == null) it.remove(SettingsKeys.SELECTED_MODEL)
            else it[SettingsKeys.SELECTED_MODEL] = value
        }
    }

    override suspend fun setAutomaticModelSelection(enabled: Boolean) {
        store.edit { it[SettingsKeys.AUTOMATIC_MODEL_SELECTION] = enabled }
    }

    override suspend fun setGeneration(generation: GenerationSettings) {
        store.edit {
            it[SettingsKeys.TEMPERATURE] = generation.temperature.coerceIn(0f, 2f)
            it[SettingsKeys.TOP_P] = generation.topP.coerceIn(0f, 1f)
            it[SettingsKeys.CONTEXT_TOKENS] = generation.contextTokens.coerceIn(512, 262_144)
            it[SettingsKeys.MAX_OUTPUT_TOKENS] = generation.maxOutputTokens.coerceIn(64, 32_768)
            it[SettingsKeys.REPEAT_PENALTY] = generation.repeatPenalty.coerceIn(0.5f, 2f)
            it[SettingsKeys.SYSTEM_PROMPT] = generation.systemPrompt
            it[SettingsKeys.KEEP_ALIVE_MINUTES] = generation.keepAliveMinutes.coerceIn(0, 120)
            it[SettingsKeys.FAST_MODE] = generation.fastMode
        }
    }

    override suspend fun setSpeakReplies(enabled: Boolean) {
        store.edit { it[SettingsKeys.SPEAK_REPLIES] = enabled }
    }

    override suspend fun setSpeechLanguageTag(value: String) {
        store.edit { it[SettingsKeys.SPEECH_LANGUAGE] = value }
    }

    override suspend fun setFetchAllowlist(hosts: List<String>) {
        store.edit { it[SettingsKeys.FETCH_ALLOWLIST] = hosts.joinToString("\n") }
    }

    override suspend fun setBudgets(
        maxModelCalls: Int,
        maxToolCalls: Int,
        maxRunMinutes: Int,
        maxTokens: Int
    ) {
        store.edit {
            it[SettingsKeys.MAX_MODEL_CALLS] = maxModelCalls
            it[SettingsKeys.MAX_TOOL_CALLS] = maxToolCalls
            it[SettingsKeys.MAX_RUN_MINUTES] = maxRunMinutes
            it[SettingsKeys.MAX_TOKENS] = maxTokens
        }
    }

    override suspend fun setKeepCrashLogs(enabled: Boolean) {
        store.edit { it[SettingsKeys.KEEP_CRASH_LOGS] = enabled }
    }

    override suspend fun setDarkMode(mode: DarkModePreference) {
        store.edit { it[SettingsKeys.DARK_MODE] = mode.name }
    }

    override suspend fun setFastMode(enabled: Boolean) {
        store.edit { it[SettingsKeys.FAST_MODE] = enabled }
    }

    override suspend fun setAllowCloudFallbackForLocal(enabled: Boolean) {
        store.edit { it[SettingsKeys.ALLOW_CLOUD_FALLBACK_FOR_LOCAL] = enabled }
    }

    override suspend fun setVoiceStreamingTts(enabled: Boolean) {
        store.edit { it[SettingsKeys.VOICE_STREAMING_TTS] = enabled }
    }

    override suspend fun setAllowVoiceFallback(enabled: Boolean) {
        store.edit { it[SettingsKeys.ALLOW_VOICE_FALLBACK] = enabled }
    }

    override suspend fun setAllowHedgedRequests(enabled: Boolean) {
        store.edit { it[SettingsKeys.ALLOW_HEDGED_REQUESTS] = enabled }
    }

    override suspend fun setContinuousVoiceMode(enabled: Boolean) {
        store.edit { it[SettingsKeys.CONTINUOUS_VOICE_MODE] = enabled }
    }

    override suspend fun setVoiceFirstTokenTimeoutMs(timeoutMs: Long) {
        store.edit {
            it[SettingsKeys.VOICE_FIRST_TOKEN_TIMEOUT_MS] = timeoutMs.coerceIn(1_500L, 15_000L)
        }
    }

    override suspend fun setPreferredCloudOrder(order: List<String>) {
        val clean = order.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isNotEmpty()) {
            store.edit { it[SettingsKeys.PREFERRED_CLOUD_ORDER] = clean.joinToString(",") }
        }
    }

    override suspend fun setProactiveEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.PROACTIVE_ENABLED] = enabled }
    }

    override suspend fun setProactiveQuietHours(startHour: Int, endHour: Int) {
        store.edit {
            it[SettingsKeys.PROACTIVE_QUIET_START_HOUR] = startHour.coerceIn(0, 23)
            it[SettingsKeys.PROACTIVE_QUIET_END_HOUR] = endHour.coerceIn(0, 23)
        }
    }

    override suspend fun setEncryptedStorageEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.ENCRYPTED_STORAGE_ENABLED] = enabled }
    }

    override suspend fun setWakeWordEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.WAKE_WORD_ENABLED] = enabled }
    }

    override suspend fun setWakeWordPhrase(phrase: String) {
        store.edit { it[SettingsKeys.WAKE_WORD_PHRASE] = phrase.trim() }
    }

    override suspend fun setVoiceIdEnrolled(enrolled: Boolean) {
        store.edit { it[SettingsKeys.VOICE_ID_ENROLLED] = enrolled }
    }

    override suspend fun setOnDeviceSttEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.ON_DEVICE_STT_ENABLED] = enabled }
    }

    override suspend fun setOnDeviceTtsEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.ON_DEVICE_TTS_ENABLED] = enabled }
    }

    override suspend fun setBargeInEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.BARGE_IN_ENABLED] = enabled }
    }

    override suspend fun setAccessibilityServiceEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.ACCESSIBILITY_SERVICE_ENABLED] = enabled }
    }

    override suspend fun setScreenSharingEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.SCREEN_SHARING_ENABLED] = enabled }
    }

    override suspend fun setDefaultAssistantRegistered(registered: Boolean) {
        store.edit { it[SettingsKeys.DEFAULT_ASSISTANT_REGISTERED] = registered }
    }

    override suspend fun setLockScreenAnswers(enabled: Boolean) {
        store.edit { it[SettingsKeys.LOCK_SCREEN_ANSWERS] = enabled }
    }

    override suspend fun setShareTargetEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.SHARE_TARGET_ENABLED] = enabled }
    }

    override suspend fun setDocumentQaEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.DOCUMENT_QA_ENABLED] = enabled }
    }

    override suspend fun setConversationPinning(enabled: Boolean) {
        store.edit { it[SettingsKeys.CONVERSATION_PINNING] = enabled }
    }

    override suspend fun setMultilingualTranslation(enabled: Boolean) {
        store.edit { it[SettingsKeys.MULTILINGUAL_TRANSLATION] = enabled }
    }

    override suspend fun setBackupEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.BACKUP_ENABLED] = enabled }
    }

    // Imported from old project: UX settings
    override suspend fun setSendOnEnter(enabled: Boolean) {
        store.edit { it[SettingsKeys.SEND_ON_ENTER] = enabled }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        store.edit { it[SettingsKeys.DYNAMIC_COLOR] = enabled }
    }

    override suspend fun setOnboarded(onboarded: Boolean) {
        store.edit { it[SettingsKeys.ONBOARDED] = onboarded }
    }

    // v3.1 Jarvis-inspired features
    override suspend fun setContinuousListeningEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.CONTINUOUS_LISTENING_ENABLED] = enabled }
    }

    override suspend fun setAirGesturesEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.AIR_GESTURES_ENABLED] = enabled }
    }

    override suspend fun setCodeBlackEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.CODE_BLACK_ENABLED] = enabled }
    }

    override suspend fun setPolyglotTranslationEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.POLYGLOT_TRANSLATION_ENABLED] = enabled }
    }

    override suspend fun setMultiTaskDecouplerEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.MULTI_TASK_DECOUPLER_ENABLED] = enabled }
    }

    override suspend fun setAirspaceRadarEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.AIRSPACE_RADAR_ENABLED] = enabled }
    }

    override suspend fun setNetworkAuditEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.NETWORK_AUDIT_ENABLED] = enabled }
    }

    override suspend fun setSentryModeEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.SENTRY_MODE_ENABLED] = enabled }
    }

    override suspend fun setNotificationTriageEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.NOTIFICATION_TRIAGE_ENABLED] = enabled }
    }

    override suspend fun setMacroRecorderEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.MACRO_RECORDER_ENABLED] = enabled }
    }

    override suspend fun setProactiveVoicePromptsEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.PROACTIVE_VOICE_PROMPTS_ENABLED] = enabled }
    }

    override suspend fun setFileManagerEnabled(enabled: Boolean) {
        store.edit { it[SettingsKeys.FILE_MANAGER_ENABLED] = enabled }
    }

    override suspend fun setSystemDiagnosticsVoice(enabled: Boolean) {
        store.edit { it[SettingsKeys.SYSTEM_DIAGNOSTICS_VOICE] = enabled }
    }

    override suspend fun setTelegramBotToken(token: String) {
        store.edit { it[SettingsKeys.TELEGRAM_BOT_TOKEN] = token }
    }

    override suspend fun setTelegramChatId(chatId: String) {
        store.edit { it[SettingsKeys.TELEGRAM_CHAT_ID] = chatId }
    }

    // v3.0 Universal Provider Gateway — provider config JSON lives in DataStore.
    override suspend fun setProviderConfigs(configs: List<String>) {
        store.edit { it[SettingsKeys.PROVIDER_CONFIGS_JSON] = configs.joinToString("\n") }
    }

    override suspend fun setEnabledProviderIds(ids: List<String>) {
        store.edit { it[SettingsKeys.ENABLED_PROVIDER_IDS] = ids.joinToString(",") }
    }

    override suspend fun reset() {
        store.edit { it.clear() }
    }

    /**
     * Accepts "192.168.1.10", "192.168.1.10:11434", "http://host:11434/" and
     * returns "http://host:11434". Rejects anything with a path, query, user
     * info or a non-http scheme so the API class can append paths safely.
     */
    override fun normaliseServerUrl(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
        val uri = runCatching { URI(s) }.getOrNull() ?: return null
        if (uri.scheme != "http" && uri.scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        if (uri.userInfo != null) return null
        if (!uri.path.isNullOrEmpty() && uri.path != "/") return null
        if (uri.query != null || uri.fragment != null) return null
        val port = if (uri.port == -1) DEFAULT_PORT else uri.port
        if (port !in 1..65535) return null
        return "${uri.scheme}://${uri.host}:$port"
    }

    private fun Preferences.toSettings(): UltronSettings {
        val defaults = UltronSettings()
        return UltronSettings(
            ollamaBaseUrl = this[SettingsKeys.OLLAMA_BASE_URL] ?: BuildConfig.DEFAULT_OLLAMA_BASE_URL,
            selectedModelId = this[SettingsKeys.SELECTED_MODEL],
            automaticModelSelection = this[SettingsKeys.AUTOMATIC_MODEL_SELECTION] ?: true,
            generation = GenerationSettings(
                temperature = this[SettingsKeys.TEMPERATURE] ?: 0.7f,
                topP = this[SettingsKeys.TOP_P] ?: 0.9f,
                contextTokens = this[SettingsKeys.CONTEXT_TOKENS] ?: 8192,
                maxOutputTokens = this[SettingsKeys.MAX_OUTPUT_TOKENS] ?: 2048,
                repeatPenalty = this[SettingsKeys.REPEAT_PENALTY] ?: 1.1f,
                systemPrompt = this[SettingsKeys.SYSTEM_PROMPT] ?: GenerationSettings.DEFAULT_SYSTEM_PROMPT,
                keepAliveMinutes = this[SettingsKeys.KEEP_ALIVE_MINUTES] ?: 5,
                fastMode = this[SettingsKeys.FAST_MODE] ?: true
            ),
            speakReplies = this[SettingsKeys.SPEAK_REPLIES] ?: false,
            speechLanguageTag = this[SettingsKeys.SPEECH_LANGUAGE] ?: defaults.speechLanguageTag,
            fetchAllowlist = this[SettingsKeys.FETCH_ALLOWLIST]
                ?.split('\n')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList(),
            maxModelCalls = this[SettingsKeys.MAX_MODEL_CALLS] ?: defaults.maxModelCalls,
            maxToolCalls = this[SettingsKeys.MAX_TOOL_CALLS] ?: defaults.maxToolCalls,
            maxRunMinutes = this[SettingsKeys.MAX_RUN_MINUTES] ?: defaults.maxRunMinutes,
            maxTokens = this[SettingsKeys.MAX_TOKENS] ?: defaults.maxTokens,
            keepCrashLogs = this[SettingsKeys.KEEP_CRASH_LOGS] ?: true,
            darkMode = this[SettingsKeys.DARK_MODE]
                ?.let { runCatching { DarkModePreference.valueOf(it) }.getOrNull() }
                ?: DarkModePreference.LIGHT,
            allowCloudFallbackForLocal = this[SettingsKeys.ALLOW_CLOUD_FALLBACK_FOR_LOCAL] ?: false,
            voiceStreamingTts = this[SettingsKeys.VOICE_STREAMING_TTS] ?: true,
            allowVoiceFallback = this[SettingsKeys.ALLOW_VOICE_FALLBACK] ?: true,
            allowHedgedRequests = this[SettingsKeys.ALLOW_HEDGED_REQUESTS] ?: false,
            continuousVoiceMode = this[SettingsKeys.CONTINUOUS_VOICE_MODE] ?: false,
            voiceFirstTokenTimeoutMs = this[SettingsKeys.VOICE_FIRST_TOKEN_TIMEOUT_MS]
                ?: UltronSettings.DEFAULT_VOICE_FIRST_TOKEN_TIMEOUT_MS,
            preferredCloudOrder = this[SettingsKeys.PREFERRED_CLOUD_ORDER]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.takeIf { it.isNotEmpty() }
                ?: UltronSettings.DEFAULT_CLOUD_ORDER,
            proactiveEnabled = this[SettingsKeys.PROACTIVE_ENABLED] ?: false,
            proactiveQuietStartHour = (this[SettingsKeys.PROACTIVE_QUIET_START_HOUR] ?: 22).coerceIn(0, 23),
            proactiveQuietEndHour = (this[SettingsKeys.PROACTIVE_QUIET_END_HOUR] ?: 7).coerceIn(0, 23),
            encryptedStorageEnabled = this[SettingsKeys.ENCRYPTED_STORAGE_ENABLED] ?: true,
            wakeWordEnabled = this[SettingsKeys.WAKE_WORD_ENABLED] ?: false,
            wakeWordPhrase = this[SettingsKeys.WAKE_WORD_PHRASE] ?: "Hey Ultron",
            voiceIdEnrolled = this[SettingsKeys.VOICE_ID_ENROLLED] ?: false,
            onDeviceSttEnabled = this[SettingsKeys.ON_DEVICE_STT_ENABLED] ?: true,
            onDeviceTtsEnabled = this[SettingsKeys.ON_DEVICE_TTS_ENABLED] ?: true,
            bargeInEnabled = this[SettingsKeys.BARGE_IN_ENABLED] ?: false,
            accessibilityServiceEnabled = this[SettingsKeys.ACCESSIBILITY_SERVICE_ENABLED] ?: false,
            screenSharingEnabled = this[SettingsKeys.SCREEN_SHARING_ENABLED] ?: false,
            defaultAssistantRegistered = this[SettingsKeys.DEFAULT_ASSISTANT_REGISTERED] ?: false,
            lockScreenAnswers = this[SettingsKeys.LOCK_SCREEN_ANSWERS] ?: false,
            shareTargetEnabled = this[SettingsKeys.SHARE_TARGET_ENABLED] ?: false,
            documentQaEnabled = this[SettingsKeys.DOCUMENT_QA_ENABLED] ?: false,
            conversationPinning = this[SettingsKeys.CONVERSATION_PINNING] ?: false,
            multilingualTranslation = this[SettingsKeys.MULTILINGUAL_TRANSLATION] ?: false,
            backupEnabled = this[SettingsKeys.BACKUP_ENABLED] ?: false,
            sendOnEnter = this[SettingsKeys.SEND_ON_ENTER] ?: false,
            dynamicColor = this[SettingsKeys.DYNAMIC_COLOR] ?: true,
            onboarded = this[SettingsKeys.ONBOARDED] ?: false,

            // v3.1 Jarvis-inspired features
            continuousListeningEnabled = this[SettingsKeys.CONTINUOUS_LISTENING_ENABLED] ?: false,
            airGesturesEnabled = this[SettingsKeys.AIR_GESTURES_ENABLED] ?: false,
            codeBlackEnabled = this[SettingsKeys.CODE_BLACK_ENABLED] ?: false,
            polyglotTranslationEnabled = this[SettingsKeys.POLYGLOT_TRANSLATION_ENABLED] ?: false,
            multiTaskDecouplerEnabled = this[SettingsKeys.MULTI_TASK_DECOUPLER_ENABLED] ?: false,
            airspaceRadarEnabled = this[SettingsKeys.AIRSPACE_RADAR_ENABLED] ?: false,
            networkAuditEnabled = this[SettingsKeys.NETWORK_AUDIT_ENABLED] ?: false,
            sentryModeEnabled = this[SettingsKeys.SENTRY_MODE_ENABLED] ?: false,
            notificationTriageEnabled = this[SettingsKeys.NOTIFICATION_TRIAGE_ENABLED] ?: false,
            macroRecorderEnabled = this[SettingsKeys.MACRO_RECORDER_ENABLED] ?: false,
            proactiveVoicePromptsEnabled = this[SettingsKeys.PROACTIVE_VOICE_PROMPTS_ENABLED] ?: false,
            fileManagerEnabled = this[SettingsKeys.FILE_MANAGER_ENABLED] ?: false,
            systemDiagnosticsVoice = this[SettingsKeys.SYSTEM_DIAGNOSTICS_VOICE] ?: false,
            telegramBotToken = this[SettingsKeys.TELEGRAM_BOT_TOKEN] ?: "",
            telegramChatId = this[SettingsKeys.TELEGRAM_CHAT_ID] ?: "",

            // v3.0 Universal Provider Gateway
            providerConfigsJson = this[SettingsKeys.PROVIDER_CONFIGS_JSON] ?: "",
            enabledProviderIds = this[SettingsKeys.ENABLED_PROVIDER_IDS] ?: ""
        )
    }

    companion object {
        const val DEFAULT_PORT = 11434
    }
}
