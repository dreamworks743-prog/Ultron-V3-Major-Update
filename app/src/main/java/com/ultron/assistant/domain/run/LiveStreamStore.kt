package com.ultron.assistant.domain.run

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class LiveStream(
    val messageId: String,
    val text: String = "",
    val thinking: String = "",
    val firstTokenMs: Long? = null,
    val startedAtMs: Long = 0L,
    val tokensPerSecond: Double? = null
)

/**
 * In-memory live buffer for active streaming replies.
 *
 * Updating Room SQLite on every token wakes Room's invalidation tracker and
 * re-queries the full conversation list 8-30 times per second. Keeping active
 * stream deltas in RAM lets Compose render incoming text and thinking traces at
 * frame cadence while [DeltaWriter] checkpoints to SQLite at a calm interval.
 */
@Singleton
class LiveStreamStore @Inject constructor() {

    private val _streams = MutableStateFlow<Map<String, LiveStream>>(emptyMap())
    val streams: StateFlow<Map<String, LiveStream>> = _streams.asStateFlow()

    fun begin(messageId: String, startedAtMs: Long) {
        _streams.update { it + (messageId to LiveStream(messageId = messageId, startedAtMs = startedAtMs)) }
    }

    fun appendText(messageId: String, delta: String, nowMs: Long) {
        if (delta.isEmpty()) return
        _streams.update { current ->
            val prev = current[messageId] ?: LiveStream(messageId = messageId, startedAtMs = nowMs)
            val ttft = prev.firstTokenMs ?: (nowMs - prev.startedAtMs).coerceAtLeast(1L)
            current + (messageId to prev.copy(text = prev.text + delta, firstTokenMs = ttft))
        }
    }

    fun appendThinking(messageId: String, delta: String, nowMs: Long) {
        if (delta.isEmpty()) return
        _streams.update { current ->
            val prev = current[messageId] ?: LiveStream(messageId = messageId, startedAtMs = nowMs)
            current + (messageId to prev.copy(thinking = prev.thinking + delta))
        }
    }

    fun setSpeed(messageId: String, tokensPerSecond: Double) {
        _streams.update { current ->
            val prev = current[messageId] ?: LiveStream(messageId = messageId)
            current + (messageId to prev.copy(tokensPerSecond = tokensPerSecond))
        }
    }

    fun finish(messageId: String) {
        _streams.update { it - messageId }
    }
}
