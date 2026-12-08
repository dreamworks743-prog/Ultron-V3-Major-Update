package com.ultron.assistant.domain.run

import com.ultron.assistant.core.permission.PermissionGate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-run counters the pipeline reads: remaining tool calls, seen approval
 * hashes for dedupe, and permission checks. The executor registers a run with
 * its budget, decrements on each executed call, and clears it on terminal
 * state so a finished run holds nothing.
 */
@Singleton
class RunBudgetTracker @Inject constructor(
    private val permissions: PermissionGate
) {

    private data class State(var remainingToolCalls: Int, val seenHashes: MutableSet<String> = mutableSetOf())

    private val runs = mutableMapOf<String, State>()

    @Synchronized
    fun register(runId: String, maxToolCalls: Int) {
        runs[runId] = State(maxToolCalls)
    }

    @Synchronized
    fun remainingToolCalls(runId: String): Int = runs[runId]?.remainingToolCalls ?: 0

    @Synchronized
    fun consumeToolCall(runId: String) {
        runs[runId]?.let { it.remainingToolCalls-- }
    }

    @Synchronized
    fun seenHashes(runId: String): MutableSet<String> =
        runs.getOrPut(runId) { State(0) }.seenHashes

    @Synchronized
    fun clear(runId: String) { runs.remove(runId) }

    /** Queried at the moment of use; an unknown permission id fails closed. */
    fun hasPermission(permissionId: String): Boolean = permissions.isGrantedById(permissionId)
}
