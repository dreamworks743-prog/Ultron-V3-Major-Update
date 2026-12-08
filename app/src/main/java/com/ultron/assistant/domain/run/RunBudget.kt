package com.ultron.assistant.domain.run

import com.ultron.assistant.core.common.UltronError

/**
 * Hard ceilings for one run. Checked before each model call and each tool call,
 * never only at the end: the point is to stop a loop, not to report one.
 */
data class RunBudget(
    val maxModelCalls: Int = 8,
    val maxToolCalls: Int = 12,
    val maxOutputTokens: Int = 8_192,
    val maxWallClockMs: Long = 10 * 60 * 1000,
    val firstChunkTimeoutMs: Long = 120_000,
    val idleTimeoutMs: Long = 45_000
) {
    companion object {
        /** A plain chat turn: one model call, no tools, shorter ceiling. */
        val SIMPLE_CHAT = RunBudget(
            maxModelCalls = 1,
            maxToolCalls = 0,
            maxWallClockMs = 5 * 60 * 1000
        )
    }
}

/** Mutable counters for an in-flight run. Not thread-safe by design: one run, one coroutine. */
class RunMeter(private val budget: RunBudget, private val startedAt: Long) {

    val maxToolCalls: Int get() = budget.maxToolCalls

    var modelCalls: Int = 0; private set
    var toolCalls: Int = 0; private set
    var tokensIn: Int = 0; private set
    var tokensOut: Int = 0; private set

    fun chargeModelCall(now: Long) {
        checkWallClock(now)
        if (modelCalls + 1 > budget.maxModelCalls) {
            throw UltronError.Budget(
                "This run reached its limit of ${budget.maxModelCalls} model call(s).",
                UltronError.Budget.Dimension.MODEL_CALLS
            )
        }
        modelCalls++
    }

    fun chargeToolCall(now: Long) {
        checkWallClock(now)
        if (toolCalls + 1 > budget.maxToolCalls) {
            throw UltronError.Budget(
                "This run reached its limit of ${budget.maxToolCalls} tool call(s).",
                UltronError.Budget.Dimension.TOOL_CALLS
            )
        }
        toolCalls++
    }

    fun addUsage(inTokens: Int, outTokens: Int) {
        tokensIn += inTokens
        tokensOut += outTokens
    }

    fun addStreamedTokens(estimated: Int) {
        tokensOut += estimated
        if (tokensOut > budget.maxOutputTokens) {
            throw UltronError.Budget(
                "This run produced more than ${budget.maxOutputTokens} tokens.",
                UltronError.Budget.Dimension.TOKENS
            )
        }
    }

    private fun checkWallClock(now: Long) {
        if (now - startedAt > budget.maxWallClockMs) {
            throw UltronError.Budget(
                "This run exceeded ${budget.maxWallClockMs / 60_000} minutes.",
                UltronError.Budget.Dimension.WALL_CLOCK
            )
        }
    }
}
