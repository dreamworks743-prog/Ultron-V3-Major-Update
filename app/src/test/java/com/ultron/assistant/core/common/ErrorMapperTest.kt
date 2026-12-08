package com.ultron.assistant.core.common

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ErrorMapperTest {

    @Test
    fun `unknown host maps to unreachable`() {
        val r = runCatchingUltron { throw UnknownHostException("x") }
        assertTrue(r.errorOrNull() is UltronError.Unreachable)
        assertTrue(r.errorOrNull()!!.retryable)
    }

    @Test
    fun `connect refused maps to unreachable`() {
        val r = runCatchingUltron { throw ConnectException() }
        assertTrue(r.errorOrNull() is UltronError.Unreachable)
    }

    @Test
    fun `socket timeout maps to timeout idle`() {
        val r = runCatchingUltron { throw SocketTimeoutException() }
        val e = r.errorOrNull() as UltronError.Timeout
        assertEquals(UltronError.Timeout.Phase.IDLE, e.phase)
    }

    @Test
    fun `existing ultron errors pass through untouched`() {
        val original = UltronError.Budget("over", UltronError.Budget.Dimension.TOKENS)
        val r = runCatchingUltron { throw original }
        assertTrue(r.errorOrNull() === original)
    }

    @Test
    fun `cancellation is rethrown never captured`() {
        assertThrows(CancellationException::class.java) {
            runCatchingUltron { throw CancellationException("stop") }
        }
    }

    @Test
    fun `map and flatMap short circuit on error`() {
        val err: UltronResult<Int> = UltronError.Internal("boom").err()
        assertEquals(err, err.map { it + 1 })
        assertEquals(err, err.flatMap { (it + 1).ok() })
        assertEquals(3, 2.ok().map { it + 1 }.getOrNull())
    }
}
