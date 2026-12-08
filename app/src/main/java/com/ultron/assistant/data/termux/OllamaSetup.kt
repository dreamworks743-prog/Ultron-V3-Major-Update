package com.ultron.assistant.data.termux

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import com.ultron.assistant.core.network.NdjsonReader
import com.ultron.assistant.core.network.OllamaApi
import com.ultron.assistant.core.network.dto.PullProgressDto
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.data.provider.cloud.CloudRanking
import com.ultron.assistant.domain.health.ConnectionStateHolder
import com.ultron.assistant.domain.repository.ModelRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SetupState {
    data class Step(val title: String, val detail: String? = null, val fraction: Float? = null) : SetupState
    data class Done(
        val model: String?,
        val installedModels: List<String>,
        val loadedModels: List<String>,
        val message: String
    ) : SetupState
    data class Failed(val reason: String) : SetupState
}

/**
 * Coordinates the local Ollama setup with AntiGem Termux:
 *
 *  1. Preflight check (AntiGem installed, loopback local mode, ARM64 arch, memory/storage, bridge).
 *  2. Prepare runtime & idempotent `ollama serve` launch if stopped.
 *  3. Verify the HTTP API (`GET /api/version`).
 *  4. Discover already-installed models (`GET /api/tags` & `GET /api/ps`).
 *  5. If nothing is installed (or [run] is asked for a specific model), pull it with
 *     `POST /api/pull` and stream live NDJSON progress. Zero-GB `:cloud` tags are
 *     supported: only the manifest is fetched and inference runs on Ollama Cloud.
 *  6. Warm the selected model (`POST /api/chat` with `messages = []`), 30-minute
 *     keep-alive for `:cloud` tags since they hold no local RAM.
 *  7. Refresh the shared model catalog, bind the model and report connection status.
 */
@Singleton
class OllamaSetup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val termux: TermuxBridge,
    private val api: OllamaApi,
    private val settings: SettingsRepository,
    private val models: ModelRepository,
    private val connection: ConnectionStateHolder
) {

    private suspend fun ready(): Boolean = try {
        api.version()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private suspend fun discoverInstalled(): List<String> = runCatching {
        api.tags().models.map { it.model ?: it.name }.distinct()
    }.getOrDefault(emptyList())

    private suspend fun discoverLoaded(): List<String> = runCatching {
        api.ps().models.map { it.model ?: it.name }.distinct()
    }.getOrDefault(emptyList())

    /**
     * [targetModel] is optional so every existing caller keeps compiling and gets
     * the automatic behavior: pick up whatever is already installed, otherwise
     * pull [DEFAULT_CLOUD_MODEL]. Pass a tag (for example a recommended `:cloud`
     * model or a local one) to pull and bind that exact model.
     */
    fun run(targetModel: String? = null): Flow<SetupState> = flow {
        // Step 1 — Preflight check
        emit(SetupState.Step("Checking AntiGem environment", fraction = 0.1f))
        val currentSettings = settings.current()
        val baseUrl = currentSettings.ollamaBaseUrl
        if (!isLoopback(baseUrl)) {
            emit(
                SetupState.Failed(
                    "Local AI is set to a remote server instead of this phone. " +
                        "Reset the local server address in Settings to connect AntiGem on this device."
                )
            )
            return@flow
        }

        val env = termux.inspectEnvironment()
        val memInfo = ActivityManager.MemoryInfo().also {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(it)
        }
        val gb = 1024.0 * 1024.0 * 1024.0
        val availRamGb = memInfo.availMem / gb
        val freeDiskGb = runCatching { StatFs(Environment.getDataDirectory().path).availableBytes / gb }.getOrDefault(0.0)

        // Reuse already-running server immediately if reachable, even before bridge checks.
        if (!ready()) {
            if (!env.installed) {
                emit(SetupState.Failed("AntiGem is not installed on this phone."))
                return@flow
            }
            if (!env.isArm64) {
                emit(SetupState.Failed("This phone architecture does not support the local Ollama runtime."))
                return@flow
            }
            if (freeDiskGb < MIN_DISK_GB) {
                emit(SetupState.Failed("Not enough free storage available to prepare the local AI runtime."))
                return@flow
            }

            // Step 2 & 3 — Prepare runtime & start server idempotently
            emit(SetupState.Step("Preparing local AI engine", fraction = 0.25f))
            val startedDirect = termux.runOperation(AntiGemOperation.PREPARE_AND_START_OLLAMA)
            if (startedDirect) {
                emit(SetupState.Step("Starting Ollama server", "Launching background service in AntiGem", fraction = 0.4f))
            } else {
                termux.copyCommandToClipboard()
                val opened = termux.openTerminal()
                val hint = if (opened) {
                    "One-time setup command copied and AntiGem opened. Paste it once, press Enter, then return here."
                } else {
                    "One-time setup command copied. Open AntiGem Terminal, paste it, press Enter, then return here."
                }
                emit(SetupState.Step("Starting Ollama server", hint, fraction = 0.35f))
            }

            // Step 4 — Verify the HTTP API responds
            val startedAt = System.currentTimeMillis()
            while (!ready()) {
                val seconds = (System.currentTimeMillis() - startedAt) / 1000
                if (seconds > START_TIMEOUT_SECONDS) {
                    emit(
                        SetupState.Failed(
                            "Local Ollama did not respond yet. Ensure the setup command finished in AntiGem and try again."
                        )
                    )
                    return@flow
                }
                val note = if (startedDirect) {
                    "Waiting for local server response (${seconds}s)"
                } else {
                    "Paste the copied command in AntiGem if you haven't yet (${seconds}s)"
                }
                emit(SetupState.Step("Checking connection", note, fraction = 0.45f))
                delay(1_000)
            }
        } else {
            emit(SetupState.Step("Checking connection", "Local Ollama server is active", fraction = 0.45f))
        }

        // Step 5 — Discover installed models; pull when nothing is present or a
        // specific tag was requested (works for :cloud manifests and local weights).
        emit(SetupState.Step("Checking available models", fraction = 0.50f))
        var installed = discoverInstalled()
        val requested = targetModel?.trim()?.takeIf { it.isNotBlank() }
        val modelToPull = when {
            requested != null && requested !in installed -> requested
            installed.isEmpty() -> DEFAULT_CLOUD_MODEL
            else -> null
        }

        if (modelToPull != null) {
            emit(
                SetupState.Step(
                    title = "Connecting model",
                    detail = "Pulling $modelToPull via Ollama",
                    fraction = 0.55f
                )
            )

            val pullFailure: Throwable? = try {
                api.pullStream(modelToPull) { bodyChannel ->
                    NdjsonReader.forEachLine(bodyChannel) { line ->
                        val progress = NdjsonReader.parseLine<PullProgressDto>(line)
                        progress.error?.let { err -> throw IllegalStateException(err) }

                        val total = progress.total
                        val completed = progress.completed
                        val ratio = if (total != null && total > 0L && completed != null) {
                            (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val pctText = if (total != null && total > 0L) {
                            "${(ratio * 100).toInt()}%"
                        } else {
                            progress.status.ifBlank { "preparing" }
                        }
                        emit(
                            SetupState.Step(
                                title = "Pulling $modelToPull",
                                detail = "${progress.status} ($pctText)",
                                fraction = 0.55f + (0.25f * ratio)
                            )
                        )
                        progress.status != "success"
                    }
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                t
            }

            if (pullFailure != null) {
                val msg = pullFailure.message.orEmpty()
                val needsSignin = msg.contains("401", ignoreCase = true) ||
                    msg.contains("unauthorized", ignoreCase = true) ||
                    msg.contains("signin", ignoreCase = true) ||
                    msg.contains("sign in", ignoreCase = true)
                if (needsSignin) {
                    termux.copyCommandToClipboard(TermuxBridge.OLLAMA_SIGNIN_COMMAND)
                    termux.openTerminal()
                    emit(
                        SetupState.Failed(
                            "Ollama Cloud sign-in required once. 'ollama signin' has been copied and AntiGem opened—paste it, sign in, then tap Setup again."
                        )
                    )
                } else {
                    emit(SetupState.Failed("Failed to pull $modelToPull: ${msg.ifBlank { "unknown error" }}"))
                }
                return@flow
            }

            installed = discoverInstalled()
        }

        models.refresh()
        connection.refreshAsync(force = true)

        if (installed.isEmpty()) {
            emit(
                SetupState.Failed(
                    "Ollama is running, but no model could be registered. Try pulling a model in Settings."
                )
            )
            return@flow
        }

        // Step 6 — Select & warm the model (zero-RAM 30m keep-alive for :cloud tags)
        val preferred = requested?.takeIf { it in installed }
            ?: currentSettings.selectedModelId?.takeIf { it in installed }
            ?: installed.firstOrNull { isCloudTag(it) }
            ?: CloudRanking.bestInstalled(installed)
            ?: installed.first()

        emit(
            SetupState.Step(
                title = "Warming model",
                detail = "Keeping $preferred ready for instant replies",
                fraction = 0.85f
            )
        )
        val keepAlive = if (isCloudTag(preferred)) {
            // Cloud inference holds no local weights, so a long keep-alive is free.
            "30m"
        } else {
            memoryAwareKeepAlive(
                configuredMinutes = currentSettings.generation.keepAliveMinutes,
                lowMemory = memInfo.lowMemory,
                availRamGb = availRamGb
            )
        }
        runCatching { api.warmModel(preferred, keepAlive) }
        val loadedAfter = discoverLoaded()

        // Step 7 — Bind model to Ultron settings & catalog
        emit(SetupState.Step("Connecting Ultron", fraction = 0.95f))
        val current = currentSettings.selectedModelId
        val shouldBind = requested != null ||
            current == null ||
            (current !in installed && !current.startsWith("@"))
        if (shouldBind) {
            settings.setSelectedModelId(preferred)
        }
        models.refresh()
        connection.refreshAsync(force = true)

        val readyMessage = if (preferred in loadedAfter) {
            "Ollama connected ($preferred ready)"
        } else {
            "Ollama connected (${installed.size} model${if (installed.size == 1) "" else "s"} found)"
        }
        emit(
            SetupState.Done(
                model = preferred,
                installedModels = installed,
                loadedModels = loadedAfter,
                message = readyMessage
            )
        )
    }

    private fun memoryAwareKeepAlive(
        configuredMinutes: Int,
        lowMemory: Boolean,
        availRamGb: Double
    ): String = when {
        lowMemory || availRamGb < 1.5 -> "1m"
        availRamGb < 2.8 -> "${configuredMinutes.coerceAtMost(3)}m"
        else -> "${configuredMinutes.coerceIn(2, 15)}m"
    }

    private fun isLoopback(url: String): Boolean =
        url.contains("127.0.0.1") || url.contains("localhost") || url.contains("::1")

    /** Ollama Cloud models either end in `-cloud`/`:cloud` or match a known cloud prefix. */
    private fun isCloudTag(model: String): Boolean =
        model.endsWith("-cloud") || model.endsWith(":cloud") ||
            CLOUD_MODEL_PREFIXES.any { model.startsWith(it) }

    companion object {
        private const val START_TIMEOUT_SECONDS = 15 * 60
        private const val MIN_DISK_GB = 0.5

        /**
         * Lightweight Ollama Cloud model (0 GB local weights, runs on Ollama Cloud).
         * Users can pick any other cloud or local model tag via the pull selector.
         * Tags verified against ollama.com/library as of Dec 2026.
         */
        const val DEFAULT_CLOUD_MODEL = "gpt-oss:120b"

        /** Ollama Cloud model name prefixes — run on Ollama Cloud, no local weights download. */
        val CLOUD_MODEL_PREFIXES = listOf(
            "gpt-oss", "gemma4", "deepseek-v4", "kimi-k3", "kimi-k2",
            "mistral-large", "glm-5", "nemotron-3", "mimo-v2", "beam",
            "muse-spark", "inkling-2", "hy4", "ergo", "clef"
        )

        /** Verified real Ollama models — cloud tags (zero download) + local tags. */
        val RECOMMENDED_FREE_MODELS = listOf(
            "gpt-oss:120b",        // Ollama Cloud — OpenAI GPT-OSS 120B
            "gemma4:31b",          // Ollama Cloud — Google Gemma 4 31B
            "deepseek-v4.1-flash", // Ollama Cloud — DeepSeek V4.1 Flash
            "qwen3:8b"             // Local — Qwen3 8B (~5 GB download)
        )
    }
}
