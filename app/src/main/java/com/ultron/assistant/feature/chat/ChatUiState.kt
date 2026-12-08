package com.ultron.assistant.feature.chat

import android.net.Uri
import com.ultron.assistant.core.common.UltronEmoji
import com.ultron.assistant.domain.approval.ApprovalRequest
import com.ultron.assistant.domain.health.ServerStatus
import com.ultron.assistant.domain.model.Attachment
import com.ultron.assistant.domain.model.Conversation
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.data.persona.Persona
import com.ultron.assistant.domain.planner.PlanStepStatus
import com.ultron.assistant.domain.planner.TaskPlan
import com.ultron.assistant.feature.designsystem.EmblemState

data class LocalOllamaUiProgress(
    val running: Boolean = false,
    val title: String? = null,
    val detail: String? = null,
    val fraction: Float? = null,
    val error: String? = null
)

data class ChatUiState(
    val conversations: List<Conversation> = emptyList(),
    val visibleConversations: List<Conversation> = emptyList(),
    val selectedConversationId: String? = null,
    val messages: List<Message> = emptyList(),
    val models: List<ModelRef> = emptyList(),
    val selectedModelId: String? = null,
    val loadedLocalModelIds: Set<String> = emptySet(),
    val localSetup: LocalOllamaUiProgress = LocalOllamaUiProgress(),
    val composerText: String = "",
    val conversationSearch: String = "",
    val connection: ServerStatus = ServerStatus.Unknown,
    val hasCloudKeys: Boolean = false,
    val activeRunId: String? = null,
    val drawerOpen: Boolean = false,
    val modelPickerOpen: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val attachments: List<Attachment> = emptyList(),
    val pendingApproval: ApprovalRequest? = null,
    val listening: Boolean = false,
    val micLevel: Float = 0f,
    val voicePartialText: String? = null,
    val continuousVoiceMode: Boolean = false,
    val useTools: Boolean = false,
    val fastMode: Boolean = true,
    val speaking: Boolean = false,
    val editingMessageId: String? = null,
    val liveThinkingByMessageId: Map<String, String> = emptyMap(),
    val liveTtftMsByMessageId: Map<String, Long> = emptyMap(),
    val liveSpeedByMessageId: Map<String, Double> = emptyMap(),
    val lastVoiceAudioDelayMs: Long? = null,
    val activePlan: TaskPlan? = null,
    val personas: List<Persona> = emptyList(),
    val selectedPersonaId: String = ""
) {
    val canSend: Boolean
        get() = (composerText.isNotBlank() || attachments.isNotEmpty()) &&
            activeRunId == null &&
            selectedConversationId != null

    val isGenerating: Boolean
        get() = activeRunId != null

    val emblemState: EmblemState
        get() = when {
            listening -> EmblemState.LISTENING
            speaking -> EmblemState.SPEAKING
            activeRunId != null && (activePlan?.steps?.any { it.toolId != null && it.status == PlanStepStatus.RUNNING } == true) ->
                EmblemState.EXECUTING
            activeRunId != null -> EmblemState.THINKING
            else -> EmblemState.IDLE
        }

    /** Human-readable phase label with emoji for the status dot. */
    val phaseLabel: String
        get() = UltronEmoji.phase(when {
            listening -> "listening"
            speaking -> "speaking"
            activeRunId != null && (activePlan?.steps?.any { it.toolId != null && it.status == PlanStepStatus.RUNNING } == true) ->
                "executing"
            activeRunId != null -> "thinking"
            else -> "idle"
        })

    /** One-line truthful status summary shown under the top bar. */
    val statusLine: String
        get() = when {
            listening -> "${UltronEmoji.MIC} Voice input is on — speak naturally"
            speaking -> "${UltronEmoji.SPEAKING} Reading your reply aloud"
            activeRunId != null -> "${UltronEmoji.THINKING} Working on your request"
            connection is com.ultron.assistant.domain.health.ServerStatus.Ready -> "${UltronEmoji.READY} Ultron is ready"
            connection is com.ultron.assistant.domain.health.ServerStatus.Unreachable -> "${UltronEmoji.WARNING} No AI model connected — add a key or set up local Ollama"
            else -> "${UltronEmoji.IDLE} Idle"
        }
}

sealed interface ChatAction {
    data object NewConversation : ChatAction
    data class SelectConversation(val id: String) : ChatAction
    data class UpdateComposer(val value: String) : ChatAction
    data object Send : ChatAction
    data object Stop : ChatAction
    data class RetryFrom(val messageId: String) : ChatAction
    data class SelectModel(val modelId: String) : ChatAction
    data class RenameConversation(val id: String, val title: String) : ChatAction
    data class DeleteConversation(val id: String) : ChatAction
    data class SearchConversations(val query: String) : ChatAction
    data class SetDrawerOpen(val open: Boolean) : ChatAction
    data class SetModelPickerOpen(val open: Boolean) : ChatAction
    data object RetryConnection : ChatAction
    data object RefreshModels : ChatAction
    data object SetupLocalOllama : ChatAction
    data object CancelLocalOllamaSetup : ChatAction
    data object DismissLocalSetupError : ChatAction
    data object DismissError : ChatAction
    data object DismissNotice : ChatAction
    data class ShowNotice(val message: String) : ChatAction

    data class AttachImage(val uri: Uri) : ChatAction
    data class RemoveAttachment(val id: String) : ChatAction
    data object ToggleTools : ChatAction
    data object ToggleFastMode : ChatAction
    data object ToggleContinuousVoice : ChatAction
    data object StartListening : ChatAction
    data object StopListening : ChatAction
    data class SpeakMessage(val messageId: String) : ChatAction
    data object StopSpeaking : ChatAction
    data class StartEditMessage(val message: Message) : ChatAction
    data object CancelEdit : ChatAction
    data class UseStarterPrompt(val prompt: String) : ChatAction
    data class ShowError(val message: String) : ChatAction
    data object ApproveTool : ChatAction
    data object DeclineTool : ChatAction
    data class SelectPersona(val id: String) : ChatAction
}
