package com.ultron.assistant.core.network

import app.cash.turbine.test
import com.ultron.assistant.core.common.UltronError
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamDeadlinesTest {

    @Test
    fun `slow first chunk inside the limit passes`() = runTest {
        flow {
            delay(5_000)
            emit("a")
            emit("b")
        }.withDeadlines(firstChunkMs = 10_000, idleMs = 1_000).test {
            assertEquals("a", awaitItem())
            assertEquals("b", awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun `no first chunk in time is a FIRST_TOKEN timeout`() = runTest {
        flow<String> {
            delay(20_000)
            emit("late")
        }.withDeadlines(firstChunkMs = 10_000, idleMs = 1_000).test {
            val e = awaitError() as UltronError.Timeout
            assertEquals(UltronError.Timeout.Phase.FIRST_TOKEN, e.phase)
        }
    }

    @Test
    fun `gap between chunks beyond idle limit is an IDLE timeout`() = runTest {
        flow {
            emit("a")
            delay(5_000)
            emit("b")
        }.withDeadlines(firstChunkMs = 10_000, idleMs = 1_000).test {
            assertEquals("a", awaitItem())
            val e = awaitError() as UltronError.Timeout
            assertEquals(UltronError.Timeout.Phase.IDLE, e.phase)
        }
    }

    @Test
    fun `long generation with steady chunks never times out`() = runTest {
        flow {
            repeat(100) {
                delay(800)
                emit(it)
            }
        }.withDeadlines(firstChunkMs = 2_000, idleMs = 1_000).test {
            repeat(100) { assertEquals(it, awaitItem()) }
            awaitComplete()
        }
    }

    @Test
    fun `upstream errors propagate unchanged`() = runTest {
        flow<String> {
            emit("a")
            throw UltronError.ProviderContract("bad line")
        }.withDeadlines(10_000, 10_000).test {
            assertEquals("a", awaitItem())
            assertTrue(awaitError() is UltronError.ProviderContract)
        }
    }
}
