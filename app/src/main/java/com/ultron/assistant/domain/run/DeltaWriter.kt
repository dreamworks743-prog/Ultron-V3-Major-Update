package com.ultron.assistant.domain.run

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.model.ToolProposal
import com.ultron.assistant.domain.repository.MessageRepository

/**
 * Coalesces streamed text before it reaches the database.
 *
 * A 7B model on a desktop GPU emits 30 to 80 tokens per second. One UPDATE per
 * token would mean up to 80 WAL writes per second, each waking the Room
 * invalidation tracker and re-emitting the whole message list to the UI. Both
 * the disk and the recomposition cost are avoided by flushing when either
 * threshold is crossed:
 *
 *   - [FLUSH_CHARS] characters buffered, or
 *   - [FLUSH_INTERVAL_MS] since the last flush.
 *
 * The result is roughly 8 writes per second regardless of model speed, which is
 * also the rate at which text is comfortable to read.
 *
 * Not thread-safe: one writer belongs to one run coroutine.
 */
class DeltaWriter(
    val messageId: String,
    private val messages: MessageRepository,
    private val clock: UltronClock
) {
    private val buffer = StringBuilder()
    private var lastFlushAt: Long = clock.nowMillis()
    private var lastProgressEventAt: Long = 0

    var totalChars: Int = 0
        private set

    var toolProposals: List<ToolProposal> = emptyList()

    private val round = StringBuilder()

    /** Starts collecting the text of one model round, so a tool turn can quote it. */
    fun beginRound() { round.setLength(0) }

    fun roundText(): String = round.toString()

    suspend fun append(text: String) {
        round.append(text)
        buffer.append(text)
        totalChars += text.length
        val now = clock.nowMillis()
        if (buffer.length >= FLUSH_CHARS || now - lastFlushAt >= FLUSH_INTERVAL_MS) {
            flush()
        }
    }

    suspend fun flush() {
        if (buffer.isEmpty()) return
        val pending = buffer.toString()
        buffer.setLength(0)
        lastFlushAt = clock.nowMillis()
        messages.appendDelta(messageId, pending)
    }

    /** Flush that never throws; used on the failure and cancellation paths. */
    suspend fun flushQuietly() {
        runCatching { flush() }
    }

    /** Rate-limits progress events so run_events does not mirror the token stream. */
    fun shouldEmitProgress(): Boolean {
        val now = clock.nowMillis()
        if (now - lastProgressEventAt < PROGRESS_EVENT_INTERVAL_MS) return false
        lastProgressEventAt = now
        return true
    }

    companion object {
        const val FLUSH_CHARS = 256
        const val FLUSH_INTERVAL_MS = 500L
        const val PROGRESS_EVENT_INTERVAL_MS = 2_000L
    }
}
