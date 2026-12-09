package com.ultron.assistant.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronEmoji
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.data.attachment.AttachmentStore
import com.ultron.assistant.data.intelligence.PendingChatPromptBus
import com.ultron.assistant.data.persona.PersonaStore
import com.ultron.assistant.domain.gallery.ImageGeneratorService
import com.ultron.assistant.data.provider.CompositeModelAdapter
import com.ultron.assistant.data.provider.cloud.CloudPreconnectManager
import com.ultron.assistant.data.termux.OllamaSetup
import com.ultron.assistant.data.termux.SetupState
import com.ultron.assistant.domain.approval.ApprovalDecision
import com.ultron.assistant.domain.approval.ApprovalStore
import com.ultron.assistant.domain.fastpath.JarvisFastCommandRouter
import com.ultron.assistant.domain.health.ConnectionStateHolder
import com.ultron.assistant.domain.planner.PlanRepository
import com.ultron.assistant.domain.planner.PlanStatus
import com.ultron.assistant.domain.planner.TaskPlan
import com.ultron.assistant.domain.model.Attachment
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.repository.ConversationRepository
import com.ultron.assistant.domain.repository.MessageRepository
import com.ultron.assistant.domain.repository.ModelRepository
import com.ultron.assistant.domain.run.LiveStream
import com.ultron.assistant.domain.run.LiveStreamStore
import com.ultron.assistant.domain.run.RunExecutor
import com.ultron.assistant.domain.run.RunRegistry
import com.ultron.assistant.domain.run.RunRequest
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.voice.SpeechRecogniser
import com.ultron.assistant.domain.voice.SpeechResult
import com.ultron.assistant.domain.voice.SpeechText
import com.ultron.assistant.domain.voice.Speaker
import com.ultron.assistant.domain.voice.VoiceAvailability
import com.ultron.assistant.domain.voice.VoiceChunker
import com.ultron.assistant.domain.voice.VoiceLatencyTracker
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val conversations: ConversationRepository,
    private val messages: MessageRepository,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val secrets: SecretStore,
    private val executor: RunExecutor,
    private val registry: RunRegistry,
    private val liveStreams: LiveStreamStore,
    private val connection: ConnectionStateHolder,
    private val approvals: ApprovalStore,
    private val attachmentStore: AttachmentStore,
    private val recogniser: SpeechRecogniser,
    private val speaker: Speaker,
    private val voiceLatency: VoiceLatencyTracker,
    private val clock: UltronClock,
    private val pendingPromptBus: PendingChatPromptBus,
    private val ollamaSetup: OllamaSetup,
    private val composite: CompositeModelAdapter,
    private val preconnect: CloudPreconnectManager,
    private val fastCommands: JarvisFastCommandRouter,
    private val planRepo: PlanRepository,
    private val personaStore: PersonaStore,
    private val imageGenerator: ImageGeneratorService
) : ViewModel() {

    /** Everything the screen owns locally, in one immutable value. */
    private data class Local(
        val conversationId: String? = null,
        val composer: String = "",
        val search: String = "",
        val drawerOpen: Boolean = false,
        val modelPickerOpen: Boolean = false,
        val error: String? = null,
        val notice: String? = null,
        val attachments: List<Attachment> = emptyList(),
        val listening: Boolean = false,
        val micLevel: Float = 0f,
        val useTools: Boolean = false,
        val editingMessageId: String? = null,
        val editTruncateAfterSeq: Long? = null,
        val loadedLocalModelIds: Set<String> = emptySet(),
        val localSetup: LocalOllamaUiProgress = LocalOllamaUiProgress(),
        val lastVoiceAudioDelayMs: Long? = null,
        val voicePartialText: String? = null
    )

    private data class Prefs(
        val selectedModelId: String?,
        val fastMode: Boolean,
        val hasCloudKeys: Boolean,
        val continuousVoiceMode: Boolean
    )

    private data class Data(
        val conversations: List<com.ultron.assistant.domain.model.Conversation>,
        val messages: List<Message>,
        val models: List<com.ultron.assistant.domain.model.ModelRef>,
        val selectedModelId: String?,
        val fastMode: Boolean,
        val connection: com.ultron.assistant.domain.health.ServerStatus,
        val hasCloudKeys: Boolean,
        val continuousVoiceMode: Boolean
    )

    private data class LiveMeta(
        val streams: Map<String, LiveStream>,
        val speaking: Boolean,
        val pendingApproval: com.ultron.assistant.domain.approval.ApprovalRequest?
    )

    private val local = MutableStateFlow(Local())
    private val currentMessages = MutableStateFlow(emptyList<Message>())
    private val currentPlans = MutableStateFlow(emptyList<TaskPlan>())
    private val voiceChunker = VoiceChunker()
    @Volatile private var activeVoiceMessageId: String? = null
    @Volatile private var activeVoiceRunId: String? = null
    @Volatile private var activeVoiceStreamDone: Boolean = false
    @Volatile private var activeVoiceTurnStartedByMic: Boolean = false
    private var voiceConsumedChars: Int = 0
    private val utteranceToMessageId = java.util.concurrent.ConcurrentHashMap<String, String>()

    private var messageObservation: Job? = null
    private var planObservation: Job? = null
    private var listenJob: Job? = null
    private var setupJob: Job? = null
    @Volatile private var autoRelistenJob: Job? = null

    private val settingsAndKeys = combine(
        settings.settings,
        secrets.keys
    ) { appSettings, apiKeys ->
        Prefs(
            selectedModelId = appSettings.selectedModelId,
            fastMode = appSettings.generation.fastMode,
            hasCloudKeys = apiKeys.hasAnyCloud,
            continuousVoiceMode = appSettings.continuousVoiceMode
        )
    }

    private val data = combine(
        conversations.observeAll(),
        currentMessages,
        models.observeAll(),
        settingsAndKeys,
        connection.status
    ) { conversationList, messageList, modelList, prefs, serverStatus ->
        Data(
            conversations = conversationList,
            messages = messageList,
            models = modelList,
            selectedModelId = prefs.selectedModelId,
            fastMode = prefs.fastMode,
            connection = serverStatus,
            hasCloudKeys = prefs.hasCloudKeys,
            continuousVoiceMode = prefs.continuousVoiceMode
        )
    }

    private val liveMeta = combine(
        liveStreams.streams,
        speaker.isSpeaking,
        approvals.pending,
        currentPlans
    ) { streams, speaking, pending, plans ->
        val running = plans.firstOrNull { it.status == PlanStatus.RUNNING }
        LiveMetaData(streams, speaking, pending, running)
    }

    private data class LiveMetaData(
        val streams: Map<String, LiveStream>,
        val speaking: Boolean,
        val pendingApproval: com.ultron.assistant.domain.approval.ApprovalRequest?,
        val activePlan: TaskPlan?
    )

    private data class PersonaState(
        val list: List<com.ultron.assistant.data.persona.Persona>,
        val selectedId: String
    )

    private val personaState = combine(
        personaStore.personas,
        personaStore.selectedId
    ) { list, id -> PersonaState(list, id) }

    val state: StateFlow<ChatUiState> = combine(
        data,
        registry.activeRuns,
        local,
        liveMeta,
        personaState
    ) { d, _, l, live, persona ->
        val filtered = if (l.search.isBlank()) {
            d.conversations
        } else {
            d.conversations.filter {
                it.title.contains(l.search, ignoreCase = true) ||
                    it.lastMessagePreview.orEmpty().contains(l.search, ignoreCase = true)
            }
        }

        // Overlay live in-memory deltas on top of persisted messages for instant 60fps rendering.
        val mergedMessages = if (live.streams.isEmpty()) {
            d.messages
        } else {
            d.messages.map { msg ->
                val stream = live.streams[msg.id]
                if (stream != null && stream.text.length > msg.content.length) {
                    msg.copy(content = stream.text)
                } else {
                    msg
                }
            }
        }

        val liveThinking = buildMap {
            live.streams.forEach { (id, stream) ->
                if (stream.thinking.isNotBlank()) put(id, stream.thinking)
            }
        }
        val liveTtft = buildMap {
            live.streams.forEach { (id, stream) ->
                stream.firstTokenMs?.let { put(id, it) }
            }
        }
        val liveSpeed = buildMap {
            live.streams.forEach { (id, stream) ->
                stream.tokensPerSecond?.let { put(id, it) }
            }
        }

        ChatUiState(
            conversations = d.conversations,
            visibleConversations = filtered,
            selectedConversationId = l.conversationId,
            messages = mergedMessages,
            models = d.models,
            selectedModelId = d.conversations.firstOrNull { it.id == l.conversationId }?.modelId
                ?: d.selectedModelId,
            loadedLocalModelIds = l.loadedLocalModelIds,
            localSetup = l.localSetup,
            composerText = l.composer,
            conversationSearch = l.search,
            connection = d.connection,
            hasCloudKeys = d.hasCloudKeys,
            activeRunId = l.conversationId?.let(registry::activeRunFor),
            drawerOpen = l.drawerOpen,
            modelPickerOpen = l.modelPickerOpen,
            error = l.error,
            notice = l.notice,
            attachments = l.attachments,
            pendingApproval = live.pendingApproval,
            listening = l.listening,
            micLevel = l.micLevel,
            voicePartialText = l.voicePartialText,
            continuousVoiceMode = d.continuousVoiceMode,
            useTools = l.useTools,
            fastMode = d.fastMode,
            speaking = live.speaking,
            editingMessageId = l.editingMessageId,
            liveThinkingByMessageId = liveThinking,
            liveTtftMsByMessageId = liveTtft,
            liveSpeedByMessageId = liveSpeed,
            lastVoiceAudioDelayMs = l.lastVoiceAudioDelayMs,
            activePlan = live.activePlan,
            personas = persona.list,
            selectedPersonaId = persona.selectedId
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ChatUiState()
    )

    init {
        viewModelScope.launch {
            val existing = conversations.observeAll().first()
            if (existing.isEmpty()) {
                createConversation()
            } else {
                selectConversation(existing.first().id)
            }
        }

        // Wire overlapping TTS callbacks so playback start and utterance completion feed metrics + turn isolation.
        speaker.setUtteranceCallbacks(
            onStart = { uttId ->
                if (!voiceChunker.isCurrentTurnUtterance(uttId)) return@setUtteranceCallbacks
                val msgId = utteranceToMessageId[uttId] ?: return@setUtteranceCallbacks
                voiceLatency.markFirstAudioStarted(msgId, clock.nowMillis())
                val delayMs = voiceLatency.getTurn(msgId)?.speechEndToFirstAudioMs
                if (delayMs != null) {
                    local.update { it.copy(lastVoiceAudioDelayMs = delayMs) }
                }
            },
            onDone = { uttId ->
                val msgId = utteranceToMessageId.remove(uttId)
                voiceChunker.onUtteranceDone(uttId)
                if (msgId != null && activeVoiceStreamDone && voiceChunker.pendingUtteranceIds.isEmpty()) {
                    voiceLatency.markPlaybackCompleted(msgId, failed = false, atMs = clock.nowMillis())
                    scheduleAutoRelistenIfEligible()
                }
            }
        )

        // Feed live streamed LLM text deltas straight into VoiceChunker -> Speaker.enqueue while generating.
        viewModelScope.launch {
            liveStreams.streams.collect { streams ->
                val msgId = activeVoiceMessageId ?: return@collect
                val stream = streams[msgId] ?: return@collect
                if (stream.text.length <= voiceConsumedChars) return@collect
                val delta = stream.text.substring(voiceConsumedChars)
                voiceConsumedChars = stream.text.length
                val config = settings.current()
                if (!config.voiceStreamingTts) return@collect
                val lang = config.speechLanguageTag
                voiceChunker.onStreamingPartialText(delta) { uttId, phrase ->
                    utteranceToMessageId[uttId] = msgId
                    voiceLatency.markFirstPhrase(msgId, clock.nowMillis())
                    voiceLatency.markFirstTtsEnqueued(msgId, clock.nowMillis())
                    speaker.enqueue(uttId, phrase, lang)
                }
            }
        }

        // Flush final tail phrase once the active streaming run finishes (or fall back if speakReplies without streaming).
        viewModelScope.launch {
            var before = emptySet<String>()
            registry.activeRuns.collect { now ->
                val finished = before - now
                before = now
                if (finished.isNotEmpty()) {
                    val voiceRun = activeVoiceRunId
                    if (voiceRun != null && voiceRun in finished) {
                        activeVoiceStreamDone = true
                        val msgId = activeVoiceMessageId
                        val finalMsg = msgId?.let { messages.get(it) }
                        if (msgId != null && finalMsg != null && finalMsg.content.length > voiceConsumedChars) {
                            val tailDelta = finalMsg.content.substring(voiceConsumedChars)
                            voiceConsumedChars = finalMsg.content.length
                            val lang = settings.current().speechLanguageTag
                            voiceChunker.onStreamingPartialText(tailDelta) { uttId, phrase ->
                                utteranceToMessageId[uttId] = msgId
                                voiceLatency.markFirstPhrase(msgId, clock.nowMillis())
                                voiceLatency.markFirstTtsEnqueued(msgId, clock.nowMillis())
                                speaker.enqueue(uttId, phrase, lang)
                            }
                        }
                        if (msgId != null) {
                            val lang = settings.current().speechLanguageTag
                            voiceChunker.flush { uttId, tail ->
                                utteranceToMessageId[uttId] = msgId
                                voiceLatency.markFirstPhrase(msgId, clock.nowMillis())
                                voiceLatency.markFirstTtsEnqueued(msgId, clock.nowMillis())
                                speaker.enqueue(uttId, tail, lang)
                            }
                            if (voiceChunker.pendingUtteranceIds.isEmpty()) {
                                voiceLatency.markPlaybackCompleted(msgId, failed = finalMsg?.state == MessageState.FAILED)
                                if (finalMsg?.state != MessageState.FAILED) {
                                    scheduleAutoRelistenIfEligible()
                                } else {
                                    activeVoiceTurnStartedByMic = false
                                }
                            }
                        }
                    } else {
                        speakLatestReply()
                    }
                }
            }
        }

        connection.refreshAsync()

        viewModelScope.launch {
            connection.status.collect { status ->
                if (status is com.ultron.assistant.domain.health.ServerStatus.Ready) {
                    refreshLoadedLocalModels()
                } else if (status is com.ultron.assistant.domain.health.ServerStatus.Unreachable) {
                    local.update { it.copy(loadedLocalModelIds = emptySet()) }
                }
            }
        }

        // Selected or shared text lands in the composer ready to edit and send.
        viewModelScope.launch {
            combine(pendingPromptBus.pendingDraft, local) { draft, state -> draft to state.conversationId }
                .collect { (draft, convId) ->
                    if (draft.isNullOrBlank() || convId == null) return@collect
                    val consumed = pendingPromptBus.consumeDraft() ?: return@collect
                    local.update { it.copy(composer = consumed) }
                }
        }

        // Images and rendered PDF pages shared into Ultron become attachments.
        viewModelScope.launch {
            pendingPromptBus.pendingAttachments.collect { queued ->
                if (queued.isEmpty()) return@collect
                val drained = pendingPromptBus.consumeAttachments()
                drained.forEach { uri -> attach(uri) }
            }
        }

        // Consume any investigation prompt sent from Super Intelligence into the active chat.
        viewModelScope.launch {
            combine(
                pendingPromptBus.pendingPrompt,
                local,
                registry.activeRuns
            ) { pending, localState, _ ->
                pending to localState.conversationId
            }.collect { (pending, convId) ->
                if (pending.isNullOrBlank() || convId == null) return@collect
                if (registry.activeRunFor(convId) == null) {
                    val consumed = pendingPromptBus.consume() ?: return@collect
                    local.update { it.copy(composer = consumed) }
                    send()
                }
            }
        }
    }

    fun onAction(action: ChatAction) {
        when (action) {
            ChatAction.NewConversation -> viewModelScope.launch { newOrReuseEmptyConversation() }
            is ChatAction.SelectConversation -> selectConversation(action.id)
            is ChatAction.UpdateComposer -> {
                if (action.value.isNotBlank() && local.value.composer.isBlank()) {
                    preconnect.warmActiveProvidersAsync()
                }
                local.update { it.copy(composer = action.value) }
            }
            ChatAction.Send -> viewModelScope.launch { send() }
            ChatAction.Stop -> viewModelScope.launch { stop() }
            is ChatAction.RetryFrom -> viewModelScope.launch { retryFrom(action.messageId) }
            is ChatAction.SelectModel -> viewModelScope.launch { selectModel(action.modelId) }
            is ChatAction.RenameConversation -> viewModelScope.launch {
                conversations.rename(action.id, action.title)
            }
            is ChatAction.DeleteConversation -> viewModelScope.launch { deleteConversation(action.id) }
            is ChatAction.SearchConversations -> local.update { it.copy(search = action.query) }
            is ChatAction.SetDrawerOpen -> local.update { it.copy(drawerOpen = action.open) }
            is ChatAction.SetModelPickerOpen -> {
                local.update { it.copy(modelPickerOpen = action.open) }
                if (action.open) viewModelScope.launch { refreshLoadedLocalModels() }
            }
            ChatAction.RetryConnection -> connection.refreshAsync(force = true)
            ChatAction.RefreshModels -> viewModelScope.launch {
                val res = models.refresh()
                if (res is UltronResult.Ok) {
                    local.update { it.copy(notice = "${UltronEmoji.SUCCESS} Refreshed ${res.value.size} models") }
                } else if (res is UltronResult.Err) {
                    local.update { it.copy(error = res.error.message) }
                }
            }
            ChatAction.SetupLocalOllama -> startLocalOllamaSetup()
            ChatAction.CancelLocalOllamaSetup -> {
                setupJob?.cancel()
                local.update { it.copy(localSetup = LocalOllamaUiProgress()) }
            }
            ChatAction.DismissLocalSetupError -> local.update {
                it.copy(localSetup = it.localSetup.copy(error = null))
            }
            ChatAction.DismissError -> local.update { it.copy(error = null) }
            ChatAction.DismissNotice -> local.update { it.copy(notice = null) }
            is ChatAction.ShowNotice -> local.update { it.copy(notice = action.message) }
            is ChatAction.ShowError -> local.update { it.copy(error = action.message) }

            is ChatAction.AttachImage -> viewModelScope.launch { attach(action.uri) }
            is ChatAction.RemoveAttachment -> viewModelScope.launch { removeAttachment(action.id) }
            ChatAction.ToggleTools -> local.update { it.copy(useTools = !it.useTools) }
            ChatAction.ToggleFastMode -> viewModelScope.launch { toggleFastMode() }
            ChatAction.ToggleContinuousVoice -> viewModelScope.launch { toggleContinuousVoice() }
            ChatAction.StartListening -> startListening()
            ChatAction.StopListening -> stopListening()
            is ChatAction.SpeakMessage -> viewModelScope.launch { speakMessage(action.messageId) }
            ChatAction.StopSpeaking -> {
                activeVoiceTurnStartedByMic = false
                bargeInSpeech()
            }
            is ChatAction.StartEditMessage -> startEdit(action.message)
            ChatAction.CancelEdit -> local.update {
                it.copy(composer = "", editingMessageId = null, editTruncateAfterSeq = null)
            }
            is ChatAction.UseStarterPrompt -> viewModelScope.launch {
                local.update { it.copy(composer = action.prompt) }
                send()
            }
            ChatAction.ApproveTool -> decide(ApprovalDecision.APPROVED)
            ChatAction.DeclineTool -> decide(ApprovalDecision.DENIED)
            is ChatAction.SelectPersona -> personaStore.select(action.id)
        }
    }

    /* ---------------- conversations ---------------- */

    private suspend fun newOrReuseEmptyConversation() {
        val currentId = local.value.conversationId
        if (currentId != null && currentMessages.value.isEmpty() && registry.activeRunFor(currentId) == null) {
            local.update { it.copy(drawerOpen = false) }
            return
        }
        createConversation()
    }

    private suspend fun createConversation() {
        val selectedModel = settings.current().selectedModelId
        when (val result = conversations.create(selectedModel)) {
            is UltronResult.Ok -> {
                selectConversation(result.value)
                local.update { it.copy(drawerOpen = false) }
            }
            is UltronResult.Err -> local.update { it.copy(error = "${UltronEmoji.FAILURE} ${result.error.message}") }
        }
    }

    private fun selectConversation(id: String) {
        activeVoiceTurnStartedByMic = false
        bargeInSpeech()
        // Images picked for another conversation must not leak into this one.
        val stale = local.value.attachments.filter { it.conversationId != id }
        if (stale.isNotEmpty()) viewModelScope.launch { stale.forEach { attachmentStore.discard(it) } }

        local.update {
            it.copy(
                conversationId = id,
                drawerOpen = false,
                editingMessageId = null,
                editTruncateAfterSeq = null,
                attachments = it.attachments.filter { a -> a.conversationId == id }
            )
        }

        messageObservation?.cancel()
        messageObservation = viewModelScope.launch {
            messages.observe(id).collect { currentMessages.value = it }
        }
        planObservation?.cancel()
        planObservation = viewModelScope.launch {
            planRepo.observeForConversation(id, 5).collect { currentPlans.value = it }
        }
    }

    private suspend fun deleteConversation(id: String) {
        conversations.delete(id)
        attachmentStore.deleteFilesFor(id)

        if (local.value.conversationId == id) {
            val remaining = conversations.observeAll().first().filterNot { it.id == id }
            if (remaining.isEmpty()) createConversation() else selectConversation(remaining.first().id)
        }
    }

    private suspend fun selectModel(modelId: String) {
        val conversationId = local.value.conversationId ?: return
        conversations.setModel(conversationId, modelId)
        local.update { it.copy(modelPickerOpen = false) }
        preconnect.warmActiveProvidersAsync()
    }

    private suspend fun toggleFastMode() {
        val next = !settings.current().generation.fastMode
        settings.setFastMode(next)
        local.update {
            it.copy(notice = if (next) "${UltronEmoji.ROCKET} Fast mode on (instant replies)" else "${UltronEmoji.THINKING} Deep thinking mode on")
        }
    }

    /* ---------------- sending ---------------- */

    private fun startEdit(message: Message) {
        if (message.role != MessageRole.USER) return
        local.update {
            it.copy(
                composer = message.content,
                editingMessageId = message.id,
                editTruncateAfterSeq = (message.seq - 1).coerceAtLeast(0L)
            )
        }
    }

    private suspend fun send(
        voiceMode: Boolean = false,
        speechEndedAtMs: Long? = null,
        sttFinalAtMs: Long? = null
    ) {
        val current = local.value
        val conversationId = current.conversationId ?: return
        val text = current.composer.trim()
        val pictures = current.attachments
        if (text.isEmpty() && pictures.isEmpty()) return

        bargeInSpeech()
        stopListening()
        activeVoiceTurnStartedByMic = voiceMode
        val truncateAfter = current.editTruncateAfterSeq
        local.update {
            it.copy(
                composer = "",
                attachments = emptyList(),
                editingMessageId = null,
                editTruncateAfterSeq = null
            )
        }

        val appConfig = settings.current()

        // `/image <prompt>` is a direct slash command handled before the agent
        // loop, so an image request never spends tokens on a planning pass.
        if (pictures.isEmpty() && text.startsWith("/image")) {
            val prompt = text.removePrefix("/image").trim()
            if (prompt.isEmpty()) {
                local.update { it.copy(composer = "/image ", error = "Add a prompt after /image") }
                return
            }
            truncateAfter?.let { messages.truncateAfter(conversationId, it) }
            messages.append(
                conversationId = conversationId,
                role = MessageRole.USER,
                content = text,
                state = MessageState.COMPLETE
            )
            local.update { it.copy(notice = "Generating image…") }
            val result = imageGenerator.generate(prompt)
            val content = result.fold(
                onSuccess = { image ->
                    "Image generated (${image.width}×${image.height}, ${image.engine}) and saved to Pictures/Ultron.\n\n" +
                        "File: ${image.file.absolutePath}"
                },
                onFailure = { error -> "Image generation failed: ${error.message}" }
            )
            messages.append(
                conversationId = conversationId,
                role = MessageRole.ASSISTANT,
                content = content,
                state = MessageState.COMPLETE
            )
            local.update { it.copy(notice = if (result.isSuccess) "Image saved to Pictures/Ultron" else null) }
            return
        }

        if (pictures.isEmpty() && text.isNotEmpty()) {
            val fastStartMs = clock.nowMillis()
            val fast = fastCommands.tryHandle(text)
            if (fast != null) {
                truncateAfter?.let { messages.truncateAfter(conversationId, it) }
                messages.append(
                    conversationId = conversationId,
                    role = MessageRole.USER,
                    content = text,
                    state = MessageState.COMPLETE
                )
                val assistantMsg = messages.append(
                    conversationId = conversationId,
                    role = MessageRole.ASSISTANT,
                    content = fast.responseText,
                    state = MessageState.COMPLETE,
                    modelId = "ultron-instant"
                )
                messages.markFinished(
                    messageId = assistantMsg.id,
                    state = MessageState.COMPLETE,
                    tokensIn = null,
                    tokensOut = null,
                    durationMs = (clock.nowMillis() - fastStartMs).coerceAtLeast(1L)
                )
                conversations.autoTitleFrom(conversationId, text)
                if (voiceMode || appConfig.speakReplies) {
                    if (voiceMode) {
                        voiceLatency.beginTurn(assistantMsg.id, speechEndedAtMs, sttFinalAtMs)
                        voiceLatency.markRequestPrepared(assistantMsg.id, fastStartMs)
                        voiceLatency.markRequestSent(assistantMsg.id, "ultron-instant", fastStartMs)
                        voiceLatency.markFirstModelToken(assistantMsg.id, clock.nowMillis())
                    }
                    activeVoiceMessageId = assistantMsg.id
                    activeVoiceRunId = null
                    activeVoiceStreamDone = true
                    val lang = appConfig.speechLanguageTag
                    voiceChunker.onStreamingPartialText("${fast.spokenText} ") { uttId, phrase ->
                        utteranceToMessageId[uttId] = assistantMsg.id
                        voiceLatency.markFirstPhrase(assistantMsg.id, clock.nowMillis())
                        voiceLatency.markFirstTtsEnqueued(assistantMsg.id, clock.nowMillis())
                        speaker.enqueue(uttId, phrase, lang)
                    }
                    voiceChunker.flush { uttId, tail ->
                        utteranceToMessageId[uttId] = assistantMsg.id
                        voiceLatency.markFirstPhrase(assistantMsg.id, clock.nowMillis())
                        voiceLatency.markFirstTtsEnqueued(assistantMsg.id, clock.nowMillis())
                        speaker.enqueue(uttId, tail, lang)
                    }
                    if (voiceMode && voiceChunker.pendingUtteranceIds.isEmpty()) {
                        scheduleAutoRelistenIfEligible()
                    }
                } else if (voiceMode) {
                    scheduleAutoRelistenIfEligible()
                }
                return
            }
        }

        val wantsStreamingVoice = (voiceMode || appConfig.speakReplies) && appConfig.voiceStreamingTts

        when (
            val result = executor.start(
                RunRequest(
                    conversationId = conversationId,
                    userText = text,
                    personaId = personaStore.selected.id,
                    truncateAfterSeq = truncateAfter,
                    attachmentIds = pictures.map { it.id },
                    useTools = current.useTools,
                    voiceMode = voiceMode,
                    speechEndedAtMs = speechEndedAtMs,
                    sttFinalAtMs = sttFinalAtMs
                )
            )
        ) {
            is UltronResult.Ok -> {
                if (wantsStreamingVoice) {
                    activeVoiceRunId = result.value.runId
                    activeVoiceMessageId = result.value.assistantMessageId
                    activeVoiceStreamDone = false
                    voiceConsumedChars = 0
                }
            }
            is UltronResult.Err -> {
                // Nothing was sent: give the user back exactly what they typed.
                local.update {
                    it.copy(
                        composer = text,
                        attachments = pictures,
                        editingMessageId = current.editingMessageId,
                        editTruncateAfterSeq = truncateAfter,
                        error = result.error.message
                    )
                }
            }
        }
    }

    private suspend fun stop() {
        activeVoiceTurnStartedByMic = false
        cancelAutoRelisten()
        bargeInSpeech()
        val conversationId = local.value.conversationId ?: return
        registry.activeRunFor(conversationId)?.let { executor.cancel(it) }
    }

    private suspend fun retryFrom(messageId: String) {
        val failed = messages.get(messageId) ?: return
        val conversationId = local.value.conversationId ?: return

        val user = currentMessages.value
            .filter { it.seq < failed.seq && it.role == MessageRole.USER }
            .maxByOrNull { it.seq }
            ?: return

        val result = executor.start(
            RunRequest(
                conversationId = conversationId,
                userText = null,
                personaId = personaStore.selected.id,
                truncateAfterSeq = user.seq,
                useTools = local.value.useTools
            )
        )
        if (result is UltronResult.Err) local.update { it.copy(error = "${UltronEmoji.FAILURE} ${result.error.message}") }
    }

    /* ---------------- attachments ---------------- */

    private suspend fun attach(uri: android.net.Uri) {
        val conversationId = local.value.conversationId ?: return
        if (local.value.attachments.size >= MAX_ATTACHMENTS) {
            local.update { it.copy(error = "${UltronEmoji.WARNING} You can attach up to $MAX_ATTACHMENTS images per message.") }
            return
        }
        when (val result = attachmentStore.importImage(conversationId, uri)) {
            is UltronResult.Ok -> local.update { it.copy(attachments = it.attachments + result.value) }
            is UltronResult.Err -> local.update { it.copy(error = "${UltronEmoji.FAILURE} ${result.error.message}") }
        }
    }

    private suspend fun removeAttachment(id: String) {
        val target = local.value.attachments.firstOrNull { it.id == id } ?: return
        local.update { it.copy(attachments = it.attachments.filterNot { a -> a.id == id }) }
        attachmentStore.discard(target)
    }

    /* ---------------- approvals ---------------- */

    private fun decide(decision: ApprovalDecision) {
        val request = approvals.pending.value ?: return
        // Approving is bound to this exact invocation: call ID, tool ID/version,
        // canonical argument hash and conversation. It never silently grants the
        // whole conversation or a later call with different arguments.
        approvals.decide(hash = request.hash, decision = decision)
    }

    /* ---------------- voice ---------------- */

    private fun startListening() {
        if (listenJob?.isActive == true) return
        when (val availability = recogniser.availability()) {
            is VoiceAvailability.Unavailable -> {
                local.update { it.copy(error = "${UltronEmoji.MIC} ${availability.reason}") }
                return
            }
            VoiceAvailability.Available -> Unit
        }
        // Pre-warm TLS/HTTP2 sockets while user speaks so post-speech LLM calls start faster.
        preconnect.warmActiveProvidersAsync()
        // Barge-in: immediately interrupt current speech & any in-flight reply before listening.
        bargeInSpeech()
        local.value.conversationId?.let(registry::activeRunFor)?.let { activeRun ->
            viewModelScope.launch { executor.cancel(activeRun) }
        }

        listenJob = viewModelScope.launch {
            val language = settings.current().speechLanguageTag
            try {
                recogniser.listen(language).collect { result ->
                    when (result) {
                        SpeechResult.Listening -> local.update { it.copy(listening = true, voicePartialText = "") }
                        is SpeechResult.Level -> local.update { it.copy(micLevel = result.rms) }
                        is SpeechResult.Partial -> local.update {
                            it.copy(composer = result.text, voicePartialText = result.text)
                        }
                        is SpeechResult.Final -> {
                            val sttDoneAt = clock.nowMillis()
                            if (isVoiceExitCommand(result.text)) {
                                cancelAutoRelisten()
                                activeVoiceTurnStartedByMic = false
                                local.update {
                                    it.copy(
                                        composer = "",
                                        listening = false,
                                        micLevel = 0f,
                                        voicePartialText = null,
                                        notice = "${UltronEmoji.PAUSED} Hands-free listening paused."
                                    )
                                }
                                return@collect
                            }
                            local.update {
                                it.copy(
                                    composer = result.text,
                                    listening = false,
                                    micLevel = 0f,
                                    voicePartialText = null
                                )
                            }
                            if (result.text.isNotBlank()) {
                                send(
                                    voiceMode = true,
                                    speechEndedAtMs = result.speechEndedAtMs ?: sttDoneAt,
                                    sttFinalAtMs = sttDoneAt
                                )
                            }
                        }
                        is SpeechResult.Failed -> {
                            activeVoiceTurnStartedByMic = false
                            local.update { it.copy(error = "${UltronEmoji.MIC} ${result.message}", voicePartialText = null) }
                        }
                    }
                }
            } finally {
                local.update { it.copy(listening = false, micLevel = 0f, voicePartialText = null) }
            }
        }
    }

    private fun bargeInSpeech() {
        cancelAutoRelisten()
        activeVoiceMessageId = null
        activeVoiceRunId = null
        activeVoiceStreamDone = false
        voiceConsumedChars = 0
        utteranceToMessageId.clear()
        voiceChunker.bargeIn { speaker.stop() }
    }

    private fun stopListening() {
        cancelAutoRelisten()
        activeVoiceTurnStartedByMic = false
        listenJob?.cancel()
        listenJob = null
        local.update { it.copy(listening = false, micLevel = 0f, voicePartialText = null) }
    }

    private suspend fun toggleContinuousVoice() {
        val next = !settings.current().continuousVoiceMode
        settings.setContinuousVoiceMode(next)
        if (!next) {
            cancelAutoRelisten()
            activeVoiceTurnStartedByMic = false
        }
    }

    private fun cancelAutoRelisten() {
        autoRelistenJob?.cancel()
        autoRelistenJob = null
    }

    private fun scheduleAutoRelistenIfEligible() {
        if (!activeVoiceTurnStartedByMic) return
        autoRelistenJob?.cancel()
        autoRelistenJob = viewModelScope.launch {
            delay(450L)
            if (activeVoiceTurnStartedByMic &&
                settings.current().continuousVoiceMode &&
                listenJob?.isActive != true &&
                voiceChunker.pendingUtteranceIds.isEmpty() &&
                local.value.conversationId?.let(registry::activeRunFor) == null
            ) {
                startListening()
            }
        }
    }

    private fun isVoiceExitCommand(raw: String): Boolean {
        val norm = raw.trim().lowercase().removeSuffix(".")
        return norm in VOICE_EXIT_PHRASES
    }

    private suspend fun speakMessage(messageId: String) {
        val target = currentMessages.value.firstOrNull { it.id == messageId } ?: return
        val text = SpeechText.forSpeech(target.content)
        if (text.isEmpty()) return
        val language = settings.current().speechLanguageTag
        speaker.stop()
        speaker.speak(text, language)
    }

    private suspend fun speakLatestReply() {
        val config = settings.current()
        if (!config.speakReplies) return
        val conversationId = local.value.conversationId ?: return
        val reply = messages.recent(conversationId, 4)
            .lastOrNull { it.role == MessageRole.ASSISTANT }
            ?.takeIf { it.state == MessageState.COMPLETE }
            ?: return
        val text = SpeechText.forSpeech(reply.content)
        if (text.isNotEmpty()) speaker.speak(text, config.speechLanguageTag)
    }

    override fun onCleared() {
        cancelAutoRelisten()
        speaker.stop()
        super.onCleared()
    }

    private suspend fun refreshLoadedLocalModels() {
        val loaded = runCatching { composite.runningLocalModels() }.getOrDefault(emptySet())
        local.update { it.copy(loadedLocalModelIds = loaded) }
    }

    private fun startLocalOllamaSetup() {
        if (local.value.localSetup.running) return
        setupJob = viewModelScope.launch {
            local.update {
                it.copy(localSetup = LocalOllamaUiProgress(running = true, title = "Checking AntiGem environment", fraction = 0.08f))
            }
            try {
                ollamaSetup.run().collect { event ->
                    when (event) {
                        is SetupState.Step -> local.update {
                            it.copy(
                                localSetup = LocalOllamaUiProgress(
                                    running = true,
                                    title = event.title,
                                    detail = event.detail,
                                    fraction = event.fraction
                                )
                            )
                        }
                        is SetupState.Done -> {
                            local.update {
                                it.copy(
                                    localSetup = LocalOllamaUiProgress(running = false, title = "${UltronEmoji.SUCCESS} $event.message"),
                                    loadedLocalModelIds = event.loadedModels.toSet(),
                                    notice = "${UltronEmoji.SUCCESS} $event.message"
                                )
                            }
                            connection.refreshAsync(force = true)
                            models.refresh()
                        }
                        is SetupState.Failed -> local.update {
                            it.copy(localSetup = LocalOllamaUiProgress(running = false, error = event.reason))
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.update {
                    it.copy(localSetup = LocalOllamaUiProgress(running = false, error = e.message ?: "Local setup failed."))
                }
            }
        }
    }

    private companion object {
        const val MAX_ATTACHMENTS = 4
        val VOICE_EXIT_PHRASES = setOf(
            "stop",
            "stop listening",
            "cancel",
            "cancel voice",
            "exit voice mode",
            "stop voice mode"
        )
    }
}
