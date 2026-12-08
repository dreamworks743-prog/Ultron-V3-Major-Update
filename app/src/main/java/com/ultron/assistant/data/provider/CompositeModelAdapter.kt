package com.ultron.assistant.data.provider

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.common.defaultErrorMapper
import com.ultron.assistant.core.network.withDeadlines
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.data.provider.cloud.CerebrasAdapter
import com.ultron.assistant.data.provider.cloud.CloudPreconnectManager
import com.ultron.assistant.data.provider.cloud.CloudRanking
import com.ultron.assistant.data.provider.cloud.GeminiAdapter
import com.ultron.assistant.data.provider.cloud.GroqAdapter
import com.ultron.assistant.data.provider.cloud.NvidiaAdapter
import com.ultron.assistant.data.provider.cloud.OllamaCloudAdapter
import com.ultron.assistant.data.provider.cloud.OpenRouterAdapter
import com.ultron.assistant.data.provider.cloud.ProviderHealthTracker
import com.ultron.assistant.data.provider.cloud.UniversalProviderFactory
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.ModelAdapter
import com.ultron.assistant.domain.run.RunBudget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Central AI Gateway uniting Ultron's zero-download cloud providers
 * (Groq, Cerebras, Ollama Cloud, Gemini, NVIDIA NIM, OpenRouter free backup)
 * and optional local AntiGem Ollama behind one normalized streaming pipeline.
 */
@Singleton
class CompositeModelAdapter @Inject constructor(
    private val ollama: OllamaModelAdapter,
    private val gemini: GeminiAdapter,
    private val nvidia: NvidiaAdapter,
    private val groq: GroqAdapter,
    private val cerebras: CerebrasAdapter,
    private val ollamaCloud: OllamaCloudAdapter,
    private val openRouter: OpenRouterAdapter,
    private val universalProviders: UniversalProviderFactory,
    private val localGguf: LocalGgufModelAdapter,
    private val secrets: SecretStore,
    private val settingsRepo: SettingsRepository,
    private val healthTracker: ProviderHealthTracker,
    private val clock: UltronClock,
    private val preconnect: CloudPreconnectManager
) : ModelAdapter {

    override val providerId: String = "composite"

    override suspend fun health(): UltronResult<String> = ollama.health()

    override suspend fun prewarm() {
        supervisorScope {
            launch { preconnect.warmActiveProviders() }
            if (groq.isConfigured) launch { groq.prewarm() }
            if (cerebras.isConfigured) launch { cerebras.prewarm() }
            if (ollamaCloud.isConfigured) launch { ollamaCloud.prewarm() }
            if (gemini.isConfigured) launch { gemini.prewarm() }
            if (nvidia.isConfigured) launch { nvidia.prewarm() }
            if (openRouter.isConfigured) launch { openRouter.prewarm() }
            if (universalProviders.openAi.isConfigured) launch { universalProviders.openAi.prewarm() }
            if (universalProviders.anthropic.isConfigured) launch { universalProviders.anthropic.prewarm() }
            if (universalProviders.opencode.isConfigured) launch { universalProviders.opencode.prewarm() }
            universalProviders.customProvider()?.let { provider ->
                if (provider.isConfigured) launch { provider.prewarm() }
            }
        }
    }

    override suspend fun listModels(): UltronResult<List<ModelRef>> {
        val cloud = cloudModels() + if (localGguf.isConfigured) localGguf.models() else emptyList()
        val local = ollama.listModels()
        return when {
            local is UltronResult.Ok -> UltronResult.Ok(cloud + local.value)
            // Zero-download cloud models must never disappear just because local Ollama is absent.
            cloud.isNotEmpty() -> UltronResult.Ok(cloud)
            else -> local
        }
    }

    override suspend fun capabilities(modelId: String): UltronResult<ModelCapabilities> =
        when {
            modelId.startsWith("$LOCAL_GGUF/") -> UltronResult.Ok(localGguf.capabilities())
            modelId.startsWith("$OPENCODE/") || modelId.startsWith("$CUSTOM/") ->
                UltronResult.Ok(
                    ModelCapabilities(
                        textInput = true,
                        imageInput = false,
                        toolCalling = false,
                        thinking = false,
                        embedding = false,
                        contextTokens = CLOUD_CONTEXT_TOKENS,
                        verified = false
                    )
                )
            else -> virtualCapabilities(modelId)?.let { UltronResult.Ok(it) } ?: ollama.capabilities(modelId)
        }

    override suspend fun embed(
        modelId: String,
        inputs: List<String>
    ): UltronResult<List<FloatArray>> =
        if (isVirtual(modelId)) {
            UltronResult.Err(UltronError.Validation("Virtual and offline models do not provide embeddings in this version."))
        } else {
            ollama.embed(modelId, inputs)
        }

    override fun streamChat(request: ChatRequest): Flow<ChatChunk> = when {
        request.modelId == AUTO -> auto(request)
        request.modelId == GROQ || request.modelId.startsWith("$GROQ/") -> {
            val explicit = request.modelId.substringAfter("$GROQ/", "").ifEmpty { null }
            single("groq", "Groq", request) { groq.stream(request, explicit) }
        }
        request.modelId == CEREBRAS || request.modelId.startsWith("$CEREBRAS/") -> {
            val explicit = request.modelId.substringAfter("$CEREBRAS/", "").ifEmpty { null }
            single("cerebras", "Cerebras", request) { cerebras.stream(request, explicit) }
        }
        request.modelId == OLLAMA_CLOUD || request.modelId.startsWith("$OLLAMA_CLOUD/") -> {
            val explicit = request.modelId.substringAfter("$OLLAMA_CLOUD/", "").ifEmpty { null }
            single("ollama_cloud", "Ollama Cloud", request) { ollamaCloud.stream(request, explicit) }
        }
        request.modelId == GEMINI || request.modelId.startsWith("$GEMINI/") -> {
            val explicit = request.modelId.substringAfter("$GEMINI/", "").ifEmpty { null }
            single("gemini", "Gemini", request) { gemini.stream(request, explicit) }
        }
        request.modelId == NVIDIA || request.modelId.startsWith("$NVIDIA/") -> {
            val explicit = request.modelId.substringAfter("$NVIDIA/", "").ifEmpty { null }
            single("nvidia", "NVIDIA", request) { nvidia.stream(request, explicit) }
        }
        request.modelId == OPENROUTER || request.modelId.startsWith("$OPENROUTER/") -> {
            val explicit = request.modelId.substringAfter("$OPENROUTER/", "").ifEmpty { null }
            single("openrouter", "OpenRouter", request) { openRouter.stream(request, explicit) }
        }
        request.modelId == OPENAI || request.modelId.startsWith("$OPENAI/") -> {
            val explicit = request.modelId.substringAfter("$OPENAI/", "").ifEmpty { null }
            single("openai", "OpenAI", request) { universalProviders.openAi.stream(request, explicit) }
        }
        request.modelId == ANTHROPIC || request.modelId.startsWith("$ANTHROPIC/") -> {
            val explicit = request.modelId.substringAfter("$ANTHROPIC/", "").ifEmpty { null }
            single("anthropic", "Anthropic (Claude)", request) { universalProviders.anthropic.stream(request, explicit) }
        }
        request.modelId == OPENCODE || request.modelId.startsWith("$OPENCODE/") -> {
            val explicit = request.modelId.substringAfter("$OPENCODE/", "").ifEmpty { null }
            single("opencode", "OpenCode Zen", request) { universalProviders.opencode.stream(request, explicit) }
        }
        request.modelId == CUSTOM || request.modelId.startsWith("$CUSTOM/") -> {
            val explicit = request.modelId.substringAfter("$CUSTOM/", "").ifEmpty { null }
            val provider = universalProviders.customProvider()
                ?: throw UltronError.Validation("Set a custom base URL in Settings first.")
            single("custom", "Custom endpoint", request) { provider.stream(request, explicit) }
        }
        request.modelId == LOCAL_GGUF || request.modelId.startsWith("$LOCAL_GGUF/") ->
            single("local_gguf", "Offline GGUF", request) { localGguf.stream(request) }
        // Any non-virtual concrete model ID is strictly local Ollama (never falls back to cloud).
        else -> ollama.streamChat(request)
    }

    /** Validates an API key against the genuine remote provider catalog endpoint. */
    suspend fun validateCloudKey(providerId: String, rawKey: String): UltronResult<List<String>> =
        when (providerId) {
            "groq" -> groq.validateKey(rawKey)
            "cerebras" -> cerebras.validateKey(rawKey)
            "ollama_cloud" -> ollamaCloud.validateKey(rawKey)
            "gemini" -> gemini.validateKey(rawKey)
            "nvidia" -> nvidia.validateKey(rawKey)
            "openrouter" -> openRouter.validateKey(rawKey)
            "openai" -> universalProviders.openAi.validateKey(rawKey)
            "anthropic" -> universalProviders.anthropic.validateKey(rawKey)
            "opencode" -> universalProviders.opencode.validateKey(rawKey)
            "custom" -> universalProviders.customProvider()?.validateKey(rawKey)
                ?: UltronResult.Err(UltronError.Validation("Set a custom base URL in Settings first."))
            else -> UltronResult.Err(UltronError.Validation("Unknown cloud provider: $providerId"))
        }

    /* ---------------- zero-download cloud catalogue ---------------- */

    private fun cloudModels(): List<ModelRef> {
        val keys = secrets.current()
        if (!keys.hasAnyCloud) return emptyList()
        val ollamaMeta = ollamaCloud.cachedMeta()
        val ollamaVision = ollamaMeta.values.any { it.supportsVision }
        return buildList {
            add(virtual(AUTO, "Auto (fastest healthy cloud)", imageInput = keys.hasGemini || ollamaVision))

            if (keys.hasGroq) {
                add(virtual(GROQ, "Groq — Fast Open Models", imageInput = false))
                groq.cachedModels().take(5).forEach { id ->
                    add(virtual("$GROQ/$id", "Groq · $id", imageInput = false))
                }
            }
            if (keys.hasCerebras) {
                add(virtual(CEREBRAS, "Cerebras — Fast Open Models", imageInput = false))
                cerebras.cachedModels().take(5).forEach { id ->
                    add(virtual("$CEREBRAS/$id", "Cerebras · $id", imageInput = false))
                }
            }
            if (keys.hasOllamaCloud) {
                add(virtual(OLLAMA_CLOUD, "Ollama Cloud — Zero Download", imageInput = ollamaVision))
                ollamaCloud.cachedModels().take(5).forEach { id ->
                    val meta = ollamaMeta[id]
                    add(
                        virtual(
                            id = "$OLLAMA_CLOUD/$id",
                            name = "Ollama Cloud · $id",
                            imageInput = meta?.supportsVision ?: false,
                             
                            contextTokens = meta?.contextTokens ?: CLOUD_CONTEXT_TOKENS
                        )
                    )
                }
            }
            if (keys.hasGemini) {
                add(virtual(GEMINI, "Gemini — Cloud", imageInput = true))
                gemini.cachedModels().take(4).forEach { id ->
                    add(virtual("$GEMINI/$id", "Gemini · $id", imageInput = true))
                }
            }
            if (keys.hasNvidia) {
                add(virtual(NVIDIA, "NVIDIA NIM — Cloud", imageInput = false))
                nvidia.cachedModels().take(4).forEach { id ->
                    add(virtual("$NVIDIA/$id", "NVIDIA · $id", imageInput = false))
                }
            }
            if (keys.hasOpenRouter) {
                add(virtual(OPENROUTER, "OpenRouter — Free Models (backup)", imageInput = false))
                val cachedOr = openRouter.cachedFreeMeta()
                add(virtual("$OPENROUTER/${CloudRanking.OPENROUTER_FREE_ROUTER}", "OpenRouter · openrouter/free", imageInput = false))
                cachedOr.filterNot { it.id == CloudRanking.OPENROUTER_FREE_ROUTER }.take(4).forEach { meta ->
                    add(
                        virtual(
                            id = "$OPENROUTER/${meta.id}",
                            name = "OpenRouter · ${meta.id}",
                            imageInput = meta.supportsVision,

                            contextTokens = meta.contextTokens
                        )
                    )
                }
            }
            if (secrets.current().hasOpenai) {
                add(virtual(OPENAI, "OpenAI — Cloud", imageInput = false))
                universalProviders.openAi.cachedModels().take(5).forEach { id ->
                    add(virtual("$OPENAI/$id", "OpenAI · $id", imageInput = false))
                }
            }
            if (secrets.current().hasAnthropic) {
                add(virtual(ANTHROPIC, "Anthropic (Claude) — Cloud", imageInput = true))
                universalProviders.anthropic.cachedModels().take(5).forEach { id ->
                    add(virtual("$ANTHROPIC/$id", "Anthropic · $id", imageInput = true))
                }
            }
            if (secrets.current().hasOpencode) {
                add(virtual(OPENCODE, "OpenCode Zen — Cloud", imageInput = false))
                universalProviders.opencode.cachedModels().take(5).forEach { id ->
                    add(virtual("$OPENCODE/$id", "OpenCode Zen · $id", imageInput = false))
                }
            }
            if (secrets.current().hasCustom && universalProviders.customProvider()?.isConfigured == true) {
                add(virtual(CUSTOM, "Custom endpoint", imageInput = false))
                universalProviders.customProvider()?.cachedModels()?.take(5)?.forEach { id ->
                    add(virtual("$CUSTOM/$id", "Custom · $id", imageInput = false))
                }
            }
        }
    }

    private fun virtual(
        id: String,
        name: String,
        imageInput: Boolean,
        verified: Boolean = false,
        contextTokens: Int = CLOUD_CONTEXT_TOKENS,
        toolCalling: Boolean = false
    ) = ModelRef(
        id = id,
        displayName = name,
        family = "cloud",
        parameterSize = null,
        quantization = null,
        sizeBytes = 0L,
        modifiedAt = null,
        capabilities = ModelCapabilities(
            textInput = true,
            imageInput = imageInput,
            toolCalling = toolCalling,
            thinking = false,
            embedding = false,
            contextTokens = contextTokens,
            verified = verified
        )
    )

    private fun virtualCapabilities(id: String): ModelCapabilities? {
        if (!isVirtual(id)) return null
        val ollamaMeta = ollamaCloud.cachedMeta()
        val image = when {
            id == AUTO -> secrets.current().hasGemini || ollamaMeta.values.any { it.supportsVision } || secrets.current().hasAnthropic
            id == GEMINI || id.startsWith("$GEMINI/") -> secrets.current().hasGemini
            id == OLLAMA_CLOUD -> ollamaMeta.values.any { it.supportsVision }
            id.startsWith("$OLLAMA_CLOUD/") -> {
                val raw = id.substringAfter("$OLLAMA_CLOUD/", "")
                ollamaMeta[raw]?.supportsVision ?: false
            }
            id.startsWith("$OPENROUTER/") -> {
                val raw = id.substringAfter("$OPENROUTER/", "")
                openRouter.cachedFreeMeta().firstOrNull { it.id == raw }?.supportsVision ?: false
            }
            id == ANTHROPIC || id.startsWith("$ANTHROPIC/") -> secrets.current().hasAnthropic
            id == OPENAI || id.startsWith("$OPENAI/") -> secrets.current().hasOpenai
            else -> false
        }
        val contextTokens = when {
            id.startsWith("$OLLAMA_CLOUD/") -> {
                val raw = id.substringAfter("$OLLAMA_CLOUD/", "")
                ollamaMeta[raw]?.contextTokens ?: CLOUD_CONTEXT_TOKENS
            }
            id.startsWith("$OPENROUTER/") -> {
                val raw = id.substringAfter("$OPENROUTER/", "")
                openRouter.cachedFreeMeta().firstOrNull { it.id == raw }?.contextTokens ?: CLOUD_CONTEXT_TOKENS
            }
            else -> CLOUD_CONTEXT_TOKENS
        }
        val toolsCapable = when {
            id.startsWith("$OPENROUTER/") -> {
                val raw = id.substringAfter("$OPENROUTER/", "")
                openRouter.cachedFreeMeta().firstOrNull { it.id == raw }?.supportsTools ?: false
            }
            else -> false
        }
        return ModelCapabilities(
            textInput = true,
            imageInput = image,
            toolCalling = toolsCapable,
            thinking = false,
            embedding = false,
            contextTokens = contextTokens,
            verified = false
        )
    }

    /* ---------------- streaming & fallback ---------------- */

    private fun single(
        providerKey: String,
        label: String,
        request: ChatRequest,
        open: () -> Flow<ChatChunk>
    ): Flow<ChatChunk> = flow {
        val settings = settingsRepo.current()
        val firstTokenMs = healthTracker.adaptiveFirstTokenTimeoutMs(
            providerId = providerKey,
            voiceMode = request.voiceMode,
            configuredVoiceDeadlineMs = settings.voiceFirstTokenTimeoutMs,
            defaultFirstTokenMs = RunBudget().firstChunkTimeoutMs
        )
        val idleMs = RunBudget().idleTimeoutMs
        val started = clock.nowMillis()
        var recordedTtft = false
        emit(ChatChunk.Notice("Served by $label"))
        try {
            open().withDeadlines(firstTokenMs, idleMs).collect { chunk ->
                if (!recordedTtft && (chunk is ChatChunk.Text || chunk is ChatChunk.Thinking || chunk is ChatChunk.Tools)) {
                    recordedTtft = true
                    healthTracker.recordSuccess(providerKey, clock.nowMillis() - started)
                }
                emit(chunk)
            }
            if (!recordedTtft) {
                healthTracker.recordFailure(providerKey)
                throw UltronError.ProviderContract("$label ended before producing any answer.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (!recordedTtft) {
                val mapped = defaultErrorMapper(t)
                healthTracker.recordFailure(providerKey, cooldownFor(mapped))
                throw mapped
            }
            throw t
        }
    }

    private fun auto(request: ChatRequest): Flow<ChatChunk> = flow {
        val settings = settingsRepo.current()
        val hasImages = request.turns.any { it.images.isNotEmpty() }

        val ollamaVisionModel = if (hasImages && ollamaCloud.isConfigured) {
            val meta = ollamaCloud.cachedMeta()
            ollamaCloud.cachedModels().firstOrNull { meta[it]?.supportsVision == true }
        } else null

        val configuredSteps = buildMap {
            if (groq.isConfigured && !hasImages) put("groq", Step("groq", "Groq") { groq.stream(request, null) })
            if (cerebras.isConfigured && !hasImages) put("cerebras", Step("cerebras", "Cerebras") { cerebras.stream(request, null) })
            if (ollamaCloud.isConfigured && (!hasImages || ollamaVisionModel != null)) {
                put("ollama_cloud", Step("ollama_cloud", "Ollama Cloud") {
                    ollamaCloud.stream(request, if (hasImages) ollamaVisionModel else null)
                })
            }
            if (gemini.isConfigured) put("gemini", Step("gemini", "Gemini") { gemini.stream(request, null) })
            if (nvidia.isConfigured && !hasImages) put("nvidia", Step("nvidia", "NVIDIA") { nvidia.stream(request, null) })
            if (openRouter.isConfigured && !hasImages) put("openrouter", Step("openrouter", "OpenRouter") { openRouter.stream(request, null) })
            if (universalProviders.openAi.isConfigured && !hasImages) put("openai", Step("openai", "OpenAI") { universalProviders.openAi.stream(request, null) })
            if (universalProviders.anthropic.isConfigured && !hasImages) put("anthropic", Step("anthropic", "Anthropic") { universalProviders.anthropic.stream(request, null) })
        }

        val orderedIds = healthTracker.rankCandidates(settings.preferredCloudOrder, configuredSteps.keys.toList())
        val steps = orderedIds.mapNotNull { configuredSteps[it] }

        if (steps.isEmpty()) {
            if (hasImages) {
                throw UltronError.Validation(
                    "Attached images require a Gemini key, a vision-capable Ollama Cloud model, or a local vision model."
                )
            }
            // Fall back to local Ollama ONLY when zero cloud keys are configured.
            emit(ChatChunk.Notice("Served by Ollama (Local)"))
            localStream(request).collect { emit(it) }
            return@flow
        }

        if (request.voiceMode && !settings.allowVoiceFallback) {
            val primary = steps.first()
            single(primary.id, primary.label, request, primary.open).collect { emit(it) }
            return@flow
        }

        // Optional explicit hedged launch (OFF by default) only in voice mode with >= 2 healthy steps.
        if (request.voiceMode && settings.allowHedgedRequests && steps.size >= 2) {
            hedgedPair(steps[0], steps[1], settings.voiceFirstTokenTimeoutMs)
                .collect { emit(it) }
            return@flow
        }

        val failures = mutableListOf<Pair<String, UltronError>>()
        for ((index, step) in steps.withIndex()) {
            var producedOutput = false
            val started = clock.nowMillis()
            val deadlineMs = healthTracker.adaptiveFirstTokenTimeoutMs(
                providerId = step.id,
                voiceMode = request.voiceMode,
                configuredVoiceDeadlineMs = settings.voiceFirstTokenTimeoutMs,
                defaultFirstTokenMs = RunBudget().firstChunkTimeoutMs
            )
            try {
                emit(ChatChunk.Notice("Served by ${step.label}"))
                step.open().withDeadlines(deadlineMs, RunBudget().idleTimeoutMs).collect { chunk ->
                    if (chunk is ChatChunk.Text || chunk is ChatChunk.Thinking || chunk is ChatChunk.Tools) {
                        if (!producedOutput) {
                            producedOutput = true
                            healthTracker.recordSuccess(step.id, clock.nowMillis() - started)
                        }
                    }
                    emit(chunk)
                }
                if (!producedOutput) {
                    throw UltronError.ProviderContract("${step.label} completed without generating text.")
                }
                return@flow
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val error = defaultErrorMapper(t)
                if (!producedOutput) {
                    healthTracker.recordFailure(step.id, cooldownFor(error))
                }
                // Partial-response rule: never splice or replay on another provider after output started.
                if (producedOutput || !canFallThrough(error) || index == steps.lastIndex) {
                    throw summarise(failures, step.label, error)
                }
                failures += step.label to error
                UltronLog.w(TAG) { "${step.label} failed before output (${error.message}); falling back to ${steps[index + 1].label}" }
                emit(
                    ChatChunk.Notice(
                        "${step.label} unavailable (${error.message}). Switching to ${steps[index + 1].label}."
                    )
                )
            }
        }
    }

    /**
     * Controlled hedged request race: waits [hedgeDelay] before firing [secondary] so fast
     * primary answers never double API calls; immediately cancels the slower branch upon winner.
     */
    private fun hedgedPair(
        primary: Step,
        secondary: Step,
        voiceDeadlineMs: Long
    ): Flow<ChatChunk> = channelFlow {
        val hedgeDelay = healthTracker.hedgeDelayMs(primary.id, voiceDeadlineMs)
        val idleMs = RunBudget().idleTimeoutMs
        val firstTokenMs = healthTracker.adaptiveFirstTokenTimeoutMs(
            primary.id,
            voiceMode = true,
            configuredVoiceDeadlineMs = voiceDeadlineMs,
            defaultFirstTokenMs = RunBudget().firstChunkTimeoutMs
        )
        val winnerClaimed = AtomicBoolean(false)
        val primaryFailedEarly = CompletableDeferred<Unit>()
        val primaryStart = clock.nowMillis()
        val channel = Channel<ChatChunk>(Channel.BUFFERED)
        var primaryJob: Job? = null
        var secondaryJob: Job? = null
        var triggerJob: Job? = null

        fun launchBranch(step: Step, startMs: Long, otherJob: () -> Job?, onEarlyFailure: (UltronError) -> Unit): Job =
            launch {
                var won = false
                try {
                    step.open().withDeadlines(firstTokenMs, idleMs).collect { chunk ->
                        val isContent = chunk is ChatChunk.Text || chunk is ChatChunk.Thinking || chunk is ChatChunk.Tools
                        if (!won && isContent) {
                            if (winnerClaimed.compareAndSet(false, true)) {
                                won = true
                                healthTracker.recordSuccess(step.id, clock.nowMillis() - startMs)
                                triggerJob?.cancel()
                                otherJob()?.cancel()
                                channel.send(ChatChunk.Notice("Served by ${step.label}"))
                            } else {
                                throw CancellationException("Lost hedge race")
                            }
                        }
                        if (won) channel.send(chunk)
                    }
                    if (!won) {
                        throw UltronError.ProviderContract("${step.label} returned empty stream.")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    val err = defaultErrorMapper(t)
                    if (!won) {
                        healthTracker.recordFailure(step.id, cooldownFor(err))
                        onEarlyFailure(err)
                    } else {
                        throw err
                    }
                }
            }

        var primaryErr: UltronError? = null
        var secondaryErr: UltronError? = null
        primaryJob = launchBranch(primary, primaryStart, { secondaryJob }) { err ->
            primaryErr = err
            primaryFailedEarly.complete(Unit)
        }

        triggerJob = launch {
            kotlinx.coroutines.selects.select<Unit> {
                primaryFailedEarly.onAwait { }
                launch { delay(hedgeDelay) }.onJoin { }
            }
            if (!winnerClaimed.get()) {
                val secStart = clock.nowMillis()
                secondaryJob = launchBranch(secondary, secStart, { primaryJob }) { err ->
                    secondaryErr = err
                }
            }
        }

        val monitorJob = launch {
            primaryJob?.join()
            triggerJob?.join()
            secondaryJob?.join()
            channel.close()
        }

        for (item in channel) {
            send(item)
        }
        monitorJob.join()
        if (!winnerClaimed.get()) {
            throw primaryErr ?: secondaryErr ?: UltronError.Unreachable("All hedged providers failed.")
        }
    }

    private fun localStream(request: ChatRequest): Flow<ChatChunk> = flow {
        val listed = ollama.listModels()
        val installed = when (listed) {
            is UltronResult.Ok -> listed.value.map { it.id }
            is UltronResult.Err -> throw listed.error
        }
        val best = CloudRanking.bestInstalled(installed)
            ?: throw UltronError.Validation(
                "No local model is available in Ollama. Add a cloud API key or connect a local model."
            )
        ollama.streamChat(request.copy(modelId = best)).collect { emit(it) }
    }

    private fun canFallThrough(error: UltronError): Boolean = when (error) {
        is UltronError.TransientProvider,
        is UltronError.Unreachable,
        is UltronError.ProviderContract,
        is UltronError.Timeout,
        is UltronError.Authorisation -> true
        else -> false
    }

    private fun cooldownFor(error: UltronError): Long = when (error) {
        is UltronError.TransientProvider -> if (error.httpStatus == 429) 45_000L else 20_000L
        is UltronError.Authorisation -> 60_000L
        is UltronError.Timeout, is UltronError.Unreachable -> 15_000L
        else -> 10_000L
    }

    private fun summarise(
        earlier: List<Pair<String, UltronError>>,
        label: String,
        last: UltronError
    ): UltronError {
        if (earlier.isEmpty()) return last
        val message = (earlier + (label to last)).joinToString("; ") { (who, e) -> "$who: ${e.message}" }
        return when (last) {
            is UltronError.TransientProvider -> UltronError.TransientProvider(message, last.httpStatus, last)
            is UltronError.Unreachable -> UltronError.Unreachable(message, last)
            is UltronError.ProviderContract -> UltronError.ProviderContract(message, last)
            is UltronError.Timeout -> UltronError.Timeout(message, last.phase, last)
            is UltronError.Authorisation -> UltronError.Authorisation(message)
            is UltronError.Validation -> UltronError.Validation(message, last.field)
            else -> last
        }
    }

    suspend fun runningLocalModels(): Set<String> =
        ollama.runningModels().getOrNull().orEmpty().map { it.model ?: it.name }.toSet()

    suspend fun providerStatusSummary(): List<ProviderSnapshot> {
        val keys = secrets.current()
        val stats = healthTracker.snapshot()
        fun latencySuffix(id: String): String {
            val s = stats[id] ?: return ""
            val med = s.medianTtftMs ?: return ""
            val p90 = s.p90TtftMs ?: med
            return " · median ${med}ms / p90 ${p90}ms"
        }

        val ollamaHealth = ollama.health()
        val ollamaVersion = ollamaHealth.getOrNull()
        val localModels = if (ollamaVersion != null) ollama.listModels().getOrNull().orEmpty() else emptyList()
        val runningModels = if (ollamaVersion != null) {
            ollama.runningModels().getOrNull().orEmpty().map { it.model ?: it.name }
        } else {
            emptyList()
        }
        return listOf(
            ProviderSnapshot(
                id = "groq",
                displayName = "Groq — Fast Open Models",
                configured = keys.hasGroq,
                reachable = keys.hasGroq,
                detail = (if (keys.hasGroq) "API key configured (zero-download)" else "API key not configured") + latencySuffix("groq")
            ),
            ProviderSnapshot(
                id = "cerebras",
                displayName = "Cerebras — Fast Open Models",
                configured = keys.hasCerebras,
                reachable = keys.hasCerebras,
                detail = (if (keys.hasCerebras) "API key configured (zero-download)" else "API key not configured") + latencySuffix("cerebras")
            ),
            ProviderSnapshot(
                id = "ollama_cloud",
                displayName = "Ollama Cloud — Zero Download",
                configured = keys.hasOllamaCloud,
                reachable = keys.hasOllamaCloud,
                detail = (if (keys.hasOllamaCloud) "API key configured (direct cloud)" else "API key not configured") + latencySuffix("ollama_cloud")
            ),
            ProviderSnapshot(
                id = "gemini",
                displayName = "Gemini — Cloud",
                configured = keys.hasGemini,
                reachable = keys.hasGemini,
                detail = (if (keys.hasGemini) "API key configured (text & vision)" else "API key not configured") + latencySuffix("gemini")
            ),
            ProviderSnapshot(
                id = "nvidia",
                displayName = "NVIDIA NIM — Cloud",
                configured = keys.hasNvidia,
                reachable = keys.hasNvidia,
                detail = (if (keys.hasNvidia) "API key configured" else "API key not configured") + latencySuffix("nvidia")
            ),
            ProviderSnapshot(
                id = "openrouter",
                displayName = "OpenRouter — Free Models",
                configured = keys.hasOpenRouter,
                reachable = keys.hasOpenRouter,
                detail = (if (keys.hasOpenRouter) "Free-tier backup configured" else "API key not configured") + latencySuffix("openrouter")
            ),
            ProviderSnapshot(
                id = "openai",
                displayName = "OpenAI — Cloud",
                configured = keys.hasOpenai,
                reachable = keys.hasOpenai,
                detail = (if (keys.hasOpenai) "API key configured" else "API key not configured") + latencySuffix("openai")
            ),
            ProviderSnapshot(
                id = "anthropic",
                displayName = "Anthropic (Claude) — Cloud",
                configured = keys.hasAnthropic,
                reachable = keys.hasAnthropic,
                detail = (if (keys.hasAnthropic) "API key configured" else "API key not configured") + latencySuffix("anthropic")
            ),
            ProviderSnapshot(
                id = "ollama",
                displayName = "Ollama Local (Optional)",
                configured = ollamaVersion != null,
                reachable = ollamaVersion != null,
                detail = when {
                    ollamaVersion == null -> "Optional local server not running"
                    localModels.isEmpty() -> "Connected (v$ollamaVersion), 0 models on disk"
                    else -> "Connected (v$ollamaVersion), ${localModels.size} on disk, ${runningModels.size} loaded"
                },
                loadedModels = runningModels
            )
        )
    }

    data class ProviderSnapshot(
        val id: String,
        val displayName: String,
        val configured: Boolean,
        val reachable: Boolean,
        val detail: String,
        val loadedModels: List<String> = emptyList()
    )

    private class Step(val id: String, val label: String, val open: () -> Flow<ChatChunk>)

    companion object {
        const val AUTO = "@auto"
        const val GROQ = "@groq"
        const val CEREBRAS = "@cerebras"
        const val OLLAMA_CLOUD = "@ollama_cloud"
        const val GEMINI = "@gemini"
        const val NVIDIA = "@nvidia"
        const val OPENROUTER = "@openrouter"
        const val OPENAI = "@openai"
        const val ANTHROPIC = "@anthropic"
        const val LOCAL_GGUF = "@local_gguf"
        const val OPENCODE = "@opencode"
        const val CUSTOM = "@custom"
        const val CLOUD_CONTEXT_TOKENS = 32_768
        private const val TAG = "CompositeAdapter"

        fun isVirtual(modelId: String): Boolean = modelId.startsWith("@")
    }
}
