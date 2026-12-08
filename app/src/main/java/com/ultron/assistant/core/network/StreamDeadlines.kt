package com.ultron.assistant.core.network

import com.ultron.assistant.core.common.UltronError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Applies two different deadlines to a stream:
 *
 *  - [firstChunkMs] from subscription to the first element. A local model may
 *    spend a minute loading weights into memory; that is slow, not broken.
 *  - [idleMs] between consecutive elements. Once tokens are flowing, a long gap
 *    means the server stalled.
 *
 * Uses a buffered [Result] channel so any items emitted right before an upstream
 * failure are always delivered downstream before the error is rethrown.
 */
fun <T> Flow<T>.withDeadlines(firstChunkMs: Long, idleMs: Long): Flow<T> = flow {
    coroutineScope {
        val channel = Channel<Result<T>>(Channel.BUFFERED)
        val producer = launch {
            try {
                this@withDeadlines.collect { item ->
                    channel.send(Result.success(item))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                channel.send(Result.failure(t))
            } finally {
                channel.close()
            }
        }

        var deadline = firstChunkMs
        var phase = UltronError.Timeout.Phase.FIRST_TOKEN
        try {
            while (true) {
                val received = withTimeoutOrNull(deadline) { channel.receiveCatching() }
                    ?: throw UltronError.Timeout(
                        timeoutMessage(phase, deadline), phase
                    )
                if (received.isClosed) {
                    received.exceptionOrNull()?.let { throw it }
                    break
                }
                emit(received.getOrThrow().getOrThrow())
                deadline = idleMs
                phase = UltronError.Timeout.Phase.IDLE
            }
        } finally {
            producer.cancel()
            channel.close()
        }
    }
}

private fun timeoutMessage(phase: UltronError.Timeout.Phase, ms: Long): String = when (phase) {
    UltronError.Timeout.Phase.FIRST_TOKEN ->
        "The model did not start responding within ${ms / 1000}s. It may still be loading."
    else ->
        "The response stalled for ${ms / 1000}s."
}
