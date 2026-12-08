package com.ultron.assistant.feature.chat

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.core.settings.ApiKeys
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.core.settings.SettingsKeys
import com.ultron.assistant.core.settings.UltronSettings
import com.ultron.assistant.data.attachment.AttachmentStore
import com.ultron.assistant.data.export.DataExporter
import com.ultron.assistant.data.export.LocalDataDeleter
import com.ultron.assistant.data.intelligence.PendingChatPromptBus
import com.ultron.assistant.data.proactive.ProactiveScheduler
import com.ultron.assistant.data.provider.CompositeModelAdapter
import com.ultron.assistant.data.provider.cloud.CloudPreconnectManager
import com.ultron.assistant.data.termux.OllamaSetup
import com.ultron.assistant.data.termux.TermuxBridge
import com.ultron.assistant.domain.approval.ApprovalStore
import com.ultron.assistant.domain.fastpath.JarvisFastCommandRouter
import com.ultron.assistant.domain.health.ConnectionStateHolder
import com.ultron.assistant.domain.health.ServerStatus
import com.ultron.assistant.domain.planner.PlanRepository
import com.ultron.assistant.domain.planner.TaskPlan
import com.ultron.assistant.domain.model.Conversation
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.repository.ConversationRepository
import com.ultron.assistant.domain.repository.MessageRepository
import com.ultron.assistant.domain.repository.ModelRepository
import com.ultron.assistant.domain.repository.UserMemory
import com.ultron.assistant.domain.repository.UserMemoryRepository
import com.ultron.assistant.domain.run.LiveStreamStore
import com.ultron.assistant.domain.run.RunExecutor
import com.ultron.assistant.domain.run.RunRegistry
import com.ultron.assistant.domain.settings.SettingsValidator
import com.ultron.assistant.domain.tools.DeviceActionResult
import com.ultron.assistant.domain.tools.DeviceGateway
import com.ultron.assistant.domain.tools.DeviceStatusSnapshot
import com.ultron.assistant.domain.tools.InstalledAppInfo
import com.ultron.assistant.domain.voice.Speaker
import com.ultron.assistant.domain.voice.SpeechRecogniser
import com.ultron.assistant.domain.voice.SpeechResult
import com.ultron.assistant.domain.voice.VoiceAvailability
import com.ultron.assistant.domain.voice.VoiceLatencyTracker
import com.ultron.assistant.feature.settings.SettingsAction
import com.ultron.assistant.feature.settings.SettingsViewModel
import com.ultron.assistant.testing.FakeSettingsRepository
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinuousVoiceAndSettingsTest {

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeMemoryRepo(initial: List<UserMemory> = emptyList()) : UserMemoryRepository {
        private val store = MutableStateFlow(initial)
        override fun observeAll(): Flow<List<UserMemory>> = store
        override suspend fun listAll(limit: Int): List<UserMemory> = store.value.take(limit)
            override suspend fun search(query: String, scope: String, limit: Int): List<UserMemory> =
            store.value.filter { it.content.contains(query, ignoreCase = true) }.take(limit)
        override suspend fun topForContext(query: String?, scope: String, limit: Int): List<UserMemory> =
            store.value.take(limit)
        override suspend fun learnedRules(limit: Int): List<UserMemory> =
            store.value.filter { it.category == "learned_rule" }.take(limit)
        override suspend fun remember(
            content: String,
            category: String,
            key: String?,
            importance: Int,
            provenance: String,
            confidence: Int,
            scope: String
        ): UserMemory {
            val item = UserMemory(
                id = "mem_${store.value.size + 1}",
                category = category,
                key = key ?: content.lowercase().take(16),
                content = content,
                importance = importance,
                provenance = provenance,
                confidence = confidence,
                scope = scope
            )
            store.value = store.value + item
            return item
        }
        override suspend fun getById(id: String): UserMemory? =
            store.value.firstOrNull { it.id == id }
        override suspend fun forgetById(id: String): Boolean {
            val before = store.value.size
            store.value = store.value.filterNot { it.id == id }
            return store.value.size < before
        }
        override suspend fun forgetMatching(query: String): Int {
            val before = store.value.size
            store.value = store.value.filterNot { it.content.contains(query, ignoreCase = true) }
            return before - store.value.size
        }
    }

    private class FakeDeviceGateway : DeviceGateway {
        override suspend fun status() = DeviceStatusSnapshot(
            deviceModel = "Pixel",
            androidVersion = "15",
            sdkInt = 35,
            batteryPercent = 90,
            charging = false,
            networkTransport = "Wi-Fi",
            appUsedRamMb = 64,
            appMaxRamMb = 512
        )
        override suspend fun listApps(limit: Int): List<InstalledAppInfo> = emptyList()
        override suspend fun launchApp(nameOrPackage: String) = DeviceActionResult(true, "Opened $nameOrPackage")
        override suspend fun openUrl(rawUrl: String) = DeviceActionResult(true, "Opened $rawUrl")
        override suspend fun openWebSearch(query: String) = DeviceActionResult(true, "Searched $query")
        override suspend fun setTimer(seconds: Int, label: String) = DeviceActionResult(true, "Timer set")
        override suspend fun setAlarm(hour: Int, minute: Int, label: String) = DeviceActionResult(true, "Alarm set")
        override suspend fun readClipboard() = DeviceActionResult(true, "Clipboard empty")
        override suspend fun copyClipboard(text: String) = DeviceActionResult(true, "Copied")
        override suspend fun openSettings(section: String?) = DeviceActionResult(true, "Opened settings")
        override suspend fun setFlashlight(enabled: Boolean) = DeviceActionResult(false, "Unavailable")
    }

    private class ScriptedRecogniser(
        private val turns: ArrayDeque<List<SpeechResult>>
    ) : SpeechRecogniser {
        var listenCalls = 0
        override fun availability(): VoiceAvailability = VoiceAvailability.Available
        override fun listen(languageTag: String): Flow<SpeechResult> {
            listenCalls++
            val batch = turns.removeFirstOrNull().orEmpty()
            return flow {
                for (item in batch) emit(item)
            }
        }
    }

    private class FakeSpeaker : Speaker {
        override val isSpeaking = MutableStateFlow(false)
        val enqueued = mutableListOf<Pair<String, String>>()
        private var onStart: ((String) -> Unit)? = null
        private var onDone: ((String) -> Unit)? = null

        override fun availability(): VoiceAvailability = VoiceAvailability.Available

        override fun setUtteranceCallbacks(
            onStart: ((utteranceId: String) -> Unit)?,
            onDone: ((utteranceId: String) -> Unit)?
        ) {
            this.onStart = onStart
            this.onDone = onDone
        }

        override fun speak(text: String, languageTag: String) {
            enqueued += "one_shot" to text
        }

        override fun enqueue(utteranceId: String, text: String, languageTag: String) {
            isSpeaking.value = true
            enqueued += utteranceId to text
        }

        fun finishAllAudio() {
            val copy = enqueued.toList()
            copy.forEach { (id, _) ->
                onStart?.invoke(id)
                onDone?.invoke(id)
            }
            isSpeaking.value = false
        }

        override fun stop() {
            isSpeaking.value = false
        }

        override fun shutdown() {}
    }

    @Test
    fun `continuousVoiceMode preference key and fake repository update cleanly`() = runTest {
        assertEquals("continuous_voice_mode", SettingsKeys.CONTINUOUS_VOICE_MODE.name)
        assertFalse(UltronSettings().continuousVoiceMode)

        val repo = FakeSettingsRepository()
        assertFalse(repo.current().continuousVoiceMode)
        repo.setContinuousVoiceMode(true)
        assertTrue(repo.current().continuousVoiceMode)
    }

    @Test
    fun `voice hud presentation builds calm concise labels and real latency badges`() {
        val listening = buildVoiceHudPresentation(
            listening = true,
            speaking = false,
            continuousVoiceMode = true,
            partialText = "open youtube",
            lastVoiceAudioDelayMs = 420L
        )
        assertEquals("Listening", listening.title)
        assertEquals("open youtube", listening.subtitle)
        assertEquals("420ms audio", listening.latencyLabel)

        val speaking = buildVoiceHudPresentation(
            listening = false,
            speaking = true,
            continuousVoiceMode = true,
            partialText = null,
            lastVoiceAudioDelayMs = null
        )
        assertEquals("Speaking reply", speaking.title)
        assertEquals("Will listen again when finished", speaking.subtitle)
        assertNull(speaking.latencyLabel)

        val idleContinuous = buildVoiceHudPresentation(
            listening = false,
            speaking = false,
            continuousVoiceMode = true,
            partialText = null,
            lastVoiceAudioDelayMs = 0L
        )
        assertEquals("Hands-free ready", idleContinuous.title)
        assertNull(idleContinuous.latencyLabel)
    }

    @Test
    fun `settings view model toggles continuous voice and deletes personal memories`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val settingsRepo = FakeSettingsRepository()
        val memoryRepo = FakeMemoryRepo(
            listOf(
                UserMemory(id = "m1", category = "preference", key = "name", content = "My name is Alex"),
                UserMemory(id = "m2", category = "fact", key = "city", content = "I live in Pune")
            )
        )
        val secrets = mockk<SecretStore>(relaxed = true) {
            every { keys } returns MutableStateFlow(ApiKeys())
            every { storageError } returns null
        }
        val connection = mockk<ConnectionStateHolder>(relaxed = true) {
            every { status } returns MutableStateFlow(ServerStatus.Unknown)
        }
        val vm = SettingsViewModel(
            repository = settingsRepo,
            validator = mockk<SettingsValidator>(relaxed = true),
            exporter = mockk<DataExporter>(relaxed = true),
            deleter = mockk<LocalDataDeleter>(relaxed = true),
            secrets = secrets,
            connection = connection,
            models = mockk<ModelRepository>(relaxed = true),
            composite = mockk<CompositeModelAdapter>(relaxed = true),
            setup = mockk<OllamaSetup>(relaxed = true),
            termux = mockk<TermuxBridge>(relaxed = true),
            userMemories = memoryRepo,
            proactiveScheduler = mockk<ProactiveScheduler>(relaxed = true)
        )
        val collector = vm.state.launchIn(this)
        runCurrent()

        assertFalse(vm.state.value.settings.continuousVoiceMode)
        assertEquals(2, vm.state.value.memories.size)

        vm.onAction(SettingsAction.SetContinuousVoiceMode(true))
        vm.onAction(SettingsAction.ForgetMemory("m1"))
        runCurrent()

        assertTrue(vm.state.value.settings.continuousVoiceMode)
        assertEquals(listOf("m2"), vm.state.value.memories.map { it.id })
        collector.cancel()
    }

    @Test
    fun `hands free continuous voice relistens after fast reply finishes speaking and exits cleanly on stop`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val clock = FixedClock(1_700_000_000_000L)
        val settingsRepo = FakeSettingsRepository(
            UltronSettings(continuousVoiceMode = true, speakReplies = true)
        )
        val conversation = Conversation(
            id = "c1",
            title = "Voice",
            modelId = null,
            systemPrompt = null,
            createdAt = 1L,
            updatedAt = 1L,
            lastMessagePreview = null
        )
        val conversations = mockk<ConversationRepository>(relaxed = true) {
            every { observeAll() } returns MutableStateFlow(listOf(conversation))
        }
        var seqCounter = 0L
        val messagesFlow = MutableStateFlow(emptyList<Message>())
        val messages = mockk<MessageRepository>(relaxed = true) {
            every { observe("c1") } returns messagesFlow
        }
        io.mockk.coEvery {
            messages.append(any(), any(), any(), any(), any(), any())
        } answers {
            val role = secondArg<MessageRole>()
            val content = thirdArg<String>()
            val state = arg<MessageState>(3)
            val modelId = arg<String?>(4)
            val msg = Message(
                id = "msg_${++seqCounter}",
                conversationId = firstArg(),
                role = role,
                content = content,
                state = state,
                seq = seqCounter,
                modelId = modelId,
                runId = null,
                tokensIn = null,
                tokensOut = null,
                durationMs = null,
                errorCode = null,
                errorMessage = null,
                toolCalls = emptyList(),
                createdAt = clock.nowMillis(),
                updatedAt = clock.nowMillis()
            )
            messagesFlow.value = messagesFlow.value + msg
            msg
        }

        val models = mockk<ModelRepository>(relaxed = true) {
            every { observeAll() } returns MutableStateFlow(emptyList())
        }
        val secrets = mockk<SecretStore>(relaxed = true) {
            every { keys } returns MutableStateFlow(ApiKeys())
        }
        val executor = mockk<RunExecutor>(relaxed = true)
        val registry = mockk<RunRegistry>(relaxed = true) {
            every { activeRuns } returns MutableStateFlow(emptySet())
            every { activeRunFor(any()) } returns null
        }
        val liveStreams = mockk<LiveStreamStore>(relaxed = true) {
            every { streams } returns MutableStateFlow(emptyMap())
        }
        val connection = mockk<ConnectionStateHolder>(relaxed = true) {
            every { status } returns MutableStateFlow(ServerStatus.Unknown)
        }
        val approvals = mockk<ApprovalStore>(relaxed = true) {
            every { pending } returns MutableStateFlow(null)
        }
        val recogniser = ScriptedRecogniser(
            ArrayDeque(
                listOf(
                    listOf(
                        SpeechResult.Listening,
                        SpeechResult.Partial("what time"),
                        SpeechResult.Final("what time is it", speechEndedAtMs = clock.nowMillis() - 15L)
                    ),
                    listOf(
                        SpeechResult.Listening,
                        SpeechResult.Final("stop listening")
                    )
                )
            )
        )
        val speaker = FakeSpeaker()
        val fastCommands = JarvisFastCommandRouter(FakeDeviceGateway(), FakeMemoryRepo(), clock)

        val vm = ChatViewModel(
            conversations = conversations,
            messages = messages,
            models = models,
            settings = settingsRepo,
            secrets = secrets,
            executor = executor,
            registry = registry,
            liveStreams = liveStreams,
            connection = connection,
            approvals = approvals,
            attachmentStore = mockk<AttachmentStore>(relaxed = true),
            recogniser = recogniser,
            speaker = speaker,
            voiceLatency = VoiceLatencyTracker(clock),
            clock = clock,
            pendingPromptBus = PendingChatPromptBus(),
            ollamaSetup = mockk<OllamaSetup>(relaxed = true),
            composite = mockk<CompositeModelAdapter>(relaxed = true),
            preconnect = mockk<CloudPreconnectManager>(relaxed = true),
            fastCommands = fastCommands,
            planRepo = mockk<PlanRepository>(relaxed = true) {
                every { observeForConversation(any(), any()) } returns MutableStateFlow(emptyList<TaskPlan>())
            }
        )
        val collector = vm.state.launchIn(this)
        runCurrent()

        vm.onAction(ChatAction.StartListening)
        runCurrent()

        assertEquals(1, recogniser.listenCalls)
        assertTrue(speaker.enqueued.isNotEmpty())
        assertTrue(vm.state.value.continuousVoiceMode)

        // Finishing TTS playback triggers auto-relisten after 450ms; turn 2 says "stop listening" and halts loop.
        speaker.finishAllAudio()
        advanceTimeBy(500L)
        runCurrent()

        assertEquals(2, recogniser.listenCalls)
        coVerify(exactly = 0) { executor.start(any()) }
        assertEquals("Hands-free listening paused.", vm.state.value.notice)
        collector.cancel()
    }
}
