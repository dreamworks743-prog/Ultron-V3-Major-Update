package com.ultron.assistant.domain.run

import com.ultron.assistant.core.common.UltronError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RunMeterTest {

    @Test
    fun `model call ceiling stops the loop before the call`() {
        val meter = RunMeter(RunBudget(maxModelCalls = 2), startedAt = 0)
        meter.chargeModelCall(1)
        meter.chargeModelCall(2)
        val e = assertThrows(UltronError.Budget::class.java) { meter.chargeModelCall(3) }
        assertEquals(UltronError.Budget.Dimension.MODEL_CALLS, e.dimension)
        assertEquals(2, meter.modelCalls)
    }

    @Test
    fun `simple chat budget allows no tool calls`() {
        val meter = RunMeter(RunBudget.SIMPLE_CHAT, startedAt = 0)
        assertThrows(UltronError.Budget::class.java) { meter.chargeToolCall(1) }
    }

    @Test
    fun `wall clock is enforced on every charge`() {
        val meter = RunMeter(RunBudget(maxWallClockMs = 1_000), startedAt = 0)
        meter.chargeModelCall(500)
        val e = assertThrows(UltronError.Budget::class.java) { meter.chargeModelCall(1_500) }
        assertEquals(UltronError.Budget.Dimension.WALL_CLOCK, e.dimension)
    }

    @Test
    fun `streamed token ceiling fires mid stream`() {
        val meter = RunMeter(RunBudget(maxOutputTokens = 100), startedAt = 0)
        meter.addStreamedTokens(60)
        assertThrows(UltronError.Budget::class.java) { meter.addStreamedTokens(60) }
    }

    @Test
    fun `usage from the server accumulates`() {
        val meter = RunMeter(RunBudget(), startedAt = 0)
        meter.addUsage(10, 5)
        meter.addUsage(3, 2)
        assertEquals(13, meter.tokensIn)
        assertEquals(7, meter.tokensOut)
    }
}
