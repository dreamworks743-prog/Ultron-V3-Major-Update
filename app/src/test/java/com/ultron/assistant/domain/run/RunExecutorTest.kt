package com.ultron.assistant.domain.run

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.settings.UltronSettings
import com.ultron.assistant.domain.approval.ApprovalRequest
import com.ultron.assistant.domain.approval.ApprovalStore
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.attachment.AttachmentGateway
import com.ultron.assistant.domain.chat.ContextBuilder
import com.ultron.assistant.domain.intelligence.SelfInvestigationGateway
import com.ultron.assistant.domain.intelligence.SelfInvestigationGrounder
import com.ultron.assistant.domain.planner.ActionVerifier
import com.ultron.assistant.domain.planner.BrahmaPlanEngine
import com.ultron.assistant.domain.planner.PlanRepository
import com.ultron.assistant.domain.planner.TaskPlan
import com.ultron.assistant.domain.policy.AuditEvent
import com.ultron.assistant.domain.policy.AuditRepository
import com.ultron.assistant.domain.policy.AuditStats
import com.ultron.assistant.domain.voice.VoiceLatencyTracker
import com.ultron.assistant.domain.pipeline.PipelineContext
import com.ultron.assistant.domain.pipeline.PipelineStage
import com.ultron.assistant.domain.pipeline.StageOutcome
import com.ultron.assistant.domain.pipeline.ToolPipeline
import com.ultron.assistant.domain.routing.CapabilityGate
import com.ultron.assistant.domain.routing.ModelRouter
import com.ultron.assistant.domain.routing.TaskClassifier
import com.ultron.assistant.domain.tools.ToolRegistry
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.testing.FakePermissionChecker
import com.ultron.assistant.testing.FakeSettingsRepository
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.ultron.assistant.domain.model.Conversation
import com.ultron.assistant.domain.model.GenerationSettings
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.model.Run
import com.ultron.assistant.domain.model.RunEvent
import com.ultron.assistant.domain.model.RunEventType
import com.ultron.assistant.domain.model.RunState
import com.ultron.assistant.domain.model.RunTrigger
import com.ultron.assistant.domain.model.ToolProposal
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.ModelAdapter
import com.ultron.assistant.domain.provider.StopReason
import com.ultron.assistant.domain.provider.Usage
import com.ultron.assistant.domain.repository.ConversationRepository
import com.ultron.assistant.domain.repository.MessageRepository
import com.ultron.assistant.domain.repository.ModelRepository
import com.ultron.assistant.domain.repository.RunRepository
import com.ultron.assistant.domain.repository.UserMemory
import com.ultron.assistant.domain.repository.UserMemoryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunExecutorTest {

    /* ---------------- fakes ---------------- */

    private class FakeMessages : MessageRepository {
        val store = linkedMapOf<String, Message>()
        var nextSeq = 0L
        var nextId = 0
        var deltaWrites = 0

        override fun observe(conversationId: String): Flow<List<Message>> = flowOf(store.values.toList())
        override suspend fun recent(conversationId: String, limit: Int) =
            store.values.filter { it.conversationId == conversationId }.sortedBy { it.seq }.takeLast(limit)
        override suspend fun get(id: String) = store[id]
        override suspend fun append(
            conversationId: String, role: MessageRole, content: String, state: MessageState,
            modelId: String?, runId: String?
        ): Message {
            val m = Message(
                id = "m${++nextId}", conversationId = conversationId, role = role, content = content,
                state = state, seq = ++nextSeq, modelId = modelId, runId = runId, tokensIn = null,
                tokensOut = null, durationMs = null, errorCode = null, errorMessage = null,
                toolCalls = emptyList(), createdAt = 0, updatedAt = 0
            )
            store[m.id] = m
            return m
        }
        override suspend fun appendDelta(messageId: String, delta: String) {
            deltaWrites++
            store[messageId] = store.getValue(messageId).let { it.copy(content = it.content + delta, state = MessageState.STREAMING) }
        }
        override suspend fun setState(messageId: String, state: MessageState) {
            store[messageId] = store.getValue(messageId).copy(state = state)
        }
        override suspend fun markFinished(messageId: String, state: MessageState, tokensIn: Int?, tokensOut: Int?, durationMs: Long?) {
            store[messageId] = store.getValue(messageId).copy(state = state, tokensIn = tokensIn, tokensOut = tokensOut, durationMs = durationMs)
        }
        override suspend fun markFailed(messageId: String, code: String, message: String) {
            store[messageId] = store.getValue(messageId).copy(state = MessageState.FAILED, errorCode = code, errorMessage = message)
        }
        override suspend fun setToolProposals(messageId: String, proposals: List<ToolProposal>) {
            store[messageId] = store.getValue(messageId).copy(toolCalls = proposals)
        }
        override suspend fun delete(messageId: String) { store.remove(messageId) }
        override suspend fun truncateAfter(conversationId: String, afterSeq: Long) {
            store.values.filter { it.conversationId == conversationId && it.seq > afterSeq }.forEach { store.remove(it.id) }
        }
        override suspend fun search(query: String, limit: Int) = emptyList<Message>()
    }

    private class FakeRuns : RunRepository {
        val runs = linkedMapOf<String, Run>()
        val events = mutableListOf<RunEvent>()
        private var seq = 0L

        override suspend fun start(runId: String, conversationId: String, messageId: String?, modelId: String?, trigger: RunTrigger) {
            runs[runId] = Run(runId, conversationId, messageId, RunState.RECEIVED, trigger, modelId, 0, 0, 0, 0, 0, null, null, null, null)
            event(runId, RunEventType.RUN_STARTED)
        }
        override suspend fun setState(runId: String, state: RunState) {
            runs[runId] = runs.getValue(runId).copy(state = state)
            event(runId, RunEventType.RUN_STATE_CHANGED, """{"state":"${state.name}"}""")
        }
        override suspend fun finish(runId: String, state: RunState, errorCode: String?, errorMessage: String?, tokensIn: Int, tokensOut: Int) {
            runs[runId] = runs.getValue(runId).copy(state = state, errorCode = errorCode, errorMessage = errorMessage, tokensIn = tokensIn, tokensOut = tokensOut, finishedAt = 1)
            event(runId, when (state) { RunState.COMPLETED -> RunEventType.RUN_COMPLETED; RunState.CANCELLED -> RunEventType.RUN_CANCELLED; else -> RunEventType.RUN_FAILED })
        }
        override suspend fun requestCancel(runId: String) { runs[runId] = runs.getValue(runId).copy(cancelRequestedAt = 1) }
        override suspend fun incrementModelCalls(runId: String) { runs[runId] = runs.getValue(runId).let { it.copy(modelCalls = it.modelCalls + 1) } }
        override suspend fun event(runId: String, type: RunEventType, payloadJson: String): Long {
            events += RunEvent(runId, ++seq, type, payloadJson, 0); return seq
        }
        override suspend fun get(runId: String) = runs[runId]
        override fun observe(runId: String): Flow<Run?> = flowOf(runs[runId])
        override fun observeEvents(runId: String): Flow<List<RunEvent>> = flowOf(events.filter { it.runId == runId })
        override suspend fun nonTerminal() = runs.values.filter { !it.state.isTerminal }
        override suspend fun purgeEventsOlderThan(cutoffMillis: Long) = 0
        override fun observeRuns(conversationId: String): Flow<List<RunSummary>> = flowOf(emptyList())
        override fun observeRun(runId: String): Flow<RunSummary?> = flowOf(null)
        override fun observeTimeline(runId: String): Flow<List<RunTimelineEntry>> = flowOf(emptyList())
        override suspend fun findRun(runId: String): RunSummary? = null
        override suspend fun deleteAll() { runs.clear(); events.clear() }
    }

    private class FakeConversations : ConversationRepository {
        val titles = mutableMapOf<String, String>()
        override fun observeAll(): Flow<List<Conversation>> = flowOf(emptyList())
        override fun observe(id: String): Flow<Conversation?> = flowOf(getSync(id))
        fun getSync(id: String) = Conversation(id, titles[id] ?: ConversationRepository.DEFAULT_TITLE, null, null, 0, 0, null)
        override suspend fun get(id: String) = if (id == "cnv_1") getSync(id) else null
        override suspend fun create(modelId: String?, systemPrompt: String?) = UltronResult.Ok("cnv_1")
        override suspend fun rename(id: String, title: String) { titles[id] = title }
        override suspend fun setModel(id: String, modelId: String?) {}
        override suspend fun setPinned(id: String, pinned: Boolean) {}
        override suspend fun delete(id: String) {}
        override suspend fun deleteAll() {}
        override suspend fun autoTitleFrom(id: String, firstUserMessage: String) {
            if (titles[id] == null) titles[id] = firstUserMessage.take(48)
        }
    }

    private class FakeModels : ModelRepository {
        val model = ModelRef("llama3.2", "llama3.2", "llama", "3B", "Q4", 2_000_000_000, null,
            ModelCapabilities(contextTokens = 8192, toolCalling = true, verified = true))
        override fun observeAll(): Flow<List<ModelRef>> = flowOf(listOf(model))
        override suspend fun get(modelId: String) = model.takeIf { it.id == modelId }
        override suspend fun refresh() = UltronResult.Ok(listOf(model))
        override suspend fun verifyCapabilities(modelId: String) = UltronResult.Ok(model)
        override suspend fun health() = UltronResult.Ok("0.5.0")
        override suspend fun resolveModelId(conversationModelId: String?) = conversationModelId ?: "llama3.2"
    }

    private fun fakeSettings() = FakeSettingsRepository(
        UltronSettings(
            selectedModelId = "llama3.2",
            generation = GenerationSettings(contextTokens = 4096, maxOutputTokens = 512)
        )
    )

    private class FakeAttachments : AttachmentGateway {
        override suspend fun attachToMessage(messageId: String, ids: List<String>) {}
        override suspend fun base64For(ids: List<String>) = ids.map { "base64-$it" }
    }

    /** Scripted adapter: each call to streamChat pops the next script. */
    private class ScriptedAdapter(private val scripts: ArrayDeque<Flow<ChatChunk>>) : ModelAdapter {
        var calls = 0
        val requests = mutableListOf<ChatRequest>()
        override val providerId = "fake"
        override suspend fun listModels() = UltronResult.Ok(emptyList<ModelRef>())
        override suspend fun capabilities(modelId: String) = UltronResult.Ok(ModelCapabilities())
        override fun streamChat(request: ChatRequest): Flow<ChatChunk> {
            calls++
            requests += request
            return scripts.removeFirst()
        }
        override suspend fun embed(modelId: String, inputs: List<String>) = UltronResult.Ok(emptyList<FloatArray>())
        override suspend fun health() = UltronResult.Ok("ok")
    }

    private fun okStream(vararg parts: String, usage: Usage? = Usage(10, parts.size, 100, 0, 90)): Flow<ChatChunk> = flow {
        parts.forEach { emit(ChatChunk.Text(it)) }
        emit(ChatChunk.Done(usage, StopReason.STOP))
    }

    private inner class Harness(scripts: List<Flow<ChatChunk>>, scope: CoroutineScope) {
        val messages = FakeMessages()
        val runs = FakeRuns()
        val conversations = FakeConversations()
        val models = FakeModels()
        val adapter = ScriptedAdapter(ArrayDeque(scripts))
        val registry = RunRegistry()
        val clock = FixedClock(1_000_000)
        val approvals = ApprovalStore(clock)
        var toolOutcome: (PipelineContext) -> StageOutcome = { StageOutcome.Continue }
        val pipeline = ToolPipeline(
            listOf(
                object : PipelineStage {
                    override val name = "fake-execute"
                    override suspend fun evaluate(ctx: PipelineContext): StageOutcome {
                        ctx.result = ToolResult(
                            callId = ctx.call.callId, toolId = ctx.call.toolId, status = ToolStatus.SUCCESS,
                            data = buildJsonObject { put("now", "2026-01-01T00:00:00Z") },
                            startedAt = 0, finishedAt = 5
                        )
                        return toolOutcome(ctx)
                    }
                }
            )
        )
        val userMemories = object : UserMemoryRepository {
            val saved = mutableListOf<UserMemory>()
            override fun observeAll(): Flow<List<UserMemory>> = flowOf(saved.toList())
            override suspend fun listAll(limit: Int): List<UserMemory> = saved.take(limit)
            override suspend fun search(query: String, scope: String, limit: Int): List<UserMemory> = saved.filter { it.content.contains(query, ignoreCase = true) }
            override suspend fun topForContext(query: String?, scope: String, limit: Int): List<UserMemory> = saved.take(limit)
            override suspend fun learnedRules(limit: Int): List<UserMemory> =
                saved.filter { it.category == "learned_rule" }.take(limit)
            override suspend fun remember(
                content: String,
                category: String,
                key: String?,
                importance: Int,
                provenance: String,
                confidence: Int,
                scope: String
            ): UserMemory =
                UserMemory("m_${saved.size}", category, key ?: "k", content, importance, 0L, 0L, provenance, confidence, scope).also { saved += it }
            override suspend fun getById(id: String): UserMemory? = saved.find { it.id == id }
            override suspend fun forgetById(id: String): Boolean = saved.removeAll { it.id == id }
            override suspend fun forgetMatching(query: String): Int = saved.count { it.content.contains(query, true) }.also {
                saved.removeAll { m -> m.content.contains(query, true) }
            }
        }
        val fakePlanRepo = object : PlanRepository {
            val savedPlans = mutableListOf<TaskPlan>()
            override fun observeRecent(limit: Int): Flow<List<TaskPlan>> = flowOf(savedPlans.toList())
            override fun observeForConversation(conversationId: String, limit: Int): Flow<List<TaskPlan>> = flowOf(savedPlans.toList())
            override suspend fun getByRunId(runId: String): TaskPlan? = savedPlans.lastOrNull { it.runId == runId }
            override suspend fun save(plan: TaskPlan) {
                savedPlans.removeAll { it.id == plan.id }
                savedPlans += plan
            }
        }
        val fakeAuditRepo = object : AuditRepository {
            val events = mutableListOf<AuditEvent>()
            override fun observeRecent(limit: Int): Flow<List<AuditEvent>> = flowOf(events.toList())
            override suspend fun recent(limit: Int): List<AuditEvent> = events.takeLast(limit)
            override suspend fun stats(): AuditStats = AuditStats(events.size, events.count { it.verificationStatus == "VERIFIED" })
            override suspend fun record(event: AuditEvent) { events += event }
        }
        val executor = RunExecutor(
            adapter, conversations, messages, models, runs, fakeSettings(),
            ContextBuilder(), TaskClassifier(), ModelRouter(models, CapabilityGate()),
            ToolRegistry(emptySet()), pipeline, approvals,
            RunBudgetTracker(FakePermissionChecker(emptySet())), FakeAttachments(),
            registry, clock, LiveStreamStore(),
            ProviderMetricsStore(clock),
            SelfInvestigationGrounder(object : SelfInvestigationGateway {
                override suspend fun investigateForChat(focusQuery: String): String = ""
            }),
            VoiceLatencyTracker(clock),
            userMemories,
            BrahmaPlanEngine(clock),
            fakePlanRepo,
            ActionVerifier(userMemories),
            fakeAuditRepo,
            scope
        )
    }

    private fun TestScopeHarness(scripts: List<Flow<ChatChunk>>, block: suspend kotlinx.coroutines.test.TestScope.(Harness) -> Unit) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        block(Harness(scripts, scope))
    }

    /* ---------------- tests ---------------- */

    @Test
    fun `happy path streams text and completes with usage`() = TestScopeHarness(listOf(okStream("Hel", "lo", " there"))) { h ->
        val handle = h.executor.start(RunRequest("cnv_1", "hi")).getOrNull()!!
        advanceUntilIdle()

        val assistant = h.messages.store.getValue(handle.assistantMessageId)
        assertEquals("Hello there", assistant.content)
        assertEquals(MessageState.COMPLETE, assistant.state)
        assertEquals(10, assistant.tokensIn)
        assertEquals(RunState.COMPLETED, h.runs.runs.getValue(handle.runId).state)
        assertEquals(1, h.adapter.calls)
    }

    @Test
    fun `user message is persisted before the adapter is called`() = TestScopeHarness(listOf(okStream("ok"))) { h ->
        val handle = h.executor.start(RunRequest("cnv_1", "  save me  ")).getOrNull()!!
        // No time advanced: nothing has streamed yet.
        assertEquals(0, h.adapter.calls)
        val user = h.messages.store.getValue(handle.userMessageId!!)
        assertEquals("save me", user.content)
        assertEquals(MessageState.COMPLETE, user.state)
        val assistant = h.messages.store.getValue(handle.assistantMessageId)
        assertEquals(MessageState.SENT, assistant.state)
        advanceUntilIdle()
    }

    @Test
    fun `assistant placeholder is excluded from the context sent to the model`() = TestScopeHarness(listOf(okStream("ok"))) { h ->
        h.executor.start(RunRequest("cnv_1", "question"))
        advanceUntilIdle()
        val sent = h.adapter.requests.single().turns
        assertEquals(1, sent.size)
        assertEquals("question", sent[0].content)
    }

    @Test
    fun `transient failure before output is retried once`() = TestScopeHarness(
        listOf(
            flow { throw UltronError.TransientProvider("busy", 503) },
            okStream("fine")
        )
    ) { h ->
        val handle = h.executor.start(RunRequest("cnv_1", "hi")).getOrNull()!!
        advanceUntilIdle()
        assertEquals(2, h.adapter.calls)
        assertEquals("fine", h.messages.store.getValue(handle.assistantMessageId).content)
        assertEquals(RunState.COMPLETED, h.runs.runs.getValue(handle.runId).state)
        assertTrue(h.runs.events.any { it.type == RunEventType.DEGRADED && it.payloadJson.contains("retry") })
    }

    @Test
    fun `failure after output is not retried and keeps partial text`() = TestScopeHarness(
        listOf(
            flow {
                emit(ChatChunk.Text("partial answer"))
                throw UltronError.TransientProvider("dropped", 502)
            },
            okStream("should never be used")
        )
    ) { h ->
        val handle = h.executor.start(RunRequest("cnv_1", "hi")).getOrNull()!!
        advanceUntilIdle()
        assertEquals(1, h.adapter.calls)
        val assistant = h.messages.store.getValue(handle.assistantMessageId)
        assertEquals("partial answer", assistant.content)
        assertEquals(MessageState.PARTIAL, assistant.state)
        val run = h.runs.runs.getValue(handle.runId)
        assertEquals(RunState.FAILED, run.state)
        assertEquals("transient_provider", run.errorCode)
    }

    @Test
    fun `cancel keeps streamed text marks partial and closes the run`() = TestScopeHarness(
        listOf(flow {
            emit(ChatChunk.Text("first "))
            delay(1_000)
            emit(ChatChunk.Text("second "))
            delay(60_000)
            emit(ChatChunk.Text("never"))
        })
    ) { h ->
        val handle = h.executor.start(RunRequest("cnv_1", "go")).getOrNull()!!
        advanceTimeBy(1_500)
        assertTrue(h.registry.isActive(handle.runId))
        h.executor.cancel(handle.runId)
        advanceUntilIdle()

        val assistant = h.messages.store.getValue(handle.assistantMessageId)
        assertEquals("first second ", assistant.content)
        assertEquals(MessageState.PARTIAL, assistant.state)
        val run = h.runs.runs.getValue(handle.runId)
        assertEquals(RunState.CANCELLED, run.state)
        assertNotNull(run.cancelRequestedAt)
        assertFalse(h.registry.isActive(handle.runId))
    }

    @Test
    fun `empty response is a model behaviour failure`() = TestScopeHarness(listOf(okStream())) { h ->
        val handle = h.executor.start(RunRequest("cnv_1", "hi")).getOrNull()!!
        advanceUntilIdle()
        val assistant = h.messages.store.getValue(handle.assistantMessageId)
        assertEquals(MessageState.FAILED, assistant.state)
        assertEquals("model_behaviour", assistant.errorCode)
        assertEquals(RunState.FAILED, h.runs.runs.getValue(handle.runId).state)
    }

    @Test
    fun `tool proposals are stored and the run completes without executing them`() = TestScopeHarness(
        listOf(flow {
            emit(ChatChunk.Tools(listOf(ToolProposal(0, "time.now", kotlinx.serialization.json.JsonObject(emptyMap()), "{}"))))
            emit(ChatChunk.Done(null, StopReason.TOOL_CALLS))
        })
    ) { h ->
        val handle = h.executor.start(RunRequest("cnv_1", "what time")).getOrNull()!!
        advanceUntilIdle()
        val assistant = h.messages.store.getValue(handle.assistantMessageId)
        assertEquals(1, assistant.toolCalls.size)
        assertEquals("time.now", assistant.toolCalls[0].toolName)
        assertEquals(MessageState.COMPLETE, assistant.state)
        assertTrue(h.runs.events.any { it.type == RunEventType.TOOL_PROPOSED })
        assertTrue(h.runs.events.any { it.payloadJson.contains("tools_not_enabled") })
    }

    @Test
    fun `second send into a busy conversation is refused`() = TestScopeHarness(
        listOf(flow { delay(10_000); emit(ChatChunk.Done(null, StopReason.STOP)) })
    ) { h ->
        h.executor.start(RunRequest("cnv_1", "one"))
        advanceTimeBy(100)
        val second = h.executor.start(RunRequest("cnv_1", "two"))
        assertTrue(second is UltronResult.Err)
        assertTrue((second as UltronResult.Err).error is UltronError.Validation)
        advanceUntilIdle()
    }

    @Test
    fun `unknown conversation is refused before anything is written`() = TestScopeHarness(emptyList()) { h ->
        val result = h.executor.start(RunRequest("cnv_missing", "hi"))
        assertTrue(result is UltronResult.Err)
        assertTrue(h.messages.store.isEmpty())
        assertTrue(h.runs.runs.isEmpty())
    }

    @Test
    fun `event sequence is gapless and ends in a terminal event`() = TestScopeHarness(listOf(okStream("a", "b"))) { h ->
        val handle = h.executor.start(RunRequest("cnv_1", "hi")).getOrNull()!!
        advanceUntilIdle()
        val events = h.runs.events.filter { it.runId == handle.runId }
        events.forEachIndexed { i, e -> assertEquals((i + 1).toLong(), e.seq) }
        assertEquals(RunEventType.RUN_STARTED, events.first().type)
        assertEquals(RunEventType.RUN_COMPLETED, events.last().type)
    }

    @Test
    fun `conversation is auto titled from the first user message`() = TestScopeHarness(listOf(okStream("sure"))) { h ->
        h.executor.start(RunRequest("cnv_1", "Plan my week in Pune"))
        advanceUntilIdle()
        assertEquals("Plan my week in Pune", h.conversations.titles["cnv_1"])
    }

    @Test
    fun `regenerate truncates history after the given sequence`() = TestScopeHarness(listOf(okStream("v2"))) { h ->
        h.messages.append("cnv_1", MessageRole.USER, "q", MessageState.COMPLETE)          // seq 1
        h.messages.append("cnv_1", MessageRole.ASSISTANT, "bad answer", MessageState.COMPLETE) // seq 2
        h.executor.start(RunRequest("cnv_1", userText = null, truncateAfterSeq = 1))
        advanceUntilIdle()
        val contents = h.messages.store.values.sortedBy { it.seq }.map { it.content }
        assertEquals(listOf("q", "v2"), contents)
        assertEquals(1, h.adapter.requests.single().turns.size)
    }

    @Test
    fun `tool loop runs the pipeline and feeds the wrapped result back to the model`() = TestScopeHarness(
        listOf(
            flow {
                emit(ChatChunk.Tools(listOf(ToolProposal(0, "time.now", kotlinx.serialization.json.JsonObject(emptyMap()), "{}"))))
                emit(ChatChunk.Done(null, StopReason.TOOL_CALLS))
            },
            okStream("It is midnight.")
        )
    ) { h ->
        val handle = h.executor.start(RunRequest("cnv_1", "what time is it", useTools = true)).getOrNull()!!
        advanceUntilIdle()

        assertEquals(2, h.adapter.calls)
        val second = h.adapter.requests[1].turns
        val toolTurn = second.last { it.role == MessageRole.TOOL }
        assertTrue(toolTurn.content.contains("<<<UNTRUSTED:"))
        assertTrue(toolTurn.content.contains("2026-01-01"))
        assertEquals("It is midnight.", h.messages.store.getValue(handle.assistantMessageId).content)
        assertEquals(RunState.COMPLETED, h.runs.runs.getValue(handle.runId).state)
        assertTrue(h.runs.events.any { it.type == RunEventType.TOOL_OBSERVED })
    }

    @Test
    fun `an unanswered approval is a denial and the run still finishes`() = TestScopeHarness(
        listOf(
            flow {
                emit(ChatChunk.Tools(listOf(ToolProposal(0, "time.now", kotlinx.serialization.json.JsonObject(emptyMap()), "{}"))))
                emit(ChatChunk.Done(null, StopReason.TOOL_CALLS))
            },
            okStream("Understood, I did not run it.")
        )
    ) { h ->
        h.toolOutcome = { ctx ->
            h.approvals.request(
                ApprovalRequest(
                    runId = ctx.toolContext.runId, callId = ctx.call.callId, toolId = "time.now",
                    toolVersion = "1", toolTitle = "Time", risk = RiskLevel.REVERSIBLE_WRITE,
                    input = kotlinx.serialization.json.JsonObject(emptyMap()), humanSummary = "Run time.now",
                    hash = "hash-1", createdAtMillis = 0, expiresAtMillis = ApprovalRequest.TTL_MS
                )
            )
            StageOutcome.AwaitApproval("hash-1")
        }
        val handle = h.executor.start(RunRequest("cnv_1", "do it", useTools = true)).getOrNull()!!
        advanceUntilIdle()

        assertTrue(h.runs.events.any { it.type == RunEventType.TOOL_AWAITING_APPROVAL })
        assertTrue(h.runs.events.any { it.payloadJson.contains("EXPIRED") })
        assertTrue(h.runs.events.any { it.type == RunEventType.TOOL_FAILED })
        assertEquals(RunState.COMPLETED, h.runs.runs.getValue(handle.runId).state)
    }

    @Test
    fun `retry does not consume the model call budget of the next round`() = TestScopeHarness(
        listOf(
            flow { throw UltronError.TransientProvider("busy", 503) },
            okStream("fine")
        )
    ) { h ->
        val handle = h.executor.start(RunRequest("cnv_1", "hi")).getOrNull()!!
        advanceUntilIdle()
        // SIMPLE_CHAT allows exactly one logical model call; a retry must not trip it.
        assertEquals(RunState.COMPLETED, h.runs.runs.getValue(handle.runId).state)
    }
}
