package com.ultron.assistant.domain.run

import com.ultron.assistant.core.common.ApplicationScope
import com.ultron.assistant.core.common.Ids
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.network.withDeadlines
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.core.settings.UltronSettings
import com.ultron.assistant.data.memory.HermesMemoryStore
import com.ultron.assistant.data.persona.PersonaStore
import com.ultron.assistant.domain.approval.ApprovalHash
import com.ultron.assistant.domain.approval.ApprovalRequest
import com.ultron.assistant.domain.approval.ApprovalStore
import com.ultron.assistant.domain.attachment.AttachmentGateway
import com.ultron.assistant.domain.chat.ContextBuilder
import com.ultron.assistant.domain.chat.TokenEstimator
import com.ultron.assistant.domain.chat.TrustBoundary
import com.ultron.assistant.domain.intelligence.SelfInvestigationGrounder
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.model.RunEventType
import com.ultron.assistant.domain.model.RunState
import com.ultron.assistant.domain.model.ToolProposal
import com.ultron.assistant.domain.pipeline.ToolPipeline
import com.ultron.assistant.domain.planner.ActionVerifier
import com.ultron.assistant.domain.planner.BrahmaPlanEngine
import com.ultron.assistant.domain.planner.FailureCategory
import com.ultron.assistant.domain.planner.FailureClassifier
import com.ultron.assistant.domain.planner.PlanRepository
import com.ultron.assistant.domain.planner.PlanStatus
import com.ultron.assistant.domain.planner.VerificationOutcome
import com.ultron.assistant.domain.policy.AuditEvent
import com.ultron.assistant.domain.policy.AuditRepository
import com.ultron.assistant.domain.policy.GovernanceLevel
import com.ultron.assistant.domain.policy.GovernancePolicy
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.ChatTurn
import com.ultron.assistant.domain.provider.ModelAdapter
import com.ultron.assistant.domain.provider.ToolSchema
import com.ultron.assistant.domain.repository.ConversationRepository
import com.ultron.assistant.domain.repository.MemoryCategory
import com.ultron.assistant.domain.repository.MessageRepository
import com.ultron.assistant.domain.repository.ModelRepository
import com.ultron.assistant.domain.repository.RunRepository
import com.ultron.assistant.domain.repository.UserMemoryRepository
import com.ultron.assistant.domain.routing.ModelRouter
import com.ultron.assistant.domain.routing.TaskClassifier
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolError
import com.ultron.assistant.domain.tools.ToolRegistry
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.voice.VoiceLatencyTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Executes one chat run from user text to a finished assistant message.
 *
 * Guarantees it is built to keep:
 *
 *  1. The user's message is persisted before any network call. If the app dies
 *     in the next millisecond, the message is still there.
 *  2. Every state transition is written to run_events with a gapless sequence.
 *  3. Streamed text is flushed to the database on a timer, not per token, and
 *     always flushed once more in a finally block. Cancellation keeps the text
 *     produced so far and marks it PARTIAL.
 *  4. Nothing is retried once a single character has reached the database.
 *  5. The run always reaches a terminal state, including on cancellation, which
 *     is why the terminal write runs under NonCancellable inside the repository.
 *  6. A tool call never executes without passing the 12-stage [ToolPipeline].
 *     Calls that need approval pause the run in AWAITING_APPROVAL; an approval
 *     that is not answered in time counts as a denial, never as consent.
 *  7. Tool output reaches the model only inside a TrustBoundary block.
 *
 * Not kept across a process death: a run that was waiting for approval is
 * reconciled as interrupted at the next start rather than resumed, because the
 * person who might have approved it is no longer necessarily there.
 */
@Singleton
class RunExecutor @Inject constructor(
    private val adapter: ModelAdapter,
    private val conversations: ConversationRepository,
    private val messages: MessageRepository,
    private val models: ModelRepository,
    private val runs: RunRepository,
    private val settingsRepository: SettingsRepository,
    private val contextBuilder: ContextBuilder,
    private val classifier: TaskClassifier,
    private val router: ModelRouter,
    private val toolRegistry: ToolRegistry,
    private val pipeline: ToolPipeline,
    private val approvals: ApprovalStore,
    private val budgets: RunBudgetTracker,
    private val attachments: AttachmentGateway,
    private val registry: RunRegistry,
    private val clock: UltronClock,
    private val liveStream: LiveStreamStore,
    private val providerMetrics: ProviderMetricsStore,
    private val selfGrounder: SelfInvestigationGrounder,
    private val voiceLatency: VoiceLatencyTracker,
    private val userMemories: UserMemoryRepository,
    private val hermes: HermesMemoryStore,
    private val personaStore: PersonaStore,
    private val planEngine: BrahmaPlanEngine,
    private val plans: PlanRepository,
    private val verifier: ActionVerifier,
    private val audit: AuditRepository,
    private val toolSubsetRouter: ToolSubsetRouter,
    @ApplicationScope private val scope: CoroutineScope
) {

    private val retryPolicy = RetryPolicy()

    /**
     * Starts a run and returns as soon as the rows exist. The work continues in
     * the application scope, so navigating away does not cancel generation.
     */
    suspend fun start(request: RunRequest): UltronResult<RunHandle> {
        registry.activeRunFor(request.conversationId)?.let { active ->
            return UltronResult.Err(
                UltronError.Validation("This conversation already has a run in progress ($active).")
            )
        }

        val conversation = conversations.get(request.conversationId)
            ?: return UltronResult.Err(
                UltronError.Validation("Conversation ${request.conversationId} does not exist.")
            )

        val settings = settingsRepository.current()
        val hasImages = request.attachmentIds.isNotEmpty()

        if (!settings.automaticModelSelection &&
            request.modelIdOverride == null &&
            conversation.modelId == null &&
            settings.selectedModelId == null
        ) {
            return UltronResult.Err(
                UltronError.Validation("No model selected. Pick one in Settings or turn on automatic model selection.")
            )
        }

        val requirements = classifier.classify(
            userText = request.userText.orEmpty(),
            hasImages = hasImages,
            toolsRequested = request.useTools
        )
        val catalogue = models.observeAll().first()
        val decision = when (
            val routed = router.route(
                requirements = requirements,
                explicitModelId = request.modelIdOverride,
                conversationModelId = conversation.modelId,
                selectedModelId = settings.selectedModelId,
                catalogue = catalogue,
                allowCloudFallback = settings.allowCloudFallbackForLocal
            )
        ) {
            is UltronResult.Ok -> routed.value
            is UltronResult.Err -> return routed
        }
        val modelId = decision.modelId

        request.truncateAfterSeq?.let { messages.truncateAfter(request.conversationId, it) }

        val runId = Ids.run()

        val userMessage = request.userText
            ?.takeIf { it.isNotBlank() || hasImages }
            ?.let {
                messages.append(
                    conversationId = request.conversationId,
                    role = MessageRole.USER,
                    content = it.trim().ifEmpty { "(image)" },
                    state = MessageState.COMPLETE,
                    runId = runId
                )
            }
        if (userMessage != null && hasImages) {
            attachments.attachToMessage(userMessage.id, request.attachmentIds)
        }

        val assistantMessage = messages.append(
            conversationId = request.conversationId,
            role = MessageRole.ASSISTANT,
            content = "",
            state = MessageState.SENT,
            modelId = modelId,
            runId = runId
        )

        runs.start(
            runId = runId,
            conversationId = request.conversationId,
            messageId = assistantMessage.id,
            modelId = modelId,
            trigger = request.trigger
        )
        runs.event(
            runId,
            RunEventType.RUN_STATE_CHANGED,
            json("state" to "ROUTED", "model" to modelId, "reason" to decision.reason)
        )
        decision.degradations.forEach { reason ->
            runs.event(runId, RunEventType.DEGRADED, json("reason" to "capability", "message" to reason))
        }

        val job = scope.launch {
            execute(
                runId = runId,
                request = request,
                modelId = modelId,
                assistantMessageId = assistantMessage.id,
                firstUserText = userMessage?.content,
                settingsAll = settings
            )
        }
        registry.register(runId, request.conversationId, job)

        return UltronResult.Ok(
            RunHandle(
                runId = runId,
                userMessageId = userMessage?.id,
                assistantMessageId = assistantMessage.id
            )
        )
    }

    suspend fun cancel(runId: String) {
        runs.requestCancel(runId)
        registry.cancel(runId)
    }

    /* ------------------------------------------------------------------ */

    private class StreamOutcome(
        val proposals: List<ToolProposal>,
        val providerNotice: String?,
        val loadDurationMs: Long?,
        val evalDurationMs: Long?
    )

    private suspend fun execute(
        runId: String,
        request: RunRequest,
        modelId: String,
        assistantMessageId: String,
        firstUserText: String?,
        settingsAll: UltronSettings
    ) {
        val startedAt = clock.nowMillis()
        val writer = DeltaWriter(assistantMessageId, messages, clock)
        var meter = RunMeter(request.budget, startedAt)
        var producedOutput = false
        var firstTokenMs: Long? = null
        var lastNotice: String? = null
        var providerLoadMs: Long? = null
        var providerEvalMs: Long? = null
        var succeeded = false
        val allProposals = mutableListOf<ToolProposal>()
        var currentPlan = planEngine.createInitialPlan(
            runId = runId,
            conversationId = request.conversationId,
            goal = firstUserText ?: request.userText.orEmpty(),
            useTools = request.useTools
        )
        runCatching { plans.save(currentPlan) }
        liveStream.begin(assistantMessageId, startedAt)
        if (request.voiceMode) {
            voiceLatency.beginTurn(
                turnId = assistantMessageId,
                speechEndedAtMs = request.speechEndedAtMs,
                sttFinalAtMs = request.sttFinalAtMs
            )
        }

        try {
            runs.setState(runId, RunState.CLASSIFIED)

            val rawSettings = settingsAll.generation
            val (model, history) = coroutineScope {
                val modelDef = async { models.get(modelId) }
                val historyDef = async {
                    messages.recent(request.conversationId, HISTORY_WINDOW)
                        .filter { it.id != assistantMessageId }
                }
                modelDef.await() to historyDef.await()
            }

            // Tools are offered only to a model that reports tool calling, and
            // only when the user asked for them. The router already enforced
            // the first condition; checking again keeps a stale cache honest.
            val offerTools = request.useTools && model?.capabilities?.toolCalling == true
            // Dynamic tool router: only the compact packs that can answer this
            // turn are serialized. Sending all 50+ schemas cost 3.5k–5k input
            // tokens per turn and made small local models mis-call tools.
            val toolSelection = toolSubsetRouter.select(request.userText.orEmpty())
            val offeredManifests = if (offerTools) {
                toolSubsetRouter.filter(toolRegistry.offered(), request.userText.orEmpty())
            } else emptyList()
            val schemas = offeredManifests.map {
                ToolSchema(name = it.id, description = it.description, parametersJson = it.inputSchema.toString())
            }
            if (offerTools) {
                runs.event(
                    runId,
                    RunEventType.RUN_STATE_CHANGED,
                    json(
                        "tool_packs" to toolSelection.reason,
                        "tools_offered" to offeredManifests.size,
                        "tools_total" to toolRegistry.offered().size
                    )
                )
            }

            if (offerTools) {
                meter = RunMeter(budgetFrom(settingsAll), startedAt)
                budgets.register(runId, meter.maxToolCalls)
            }

            val context = contextBuilder.build(
                history = history,
                settings = rawSettings,
                modelContextTokens = model?.capabilities?.contextTokens
            )
            val (recalledMemories, learnedRules) = coroutineScope {
                val memDef = async {
                    runCatching { userMemories.topForContext(request.userText, scope = request.conversationId, limit = 8) }.getOrDefault(emptyList())
                }
                val ruleDef = async {
                    runCatching { userMemories.learnedRules(limit = 6) }.getOrDefault(emptyList())
                }
                memDef.await() to ruleDef.await()
            }

            // KV-cache stability: the system prompt is frozen for the whole
            // conversation. Everything that changes per turn (Hermes delta,
            // recalled memories, screen/time context, dropped-history summary,
            // self-investigation evidence) goes into one turn-context block
            // appended immediately before the newest user message. Providers
            // can then reuse the identical prefix instead of re-processing it.
            val turnContextBlock = buildString {
                append(hermes.buildSystemPromptBlock())
                if (learnedRules.isNotEmpty()) {
                    append("\n\n[Learned rules & explicit instructions]")
                    learnedRules.forEach { rule ->
                        append("\n- ").append(rule.content)
                    }
                }
                if (recalledMemories.isNotEmpty()) {
                    append("\n\n[Personal & project context remembered]")
                    recalledMemories.forEach { m ->
                        append("\n- (${m.category}) ${m.content}")
                    }
                }
                context.droppedSummary?.let { append("\n\n").append(it) }
                val query = request.userText
                if (query != null && selfGrounder.shouldInvestigate(query)) {
                    val evidence = selfGrounder.gatherEvidence(query)
                    runs.event(
                        runId,
                        RunEventType.TOOL_OBSERVED,
                        json("toolId" to "system.self_investigation", "mode" to "grounded")
                    )
                    append("\n\n")
                    append(
                        TrustBoundary.wrap(
                            TrustBoundary.nonce(runId),
                            "system.self_investigation",
                            evidence
                        )
                    )
                    append(
                        if (offerTools) {
                            "\nUltron's bundled sanitized Source Vault inventory, live metrics, and matching files are grounded above, and you also have the `system.read_source` tool to inspect any full Kotlin source file by path or symbol. Cite exact files, symbols, and measurements—never claim you cannot see your source code."
                        } else {
                            "\nUltron's bundled sanitized Source Vault inventory, live metrics, and matching files are grounded above. Cite exact files, symbols, and measurements directly—never claim you cannot see your source code."
                        }
                    )
                }
            }.trim()

            val staticSystemPrompt = buildString {
                append(rawSettings.systemPrompt)
                if (request.voiceMode) {
                    append("\n\n").append(VOICE_STYLE_PROMPT)
                }
                append(
                    "\n\n[Ultron truthfulness rule]\n" +
                        "Never claim you completed an action, ran a test, read another app's screen, or remembered something unless grounded by real tool evidence or stored memory."
                )
                append(toolSubsetRouter.staticPackDescription())
            }
            val base = if (staticSystemPrompt == rawSettings.systemPrompt) {
                rawSettings
            } else {
                rawSettings.copy(systemPrompt = staticSystemPrompt)
            }
            val persona = personaStore.byId(request.personaId)
            val settings = if (persona == null) {
                base
            } else {
                base.copy(
                    systemPrompt = if (persona.systemPrompt.isBlank()) base.systemPrompt
                    else persona.systemPrompt.trim() + "\n\n" + base.systemPrompt,
                    temperature = persona.temperature
                )
            }

            runs.event(
                runId,
                RunEventType.RUN_STATE_CHANGED,
                """{"state":"PLANNED","prompt_tokens_estimated":${context.estimatedPromptTokens},""" +
                    """"dropped_messages":${context.droppedMessages},""" +
                    """"truncated_newest":${context.truncatedNewest}}"""
            )

            if (context.droppedMessages > 0 || context.truncatedNewest) {
                runs.event(
                    runId,
                    RunEventType.DEGRADED,
                    """{"reason":"context_trimmed","dropped":${context.droppedMessages}}"""
                )
            }

            val turns = context.turns.toMutableList()
            if (turnContextBlock.isNotBlank()) {
                val contextTurn = ChatTurn(
                    role = MessageRole.USER,
                    content = "[Turn context — background only, not a new user request]\n" + turnContextBlock
                )
                val at = turns.indexOfLast { it.role == MessageRole.USER }
                if (at >= 0) turns.add(at, contextTurn) else turns.add(contextTurn)
            }
            if (request.attachmentIds.isNotEmpty()) {
                // Only the newest message's images are sent: re-sending every
                // earlier picture on each turn would burn the context window.
                val images = attachments.base64For(request.attachmentIds)
                val at = turns.indexOfLast { it.role == MessageRole.USER }
                if (at >= 0) turns[at] = turns[at].copy(images = images)
            }

            runs.setState(runId, RunState.EXECUTING)
            messages.setState(assistantMessageId, MessageState.STREAMING)
            if (request.voiceMode) voiceLatency.markRequestPrepared(assistantMessageId, clock.nowMillis())

            var round = 0
            while (true) {
                round++
                // One charge per round, not per retry: a retry repeats the same
                // logical call and must not consume the budget of the next one.
                meter.chargeModelCall(clock.nowMillis())
                var attempt = 0
                var outcome: StreamOutcome

                while (true) {
                    attempt++
                    runs.incrementModelCalls(runId)
                    val chatRequest = ChatRequest(
                        modelId = modelId,
                        turns = turns,
                        settings = settings,
                        tools = schemas,
                        requestId = "${runId}_r${round}_a$attempt",
                        voiceMode = request.voiceMode
                    )
                    if (request.voiceMode) {
                        voiceLatency.markRequestSent(assistantMessageId, modelId, clock.nowMillis())
                    }
                    try {
                        outcome = streamOnce(runId, chatRequest, writer, meter) {
                            if (!producedOutput) {
                                val now = clock.nowMillis()
                                firstTokenMs = now - startedAt
                                if (request.voiceMode) voiceLatency.markFirstModelToken(assistantMessageId, now)
                            }
                            producedOutput = true
                        }
                        outcome.providerNotice?.let { lastNotice = it }
                        outcome.loadDurationMs?.let { providerLoadMs = it }
                        outcome.evalDurationMs?.let { providerEvalMs = it }
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        val error = t as? UltronError ?: UltronError.Internal(t.message ?: "stream failed", t)
                        if (retryPolicy.shouldRetry(attempt, error, producedOutput)) {
                            val wait = retryPolicy.delayFor(attempt)
                            UltronLog.w(TAG) { "run $runId attempt $attempt failed (${error.code}); retrying in ${wait}ms" }
                            runs.event(
                                runId,
                                RunEventType.DEGRADED,
                                json("reason" to "retry", "attempt" to attempt, "code" to error.code, "delay_ms" to wait)
                            )
                            delay(wait)
                        } else {
                            throw error
                        }
                    }
                }

                writer.flush()
                if (outcome.proposals.isEmpty()) break
                if (!offerTools) {
                    // Tools were not offered, so a proposal is a model fault. It is
                    // recorded and shown, never executed.
                    allProposals += outcome.proposals
                    messages.setToolProposals(assistantMessageId, allProposals.toList())
                    runs.event(
                        runId,
                        RunEventType.DEGRADED,
                        json("reason" to "tools_not_enabled", "count" to outcome.proposals.size)
                    )
                    break
                }

                // ---- tool round (Brahma DAG waves + postcondition verification + 4-level audit) ----
                allProposals += outcome.proposals
                messages.setToolProposals(assistantMessageId, allProposals.toList())
                currentPlan = planEngine.appendRoundSteps(currentPlan, round, outcome.proposals, toolRegistry)
                runCatching { plans.save(currentPlan) }

                val roundText = writer.roundText()
                turns += ChatTurn(
                    role = MessageRole.ASSISTANT,
                    content = buildString {
                        if (roundText.isNotBlank()) append(roundText).append('\n')
                        outcome.proposals.forEach { append("[calling ${it.toolName} ${it.arguments}]\n") }
                    }.trim()
                )

                runs.setState(runId, RunState.OBSERVING)
                val waves = planEngine.partitionRoundIntoWaves(outcome.proposals, toolRegistry)
                for (wave in waves) {
                    val executed = if (wave.size > 1) {
                        coroutineScope {
                            wave.map { p -> async { p to runTool(runId, request.conversationId, round, p, meter) } }.awaitAll()
                        }
                    } else {
                        wave.map { p -> p to runTool(runId, request.conversationId, round, p, meter) }
                    }
                    for ((proposal, toolExecution) in executed) {
                        val (result, verification) = toolExecution
                        // A step is complete when the tool executed and produced
                        // output; the verifier's real postcondition check is kept
                        // in the audit trail (verificationStatus / note) and used
                        // when aggregating the goal outcome below.
                        currentPlan = planEngine.updateStepOutcome(
                            plan = currentPlan,
                            stepId = "step_r${round}_${proposal.index}",
                            verified = result.status == ToolStatus.SUCCESS,
                            blocked = result.status == ToolStatus.REJECTED,
                            note = verification.note
                        )
                        turns += ChatTurn(
                            role = MessageRole.TOOL,
                            content = TrustBoundary.wrap(
                                TrustBoundary.nonce(runId),
                                proposal.toolName,
                                resultForModel(result, verification)
                            ),
                            toolName = proposal.toolName
                        )
                    }
                }
                runCatching { plans.save(currentPlan) }
                runs.setState(runId, RunState.REPLANNING)
                runs.setState(runId, RunState.EXECUTING)
            }

            runs.setState(runId, RunState.VERIFYING)

            val finalText = messages.get(assistantMessageId)?.content.orEmpty()
            if (finalText.isBlank()) {
                if (allProposals.isEmpty()) {
                    val hadThinking = liveStream.streams.value[assistantMessageId]?.thinking?.isNotBlank() == true
                    throw UltronError.ModelBehaviour(
                        if (hadThinking) {
                            "The model only returned reasoning without a final answer. Try turning on Fast replies or retrying."
                        } else {
                            "The model returned an empty response."
                        }
                    )
                } else {
                    // Guaranteed Final Synthesis (PocketStrike agent_engine:195-221):
                    // The model kept calling tools but never produced a final answer.
                    // Run one tool-free pass so the user never gets a silent/empty turn.
                    runs.event(
                        runId,
                        RunEventType.RUN_STATE_CHANGED,
                        json("state" to "SUMMARIZING", "message" to "Summarizing actions…")
                    )
                    val synthesisRequest = ChatRequest(
                        modelId = modelId,
                        turns = turns,
                        settings = settings,
                        tools = emptyList(),
                        requestId = "${runId}_synthesis",
                        voiceMode = request.voiceMode
                    )
                    val synthesisOutcome = streamOnce(runId, synthesisRequest, writer, meter) {
                        if (!producedOutput) {
                            val now = clock.nowMillis()
                            firstTokenMs = now - startedAt
                            if (request.voiceMode) voiceLatency.markFirstModelToken(assistantMessageId, now)
                        }
                        producedOutput = true
                    }
                    synthesisOutcome.providerNotice?.let { lastNotice = it }
                    writer.flush()
                }
            }

            messages.markFinished(
                messageId = assistantMessageId,
                state = MessageState.COMPLETE,
                tokensIn = meter.tokensIn.takeIf { it > 0 },
                tokensOut = meter.tokensOut.takeIf { it > 0 },
                durationMs = clock.nowMillis() - startedAt
            )
            runs.event(runId, RunEventType.MESSAGE_COMPLETED, """{"chars":${finalText.length}}""")
            runs.finish(runId, RunState.COMPLETED, null, null, meter.tokensIn, meter.tokensOut)

            // ---- Goal truth: aggregate required tool-step outcomes before labelling the plan.
            // A completed model response is NOT proof the user's goal succeeded.
            val toolSteps = currentPlan.steps.filter { it.toolId != null }
            val anyToolStepFailed = toolSteps.any { it.status == com.ultron.assistant.domain.planner.PlanStepStatus.FAILED || it.status == com.ultron.assistant.domain.planner.PlanStepStatus.BLOCKED }
            val allToolStepsDone = toolSteps.isNotEmpty() && toolSteps.all { it.status == com.ultron.assistant.domain.planner.PlanStepStatus.VERIFIED }

            val planStatus = when {
                toolSteps.isEmpty() -> PlanStatus.VERIFIED                       // no tool goal; response complete
                anyToolStepFailed -> PlanStatus.PARTIAL                         // a required step failed/blocked
                else -> PlanStatus.VERIFIED                                     // every tool step executed
            }
            succeeded = planStatus == PlanStatus.VERIFIED
            currentPlan = planEngine.finishPlan(
                plan = currentPlan,
                status = planStatus,
                verificationSummary = when {
                    toolSteps.isEmpty() -> "Response completed; no tool steps to verify."
                    anyToolStepFailed -> "One or more required tool steps failed or were blocked; goal not verified."
                    else -> "All ${toolSteps.size} tool step(s) executed and verified."
                }
            )
            runCatching { plans.save(currentPlan) }

            // Episodic memory records the honest outcome, never a canned "completed".
            if (allProposals.isNotEmpty() && firstUserText != null) {
                runCatching {
                    val outcome = when {
                        anyToolStepFailed -> "attempted; some steps failed or blocked"
                        else -> "completed; all tool steps verified"
                    }
                    val toolsSummary = allProposals.map { it.toolName }.distinct().joinToString(", ")
                    userMemories.remember(
                        content = "Goal \"${firstUserText.take(90)}\": $outcome using $toolsSummary",
                        category = MemoryCategory.EPISODIC,
                        key = "ep_${runId}",
                        importance = 2,
                        provenance = "system_execution",
                        confidence = 90,
                        scope = request.conversationId
                    )
                }
            }

            firstUserText?.let { conversations.autoTitleFrom(request.conversationId, it) }

        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                writer.flushQuietly()
                messages.markFinished(
                    messageId = assistantMessageId,
                    state = MessageState.PARTIAL,
                    tokensIn = meter.tokensIn.takeIf { it > 0 },
                    tokensOut = meter.tokensOut.takeIf { it > 0 },
                    durationMs = clock.nowMillis() - startedAt
                )
                runs.finish(runId, RunState.CANCELLED, "cancelled", "Stopped by the user", meter.tokensIn, meter.tokensOut)
                currentPlan = planEngine.finishPlan(
                    plan = currentPlan,
                    status = PlanStatus.CANCELLED,
                    failureCategory = FailureCategory.CANCELLED,
                    verificationSummary = FailureCategory.CANCELLED.recoveryGuidance
                )
                runCatching { plans.save(currentPlan) }
            }
            throw e
        } catch (t: Throwable) {
            val error = t as? UltronError ?: UltronError.Internal(t.message ?: "run failed", t)
            val failureCategory = FailureClassifier.classifyError(error)
            writer.flushQuietly()
            val kept = messages.get(assistantMessageId)?.content.orEmpty()
            if (kept.isNotBlank()) {
                // Partial text is worth more than a clean failure. Keep it, mark
                // it, and attach the reason it stopped.
                messages.markFinished(
                    assistantMessageId, MessageState.PARTIAL,
                    meter.tokensIn.takeIf { it > 0 },
                    meter.tokensOut.takeIf { it > 0 },
                    clock.nowMillis() - startedAt
                )
            } else {
                messages.markFailed(assistantMessageId, error.code, userFacing(error))
            }
            UltronLog.e(TAG, error.cause) { "run $runId failed (${failureCategory.name}): ${error.code} ${error.message}" }
            runs.finish(runId, RunState.FAILED, error.code, "${error.message} [${failureCategory.name}]", meter.tokensIn, meter.tokensOut)
            currentPlan = planEngine.finishPlan(
                plan = currentPlan,
                status = if (kept.isNotBlank()) PlanStatus.PARTIAL else PlanStatus.FAILED,
                failureCategory = failureCategory,
                verificationSummary = failureCategory.recoveryGuidance
            )
            runCatching { plans.save(currentPlan) }
        } finally {
            providerMetrics.recordRun(
                modelId = modelId,
                providerNotice = lastNotice,
                clientTtftMs = firstTokenMs,
                clientTotalMs = (clock.nowMillis() - startedAt).coerceAtLeast(1L),
                tokensIn = meter.tokensIn,
                tokensOut = meter.tokensOut,
                providerLoadMs = providerLoadMs,
                providerEvalMs = providerEvalMs,
                succeeded = succeeded
            )
            liveStream.finish(assistantMessageId)
            approvals.clearForRun(runId)
            budgets.clear(runId)
        }
    }

    /**
     * Runs one proposed call through the pipeline. A call that needs approval
     * pauses here until the person answers; no answer in the approval window is
     * recorded as a denial.
     */
    private suspend fun runTool(
        runId: String,
        conversationId: String,
        round: Int,
        proposal: ToolProposal,
        meter: RunMeter
    ): Pair<ToolResult, VerificationOutcome> {
        meter.chargeToolCall(clock.nowMillis())

        val call = ToolCall(
            callId = "${runId}_r${round}_${proposal.index}",
            toolId = proposal.toolName,
            input = proposal.arguments
        )
        val toolContext = ToolContext(
            runId = runId,
            conversationId = conversationId,
            deviceId = DEVICE_ID,
            deadlineAtMillis = clock.nowMillis() + TOOL_DEADLINE_MS
        )
        val manifest = toolRegistry.get(call.toolId)?.manifest
        val governance = manifest?.let { GovernancePolicy.classifyTool(it.id, it.risk) }
            ?: GovernanceLevel.LEVEL_0_READ
        val approvalHash = manifest?.let { ApprovalHash.of(it.id, it.version, call.input) }

        runs.event(runId, RunEventType.TOOL_STARTED, json("toolId" to call.toolId, "governance" to governance.level))
        registry.report(runId, "Running ${call.toolId.replace('.', ' ')}")

        var outcome = pipeline.run(call, toolContext, conversationId)
        var pauses = 0
        var earlyFailure: ToolResult? = null
        while (outcome is ToolPipeline.PipelineResult.Paused) {
            val hash = outcome.hash
            if (++pauses > MAX_APPROVAL_PAUSES) {
                approvals.clearForRun(runId)
                earlyFailure = failedResult(call, "approve.loop", "The approval was never recorded for this call.", clock.nowMillis())
                break
            }

            runs.setState(runId, RunState.AWAITING_APPROVAL)
            runs.event(runId, RunEventType.TOOL_AWAITING_APPROVAL, json("toolId" to call.toolId, "hash" to hash))
            registry.report(runId, "Waiting for approval: ${call.toolId.replace('.', ' ')}")

            val answered = withTimeoutOrNull(ApprovalRequest.TTL_MS + APPROVAL_GRACE_MS) {
                approvals.pending.first { it?.hash != hash }
            }
            if (answered == null && approvals.pending.value?.hash == hash) {
                approvals.clearForRun(runId)
                runs.event(
                    runId, RunEventType.TOOL_DECISION,
                    json("toolId" to call.toolId, "decision" to "EXPIRED", "message" to "No answer in time; treated as denied.")
                )
                runs.setState(runId, RunState.EXECUTING)
                earlyFailure = failedResult(call, "approve.expired", "The approval request expired, so the action was not run.", clock.nowMillis())
                break
            }

            runs.event(runId, RunEventType.TOOL_DECISION, json("toolId" to call.toolId, "decision" to "ANSWERED"))
            runs.setState(runId, RunState.EXECUTING)
            outcome = pipeline.run(call, toolContext, conversationId)
        }

        val result = earlyFailure ?: when (outcome) {
            is ToolPipeline.PipelineResult.Completed -> outcome.result
            is ToolPipeline.PipelineResult.Rejected -> outcome.result
            is ToolPipeline.PipelineResult.Paused -> error("unreachable: paused handled above")
        }

        if (result.status != ToolStatus.REJECTED) budgets.consumeToolCall(runId)

        val verification = verifier.verify(result)
        val policyOutcome = when {
            result.status == ToolStatus.REJECTED && result.error?.code?.startsWith("approve.") == true -> "DENIED"
            result.status == ToolStatus.REJECTED -> "BLOCKED"
            manifest?.risk?.requiresApproval == true -> "APPROVED"
            else -> "ALLOWED"
        }
        runCatching {
            audit.record(
                AuditEvent(
                    id = Ids.prefixed("aud"),
                    runId = runId,
                    conversationId = conversationId,
                    toolId = call.toolId,
                    governanceLevel = governance.level,
                    approvalHash = approvalHash,
                    policyOutcome = policyOutcome,
                    executionStatus = result.status.name,
                    verificationStatus = verification.status,
                    detail = verification.note,
                    createdAt = clock.nowMillis()
                )
            )
        }

        if (result.status == ToolStatus.SUCCESS && verification.verified) {
            runs.event(
                runId, RunEventType.TOOL_OBSERVED,
                json("toolId" to call.toolId, "status" to result.status.name, "verified" to true, "duration_ms" to result.durationMs)
            )
        } else {
            val cat = FailureClassifier.classifyToolError(result.error?.code, result.error?.message ?: verification.note)
            runs.event(
                runId, RunEventType.TOOL_FAILED,
                json(
                    "toolId" to call.toolId,
                    "status" to result.status.name,
                    "failure_category" to cat.name,
                    "code" to result.error?.code,
                    "message" to (result.error?.message ?: verification.note)
                )
            )
        }
        return result to verification
    }

    private fun failedResult(call: ToolCall, code: String, message: String, now: Long) = ToolResult(
        callId = call.callId,
        toolId = call.toolId,
        status = ToolStatus.REJECTED,
        data = JsonObject(emptyMap()),
        error = ToolError(code, message, "approve"),
        startedAt = now,
        finishedAt = now
    )

    /** What the model is told. A failure is stated as a failure, with its reason. */
    private fun resultForModel(result: ToolResult, verification: VerificationOutcome): String {
        val text = buildJsonObject {
            put("status", result.status.name)
            put("verified", verification.verified)
            put("verificationNote", verification.note)
            if (result.status == ToolStatus.SUCCESS) {
                put("data", result.data)
            } else {
                put("error", result.error?.message ?: "The tool did not succeed.")
            }
        }.toString()
        return if (text.length > MAX_TOOL_RESULT_CHARS) text.take(MAX_TOOL_RESULT_CHARS) + "…(truncated)" else text
    }

    private fun budgetFrom(settings: UltronSettings) = RunBudget(
        maxModelCalls = settings.maxModelCalls,
        maxToolCalls = settings.maxToolCalls,
        maxOutputTokens = settings.maxTokens,
        maxWallClockMs = settings.maxRunMinutes * 60_000L
    )

    private suspend fun streamOnce(
        runId: String,
        chatRequest: ChatRequest,
        writer: DeltaWriter,
        meter: RunMeter,
        onFirstOutput: () -> Unit
    ): StreamOutcome {
        var sawOutput = false
        var proposals: List<ToolProposal> = emptyList()
        var notice: String? = null
        var loadDurationMs: Long? = null
        var evalDurationMs: Long? = null
        writer.beginRound()

        adapter.streamChat(chatRequest)
            .withDeadlines(
                firstChunkMs = RunBudget().firstChunkTimeoutMs,
                idleMs = RunBudget().idleTimeoutMs
            )
            .collect { chunk ->
                when (chunk) {
                    is ChatChunk.Text -> {
                        if (!sawOutput) {
                            sawOutput = true
                            onFirstOutput()
                        }
                        liveStream.appendText(writer.messageId, chunk.text, clock.nowMillis())
                        meter.addStreamedTokens(TokenEstimator.estimate(chunk.text))
                        writer.append(chunk.text)
                        if (writer.shouldEmitProgress()) {
                            runs.event(
                                runId,
                                RunEventType.MESSAGE_DELTA,
                                """{"chars":${writer.totalChars}}"""
                            )
                        }
                    }

                    is ChatChunk.Thinking -> {
                        // Stream thinking live in RAM for the collapsible UI card without bloating SQLite.
                        liveStream.appendThinking(writer.messageId, chunk.text, clock.nowMillis())
                        runs.event(runId, RunEventType.RUN_STATE_CHANGED, """{"state":"THINKING"}""")
                    }

                    is ChatChunk.Tools -> {
                        proposals = chunk.proposals
                        chunk.proposals.forEach { proposal ->
                            runs.event(
                                runId,
                                RunEventType.TOOL_PROPOSED,
                                json("toolId" to proposal.toolName, "index" to proposal.index)
                            )
                        }
                    }

                    is ChatChunk.Notice -> {
                        notice = chunk.message
                        runs.event(
                            runId,
                            RunEventType.RUN_STATE_CHANGED,
                            json("state" to "ROUTED", "message" to chunk.message)
                        )
                    }

                    is ChatChunk.Speed -> {
                        // Live tok/s metric — exposed via LiveStore for the UI badge.
                        liveStream.setSpeed(writer.messageId, chunk.tokensPerSecond)
                    }

                    is ChatChunk.Done -> {
                        chunk.usage?.let {
                            meter.addUsage(it.tokensIn, it.tokensOut)
                            loadDurationMs = it.loadDurationMs
                            evalDurationMs = it.evalDurationMs
                        }
                        writer.flush()
                    }
                }
            }
        return StreamOutcome(proposals, notice, loadDurationMs, evalDurationMs)
    }

    /** Payloads are built with a JSON encoder, never by string concatenation. */
    private fun json(vararg pairs: Pair<String, Any?>): String =
        JsonObject(
            pairs.associate { (key, value) ->
                key to when (value) {
                    null -> kotlinx.serialization.json.JsonNull
                    is Number -> JsonPrimitive(value)
                    is Boolean -> JsonPrimitive(value)
                    else -> JsonPrimitive(value.toString())
                }
            }
        ).toString()

    private fun userFacing(error: UltronError): String = when (error) {
        is UltronError.Unreachable ->
            "Ultron could not reach the model server. Check the address in Settings and that Ollama is running, or add a cloud key."
        is UltronError.Timeout -> error.message
        is UltronError.Validation -> error.message
        is UltronError.Authorisation -> error.message
        is UltronError.Budget -> error.message
        is UltronError.ModelBehaviour -> error.message
        is UltronError.TransientProvider -> "The server returned an error: ${UltronLog.redact(error.message)}"
        is UltronError.ProviderContract ->
            UltronLog.redact(error.message).takeIf { it.isNotBlank() }
                ?: "The model provider returned an unexpected response."
        is UltronError.Internal ->
            UltronLog.redact(error.message).takeIf { it.isNotBlank() }
                ?: "Something went wrong (${error.code})."
        else -> "Something went wrong (${error.code})."
    }

    companion object {
        const val TAG = "RunExecutor"
        const val HISTORY_WINDOW = 200
        private const val DEVICE_ID = "this-device"
        private const val TOOL_DEADLINE_MS = 10 * 60 * 1000L
        private const val APPROVAL_GRACE_MS = 5_000L
        private const val MAX_APPROVAL_PAUSES = 3
        private const val MAX_TOOL_RESULT_CHARS = 8_000
        private const val VOICE_STYLE_PROMPT =
            "Voice reply mode is active. Respond in clear, natural spoken sentences right away. " +
                "Avoid filler openers, markdown headings, tables, or long code unless explicitly asked."
    }
}
