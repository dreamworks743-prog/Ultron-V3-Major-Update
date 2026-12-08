package com.ultron.assistant.data.provider

import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.common.defaultErrorMapper
import com.ultron.assistant.core.common.runCatchingUltron
import com.ultron.assistant.core.network.NdjsonReader
import com.ultron.assistant.core.network.OllamaApi
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.core.network.dto.ChatMessageDto
import com.ultron.assistant.core.network.dto.ChatRequestDto
import com.ultron.assistant.core.network.dto.ChatStreamChunkDto
import com.ultron.assistant.core.network.dto.EmbedRequestDto
import com.ultron.assistant.core.network.dto.OptionsDto
import com.ultron.assistant.core.network.dto.RunningModelDto
import com.ultron.assistant.core.network.dto.ToolDto
import com.ultron.assistant.core.network.dto.ToolFunctionDto
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.ModelAdapter
import com.ultron.assistant.domain.provider.StopReason
import com.ultron.assistant.domain.provider.Usage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The only provider in v0.1.
 *
 * Responsibilities beyond translation:
 *  - leave time-to-first-token and idle deadlines to the run executor
 *    (withDeadlines), which can report them as typed timeouts with a phase,
 *  - convert the NDJSON stream into the normalised ChatChunk stream,
 *  - accumulate tool calls and surface them once, at the end of the turn,
 *  - never retry anything: retry policy belongs to the caller that owns the run.
 */
@Singleton
class OllamaModelAdapter @Inject constructor(
    private val api: OllamaApi,
    @IoDispatcher private val io: CoroutineDispatcher
) : ModelAdapter {

    override val providerId: String = PROVIDER_ID

    override suspend fun health(): UltronResult<String> =
        runCatchingUltron(::defaultErrorMapper) { api.version().version }

    suspend fun runningModels(): UltronResult<List<RunningModelDto>> =
        runCatchingUltron(::defaultErrorMapper) { api.ps().models }

    suspend fun warmModel(modelId: String, keepAlive: String): UltronResult<Unit> =
        runCatchingUltron(::defaultErrorMapper) { api.warmModel(modelId, keepAlive) }

    override suspend fun listModels(): UltronResult<List<ModelRef>> =
        runCatchingUltron(::defaultErrorMapper) {
            api.tags().models.map { tag ->
                ModelRef(
                    id = tag.model ?: tag.name,
                    displayName = tag.name,
                    family = tag.details?.family,
                    parameterSize = tag.details?.parameterSize,
                    quantization = tag.details?.quantizationLevel,
                    sizeBytes = tag.size,
                    modifiedAt = tag.modifiedAt,
                    capabilities = ModelCapabilities.UNKNOWN
                )
            }.sortedBy { it.displayName.lowercase() }
        }

    override suspend fun capabilities(modelId: String): UltronResult<ModelCapabilities> =
        runCatchingUltron(::defaultErrorMapper) {
            OllamaCapabilityMapper.map(api.show(modelId))
        }

    override suspend fun embed(
        modelId: String,
        inputs: List<String>
    ): UltronResult<List<FloatArray>> = runCatchingUltron(::defaultErrorMapper) {
        api.embed(EmbedRequestDto(model = modelId, input = inputs))
            .embeddings.map { it.toFloatArray() }
    }

    override fun streamChat(request: ChatRequest): Flow<ChatChunk> = flow {
        val channel = Channel<Result<ChatChunk>>(Channel.BUFFERED)
        coroutineScope {
            val producer = launch(io) {
                try {
                    val dto = request.toDto()
                    val accumulator = ToolCallAccumulator()
                    var sawFirstChunk = false
                    var emittedDone = false
                    var streamStartMs: Long? = null
                    var streamChars = 0

                    UltronLog.payload(TAG) { "chat request: ${UltronJson.encodeToString(ChatRequestDto.serializer(), dto)}" }

                    api.chatStream(dto) { bodyChannel ->
                        NdjsonReader.forEachLine(bodyChannel) { line ->
                            // The first line is special: reaching it proves the model loaded
                            // and started producing. Everything after it is governed by the
                            // socket idle timeout configured on the client.
                            if (!sawFirstChunk) sawFirstChunk = true

                            val chunk = NdjsonReader.parseLine<ChatStreamChunkDto>(line)

                            chunk.error?.let { message ->
                                throw UltronError.TransientProvider("Server error: $message")
                            }

                            chunk.message?.thinking
                                ?.takeIf { it.isNotEmpty() }
                                ?.let { channel.send(Result.success(ChatChunk.Thinking(it))) }

                            chunk.message?.content
                                ?.takeIf { it.isNotEmpty() }
                                ?.let { text ->
                                    channel.send(Result.success(ChatChunk.Text(text)))
                                    if (streamStartMs == null) streamStartMs = System.currentTimeMillis()
                                    streamChars += text.length
                                    val elapsed = (System.currentTimeMillis() - streamStartMs!!).coerceAtLeast(1) / 1000.0
                                    if (elapsed > 0.5) {
                                        channel.send(
                                            Result.success(ChatChunk.Speed(streamChars.toDouble() / elapsed))
                                        )
                                    }
                                }

                            chunk.message?.toolCalls?.forEachIndexed { position, call ->
                                accumulator.accept(
                                    index = call.function.index ?: position,
                                    name = call.function.name,
                                    arguments = call.function.arguments
                                )
                            }

                            if (chunk.done) {
                                if (!accumulator.isEmpty()) {
                                    channel.send(Result.success(ChatChunk.Tools(accumulator.finish())))
                                }
                                channel.send(
                                    Result.success(
                                        ChatChunk.Done(
                                            usage = chunk.toUsage(),
                                            stopReason = mapStopReason(chunk.doneReason, !accumulator.isEmpty())
                                        )
                                    )
                                )
                                emittedDone = true
                                false // stop reading
                            } else {
                                true
                            }
                        }
                    }

                    // A stream that ends without a done flag is a contract violation; the
                    // caller must be able to tell this apart from a normal finish, because
                    // the partial text is still worth keeping.
                    if (!emittedDone) {
                        throw UltronError.ProviderContract("Stream ended without a done marker")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    channel.send(Result.failure(t))
                } finally {
                    channel.close()
                }
            }

            try {
                for (item in channel) {
                    emit(item.getOrThrow())
                }
            } finally {
                producer.cancel()
                channel.close()
            }
        }
    }

    /* ---------------- mapping ---------------- */

    /**
     * True/Fast mode keeps the turn short; High-Effort mode raises the context,
     * output budget and temperature. `think` is only sent when the model actually
     * advertises Ollama's thinking capability, because Ollama rejects the flag on
     * models that do not support it.
     */
    private suspend fun ChatRequest.toDto(): ChatRequestDto {
        val fast = settings.fastMode || voiceMode
        val cloudTag = modelId.endsWith("-cloud") || modelId.endsWith(":cloud")
        val think = when {
            fast -> false
            supportsThinking(modelId) -> true
            else -> null
        }
        return ChatRequestDto(
        model = modelId,
        messages = buildList {
            if (settings.systemPrompt.isNotBlank()) {
                add(ChatMessageDto(role = "system", content = settings.systemPrompt))
            }
            addAll(turns.map { turn ->
                ChatMessageDto(
                    role = turn.role.wire(),
                    content = turn.content,
                    images = turn.images.takeIf { it.isNotEmpty() },
                    toolName = turn.toolName
                )
            })
        },
        stream = true,
        think = think,
        tools = tools.takeIf { it.isNotEmpty() }?.map { schema ->
            ToolDto(
                function = ToolFunctionDto(
                    name = schema.name,
                    description = schema.description,
                    parameters = UltronJson.decodeFromString(
                        JsonObject.serializer(), schema.parametersJson
                    )
                )
            )
        },
        options = if (fast) {
            OptionsDto(
                temperature = 0.3f,
                topP = settings.topP,
                numCtx = minOf(settings.contextTokens, FAST_NUM_CTX),
                numPredict = minOf(settings.maxOutputTokens, FAST_NUM_PREDICT),
                repeatPenalty = settings.repeatPenalty,
                seed = settings.seed
            )
        } else {
            OptionsDto(
                temperature = 0.5f,
                topP = settings.topP,
                numCtx = maxOf(settings.contextTokens, DEEP_NUM_CTX),
                numPredict = maxOf(settings.maxOutputTokens, DEEP_NUM_PREDICT),
                repeatPenalty = settings.repeatPenalty,
                seed = settings.seed
            )
        },
        // Cloud tags load no local weights, so a long keep-alive costs nothing and
        // removes cold-start latency between turns.
        keepAlive = if (cloudTag) "30m" else "${settings.keepAliveMinutes}m"
    )
    }

    /**
     * Capability checks cost one /api/show round-trip per model, so the answer is
     * cached. A model that cannot be queried is treated as non-thinking.
     */
    private suspend fun supportsThinking(modelId: String): Boolean {
        thinkingSupport[modelId]?.let { return it }
        val supported = runCatching {
            api.show(modelId).capabilities.contains("thinking")
        }.getOrDefault(false)
        thinkingSupport[modelId] = supported
        return supported
    }

    private val thinkingSupport = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private fun MessageRole.wire(): String = when (this) {
        MessageRole.SYSTEM -> "system"
        MessageRole.USER -> "user"
        MessageRole.ASSISTANT -> "assistant"
        MessageRole.TOOL -> "tool"
    }

    private fun ChatStreamChunkDto.toUsage(): Usage? {
        if (promptEvalCount == null && evalCount == null) return null
        return Usage(
            tokensIn = promptEvalCount ?: 0,
            tokensOut = evalCount ?: 0,
            totalDurationMs = (totalDuration ?: 0) / 1_000_000,
            loadDurationMs = (loadDuration ?: 0) / 1_000_000,
            evalDurationMs = (evalDuration ?: 0) / 1_000_000
        )
    }

    private fun mapStopReason(reason: String?, hadTools: Boolean): StopReason = when {
        hadTools -> StopReason.TOOL_CALLS
        reason == null || reason == "stop" -> StopReason.STOP
        reason == "length" -> StopReason.LENGTH
        else -> StopReason.STOP
    }

    companion object {
        const val PROVIDER_ID = "ollama"
        const val TAG = "OllamaAdapter"

        private const val FAST_NUM_CTX = 4096
        private const val FAST_NUM_PREDICT = 512
        private const val DEEP_NUM_CTX = 16384
        private const val DEEP_NUM_PREDICT = 2048
    }
}
