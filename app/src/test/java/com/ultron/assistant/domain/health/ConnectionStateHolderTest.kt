package com.ultron.assistant.domain.health

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.core.network.ConnectivityMonitor
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionStateHolderTest {

    private fun holder(
        probe: ServerProbe,
        clock: FixedClock,
        scope: CoroutineScope
    ): ConnectionStateHolder {
        val connectivity = mockk<ConnectivityMonitor>(relaxed = true)
        every { connectivity.online } returns flowOf(true)
        every { connectivity.isOnline() } returns true
        return ConnectionStateHolder(probe, connectivity, clock, scope)
    }

    @Test
    fun `first refresh probes and publishes the result`() = runTest {
        val probe = mockk<ServerProbe>()
        coEvery { probe.probe() } returns ServerStatus.Ready("0.5.0", 3)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val holder = holder(probe, FixedClock(0), scope)

        assertEquals(ServerStatus.Unknown, holder.status.value)
        holder.refresh()
        assertEquals(ServerStatus.Ready("0.5.0", 3), holder.status.value)
    }

    @Test
    fun `a second refresh inside the cache window does not probe again`() = runTest {
        var calls = 0
        val probe = mockk<ServerProbe>()
        coEvery { probe.probe() } answers { calls++; ServerStatus.Ready("0.5.0", 1) }
        val clock = FixedClock(1_000)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val holder = holder(probe, clock, scope)

        holder.refresh()
        clock.fixed += 5_000
        holder.refresh()
        assertEquals(1, calls)

        clock.fixed += ConnectionStateHolder.CACHE_MS
        holder.refresh()
        assertEquals(2, calls)
    }

    @Test
    fun `force bypasses the cache`() = runTest {
        var calls = 0
        val probe = mockk<ServerProbe>()
        coEvery { probe.probe() } answers { calls++; ServerStatus.NoModels("0.5.0") }
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val holder = holder(probe, FixedClock(0), scope)

        holder.refresh()
        holder.refresh(force = true)
        assertEquals(2, calls)
    }

    @Test
    fun `invalidate resets to unknown so the next probe is honest`() = runTest {
        val probe = mockk<ServerProbe>()
        coEvery { probe.probe() } returns ServerStatus.Ready("0.5.0", 1)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val holder = holder(probe, FixedClock(0), scope)

        holder.refresh()
        assertTrue(holder.status.value.isUsable)
        holder.invalidate()
        assertEquals(ServerStatus.Unknown, holder.status.value)
    }
}
