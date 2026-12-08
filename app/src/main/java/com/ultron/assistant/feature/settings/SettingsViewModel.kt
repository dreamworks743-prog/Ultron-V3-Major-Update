package com.ultron.assistant.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.settings.ApiKeys
import com.ultron.assistant.core.settings.DarkModePreference
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.core.settings.UltronSettings
import com.ultron.assistant.data.export.DataExporter
import com.ultron.assistant.data.export.LocalDataDeleter
import com.ultron.assistant.data.proactive.ProactiveScheduler
import com.ultron.assistant.data.provider.CompositeModelAdapter
import com.ultron.assistant.data.termux.OllamaSetup
import com.ultron.assistant.data.termux.SetupState
import com.ultron.assistant.data.termux.TermuxBridge
import com.ultron.assistant.domain.health.ConnectionStateHolder
import com.ultron.assistant.domain.health.ServerStatus
import com.ultron.assistant.domain.repository.ModelRepository
import com.ultron.assistant.domain.repository.UserMemory
import com.ultron.assistant.domain.repository.UserMemoryRepository
import com.ultron.assistant.domain.security.CodeBlackActivity
import com.ultron.assistant.domain.settings.SettingsValidator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: UltronSettings = UltronSettings(),
    val newHost: String = "",
    val error: String? = null,
    val message: String? = null,
    val deleting: Boolean = false,
    val exporting: Boolean = false,
    val keys: ApiKeys = ApiKeys(),
    val keyStorageError: String? = null,
    val connection: ServerStatus = ServerStatus.Unknown,
    val setup: SetupProgress = SetupProgress(),
    val termuxInstalled: Boolean = false,
    val termuxPermissionGranted: Boolean = false,
    val memories: List<UserMemory> = emptyList(),
    /** Model tag typed or picked in the "pull & connect" selector. */
    val pullModelInput: String = "",
    val customBaseUrl: String = ""
)

data class SetupProgress(
    val running: Boolean = false,
    val text: String? = null,
    val fraction: Float? = null,
    val failed: Boolean = false
)

sealed interface SettingsAction {
    data class SetBaseUrl(val value: String) : SettingsAction
    data class SetAutomaticModelSelection(val enabled: Boolean) : SettingsAction
    data class SetSpeakReplies(val enabled: Boolean) : SettingsAction
    data class SetSpeechLanguage(val value: String) : SettingsAction
    data class SetNewHost(val value: String) : SettingsAction
    data object AddHost : SettingsAction
    data class RemoveHost(val host: String) : SettingsAction
    data class SaveBudgets(
        val modelCalls: Int,
        val toolCalls: Int,
        val minutes: Int,
        val tokens: Int
    ) : SettingsAction
    data class ExportTo(val uri: Uri) : SettingsAction
    data object DeleteAllData : SettingsAction
    data class SetGeminiKey(val value: String) : SettingsAction
    data class SetNvidiaKey(val value: String) : SettingsAction
    data class SetGroqKey(val value: String) : SettingsAction
    data class SetCerebrasKey(val value: String) : SettingsAction
    data class SetOllamaCloudKey(val value: String) : SettingsAction
    data class SetOpenRouterKey(val value: String) : SettingsAction
    data class SetOpenaiKey(val value: String) : SettingsAction
    data class SetAnthropicKey(val value: String) : SettingsAction
    data class SetDarkMode(val mode: DarkModePreference) : SettingsAction
    data class SetFastMode(val enabled: Boolean) : SettingsAction
    data class SetPullModelInput(val value: String) : SettingsAction
    data class SetAllowCloudFallbackForLocal(val enabled: Boolean) : SettingsAction
    data class SetVoiceStreamingTts(val enabled: Boolean) : SettingsAction
    data class SetAllowVoiceFallback(val enabled: Boolean) : SettingsAction
    data class SetAllowHedgedRequests(val enabled: Boolean) : SettingsAction
    data class SetContinuousVoiceMode(val enabled: Boolean) : SettingsAction
    data class SetProactiveEnabled(val enabled: Boolean) : SettingsAction
    // v2.2 encrypted storage
    data class SetEncryptedStorageEnabled(val enabled: Boolean) : SettingsAction
    // v2.3 wake word & voice ID
    data class SetWakeWordEnabled(val enabled: Boolean) : SettingsAction
    data class SetWakeWordPhrase(val phrase: String) : SettingsAction
    data class SetVoiceIdEnrolled(val enrolled: Boolean) : SettingsAction
    data class SetOnDeviceSttEnabled(val enabled: Boolean) : SettingsAction
    data class SetOnDeviceTtsEnabled(val enabled: Boolean) : SettingsAction
    data class SetBargeInEnabled(val enabled: Boolean) : SettingsAction
    // v2.4 accessibility
    data class SetAccessibilityServiceEnabled(val enabled: Boolean) : SettingsAction
    data class SetScreenSharingEnabled(val enabled: Boolean) : SettingsAction
    // v2.5 system integration
    data class SetDefaultAssistantRegistered(val registered: Boolean) : SettingsAction
    data class SetLockScreenAnswers(val enabled: Boolean) : SettingsAction
    data class SetShareTargetEnabled(val enabled: Boolean) : SettingsAction
    // v3.0 documents, pinning, multilingual, backup
    data class SetDocumentQaEnabled(val enabled: Boolean) : SettingsAction
    data class SetConversationPinning(val enabled: Boolean) : SettingsAction
    data class SetMultilingualTranslation(val enabled: Boolean) : SettingsAction
    data class SetBackupEnabled(val enabled: Boolean) : SettingsAction
    // Imported from old project: UX settings
    data class SetSendOnEnter(val enabled: Boolean) : SettingsAction
    data class SetDynamicColor(val enabled: Boolean) : SettingsAction
    data class SetOnboarded(val onboarded: Boolean) : SettingsAction
    // v3.1 Jarvis-inspired features
    data class SetContinuousListeningEnabled(val enabled: Boolean) : SettingsAction
    data class SetAirGesturesEnabled(val enabled: Boolean) : SettingsAction
    data class SetCodeBlackEnabled(val enabled: Boolean) : SettingsAction
    data class SetPolyglotTranslationEnabled(val enabled: Boolean) : SettingsAction
    data class SetMultiTaskDecouplerEnabled(val enabled: Boolean) : SettingsAction
    data class SetAirspaceRadarEnabled(val enabled: Boolean) : SettingsAction
    data class SetNetworkAuditEnabled(val enabled: Boolean) : SettingsAction
    data class SetSentryModeEnabled(val enabled: Boolean) : SettingsAction
    data class SetNotificationTriageEnabled(val enabled: Boolean) : SettingsAction
    data class SetMacroRecorderEnabled(val enabled: Boolean) : SettingsAction
    data class SetProactiveVoicePromptsEnabled(val enabled: Boolean) : SettingsAction
    data class SetFileManagerEnabled(val enabled: Boolean) : SettingsAction
    data class SetSystemDiagnosticsVoice(val enabled: Boolean) : SettingsAction
    data class SetTelegramBotToken(val token: String) : SettingsAction
    data class SetTelegramChatId(val chatId: String) : SettingsAction
    data class SetOpencodeKey(val value: String) : SettingsAction
    data class SetCustomKey(val value: String) : SettingsAction
    data class SetCustomBaseUrl(val value: String) : SettingsAction
    data object StartTelegramRelay : SettingsAction
    data object StopTelegramRelay : SettingsAction
    data class ForgetMemory(val id: String) : SettingsAction
    data object TestConnection : SettingsAction
    data object RunOllamaSetup : SettingsAction
    /** Pulls [model] (a `:cloud` tag or local tag) and binds it to Ultron. */
    data class RunOllamaSetupFor(val model: String) : SettingsAction
    data object CancelOllamaSetup : SettingsAction
    data object OpenAntigemTermux : SettingsAction
    data object RefreshTermuxState : SettingsAction
    data object ClearMessage : SettingsAction
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: SettingsRepository,
    private val validator: SettingsValidator,
    private val exporter: DataExporter,
    private val deleter: LocalDataDeleter,
    private val secrets: SecretStore,
    private val connection: ConnectionStateHolder,
    private val models: ModelRepository,
    private val composite: CompositeModelAdapter,
    private val setup: OllamaSetup,
    private val termux: TermuxBridge,
    private val userMemories: UserMemoryRepository,
    private val proactiveScheduler: ProactiveScheduler,
    private val telegramRelay: com.ultron.assistant.service.TelegramRelayController,
    private val customProvider: com.ultron.assistant.data.provider.CustomProviderStore
) : ViewModel() {

    /** Everything that is not a repository flow, in one value so combine stays type-safe. */
    private data class Local(
        val newHost: String = "",
        val error: String? = null,
        val message: String? = null,
        val deleting: Boolean = false,
        val exporting: Boolean = false,
        val setup: SetupProgress = SetupProgress(),
        val termuxInstalled: Boolean = false,
        val termuxPermissionGranted: Boolean = false,
        val pullModelInput: String = "",
        val customBaseUrl: String = ""
    )

    private val local = MutableStateFlow(
        Local(
            termuxInstalled = termux.installed(),
            termuxPermissionGranted = termux.canRunDirect(),
            customBaseUrl = customProvider.baseUrl.value
        )
    )
    private var setupJob: Job? = null

    val state: StateFlow<SettingsUiState> = combine(
        repository.settings,
        secrets.keys,
        connection.status,
        local,
        userMemories.observeAll()
    ) { settings, keys, status, l, memoryList ->
        SettingsUiState(
            settings = settings,
            newHost = l.newHost,
            error = l.error,
            message = l.message,
            deleting = l.deleting,
            exporting = l.exporting,
            keys = keys,
            keyStorageError = secrets.storageError,
            connection = status,
            setup = l.setup,
            termuxInstalled = l.termuxInstalled,
            termuxPermissionGranted = l.termuxPermissionGranted,
            memories = memoryList,
            pullModelInput = l.pullModelInput,
            customBaseUrl = customProvider.baseUrl.value
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SettingsUiState()
    )

    fun onAction(action: SettingsAction) {
        when (action) {
            is SettingsAction.SetBaseUrl -> saveBaseUrl(action.value)
            is SettingsAction.SetAutomaticModelSelection ->
                launch { repository.setAutomaticModelSelection(action.enabled) }
            is SettingsAction.SetSpeakReplies ->
                launch { repository.setSpeakReplies(action.enabled) }
            is SettingsAction.SetSpeechLanguage ->
                launch { repository.setSpeechLanguageTag(action.value.trim()) }
            is SettingsAction.SetNewHost -> local.update { it.copy(newHost = action.value) }
            SettingsAction.AddHost -> addHost()
            is SettingsAction.RemoveHost -> removeHost(action.host)
            is SettingsAction.SaveBudgets -> saveBudgets(action)
            is SettingsAction.ExportTo -> export(action.uri)
            SettingsAction.DeleteAllData -> deleteAll()
            SettingsAction.ClearMessage -> local.update { it.copy(error = null, message = null) }
            is SettingsAction.SetGeminiKey -> saveAndVerifyCloudKey("gemini", "Gemini", action.value) { secrets.setGeminiKey(it) }
            is SettingsAction.SetNvidiaKey -> saveAndVerifyCloudKey("nvidia", "NVIDIA", action.value) { secrets.setNvidiaKey(it) }
            is SettingsAction.SetGroqKey -> saveAndVerifyCloudKey("groq", "Groq", action.value) { secrets.setGroqKey(it) }
            is SettingsAction.SetCerebrasKey -> saveAndVerifyCloudKey("cerebras", "Cerebras", action.value) { secrets.setCerebrasKey(it) }
            is SettingsAction.SetOllamaCloudKey -> saveAndVerifyCloudKey("ollama_cloud", "Ollama Cloud", action.value) { secrets.setOllamaCloudKey(it) }
            is SettingsAction.SetOpenRouterKey -> saveAndVerifyCloudKey("openrouter", "OpenRouter", action.value) { secrets.setOpenRouterKey(it) }
            is SettingsAction.SetOpenaiKey -> saveAndVerifyCloudKey("openai", "OpenAI", action.value) { secrets.setOpenaiKey(it) }
            is SettingsAction.SetAnthropicKey -> saveAndVerifyCloudKey("anthropic", "Anthropic", action.value) { secrets.setAnthropicKey(it) }
            is SettingsAction.SetOpencodeKey -> saveAndVerifyCloudKey("opencode", "OpenCode Zen", action.value) { secrets.setOpencodeKey(it) }
            is SettingsAction.SetCustomKey -> saveAndVerifyCloudKey("custom", "Custom endpoint", action.value) { secrets.setCustomKey(it) }
            is SettingsAction.SetCustomBaseUrl -> {
                customProvider.setBaseUrl(action.value)
                local.update { it.copy(customBaseUrl = action.value, message = "Custom base URL saved") }
            }
            is SettingsAction.SetDarkMode -> launch { repository.setDarkMode(action.mode) }
            is SettingsAction.SetFastMode -> launch { repository.setFastMode(action.enabled) }
            is SettingsAction.SetPullModelInput -> local.update { it.copy(pullModelInput = action.value) }
            is SettingsAction.SetAllowCloudFallbackForLocal ->
                launch { repository.setAllowCloudFallbackForLocal(action.enabled) }
            is SettingsAction.SetVoiceStreamingTts ->
                launch { repository.setVoiceStreamingTts(action.enabled) }
            is SettingsAction.SetAllowVoiceFallback ->
                launch { repository.setAllowVoiceFallback(action.enabled) }
            is SettingsAction.SetAllowHedgedRequests ->
                launch { repository.setAllowHedgedRequests(action.enabled) }
            is SettingsAction.SetContinuousVoiceMode ->
                launch { repository.setContinuousVoiceMode(action.enabled) }
            is SettingsAction.SetProactiveEnabled ->
                launch {
                    repository.setProactiveEnabled(action.enabled)
                    proactiveScheduler.syncWithSettings()
                }
            is SettingsAction.SetEncryptedStorageEnabled ->
                launch { repository.setEncryptedStorageEnabled(action.enabled) }
            is SettingsAction.SetWakeWordEnabled ->
                launch { repository.setWakeWordEnabled(action.enabled) }
            is SettingsAction.SetWakeWordPhrase ->
                launch { repository.setWakeWordPhrase(action.phrase) }
            is SettingsAction.SetVoiceIdEnrolled ->
                launch { repository.setVoiceIdEnrolled(action.enrolled) }
            is SettingsAction.SetOnDeviceSttEnabled ->
                launch { repository.setOnDeviceSttEnabled(action.enabled) }
            is SettingsAction.SetOnDeviceTtsEnabled ->
                launch { repository.setOnDeviceTtsEnabled(action.enabled) }
            is SettingsAction.SetBargeInEnabled ->
                launch { repository.setBargeInEnabled(action.enabled) }
            is SettingsAction.SetAccessibilityServiceEnabled ->
                launch { repository.setAccessibilityServiceEnabled(action.enabled) }
            is SettingsAction.SetScreenSharingEnabled ->
                launch { repository.setScreenSharingEnabled(action.enabled) }
            is SettingsAction.SetDefaultAssistantRegistered ->
                launch { repository.setDefaultAssistantRegistered(action.registered) }
            is SettingsAction.SetLockScreenAnswers ->
                launch { repository.setLockScreenAnswers(action.enabled) }
            is SettingsAction.SetShareTargetEnabled ->
                launch { repository.setShareTargetEnabled(action.enabled) }
            is SettingsAction.SetDocumentQaEnabled ->
                launch { repository.setDocumentQaEnabled(action.enabled) }
            is SettingsAction.SetConversationPinning ->
                launch { repository.setConversationPinning(action.enabled) }
            is SettingsAction.SetMultilingualTranslation ->
                launch { repository.setMultilingualTranslation(action.enabled) }
            is SettingsAction.SetBackupEnabled ->
                launch { repository.setBackupEnabled(action.enabled) }
            is SettingsAction.SetSendOnEnter ->
                launch { repository.setSendOnEnter(action.enabled) }
            is SettingsAction.SetDynamicColor ->
                launch { repository.setDynamicColor(action.enabled) }
            is SettingsAction.SetOnboarded ->
                launch { repository.setOnboarded(action.onboarded) }
            is SettingsAction.SetContinuousListeningEnabled ->
                launch { repository.setContinuousListeningEnabled(action.enabled) }
            is SettingsAction.SetAirGesturesEnabled ->
                launch { repository.setAirGesturesEnabled(action.enabled) }
            is SettingsAction.SetCodeBlackEnabled ->
                launch { repository.setCodeBlackEnabled(action.enabled) }
            is SettingsAction.SetPolyglotTranslationEnabled ->
                launch { repository.setPolyglotTranslationEnabled(action.enabled) }
            is SettingsAction.SetMultiTaskDecouplerEnabled ->
                launch { repository.setMultiTaskDecouplerEnabled(action.enabled) }
            is SettingsAction.SetAirspaceRadarEnabled ->
                launch { repository.setAirspaceRadarEnabled(action.enabled) }
            is SettingsAction.SetNetworkAuditEnabled ->
                launch { repository.setNetworkAuditEnabled(action.enabled) }
            is SettingsAction.SetSentryModeEnabled ->
                launch { repository.setSentryModeEnabled(action.enabled) }
            is SettingsAction.SetNotificationTriageEnabled ->
                launch { repository.setNotificationTriageEnabled(action.enabled) }
            is SettingsAction.SetMacroRecorderEnabled ->
                launch { repository.setMacroRecorderEnabled(action.enabled) }
            is SettingsAction.SetProactiveVoicePromptsEnabled ->
                launch { repository.setProactiveVoicePromptsEnabled(action.enabled) }
            is SettingsAction.SetFileManagerEnabled ->
                launch { repository.setFileManagerEnabled(action.enabled) }
            is SettingsAction.SetSystemDiagnosticsVoice ->
                launch { repository.setSystemDiagnosticsVoice(action.enabled) }
            is SettingsAction.SetTelegramBotToken ->
                launch { repository.setTelegramBotToken(action.token) }
            is SettingsAction.SetTelegramChatId ->
                launch { repository.setTelegramChatId(action.chatId) }
            SettingsAction.StartTelegramRelay -> {
                telegramRelay.start()
                local.update { it.copy(message = "Telegram relay starting…") }
            }
            SettingsAction.StopTelegramRelay -> {
                telegramRelay.stop()
                local.update { it.copy(message = "Telegram relay stopped") }
            }
            is SettingsAction.ForgetMemory ->
                launch { userMemories.forgetById(action.id) }
            SettingsAction.TestConnection -> connection.refreshAsync(force = true)
            SettingsAction.RunOllamaSetup -> runSetup()
            is SettingsAction.RunOllamaSetupFor -> runSetup(action.model)
            SettingsAction.CancelOllamaSetup -> {
                setupJob?.cancel()
                local.update { it.copy(setup = SetupProgress(text = "Setup cancelled.", failed = true)) }
            }
            SettingsAction.OpenAntigemTermux -> {
                if (!termux.openTerminal()) {
                    local.update { it.copy(error = "Could not open AntiGem Termux (ai.antigem).") }
                }
            }
            SettingsAction.RefreshTermuxState -> local.update {
                it.copy(termuxInstalled = termux.installed(), termuxPermissionGranted = termux.canRunDirect())
            }
        }
    }

    /** Launches the Code Black deceptive lockout activity (opt-in, user-initiated only). */
    fun launchCodeBlack() {
        val intent = Intent(context, CodeBlackActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun saveBaseUrl(value: String) {
        val validation = validator.ollamaBaseUrl(value)
        if (validation != null) {
            local.update { it.copy(error = validation) }
            return
        }
        launch {
            repository.setOllamaBaseUrl(value.trim().removeSuffix("/"))
            local.update { it.copy(message = "Ollama address saved.") }
            connection.refreshAsync(force = true)
        }
    }

    private fun addHost() {
        val host = local.value.newHost.trim().lowercase().removeSuffix(".")
        val validation = validator.allowlistHost(host)
        if (validation != null) {
            local.update { it.copy(error = validation) }
            return
        }

        launch {
            val current = repository.current().fetchAllowlist
            repository.setFetchAllowlist(
                (current + host).distinct().sorted()
            )
            local.update { it.copy(newHost = "") }
        }
    }

    private fun removeHost(host: String) {
        launch {
            repository.setFetchAllowlist(
                repository.current().fetchAllowlist - host
            )
        }
    }

    private fun saveBudgets(action: SettingsAction.SaveBudgets) {
        val validation = validator.budgets(
            action.modelCalls,
            action.toolCalls,
            action.minutes,
            action.tokens
        )
        if (validation != null) {
            local.update { it.copy(error = validation) }
            return
        }

        launch {
            repository.setBudgets(
                action.modelCalls,
                action.toolCalls,
                action.minutes,
                action.tokens
            )
            local.update { it.copy(message = "Run limits saved.") }
        }
    }

    private fun export(uri: Uri) {
        launch {
            local.update { it.copy(exporting = true) }
            when (val result = exporter.export(uri)) {
                is DataExporter.Result.Success ->
                    local.update { it.copy(message = "Ultron data exported.") }
                is DataExporter.Result.Failure ->
                    local.update { it.copy(error = result.message) }
            }
            local.update { it.copy(exporting = false) }
        }
    }

    private fun deleteAll() {
        launch {
            local.update { it.copy(deleting = true) }
            runCatching { deleter.deleteAll() }
                .onSuccess { local.update { it.copy(message = "All local Ultron data was deleted.") } }
                .onFailure { failure ->
                    local.update { it.copy(error = failure.message ?: "Local data could not be deleted.") }
                }
            local.update { it.copy(deleting = false) }
        }
    }

    /** Validates an API key against its live cloud endpoint before persisting and refreshes models. */
    private fun saveAndVerifyCloudKey(
        providerId: String,
        providerLabel: String,
        rawValue: String,
        write: (String) -> Boolean
    ) {
        val clean = rawValue.trim()
        if (clean.isBlank()) return
        launch {
            local.update { it.copy(message = "Verifying $providerLabel key…") }
            when (val res = composite.validateCloudKey(providerId, clean)) {
                is UltronResult.Ok -> {
                    if (write(clean)) {
                        models.refresh()
                        local.update {
                            it.copy(
                                message = "$providerLabel verified: ${res.value.size} cloud model${if (res.value.size == 1) "" else "s"} ready (zero download)."
                            )
                        }
                    } else {
                        local.update {
                            it.copy(error = secrets.storageError ?: "Could not save encrypted $providerLabel key.")
                        }
                    }
                }
                is UltronResult.Err -> {
                    local.update { it.copy(error = res.error.message) }
                }
            }
        }
    }

    private fun runSetup(targetModel: String? = null) {
        if (local.value.setup.running) return
        setupJob = viewModelScope.launch {
            local.update { it.copy(setup = SetupProgress(running = true, text = "Starting...")) }
            try {
                setup.run(targetModel).collect { step ->
                    when (step) {
                        is SetupState.Step -> {
                            val display = listOfNotNull(step.title, step.detail).joinToString(" — ")
                            local.update { it.copy(setup = SetupProgress(true, display, step.fraction)) }
                        }
                        is SetupState.Done -> {
                            local.update {
                                it.copy(setup = SetupProgress(false, step.message))
                            }
                            connection.refreshAsync(force = true)
                            models.refresh()
                        }
                        is SetupState.Failed ->
                            local.update { it.copy(setup = SetupProgress(false, step.reason, failed = true)) }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                local.update {
                    it.copy(setup = SetupProgress(false, e.message ?: "Setup failed.", failed = true))
                }
            }
        }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch {
            local.update { it.copy(error = null) }
            block()
        }
    }
}
