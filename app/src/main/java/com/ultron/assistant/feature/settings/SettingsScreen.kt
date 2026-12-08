package com.ultron.assistant.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ultron.assistant.core.settings.DarkModePreference
import com.ultron.assistant.data.termux.OllamaSetup
import com.ultron.assistant.data.termux.TermuxBridge
import com.ultron.assistant.domain.health.ServerStatus
import com.ultron.assistant.feature.settings.SettingsViewModel

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpenMcp: () -> Unit = {},
    onOpenGallery: () -> Unit = {},
    onOpenCron: () -> Unit = {},
    onOpenLocalModels: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    SettingsScreen(
        state = viewModel.state.collectAsStateWithLifecycle().value,
        onBack = onBack,
        onAction = viewModel::onAction,
        onOpenMcp = onOpenMcp,
        onOpenGallery = onOpenGallery,
        onOpenCron = onOpenCron,
        onOpenLocalModels = onOpenLocalModels,
        viewModel = viewModel
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onAction: (SettingsAction) -> Unit,
    onOpenMcp: () -> Unit = {},
    onOpenGallery: () -> Unit = {},
    onOpenCron: () -> Unit = {},
    onOpenLocalModels: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(state.message, state.error) {
        (state.error ?: state.message)?.let {
            snackbar.showSnackbar(it)
            onAction(SettingsAction.ClearMessage)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) onAction(SettingsAction.ExportTo(uri)) }

    var urlDraft by remember(state.settings.ollamaBaseUrl) { mutableStateOf(state.settings.ollamaBaseUrl) }
    var groqDraft by remember { mutableStateOf("") }
    var cerebrasDraft by remember { mutableStateOf("") }
    var ollamaCloudDraft by remember { mutableStateOf("") }
    var openRouterDraft by remember { mutableStateOf("") }
    var geminiDraft by remember { mutableStateOf("") }
    var nvidiaDraft by remember { mutableStateOf("") }
    var openaiDraft by remember { mutableStateOf("") }
    var anthropicDraft by remember { mutableStateOf("") }
    var opencodeDraft by remember { mutableStateOf("") }
    var customKeyDraft by remember { mutableStateOf("") }
    var customBaseUrlDraft by remember { mutableStateOf(state.customBaseUrl) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {

            /* ---------- local Ollama ---------- */
            Section("Ollama (this phone or your own server)")
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = urlDraft,
                onValueChange = { urlDraft = it },
                label = { Text("Server address") },
                supportingText = { Text("On this phone: http://127.0.0.1:11434") },
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onAction(SettingsAction.SetBaseUrl(urlDraft)) }) { Text("Save") }
                OutlinedButton(onClick = { onAction(SettingsAction.TestConnection) }) { Text("Test") }
            }
            Text(state.connection.headline, style = MaterialTheme.typography.bodyMedium)
            state.connection.action?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

            HorizontalDivider()

            /* ---------- AntiGem local Ollama setup ---------- */
            Section("Local Ollama through AntiGem Termux")
            Text(
                "Ultron connects to Ollama running inside AntiGem Termux. If nothing is installed yet it pulls a model for you — " +
                    "zero-GB cloud tags (e.g. gpt-oss:120b-cloud) fetch only the manifest and run on Ollama Cloud, while local tags download weights on the phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            var showManualCommand by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    modifier = Modifier.weight(1f),
                    text = when {
                        state.connection is ServerStatus.Ready || state.connection is ServerStatus.NoModels ->
                            "LOCAL OLLAMA CONNECTED"
                        !state.termuxInstalled -> "AntiGem is not installed on this phone"
                        !state.termuxPermissionGranted -> "AntiGem installed (manual authorize or paste ready)"
                        else -> "AntiGem ready for one-tap local setup"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                TextButton(onClick = { onAction(SettingsAction.RefreshTermuxState) }) {
                    Text("Recheck")
                }
            }
            if (state.setup.running) {
                LinearProgressIndicator(
                    progress = { state.setup.fraction ?: 0f },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(state.setup.text.orEmpty(), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { onAction(SettingsAction.CancelOllamaSetup) }) { Text("Cancel") }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { onAction(SettingsAction.RunOllamaSetup) }) {
                        Text("Set up local Ollama")
                    }
                    OutlinedButton(
                        enabled = state.termuxInstalled,
                        onClick = { onAction(SettingsAction.OpenAntigemTermux) }
                    ) {
                        Text("Open AntiGem")
                    }
                }

                Text(
                    "Pull a specific model",
                    style = MaterialTheme.typography.titleSmall
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OllamaSetup.RECOMMENDED_FREE_MODELS.forEach { tag ->
                        FilterChip(
                            selected = state.pullModelInput == tag,
                            onClick = { onAction(SettingsAction.SetPullModelInput(tag)) },
                            label = { Text(tag) }
                        )
                    }
                }
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = state.pullModelInput,
                    onValueChange = { onAction(SettingsAction.SetPullModelInput(it)) },
                    label = { Text("Model tag (any :cloud or local tag)") },
                    singleLine = true
                )
                Button(
                    enabled = state.pullModelInput.isNotBlank(),
                    onClick = { onAction(SettingsAction.RunOllamaSetupFor(state.pullModelInput.trim())) }
                ) {
                    Text("Pull & connect")
                }
                Text(
                    "Cloud tags may need a one-time 'ollama signin' in AntiGem Terminal. " +
                        "If so, Ultron copies the command and opens the terminal for you.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                state.setup.text?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.setup.failed) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (state.termuxInstalled && !state.termuxPermissionGranted) {
                TextButton(onClick = { showManualCommand = !showManualCommand }) {
                    Text(if (showManualCommand) "Hide one-time AntiGem setup helper" else "Show one-time AntiGem setup helper")
                }
                if (showManualCommand) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "If background auto-start is blocked on your AntiGem version, copy this command and paste it once in AntiGem:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(onClick = {
                                clipboard.setText(AnnotatedString(TermuxBridge.ONE_TIME_COMMAND))
                                scope.launch { snackbar.showSnackbar("AntiGem setup command copied") }
                            }) {
                                Text("Copy command")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            /* ---------- cloud keys ---------- */
            Section("Cloud AI providers (Zero Download)")
            Text(
                "Models run directly on cloud infrastructure with zero local model-weight downloads. " +
                    "Keys are verified live and encrypted on this device via Android Keystore.",
                style = MaterialTheme.typography.bodySmall
            )
            state.keyStorageError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            KeyField(
                label = "Groq — Fast Open Models",
                endpointHint = "https://api.groq.com/openai/v1",
                saved = state.keys.hasGroq,
                draft = groqDraft,
                onDraft = { groqDraft = it }
            ) {
                onAction(SettingsAction.SetGroqKey(groqDraft)); groqDraft = ""
            }
            KeyField(
                label = "Cerebras — Fast Open Models",
                endpointHint = "https://api.cerebras.ai/v1",
                saved = state.keys.hasCerebras,
                draft = cerebrasDraft,
                onDraft = { cerebrasDraft = it }
            ) {
                onAction(SettingsAction.SetCerebrasKey(cerebrasDraft)); cerebrasDraft = ""
            }
            KeyField(
                label = "Ollama Cloud — Zero Download",
                endpointHint = "https://ollama.com/api",
                saved = state.keys.hasOllamaCloud,
                draft = ollamaCloudDraft,
                onDraft = { ollamaCloudDraft = it }
            ) {
                onAction(SettingsAction.SetOllamaCloudKey(ollamaCloudDraft)); ollamaCloudDraft = ""
            }
            KeyField(
                label = "OpenRouter — Free Models (Best-effort backup)",
                endpointHint = "https://openrouter.ai/api/v1 (openrouter/free & \$0 models only)",
                saved = state.keys.hasOpenRouter,
                draft = openRouterDraft,
                onDraft = { openRouterDraft = it }
            ) {
                onAction(SettingsAction.SetOpenRouterKey(openRouterDraft)); openRouterDraft = ""
            }
            KeyField(
                label = "Gemini API key",
                endpointHint = "Google Gemini REST SSE (supports vision)",
                saved = state.keys.hasGemini,
                draft = geminiDraft,
                onDraft = { geminiDraft = it }
            ) {
                onAction(SettingsAction.SetGeminiKey(geminiDraft)); geminiDraft = ""
            }
            KeyField(
                label = "NVIDIA API key",
                endpointHint = "https://integrate.api.nvidia.com/v1",
                saved = state.keys.hasNvidia,
                draft = nvidiaDraft,
                onDraft = { nvidiaDraft = it }
            ) {
                onAction(SettingsAction.SetNvidiaKey(nvidiaDraft)); nvidiaDraft = ""
            }
            KeyField(
                label = "OpenAI API key",
                endpointHint = "https://api.openai.com/v1",
                saved = state.keys.hasOpenai,
                draft = openaiDraft,
                onDraft = { openaiDraft = it }
            ) {
                onAction(SettingsAction.SetOpenaiKey(openaiDraft)); openaiDraft = ""
            }
            KeyField(
                label = "Anthropic (Claude) API key",
                endpointHint = "https://api.anthropic.com (Messages API, vision + tools)",
                saved = state.keys.hasAnthropic,
                draft = anthropicDraft,
                onDraft = { anthropicDraft = it }
            ) {
                onAction(SettingsAction.SetAnthropicKey(anthropicDraft)); anthropicDraft = ""
            }
            KeyField(
                label = "OpenCode Zen API key",
                endpointHint = "https://opencode.ai/zen/v1",
                saved = state.keys.hasOpencode,
                draft = opencodeDraft,
                onDraft = { opencodeDraft = it }
            ) {
                onAction(SettingsAction.SetOpencodeKey(opencodeDraft)); opencodeDraft = ""
            }
            OutlinedTextField(
                value = customBaseUrlDraft,
                onValueChange = { customBaseUrlDraft = it },
                label = { Text("Custom endpoint base URL") },
                placeholder = { Text("https://host/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = { onAction(SettingsAction.SetCustomBaseUrl(customBaseUrlDraft)) },
                enabled = customBaseUrlDraft.trim().startsWith("http")
            ) { Text("Save custom base URL") }
            KeyField(
                label = "Custom endpoint API key",
                endpointHint = "OpenAI-compatible chat/completions",
                saved = state.keys.hasCustom,
                draft = customKeyDraft,
                onDraft = { customKeyDraft = it }
            ) {
                onAction(SettingsAction.SetCustomKey(customKeyDraft)); customKeyDraft = ""
            }

            HorizontalDivider()

            /* ---------- appearance ---------- */
            Section("Appearance")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.settings.darkMode == DarkModePreference.LIGHT,
                    onClick = { onAction(SettingsAction.SetDarkMode(DarkModePreference.LIGHT)) },
                    label = { Text("Soft White") }
                )
                FilterChip(
                    selected = state.settings.darkMode == DarkModePreference.SYSTEM,
                    onClick = { onAction(SettingsAction.SetDarkMode(DarkModePreference.SYSTEM)) },
                    label = { Text("System") }
                )
                FilterChip(
                    selected = state.settings.darkMode == DarkModePreference.DARK,
                    onClick = { onAction(SettingsAction.SetDarkMode(DarkModePreference.DARK)) },
                    label = { Text("Warm Dark") }
                )
            }

            HorizontalDivider()

            /* ---------- behaviour ---------- */
            Section("Behaviour")
            SwitchRow(
                "Fast replies (minimal thinking delay)",
                state.settings.generation.fastMode
            ) { onAction(SettingsAction.SetFastMode(it)) }
            SwitchRow(
                "Choose the model automatically",
                state.settings.automaticModelSelection
            ) { onAction(SettingsAction.SetAutomaticModelSelection(it)) }
            SwitchRow(
                "Allow cloud fallback when a local model cannot handle a request",
                state.settings.allowCloudFallbackForLocal
            ) { onAction(SettingsAction.SetAllowCloudFallbackForLocal(it)) }
            SwitchRow("Read replies aloud", state.settings.speakReplies) {
                onAction(SettingsAction.SetSpeakReplies(it))
            }
            SwitchRow(
                "Real-time overlapped voice streaming (speaks phrases while generating)",
                state.settings.voiceStreamingTts
            ) { onAction(SettingsAction.SetVoiceStreamingTts(it)) }
            SwitchRow(
                "Automatic voice cloud fallback (switch provider if primary fails or stalls)",
                state.settings.allowVoiceFallback
            ) { onAction(SettingsAction.SetAllowVoiceFallback(it)) }
            SwitchRow(
                "Hedged voice requests (experimental — races backup provider; may use extra quota)",
                state.settings.allowHedgedRequests
            ) { onAction(SettingsAction.SetAllowHedgedRequests(it)) }
            SwitchRow(
                "Hands-free continuous voice loop (auto-listen after spoken reply)",
                state.settings.continuousVoiceMode
            ) { onAction(SettingsAction.SetContinuousVoiceMode(it)) }
            SwitchRow(
                "Proactive background reviews (battery-safe, quiet hours ${state.settings.proactiveQuietStartHour}:00–${state.settings.proactiveQuietEndHour}:00)",
                state.settings.proactiveEnabled
            ) { onAction(SettingsAction.SetProactiveEnabled(it)) }
            var language by remember(state.settings.speechLanguageTag) {
                mutableStateOf(state.settings.speechLanguageTag)
            }
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = language,
                onValueChange = { language = it },
                label = { Text("Speech language tag") },
                supportingText = { Text("For example en-US or hi-IN") },
                singleLine = true
            )
            OutlinedButton(onClick = { onAction(SettingsAction.SetSpeechLanguage(language)) }) { Text("Save language") }

            HorizontalDivider()

            /* ---------- personal memory ---------- */
            Section("Personal memory (Jarvis recall)")
            if (state.memories.isEmpty()) {
                Text(
                    "No saved memories yet. Say \"remember that ...\" or run /remember <fact>.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                state.memories.forEach { memory ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = memory.category.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = memory.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(onClick = { onAction(SettingsAction.ForgetMemory(memory.id)) }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Forget memory")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            /* ---------- tool allowlist ---------- */
            Section("Web fetch allowlist")
            Text(
                "The fetch tool contacts only these hosts, and only after you approve each call. Empty means nothing.",
                style = MaterialTheme.typography.bodySmall
            )
            state.settings.fetchAllowlist.forEach { host ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(host)
                    IconButton(onClick = { onAction(SettingsAction.RemoveHost(host)) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Remove $host")
                    }
                }
            }
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = state.newHost,
                onValueChange = { onAction(SettingsAction.SetNewHost(it)) },
                label = { Text("Add host, e.g. example.com") },
                singleLine = true
            )
            OutlinedButton(onClick = { onAction(SettingsAction.AddHost) }) { Text("Add host") }

            HorizontalDivider()

            /* ---------- budgets ---------- */
            Section("Run limits (when tools are on)")
            var modelCalls by remember(state.settings.maxModelCalls) { mutableStateOf(state.settings.maxModelCalls.toString()) }
            var toolCalls by remember(state.settings.maxToolCalls) { mutableStateOf(state.settings.maxToolCalls.toString()) }
            var minutes by remember(state.settings.maxRunMinutes) { mutableStateOf(state.settings.maxRunMinutes.toString()) }
            var tokens by remember(state.settings.maxTokens) { mutableStateOf(state.settings.maxTokens.toString()) }
            NumberField("Model calls per run", modelCalls) { modelCalls = it }
            NumberField("Tool calls per run", toolCalls) { toolCalls = it }
            NumberField("Minutes per run", minutes) { minutes = it }
            NumberField("Output tokens per run", tokens) { tokens = it }
            OutlinedButton(
                onClick = {
                    val values = listOf(modelCalls, toolCalls, minutes, tokens).map { it.toIntOrNull() }
                    onAction(
                        SettingsAction.SaveBudgets(
                            values[0] ?: -1, values[1] ?: -1, values[2] ?: -1, values[3] ?: -1
                        )
                    )
                }
            ) { Text("Save limits") }

            HorizontalDivider()

            /* ---------- v2.2 encrypted storage ---------- */
            Section("Encrypted at-rest storage (v2.2)")
            Text(
                "Conversations, memories, settings, and attachments are encrypted with Android Keystore + AES-256-GCM. " +
                    "Keys never leave your phone; delete-everything truly wipes the vault.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SwitchRow(
                "Encrypt conversations, memories, and settings at rest",
                state.settings.encryptedStorageEnabled
            ) { onAction(SettingsAction.SetEncryptedStorageEnabled(it)) }

            HorizontalDivider()

            /* ---------- v2.3 voice & hearing ---------- */
            Section("Wake word & voice ID (v2.3)")
            Text(
                "“Hey Ultron” is opt-in and always shows a visible indicator. Voice ID enrolls your voice locally — " +
                    "Ultron responds only to you. Audio never leaves the phone unless you pick a cloud recogniser.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SwitchRow("Enable wake word (\"Hey Ultron\")", state.settings.wakeWordEnabled) {
                onAction(SettingsAction.SetWakeWordEnabled(it))
            }
            var wakePhrase by remember(state.settings.wakeWordPhrase) {
                mutableStateOf(state.settings.wakeWordPhrase)
            }
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = wakePhrase,
                onValueChange = { wakePhrase = it },
                label = { Text("Wake word phrase") },
                singleLine = true
            )
            OutlinedButton(onClick = { onAction(SettingsAction.SetWakeWordPhrase(wakePhrase)) }) {
                Text("Save wake phrase")
            }
            SwitchRow("Enroll my voice (voice ID — local only)", state.settings.voiceIdEnrolled) {
                onAction(SettingsAction.SetVoiceIdEnrolled(it))
            }

            SwitchRow("On-device STT (voice stays on this phone)", state.settings.onDeviceSttEnabled) {
                onAction(SettingsAction.SetOnDeviceSttEnabled(it))
            }
            SwitchRow("On-device TTS (Kokoro-class local voice)", state.settings.onDeviceTtsEnabled) {
                onAction(SettingsAction.SetOnDeviceTtsEnabled(it))
            }
            SwitchRow("Allow barge-in / interrupt while speaking", state.settings.bargeInEnabled) {
                onAction(SettingsAction.SetBargeInEnabled(it))
            }

            HorizontalDivider()

            /* ---------- v2.4 phone control ---------- */
            Section("Explicit phone control (v2.4)")
            Text(
                "Accessibility phone control is opt-in: observe → show the exact action → you approve → act → verify. " +
                    "Ultron never touches OTPs, passwords, purchases, or deletions.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SwitchRow("Enable Accessibility phone control", state.settings.accessibilityServiceEnabled) {
                onAction(SettingsAction.SetAccessibilityServiceEnabled(it))
            }
            SwitchRow("Allow one-shot screen sharing", state.settings.screenSharingEnabled) {
                onAction(SettingsAction.SetScreenSharingEnabled(it))
            }

            HorizontalDivider()

            /* ---------- v2.5 system integration ---------- */
            Section("System integration (v2.5)")
            SwitchRow("Register as default assistant (long-press home)", state.settings.defaultAssistantRegistered) {
                onAction(SettingsAction.SetDefaultAssistantRegistered(it))
            }
            SwitchRow("Read-only answers on lock screen", state.settings.lockScreenAnswers) {
                onAction(SettingsAction.SetLockScreenAnswers(it))
            }
            SwitchRow("Share → Ultron target", state.settings.shareTargetEnabled) {
                onAction(SettingsAction.SetShareTargetEnabled(it))
            }

            HorizontalDivider()

            /* ---------- v3.0 masterpiece ---------- */
            Section("Ultron v3.0 — coming soon")
            SwitchRow("Document / PDF Q&A", state.settings.documentQaEnabled) {
                onAction(SettingsAction.SetDocumentQaEnabled(it))
            }
            SwitchRow("Conversation pinning + summarization", state.settings.conversationPinning) {
                onAction(SettingsAction.SetConversationPinning(it))
            }
            SwitchRow("Multilingual translation (offline)", state.settings.multilingualTranslation) {
                onAction(SettingsAction.SetMultilingualTranslation(it))
            }
            SwitchRow("Encrypted backup / move to new phone", state.settings.backupEnabled) {
                onAction(SettingsAction.SetBackupEnabled(it))
            }

            HorizontalDivider()

            /* ---------- v3.1 Jarvis-inspired features ---------- */
            Section("Jarvis-inspired features (v3.1)")
            Text(
                "Ported from Jarvis — each feature is opt-in and runs locally unless noted.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SwitchRow("Continuous voice listening (wake word + continuation)", state.settings.continuousListeningEnabled) {
                onAction(SettingsAction.SetContinuousListeningEnabled(it))
            }
            SwitchRow("Mid-air gestures (proximity sensor)", state.settings.airGesturesEnabled) {
                onAction(SettingsAction.SetAirGesturesEnabled(it))
            }
            SwitchRow("Code Black — deceptive kernel-panic lockout", state.settings.codeBlackEnabled) {
                onAction(SettingsAction.SetCodeBlackEnabled(it))
            }
            if (state.settings.codeBlackEnabled) {
                Button(
                    onClick = { viewModel.launchCodeBlack() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Launch Code Black lockout")
                }
            }
            SwitchRow("Live two-way voice translation (14 languages)", state.settings.polyglotTranslationEnabled) {
                onAction(SettingsAction.SetPolyglotTranslationEnabled(it))
            }
            SwitchRow("Multi-task decoupler (parallel execution)", state.settings.multiTaskDecouplerEnabled) {
                onAction(SettingsAction.SetMultiTaskDecouplerEnabled(it))
            }
            SwitchRow("Airspace radar (ADS-B aircraft + ISS)", state.settings.airspaceRadarEnabled) {
                onAction(SettingsAction.SetAirspaceRadarEnabled(it))
            }
            SwitchRow("Network audit (subnet sweep, ARP, port audit)", state.settings.networkAuditEnabled) {
                onAction(SettingsAction.SetNetworkAuditEnabled(it))
            }
            SwitchRow("Sentry mode — anti-theft watchdog", state.settings.sentryModeEnabled) {
                onAction(SettingsAction.SetSentryModeEnabled(it))
            }
            SwitchRow("Notification triage (SMS/email listener)", state.settings.notificationTriageEnabled) {
                onAction(SettingsAction.SetNotificationTriageEnabled(it))
            }
            SwitchRow("Macro recorder (accessibility record/replay)", state.settings.macroRecorderEnabled) {
                onAction(SettingsAction.SetMacroRecorderEnabled(it))
            }
            SwitchRow("Proactive voice prompts (context-aware suggestions)", state.settings.proactiveVoicePromptsEnabled) {
                onAction(SettingsAction.SetProactiveVoicePromptsEnabled(it))
            }
            SwitchRow("File manager (public directory CRUD)", state.settings.fileManagerEnabled) {
                onAction(SettingsAction.SetFileManagerEnabled(it))
            }
            SwitchRow("System diagnostics voice readout", state.settings.systemDiagnosticsVoice) {
                onAction(SettingsAction.SetSystemDiagnosticsVoice(it))
            }
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = state.settings.telegramBotToken,
                onValueChange = { onAction(SettingsAction.SetTelegramBotToken(it)) },
                label = { Text("Telegram bot token (for Sentry Mode alerts)") },
                supportingText = { Text("Enter your Telegram bot token") },
                singleLine = true
            )
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = state.settings.telegramChatId,
                onValueChange = { onAction(SettingsAction.SetTelegramChatId(it)) },
                label = { Text("Telegram chat ID") },
                supportingText = { Text("Your Telegram chat ID for alerts") },
                singleLine = true
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onAction(SettingsAction.StartTelegramRelay) }) {
                    Text("Start 24/7 relay")
                }
                OutlinedButton(onClick = { onAction(SettingsAction.StopTelegramRelay) }) {
                    Text("Stop relay")
                }
            }

            OutlinedButton(onClick = onOpenMcp) {
                Text("MCP servers & tool marketplace")
            }

            OutlinedButton(onClick = onOpenGallery) {
                Text("Generated image gallery")
            }

            OutlinedButton(onClick = onOpenCron) {
                Text("Scheduled tasks")
            }

            OutlinedButton(onClick = onOpenLocalModels) {
                Text("Offline GGUF models")
            }

            HorizontalDivider()

            /* ---------- imported from old project: UX settings ---------- */
            Section("Appearance & behaviour (imported)")
            SwitchRow("Send message on Enter key", state.settings.sendOnEnter) {
                onAction(SettingsAction.SetSendOnEnter(it))
            }
            SwitchRow("Dynamic color theming (wallpaper-based)", state.settings.dynamicColor) {
                onAction(SettingsAction.SetDynamicColor(it))
            }
            SwitchRow("Onboarding completed", state.settings.onboarded) {
                onAction(SettingsAction.SetOnboarded(it))
            }

            HorizontalDivider()

            /* ---------- data ---------- */
            Section("Your data")
            OutlinedButton(
                enabled = !state.exporting,
                onClick = {
                    runCatching { exportLauncher.launch("ultron-export.json") }
                        .onFailure {
                            scope.launch { snackbar.showSnackbar("No file picker is available on this device.") }
                        }
                }
            ) { Text(if (state.exporting) "Exporting..." else "Export conversations") }
            OutlinedButton(
                enabled = !state.deleting,
                onClick = { confirmDelete = true }
            ) { Text("Delete all local data") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete everything?") },
            text = {
                Text("This removes all conversations, images, run history and API keys on this device. It cannot be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onAction(SettingsAction.DeleteAllData)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } }
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        modifier = Modifier.fillMaxWidth(),
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit)) },
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true
    )
}

@Composable
private fun KeyField(
    label: String,
    endpointHint: String,
    saved: Boolean,
    draft: String,
    onDraft: (String) -> Unit,
    onSave: () -> Unit
) {
    OutlinedTextField(
        modifier = Modifier.fillMaxWidth(),
        value = draft,
        onValueChange = onDraft,
        label = { Text(label) },
        supportingText = {
            Text(
                if (saved) "Verified & saved ($endpointHint). Enter a new key to replace."
                else "$endpointHint · No key saved"
            )
        },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true
    )
    OutlinedButton(enabled = draft.isNotBlank(), onClick = onSave) { Text("Save & verify key") }
}
