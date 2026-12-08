package com.ultron.assistant.data.provider

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.data.localmodels.LocalGgufEngine
import com.ultron.assistant.data.localmodels.LocalModelPresetCatalog
import com.ultron.assistant.data.localmodels.LocalModelStore
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.StopReason
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Provider adapter for the offline GGUF engine.
 *
 * Like the blueprint, model IDs are exposed as `@local_gguf/<preset id>`. The
 * adapter is deliberately strict: if the native engine is not present or no
 * model is loaded, it raises a typed device error. It never pretends to have
 * generated text and never routes an offline request to the cloud.
 */
@Singleton
class LocalGgufModelAdapter @Inject constructor(
    private val engine: LocalGgufEngine
) {
    val isConfigured: Boolean get() = engine.isAvailable

    fun models(): List<ModelRef> =
        LocalModelPresetCatalog.presets.map { preset ->
            ModelRef(
                id = "$PREFIX/${preset.id}",
                displayName = "Offline · ${preset.name}",
                family = "local_gguf",
                parameterSize = null,
                quantization = "Q4_K_M",
                sizeBytes = preset.sizeMb.toLong() * 1024L * 1024L,
                modifiedAt = null,
                capabilities = ModelCapabilities(
                    textInput = true,
                    imageInput = false,
                    toolCalling = false,
                    thinking = false,
                    embedding = false,
                    contextTokens = 2048,
                    verified = false
                )
            )
        }

    fun capabilities(): ModelCapabilities = ModelCapabilities(
        textInput = true,
        imageInput = false,
        toolCalling = false,
        thinking = false,
        embedding = false,
        contextTokens = 2048,
        verified = false
    )

    fun stream(request: ChatRequest): Flow<ChatChunk> = flow {
        val presetId = request.modelId.substringAfter("$PREFIX/")
        val preset = LocalModelPresetCatalog.byId(presetId)
            ?: throw UltronError.Validation("Unknown offline model: $presetId")
        if (!engine.isAvailable) {
            throw UltronError.Device("Offline engine unavailable", engine.unavailableReason)
        }
        val state = engine.state()
        if (state !is LocalGgufEngine.State.Loaded || state.presetId != preset.id) {
            engine.load(preset).getOrElse { throw it }
        }
        val prompt = buildPrompt(request)
        var tokens = 0
        val started = System.currentTimeMillis()
        engine.stream(prompt).collect { text ->
            emit(ChatChunk.Text(text))
            tokens += (text.count { it == ' ' } + 1)
            val elapsed = (System.currentTimeMillis() - started) / 1000.0
            if (elapsed > 0.25) {
                emit(ChatChunk.Speed(tokens / elapsed))
            }
        }
        emit(ChatChunk.Done(usage = null, stopReason = StopReason.STOP))
    }

    /** ChatML is the common template across the curated presets. */
    private fun buildPrompt(request: ChatRequest): String = buildString {
        request.turns.forEach { turn ->
            val role = when (turn.role.name.lowercase()) {
                "system" -> "system"
                "assistant" -> "assistant"
                "tool" -> "tool"
                else -> "user"
            }
            append("<|im_start|>").append(role).append('\n')
            append(turn.content).append("<|im_end|>\n")
        }
        append("<|im_start|>assistant\n")
    }

    companion object {
        const val PREFIX = "@local_gguf"
    }
}
