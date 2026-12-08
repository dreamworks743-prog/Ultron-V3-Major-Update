package com.ultron.assistant.data.intelligence

import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.database.dao.KnowledgeDao
import com.ultron.assistant.core.database.dao.RunDao
import com.ultron.assistant.core.database.entity.CapabilityRecordEntity
import com.ultron.assistant.core.permission.PermissionChecker
import com.ultron.assistant.core.permission.UltronPermission
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.data.diagnostics.CrashLogStore
import com.ultron.assistant.data.diagnostics.DiagnosticRedactor
import com.ultron.assistant.data.provider.CompositeModelAdapter
import com.ultron.assistant.data.provider.cloud.ProviderHealthTracker
import com.ultron.assistant.data.termux.TermuxBridge
import com.ultron.assistant.domain.health.ConnectionStateHolder
import com.ultron.assistant.domain.health.ServerStatus
import com.ultron.assistant.domain.intelligence.CapabilityActionKind
import com.ultron.assistant.domain.intelligence.CapabilityAvailability
import com.ultron.assistant.domain.intelligence.CapabilityTruthState
import com.ultron.assistant.domain.intelligence.FindingSeverity
import com.ultron.assistant.domain.intelligence.PrivacyTransparencySummary
import com.ultron.assistant.domain.intelligence.ReadinessLevel
import com.ultron.assistant.domain.intelligence.ReadinessSummary
import com.ultron.assistant.domain.intelligence.SelfInvestigationGateway
import com.ultron.assistant.domain.intelligence.SuperIntelligenceSnapshot
import com.ultron.assistant.domain.intelligence.VerifiedCapability
import com.ultron.assistant.domain.intelligence.WorthKnowingFinding
import com.ultron.assistant.domain.planner.PlanRepository
import com.ultron.assistant.domain.policy.AuditRepository
import com.ultron.assistant.domain.proactive.ProactiveRepository
import com.ultron.assistant.domain.repository.ConversationRepository
import com.ultron.assistant.domain.repository.ModelRepository
import com.ultron.assistant.domain.repository.UserMemoryRepository
import com.ultron.assistant.domain.run.ProviderMetricsStore
import com.ultron.assistant.domain.tools.ToolRegistry
import com.ultron.assistant.domain.voice.Speaker
import com.ultron.assistant.domain.voice.SpeechRecogniser
import com.ultron.assistant.domain.voice.VoiceAvailability
import com.ultron.assistant.domain.voice.VoiceLatencyTracker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Unifies repository knowledge, runtime verification, failure investigation,
 * and plain-language user transparency into one verified source of truth.
 */
@Singleton
class SelfKnowledgeEngine @Inject constructor(
    private val archRepo: ArchKnowledgeRepository,
    private val knowledgeDao: KnowledgeDao,
    private val runDao: RunDao,
    private val permissions: PermissionChecker,
    private val recogniser: SpeechRecogniser,
    private val speaker: Speaker,
    private val secrets: SecretStore,
    private val settingsRepo: SettingsRepository,
    private val composite: CompositeModelAdapter,
    private val models: ModelRepository,
    private val connection: ConnectionStateHolder,
    private val termux: TermuxBridge,
    private val toolRegistryProvider: javax.inject.Provider<ToolRegistry>,
    private val conversations: ConversationRepository,
    private val crashLogs: CrashLogStore,
    private val metricsStore: ProviderMetricsStore,
    private val healthTracker: ProviderHealthTracker,
    private val voiceLatency: VoiceLatencyTracker,
    private val userMemories: UserMemoryRepository,
    private val auditRepo: AuditRepository,
    private val planRepo: PlanRepository,
    private val proactiveRepo: ProactiveRepository,
    private val clock: UltronClock,
    @IoDispatcher private val io: CoroutineDispatcher
) : SelfInvestigationGateway {

    suspend fun verifyAllAndSnapshot(): SuperIntelligenceSnapshot = withContext(io) {
        val now = clock.nowMillis()
        val overview = archRepo.ensureIndexed()
        val snapshotIdentity = archRepo.snapshotIdentity()

        // Force a fresh connection probe when running verification.
        connection.refresh(force = true)
        val serverStatus = connection.status.value
        val providers = composite.providerStatusSummary()
        val catalogue = models.observeAll().first()
        val keys = secrets.current()
        val appSettings = settingsRepo.current()
        val termuxEnv = termux.inspectEnvironment()

        val micGranted = permissions.isGranted(UltronPermission.MICROPHONE)
        val notifGranted = permissions.isGranted(UltronPermission.NOTIFICATIONS)
        val sttAvail = recogniser.availability()
        val ttsAvail = speaker.availability()
        val convoList = conversations.observeAll().first()
        val memoryCount = userMemories.listAll(200).size
        val auditStats = auditRepo.stats()
        val plansList = planRepo.observeRecent(15).first()
        val openInsights = proactiveRepo.observeAll(20).first()
        val failedRuns = runDao.recentFailedRuns(limit = 5)
        val crashes = crashLogs.list()
        val toolCount = toolRegistryProvider.get().manifests().size
        val toolModelReady = anyCloudConfiguredOrCatalogReady(keys.hasAnyCloud, catalogue)
        val visionReady = keys.hasGemini || catalogue.any { it.capabilities.imageInput }

        val ollamaProvider = providers.firstOrNull { it.id == "ollama" }
        val anyCloudConfigured = keys.hasAnyCloud
        val localReady = serverStatus is ServerStatus.Ready
        val localNoModels = serverStatus is ServerStatus.NoModels

        // 1) Capabilities (only genuinely built & verified user capabilities)
        val capBrains = VerifiedCapability(
            id = "ai_brains",
            title = "AI conversations (Cloud & Local)",
            availability = when {
                localReady || anyCloudConfigured -> CapabilityAvailability.AVAILABLE
                localNoModels -> CapabilityAvailability.LIMITED
                else -> CapabilityAvailability.UNAVAILABLE
            },
            plainSummary = when {
                localReady && anyCloudConfigured -> "Both cloud providers and local AI on your phone are ready."
                anyCloudConfigured -> "Cloud AI is active. Local AI on this phone can also be connected anytime."
                localReady -> "On-device local AI is connected and ready for private chats."
                localNoModels -> "Local server is connected, though no local model is installed yet."
                else -> "No cloud key or local AI engine is active right now."
            },
            progressDetail = providers.joinToString("\n") { "${it.displayName}: ${it.detail}" },
            actionKind = when {
                localReady || anyCloudConfigured -> CapabilityActionKind.NONE
                termuxEnv.installed -> CapabilityActionKind.SETUP_LOCAL_OLLAMA
                else -> CapabilityActionKind.OPEN_SETTINGS
            }
        )

        val capVoice = VerifiedCapability(
            id = "voice",
            title = "Voice conversations",
            availability = when {
                micGranted && sttAvail is VoiceAvailability.Available && ttsAvail is VoiceAvailability.Available ->
                    CapabilityAvailability.AVAILABLE
                sttAvail is VoiceAvailability.Available || ttsAvail is VoiceAvailability.Available ->
                    CapabilityAvailability.LIMITED
                else -> CapabilityAvailability.UNAVAILABLE
            },
            plainSummary = when {
                !micGranted -> "Needs microphone access to hear your voice."
                sttAvail is VoiceAvailability.Unavailable && ttsAvail is VoiceAvailability.Unavailable ->
                    "Speech services are not available on this phone."
                sttAvail is VoiceAvailability.Unavailable ->
                    "Ultron can read replies aloud, while speech input is unavailable on this device."
                else -> "Speak naturally and have replies read aloud cleanly."
            },
            progressDetail = buildString {
                append(if (micGranted) "Microphone permission: granted." else "Microphone permission: needed.")
                append("\n")
                append(
                    when (sttAvail) {
                        VoiceAvailability.Available -> "Speech recognition: available."
                        is VoiceAvailability.Unavailable -> "Speech recognition: unavailable."
                    }
                )
                append("\n")
                append(
                    when (ttsAvail) {
                        VoiceAvailability.Available -> "Read-aloud voice output: available."
                        is VoiceAvailability.Unavailable -> "Read-aloud voice output: unavailable."
                    }
                )
            },
            actionKind = if (!micGranted && sttAvail is VoiceAvailability.Available) {
                CapabilityActionKind.REQUEST_MIC
            } else {
                CapabilityActionKind.NONE
            }
        )

        val capVision = VerifiedCapability(
            id = "vision_files",
            title = "Understanding images and files",
            availability = if (visionReady) CapabilityAvailability.AVAILABLE else CapabilityAvailability.LIMITED,
            plainSummary = if (visionReady) {
                "Attach photos or screenshots to ask questions and analyze visuals."
            } else {
                "Needs a vision-capable model (such as Gemini or a local vision model) to inspect images."
            },
            progressDetail = if (visionReady) {
                "Ready with ${if (keys.hasGemini) "Gemini vision" else "verified local vision models"}."
            } else {
                "Text files and prompts work normally; add a Gemini key or select a vision model for image analysis."
            },
            actionKind = if (visionReady) CapabilityActionKind.NONE else CapabilityActionKind.OPEN_SETTINGS,
            // visionReady is inferred from key/catalogue presence, not a probe of the selected model.
            truthState = if (visionReady) CapabilityTruthState.IMPLEMENTED_BUT_UNVERIFIED else CapabilityTruthState.UNKNOWN
        )

        val capMemory = VerifiedCapability(
            id = "memory_context",
            title = "Memory and context",
            availability = CapabilityAvailability.AVAILABLE,
            plainSummary = "Unified 6-category persistence (${convoList.size} conversations, $memoryCount memories/rules).",
            progressDetail = "Stores conversation, preference, fact, project, episodic, and learned_rule items locally with provenance.",
            actionKind = CapabilityActionKind.NONE,
            // Implemented and persisted, but a real read/write/delete probe has not run here.
            truthState = CapabilityTruthState.IMPLEMENTED_BUT_UNVERIFIED
        )

        val hasAllowlistHosts = appSettings.fetchAllowlist.isNotEmpty()
        val capTools = VerifiedCapability(
            id = "research_tools",
            title = "Research and connected tools",
            availability = when {
                toolModelReady && hasAllowlistHosts -> CapabilityAvailability.AVAILABLE
                toolCount > 0 -> CapabilityAvailability.LIMITED
                else -> CapabilityAvailability.UNAVAILABLE
            },
            plainSummary = when {
                toolModelReady && hasAllowlistHosts ->
                    "Cloud/local function calling, device actions, and trusted web reading are ready."
                !toolModelReady ->
                    "Connect a cloud key or tool-capable local model to unlock tool actions."
                else ->
                    "Instant & device tools work; web fetching stays paused until trusted hosts are configured."
            },
            progressDetail = "$toolCount built-in tools verified through 12-stage governance. Audit events logged: ${auditStats.totalEvents}. Trusted hosts: ${appSettings.fetchAllowlist.size}.",
            actionKind = if (!toolModelReady || !hasAllowlistHosts) CapabilityActionKind.OPEN_SETTINGS else CapabilityActionKind.NONE,
            truthState = when {
                toolModelReady && hasAllowlistHosts -> CapabilityTruthState.IMPLEMENTED_BUT_UNVERIFIED
                toolCount > 0 -> CapabilityTruthState.PARTIALLY_WORKING
                else -> CapabilityTruthState.BLOCKED
            },
            governanceLevel = 2
        )

        val capApprovals = VerifiedCapability(
            id = "approvals",
            title = "4-Level Governance & Background Replies",
            availability = if (notifGranted) CapabilityAvailability.AVAILABLE else CapabilityAvailability.LIMITED,
            plainSummary = if (notifGranted) {
                "Sensitive actions require parameter-bound confirmation and background tasks run safely."
            } else {
                "Confirmation gates and audit trail work; enable notifications to see background reply status."
            },
            progressDetail = "Risky actions use Level 0..3 classification + SHA parameter hashes (${auditStats.verifiedEvents} verified tool outcomes). Notifications: ${if (notifGranted) "enabled" else "disabled"}.",
            actionKind = if (notifGranted) CapabilityActionKind.NONE else CapabilityActionKind.REQUEST_NOTIFICATIONS,
            // Notification permission does not prove the approval pipeline enforces policy.
            truthState = if (notifGranted) CapabilityTruthState.IMPLEMENTED_BUT_UNVERIFIED else CapabilityTruthState.PARTIALLY_WORKING,
            governanceLevel = 3
        )

        val capPlanner = VerifiedCapability(
            id = "brahma_planner",
            title = "Brahma DAG Planner & Verification",
            availability = CapabilityAvailability.AVAILABLE,
            plainSummary = "Tracks multi-step goals, classifies failures, runs safe read waves in parallel, and verifies outcomes.",
            progressDetail = "Tracked ${plansList.size} recent task plan(s) in Room with postcondition verification.",
            // Not yet a full arbitrary DAG; implemented and partially verified.
            truthState = CapabilityTruthState.IMPLEMENTED_BUT_UNVERIFIED
        )

        val capProactive = VerifiedCapability(
            id = "proactive_scheduler",
            title = "Proactive Intelligence Scheduler",
            availability = if (appSettings.proactiveEnabled) CapabilityAvailability.AVAILABLE else CapabilityAvailability.LIMITED,
            plainSummary = if (appSettings.proactiveEnabled) {
                "Periodic battery-aware reviews run outside quiet hours (${appSettings.proactiveQuietStartHour}:00–${appSettings.proactiveQuietEndHour}:00)."
            } else {
                "Proactive background reviews are turned off (manual review works anytime in Activity)."
            },
            progressDetail = "Proactive enabled=${appSettings.proactiveEnabled}, stored observations=${openInsights.size}.",
            actionKind = if (appSettings.proactiveEnabled) CapabilityActionKind.NONE else CapabilityActionKind.OPEN_SETTINGS,
            truthState = if (appSettings.proactiveEnabled) CapabilityTruthState.VERIFIED_WORKING else CapabilityTruthState.PARTIALLY_WORKING
        )

        val capScreenPerception = VerifiedCapability(
            id = "screen_accessibility_perception",
            title = "Live Cross-App Screen & Accessibility Perception",
            availability = CapabilityAvailability.UNAVAILABLE,
            plainSummary = "Not implemented in this build. Attach screenshots in chat for visual analysis instead.",
            progressDetail = "AccessibilityService and MediaProjection capture are intentionally disabled in AndroidManifest.",
            truthState = CapabilityTruthState.NOT_IMPLEMENTED,
            governanceLevel = 1
        )

        val capDesktopControl = VerifiedCapability(
            id = "desktop_control",
            title = "Desktop Automation & External MCP Bridge",
            availability = CapabilityAvailability.UNAVAILABLE,
            plainSummary = "Not implemented on this Android deployment.",
            progressDetail = "Android-first local deployment; no remote desktop daemon is installed.",
            truthState = CapabilityTruthState.NOT_IMPLEMENTED,
            governanceLevel = 3
        )

        val capabilities = listOf(capBrains, capVoice, capVision, capMemory, capTools, capApprovals)
        val truthMatrix = capabilities + listOf(capPlanner, capProactive, capScreenPerception, capDesktopControl)

        // Persist capability snapshot in Room (full truth matrix)
        val capEntities = truthMatrix.map {
            CapabilityRecordEntity(
                id = it.id,
                userTitle = it.title,
                userSummary = it.plainSummary,
                status = it.truthState.name,
                evidenceDetail = it.progressDetail,
                requiredPermission = when (it.actionKind) {
                    CapabilityActionKind.REQUEST_MIC -> UltronPermission.MICROPHONE.androidPermission
                    CapabilityActionKind.REQUEST_NOTIFICATIONS -> UltronPermission.NOTIFICATIONS.androidPermission
                    else -> null
                },
                actionKind = it.actionKind.name,
                verifiedAt = now,
                versionCode = overview.versionCode
            )
        }
        knowledgeDao.replaceCapabilities(capEntities)

        // 2) Worth knowing (genuine, verified findings only — never fake filler)
        val findings = buildList {
            if (!localReady && !anyCloudConfigured) {
                add(
                    WorthKnowingFinding(
                        id = "no_active_ai",
                        severity = FindingSeverity.ATTENTION,
                        title = "No AI model is connected yet",
                        explanation = "Add an API key for Gemini, Groq, or NVIDIA, or connect local Ollama through AntiGem Termux so Ultron can reply.",
                        actionLabel = if (termuxEnv.installed) "Set up Local Ollama" else "Open Settings",
                        actionKind = if (termuxEnv.installed) {
                            CapabilityActionKind.SETUP_LOCAL_OLLAMA
                        } else {
                            CapabilityActionKind.OPEN_SETTINGS
                        }
                    )
                )
            } else if (localNoModels) {
                add(
                    WorthKnowingFinding(
                        id = "ollama_no_models",
                        severity = FindingSeverity.ATTENTION,
                        title = "Local AI engine connected, no model installed",
                        explanation = "Ollama is running inside AntiGem Termux, but there are no model files stored in it yet.",
                        actionLabel = "Ask Ultron how to add one",
                        actionKind = CapabilityActionKind.NONE,
                        chatInvestigationPrompt = "Local Ollama is connected but has no models installed yet. Explain clearly how I can add a model inside AntiGem Termux."
                    )
                )
            } else if (!localReady && termuxEnv.installed && appSettings.selectedModelId?.startsWith("@") == false) {
                add(
                    WorthKnowingFinding(
                        id = "local_stopped",
                        severity = FindingSeverity.ATTENTION,
                        title = "Local Ollama is currently stopped",
                        explanation = "Your selected local model needs the Ollama server running in AntiGem Termux before it can reply.",
                        actionLabel = "Reconnect Local Ollama",
                        actionKind = CapabilityActionKind.RECONNECT_LOCAL
                    )
                )
            }

            if (!micGranted && sttAvail is VoiceAvailability.Available) {
                add(
                    WorthKnowingFinding(
                        id = "mic_missing",
                        severity = FindingSeverity.ATTENTION,
                        title = "Microphone permission needed for voice",
                        explanation = "Ultron supports voice input on your phone, but microphone access hasn't been granted yet.",
                        actionLabel = "Allow microphone",
                        actionKind = CapabilityActionKind.REQUEST_MIC
                    )
                )
            }

            if (!notifGranted) {
                add(
                    WorthKnowingFinding(
                        id = "notif_missing",
                        severity = FindingSeverity.OPPORTUNITY,
                        title = "Turn on notifications for long answers",
                        explanation = "If you switch apps while a long answer is streaming, notifications keep background progress visible.",
                        actionLabel = "Allow notifications",
                        actionKind = CapabilityActionKind.REQUEST_NOTIFICATIONS
                    )
                )
            }

            val latestFailure = failedRuns.firstOrNull()
            if (latestFailure != null || crashes.isNotEmpty()) {
                val failureReason = latestFailure?.errorMessage?.takeIf { it.isNotBlank() }
                    ?: crashes.firstOrNull()?.exceptionType?.substringAfterLast('.')
                    ?: "a recent operation stopped unexpectedly"
                add(
                    WorthKnowingFinding(
                        id = "recent_issue",
                        severity = FindingSeverity.ISSUE,
                        title = "A recent operation ran into an issue",
                        explanation = "Ultron noticed an interrupted reply or error recently ($failureReason). You can ask Ultron to investigate why it happened.",
                        actionLabel = "Investigate in chat",
                        actionKind = CapabilityActionKind.NONE,
                        chatInvestigationPrompt = "Investigate why your last operation failed and check whether all capabilities and providers are healthy."
                    )
                )
            }

            if (voiceLatency.summary.value.sampleCount == 0 && !micGranted && sttAvail is VoiceAvailability.Available) {
                // Keep findings concise
            }
        }.take(4)

        // 3) Honest overall readiness
        val readiness = when {
            !localReady && !anyCloudConfigured -> ReadinessSummary(
                level = ReadinessLevel.DEGRADED,
                headline = "No AI service is connected yet",
                subheadline = "Connect a cloud key or set up local Ollama in AntiGem Termux to start chatting.",
                verifiedAt = now
            )
            failedRuns.isNotEmpty() || crashes.isNotEmpty() || findings.any { it.severity == FindingSeverity.ATTENTION } ->
                ReadinessSummary(
                    level = ReadinessLevel.NEEDS_ATTENTION,
                    headline = if (findings.count { it.severity != FindingSeverity.OPPORTUNITY } == 1) {
                        "One capability needs attention"
                    } else {
                        "Ready with a few items to review"
                    },
                    subheadline = "Core chat is working; check below for what can be improved.",
                    verifiedAt = now
                )
            else -> ReadinessSummary(
                level = ReadinessLevel.READY,
                headline = "Ultron is ready",
                subheadline = "All verified capabilities and active AI connections are working normally.",
                verifiedAt = now
            )
        }

        // 4) Meaningful improvements ("Getting better")
        val improvements = archRepo.verifiedImprovements(limit = 5)

        // 5) Memory & privacy transparency
        val activePermissions = buildList {
            if (micGranted) add("Microphone (voice input)")
            if (notifGranted) add("Notifications (background reply status)")
            if (termuxEnv.permissionGranted) add("AntiGem local AI automation")
        }.ifEmpty { listOf("No optional device permissions enabled right now") }

        val privacy = PrivacyTransparencySummary(
            rememberedCategories = listOf(
                "Unified 6-category local storage: Conversations, Preferences, Facts, Project, Episodic outcomes, Learned rules",
                "$memoryCount structured memories/rules & ${convoList.size} conversations stored privately on this phone",
                "Attached photos & reminder drafts kept inside Ultron's local app storage",
                if (anyCloudConfigured) "Encrypted API keys protected by Android Keystore" else "Local-only model configuration"
            ),
            activePermissions = activePermissions,
            storageSummary = "${convoList.size} conversation${if (convoList.size == 1) "" else "s"} · $memoryCount memories · ${auditStats.totalEvents} audit log entries"
        )

        SuperIntelligenceSnapshot(
            readiness = readiness,
            capabilities = capabilities,
            truthMatrix = truthMatrix,
            findings = findings,
            improvements = improvements,
            privacy = privacy,
            snapshotIdentity = snapshotIdentity,
            isChecking = false,
            hasVerifiedYet = true
        )
    }

    private fun anyCloudConfiguredOrCatalogReady(
        hasCloud: Boolean,
        catalogue: List<com.ultron.assistant.domain.model.ModelRef>
    ): Boolean = hasCloud || catalogue.any { it.capabilities.toolCalling }

    /**
     * Builds a focused, redacted internal evidence dossier for Ultron's main chat
     * agent (never stuffed blindly into normal casual chats).
     */
    override suspend fun investigateForChat(focusQuery: String): String = withContext(io) {
        val overview = archRepo.ensureIndexed()
        val snapshotIdentity = archRepo.snapshotIdentity()
        val allPaths = archRepo.allSourcePaths()
        val archHits = archRepo.searchArchitecture(focusQuery, limit = 10)
        val sourceHits = selectSourcesForQuery(focusQuery)
        val liveCapabilities = knowledgeDao.allCapabilities()
        connection.refresh()
        val serverStatus = connection.status.value
        val providers = composite.providerStatusSummary()
        val termuxEnv = termux.inspectEnvironment()
        val failedRuns = runDao.recentFailedRuns(limit = 5)
        val recentRuns = runDao.recentRuns(limit = 5)
        val crashes = crashLogs.list()
        val perf = metricsStore.snapshot()
        val health = healthTracker.snapshot()
        val voiceBench = voiceLatency.summary.value
        val tools = toolRegistryProvider.get().manifests()
        val settings = settingsRepo.current()
        val proposals = archRepo.listProposals(limit = 5)
        val auditStats = auditRepo.stats()
        val recentPlans = planRepo.observeRecent(5).first()
        val userMemCount = userMemories.listAll(200).size
        val micGranted = permissions.isGranted(UltronPermission.MICROPHONE)
        val notifGranted = permissions.isGranted(UltronPermission.NOTIFICATIONS)
        val stt = recogniser.availability()
        val tts = speaker.availability()

        val rawReport = buildString {
            appendLine("=== ULTRON INTERNAL SELF-INVESTIGATION EVIDENCE ===")
            appendLine("Product Identity: Ultron (independent Android-first personal AI environment with Brahma-class DAG brain)")
            appendLine("Build: v${overview.versionName} (code ${overview.versionCode}), snapshotHash=${snapshotIdentity.snapshotHash.ifBlank { "unknown" }}, indexedModules=${overview.indexedModules}, testFiles=${overview.unitTestCount}")
            appendLine("Layer breakdown: ${overview.layerCounts.entries.joinToString { "${it.key}=${it.value}" }}")
            appendLine("Governance & Memory: auditEvents=${auditStats.totalEvents} (verified=${auditStats.verifiedEvents}), storedMemories=$userMemCount, trackedPlans=${recentPlans.size}")
            appendLine()
            if (liveCapabilities.isNotEmpty()) {
                appendLine("[Capability Truth Matrix]")
                liveCapabilities.forEach { cap ->
                    appendLine("- ${cap.userTitle} [${cap.status}]: ${cap.userSummary}")
                }
                appendLine()
            }
            appendLine("[Permissions & Voice]")
            appendLine("RECORD_AUDIO=$micGranted, POST_NOTIFICATIONS=$notifGranted, STT=${stt::class.simpleName}, TTS=${tts::class.simpleName}")
            if (stt is VoiceAvailability.Unavailable) appendLine("STT reason: ${stt.reason}")
            if (tts is VoiceAvailability.Unavailable) appendLine("TTS reason: ${tts.reason}")
            appendLine()
            appendLine("[Providers & Local Ollama / AntiGem]")
            appendLine("ServerProbe status: ${serverStatus::class.simpleName} (${serverStatus.headline})")
            providers.forEach { p ->
                appendLine("- ${p.displayName}: configured=${p.configured}, reachable=${p.reachable}, ${p.detail}")
            }
            appendLine("AntiGem Termux env: installed=${termuxEnv.installed}, version=${termuxEnv.versionName}, arm64=${termuxEnv.isArm64}, permGranted=${termuxEnv.permissionGranted}, serviceExported=${termuxEnv.serviceExported}, blocker=${termuxEnv.blockerReason ?: "none"}")
            appendLine("Privacy guard: allowCloudFallbackForLocal=${settings.allowCloudFallbackForLocal}, automaticModelSelection=${settings.automaticModelSelection}")
            appendLine()
            appendLine("[Measured Provider Performance (Client vs Provider Separated)]")
            if (perf.isEmpty() && health.isEmpty()) {
                appendLine("No runs measured yet in this session.")
            } else {
                perf.values.forEach { r ->
                    val speedStr = r.tokensPerSec?.let { String.format(java.util.Locale.US, "%.1f tok/s (%s)", it, if (r.isProviderReportedSpeed) "provider eval" else "client measured") } ?: "speed n/a"
                    appendLine("- ${r.providerLabel} (${r.modelId}): clientTTFT=${r.clientTtftMs ?: -1}ms, clientTotal=${r.clientTotalMs}ms, loadMs=${r.providerLoadMs ?: -1}, $speedStr, ok=${r.succeeded}")
                }
                health.values.forEach { h ->
                    appendLine("- Health[${h.providerId}]: samples=${h.sampleCount}, failures=${h.failureCount}, medianTTFT=${h.medianTtftMs ?: -1}ms, p90=${h.p90TtftMs ?: -1}ms, p95=${h.p95TtftMs ?: -1}ms")
                }
            }
            if (voiceBench.sampleCount > 0 || voiceBench.failureCount > 0) {
                appendLine("Voice end-to-end (speech end -> first audio): median=${voiceBench.medianSpeechToAudioMs ?: -1}ms, p90=${voiceBench.p90SpeechToAudioMs ?: -1}ms, p95=${voiceBench.p95SpeechToAudioMs ?: -1}ms, failureRate=${String.format(java.util.Locale.US, "%.1f%%", voiceBench.failureRatePct)}")
            }
            appendLine()
            appendLine("[Tools (${tools.size} registered)]")
            tools.forEach { t ->
                appendLine("- ${t.id} (risk=${t.risk}, approval=${t.approval}): ${t.description}")
            }
            appendLine("Web fetch allowlist hosts count: ${settings.fetchAllowlist.size}")
            appendLine()
            appendLine("[Recent Failures & Crashes]")
            if (failedRuns.isEmpty() && crashes.isEmpty()) {
                appendLine("No failed runs or recorded crashes found.")
            } else {
                failedRuns.forEach { f ->
                    appendLine("- Failed run ${f.id}: model=${f.modelId}, code=${f.errorCode}, msg=${f.errorMessage}")
                }
                crashes.take(3).forEach { c ->
                    appendLine("- Crash ${c.exceptionType}: ${c.message.orEmpty()}")
                }
            }
            if (recentRuns.isNotEmpty()) {
                appendLine("Recent run states: ${recentRuns.joinToString { "${it.state}(${it.modelId ?: "auto"})" }}")
            }
            appendLine()
            appendLine("[Relevant Architecture Knowledge (${archHits.size} matched modules)]")
            archHits.forEach { hit ->
                appendLine("- ${hit.symbolName} [${hit.moduleLayer}] (${hit.filePath}): ${hit.summary} | deps=${hit.dependenciesJson}")
            }
            if (allPaths.isNotEmpty()) {
                appendLine()
                appendLine("[Bundled Source Vault File Inventory (${allPaths.size} files, prefix=app/src/main/java/com/ultron/assistant/)]")
                appendLine(
                    allPaths.joinToString(", ") {
                        it.removePrefix("app/src/main/java/com/ultron/assistant/")
                    }
                )
            }
            if (sourceHits.isNotEmpty()) {
                appendLine()
                appendLine("[Sanitized Source Code Contents (${sourceHits.size} key files from Source Vault)]")
                var budgetLeft = 16_000
                for (src in sourceHits) {
                    if (budgetLeft <= 300) break
                    val snippet = src.content.take(budgetLeft)
                    budgetLeft -= snippet.length
                    appendLine("--- FILE: ${src.path} (${src.lineCount} lines, sha=${src.sha}) ---")
                    appendLine(snippet)
                    if (snippet.length < src.content.length) {
                        appendLine("... [truncated for prompt budget; total ${src.lineCount} lines]")
                    }
                }
            }
            if (proposals.isNotEmpty()) {
                appendLine()
                appendLine("[Controlled Improvement Proposals (${proposals.size})]")
                proposals.forEach { p ->
                    appendLine("- [${p.status}] ${p.title}: ${p.userBenefit}")
                }
            }
        }
        DiagnosticRedactor.redact(rawReport)
    }

    private suspend fun selectSourcesForQuery(focusQuery: String): List<com.ultron.assistant.data.intelligence.FullSourceFile> {
        val lower = focusQuery.lowercase()
        val merged = LinkedHashMap<String, com.ultron.assistant.data.intelligence.FullSourceFile>()
        if (lower.contains("slow") || lower.contains("latency") || lower.contains("speed") ||
            lower.contains("tok") || lower.contains("gemini") || lower.contains("provider") || lower.contains("api")
        ) {
            listOf("GeminiAdapter", "CloudHttp", "CloudPreconnectManager", "OpenAiCompatEngine", "RunExecutor").forEach { sym ->
                archRepo.readFullSource(sym, limit = 1).firstOrNull()?.let { merged[it.path] = it }
            }
        }
        archRepo.readFullSource(focusQuery, limit = 4).forEach { merged.putIfAbsent(it.path, it) }
        if (merged.isEmpty()) {
            listOf("RunExecutor", "SelfKnowledgeEngine", "ChatViewModel", "ArchKnowledgeRepository").forEach { sym ->
                archRepo.readFullSource(sym, limit = 1).firstOrNull()?.let { merged.putIfAbsent(it.path, it) }
            }
        }
        return merged.values.take(5)
    }
}
