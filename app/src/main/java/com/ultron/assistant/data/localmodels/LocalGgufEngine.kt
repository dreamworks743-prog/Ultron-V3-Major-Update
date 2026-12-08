package com.ultron.assistant.data.localmodels

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridge to the optional `libultron_llama.so` native engine.
 *
 * The V3 blueprint vendors llama.cpp as a `:llama-engine` NDK module. This
 * build does not bundle that module, so the engine is compiled behind an
 * explicit capability check: if the library is missing the app says so and
 * refuses to answer. It never fabricates tokens, and it never silently falls
 * back to a cloud model when the user picked an offline one.
 */
@Singleton
class LocalGgufEngine @Inject constructor(
    private val store: LocalModelStore
) {
    sealed interface State {
        data class Unavailable(val reason: String) : State
        data object Idle : State
        data class Loaded(val presetId: String, val ramMb: Int) : State
    }

    private val native: LocalGgufNative? = try {
        LocalGgufNative()
    } catch (t: Throwable) {
        UltronLog.w(TAG, t) { "llama.cpp native library is not bundled in this build" }
        null
    }

    @Volatile
    private var loadedModel: Long = 0L

    @Volatile
    private var loadedPresetId: String? = null

    val isAvailable: Boolean get() = native != null

    val unavailableReason: String
        get() = "The offline llama.cpp engine is not bundled in this build. " +
            "Add the :llama-engine NDK module to enable on-device inference."

    fun state(): State = when {
        native == null -> State.Unavailable(unavailableReason)
        loadedModel != 0L -> State.Loaded(loadedPresetId.orEmpty(), ramMbOf(loadedPresetId))
        else -> State.Idle
    }

    suspend fun load(preset: LocalModelPreset): Result<Unit> = withContext(Dispatchers.IO) {
        val bridge = native
            ?: return@withContext Result.failure(
                UltronError.Device("Offline engine unavailable", unavailableReason)
            )
        val file: File = store.effectiveFile(preset)
            ?: return@withContext Result.failure(
                UltronError.Device("Model not downloaded", "Download ${preset.name} first.")
            )
        unload()
        val settings = store.settings.value
        runCatching {
            val id = bridge.nativeLoadModel(
                file.absolutePath,
                settings.contextSize,
                settings.threads,
                settings.gpuLayers
            )
            if (id == 0L) error("nativeLoadModel returned 0")
            loadedModel = id
            loadedPresetId = preset.id
        }
    }

    fun unload() {
        val bridge = native ?: return
        val id = loadedModel
        if (id != 0L) {
            runCatching { bridge.nativeUnload(id) }
        }
        loadedModel = 0L
        loadedPresetId = null
    }

    fun ramMbOf(presetId: String?): Int =
        presetId?.let(LocalModelPresetCatalog::byId)?.ramMb ?: 0

    /**
     * Streams a full reply. The native bridge is synchronous, so the generated
     * text is emitted in word-sized chunks to keep the UI and tok/s meter live.
     */
    fun stream(prompt: String): Flow<String> = flow {
        val bridge = native
            ?: throw UltronError.Device("Offline engine unavailable", unavailableReason)
        val id = loadedModel
        if (id == 0L) {
            throw UltronError.Device("No model loaded", "Load an offline model before chatting.")
        }
        val text = withContext(Dispatchers.IO) { bridge.nativeGenerate(id, prompt) }
        if (text.isBlank()) return@flow
        var index = 0
        while (index < text.length) {
            val end = minOf(index + CHUNK_CHARS, text.length)
            emit(text.substring(index, end))
            index = end
        }
    }.flowOn(Dispatchers.IO)

    private class LocalGgufNative {
        init {
            System.loadLibrary("ultron_llama")
        }

        external fun nativeLoadModel(path: String, nCtx: Int, nThreads: Int, gpuLayers: Int): Long
        external fun nativeGenerate(handle: Long, prompt: String): String
        external fun nativeUnload(handle: Long)
    }

    companion object {
        private const val TAG = "LocalGgufEngine"
        private const val CHUNK_CHARS = 24
    }
}
