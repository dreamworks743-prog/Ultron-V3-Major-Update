package com.ultron.assistant.feature.chat

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ultron.assistant.domain.planner.PlanStepStatus
import com.ultron.assistant.feature.approvals.ApprovalSheet
import kotlinx.coroutines.launch

@Composable
fun ChatRoute(
    onOpenMemory: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    onOpenPermissions: () -> Unit = {},
    onOpenDeveloperStudio: () -> Unit = {},
    onOpenSuperIntelligence: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenRuns: (conversationId: String) -> Unit,
    viewModel: ChatViewModel = hiltViewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value

    ChatScreen(
        state = state,
        onAction = viewModel::onAction,
        onOpenMemory = onOpenMemory,
        onOpenActivity = onOpenActivity,
        onOpenPermissions = onOpenPermissions,
        onOpenDeveloperStudio = onOpenDeveloperStudio,
        onOpenSuperIntelligence = onOpenSuperIntelligence,
        onOpenSettings = onOpenSettings,
        onOpenRuns = { state.selectedConversationId?.let(onOpenRuns) }
    )
}

@Composable
fun ChatScreen(
    state: ChatUiState,
    onAction: (ChatAction) -> Unit,
    onOpenMemory: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    onOpenPermissions: () -> Unit = {},
    onOpenDeveloperStudio: () -> Unit = {},
    onOpenSuperIntelligence: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenRuns: () -> Unit
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onAction(ChatAction.AttachImage(uri)) }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onAction(ChatAction.StartListening)
        else onAction(ChatAction.ShowError("Microphone permission was denied, so voice input is off."))
    }

    LaunchedEffect(state.drawerOpen) {
        if (state.drawerOpen) drawerState.open() else drawerState.close()
    }

    LaunchedEffect(drawerState.currentValue) {
        val open = drawerState.currentValue == DrawerValue.Open
        if (open != state.drawerOpen) {
            onAction(ChatAction.SetDrawerOpen(open))
        }
    }

    LaunchedEffect(state.error, state.notice) {
        val msg = state.error ?: state.notice ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        if (state.error != null) onAction(ChatAction.DismissError)
        if (state.notice != null) onAction(ChatAction.DismissNotice)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ConversationDrawer(
                state = state,
                onAction = onAction,
                onOpenMemory = {
                    scope.launch { drawerState.close() }
                    onOpenMemory()
                },
                onOpenActivity = {
                    scope.launch { drawerState.close() }
                    onOpenActivity()
                },
                onOpenPermissions = {
                    scope.launch { drawerState.close() }
                    onOpenPermissions()
                },
                onOpenDeveloperStudio = {
                    scope.launch { drawerState.close() }
                    onOpenDeveloperStudio()
                },
                onOpenSuperIntelligence = {
                    scope.launch { drawerState.close() }
                    onOpenSuperIntelligence()
                },
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    onOpenSettings()
                }
            )
        }
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                ChatTopBar(
                    state = state,
                    onOpenDrawer = { onAction(ChatAction.SetDrawerOpen(true)) },
                    onOpenModels = { onAction(ChatAction.SetModelPickerOpen(true)) },
                    onToggleFastMode = { onAction(ChatAction.ToggleFastMode) },
                    onNewConversation = { onAction(ChatAction.NewConversation) },
                    onOpenRuns = onOpenRuns
                )
            },
            bottomBar = {
                MessageComposer(
                    text = state.composerText,
                    generating = state.isGenerating,
                    sendEnabled = state.canSend,
                    attachments = state.attachments,
                    toolsOn = state.useTools,
                    fastMode = state.fastMode,
                    editing = state.editingMessageId != null,
                    listening = state.listening,
                    micLevel = state.micLevel,
                    onTextChanged = { onAction(ChatAction.UpdateComposer(it)) },
                    onSend = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onAction(ChatAction.Send)
                    },
                    onStop = { onAction(ChatAction.Stop) },
                    onPickImage = {
                        runCatching {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }.onFailure {
                            onAction(ChatAction.ShowError("No photo picker is available on this device."))
                        }
                    },
                    onRemoveAttachment = { onAction(ChatAction.RemoveAttachment(it)) },
                    onToggleTools = { onAction(ChatAction.ToggleTools) },
                    onToggleFastMode = { onAction(ChatAction.ToggleFastMode) },
                    onCancelEdit = { onAction(ChatAction.CancelEdit) },
                    onMicStart = {
                        val granted = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) onAction(ChatAction.StartListening)
                        else {
                            runCatching { micPermission.launch(Manifest.permission.RECORD_AUDIO) }
                                .onFailure { onAction(ChatAction.ShowError("Could not request microphone permission.")) }
                        }
                    },
                    onMicStop = { onAction(ChatAction.StopListening) },
                    onMicUnavailable = {
                        onAction(ChatAction.ShowError("Voice input is not available on this device."))
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                ConnectionBanner(
                    status = state.connection,
                    hasCloudKeys = state.hasCloudKeys,
                    onRetry = { onAction(ChatAction.RetryConnection) }
                )

                if (state.personas.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        state.personas.forEach { persona ->
                            val selected = persona.id == state.selectedPersonaId
                            Surface(
                                modifier = Modifier.clickable {
                                    onAction(ChatAction.SelectPersona(persona.id))
                                },
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Text(
                                    text = "${persona.icon} ${persona.name}",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                JarvisVoiceHud(
                    listening = state.listening,
                    speaking = state.speaking,
                    continuousVoiceMode = state.continuousVoiceMode,
                    micLevel = state.micLevel,
                    partialText = state.voicePartialText,
                    lastVoiceAudioDelayMs = state.lastVoiceAudioDelayMs,
                    onStartListening = { onAction(ChatAction.StartListening) },
                    onToggleContinuous = { onAction(ChatAction.ToggleContinuousVoice) },
                    onStop = {
                        if (state.listening) onAction(ChatAction.StopListening)
                        else onAction(ChatAction.Stop)
                    }
                )

                state.activePlan?.takeIf { state.isGenerating && it.steps.size > 1 }?.let { activePlan ->
                    val currentStep = activePlan.steps.lastOrNull { it.status == PlanStepStatus.RUNNING }
                        ?: activePlan.steps.lastOrNull()
                    if (currentStep != null) {
                        val doneSteps = activePlan.steps.count { it.status == PlanStepStatus.VERIFIED }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Step $doneSteps/${activePlan.steps.size} · ${currentStep.title}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    MessageList(
                        messages = state.messages,
                        generating = state.isGenerating,
                        speaking = state.speaking,
                        liveThinkingByMessageId = state.liveThinkingByMessageId,
                        liveTtftMsByMessageId = state.liveTtftMsByMessageId,
                    liveSpeedByMessageId = state.liveSpeedByMessageId,
                        onRetry = { onAction(ChatAction.RetryFrom(it)) },
                        onCopy = { text ->
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Ultron message", text))
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onAction(ChatAction.ShowNotice("Copied to clipboard"))
                        },
                        onShare = { text ->
                            runCatching {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, text)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Share response"))
                            }.onFailure {
                                onAction(ChatAction.ShowError("No share target found on this device."))
                            }
                        },
                        onSpeak = { onAction(ChatAction.SpeakMessage(it)) },
                        onStopSpeaking = { onAction(ChatAction.StopSpeaking) },
                        onEdit = { onAction(ChatAction.StartEditMessage(it)) },
                        onStarterPrompt = { onAction(ChatAction.UseStarterPrompt(it)) },
                        emblemState = state.emblemState,
                        micLevel = state.micLevel
                    )
                }
            }
        }

        state.pendingApproval?.let { request ->
            ApprovalSheet(
                request = request,
                onApprove = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onAction(ChatAction.ApproveTool)
                },
                onDeny = { onAction(ChatAction.DeclineTool) },
                // Dismissing the sheet is a refusal, never consent.
                onDismiss = { onAction(ChatAction.DeclineTool) }
            )
        }

        if (state.modelPickerOpen) {
            ModelPickerSheet(
                models = state.models,
                selectedModelId = state.selectedModelId,
                connection = state.connection,
                loadedLocalModelIds = state.loadedLocalModelIds,
                setupProgress = state.localSetup,
                onSelect = { onAction(ChatAction.SelectModel(it)) },
                onRefreshModels = { onAction(ChatAction.RefreshModels) },
                onSetupLocalOllama = { onAction(ChatAction.SetupLocalOllama) },
                onCancelSetup = { onAction(ChatAction.CancelLocalOllamaSetup) },
                onDismissSetupError = { onAction(ChatAction.DismissLocalSetupError) },
                onDismiss = { onAction(ChatAction.SetModelPickerOpen(false)) }
            )
        }
    }
}
