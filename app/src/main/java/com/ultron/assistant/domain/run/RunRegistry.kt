package com.ultron.assistant.domain.run

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks in-flight runs so the UI can show "working" and offer Stop, and so a
 * second send into the same conversation is refused rather than interleaved.
 *
 * Holds Jobs, not coroutine scopes: the scope belongs to the executor and
 * outlives any screen.
 */
@Singleton
class RunRegistry @Inject constructor() {

    private val jobs = ConcurrentHashMap<String, Job>()
    private val byConversation = ConcurrentHashMap<String, String>()

    private val _active = MutableStateFlow<Set<String>>(emptySet())
    val activeRuns: StateFlow<Set<String>> = _active.asStateFlow()

    /** One honest line describing what the active run is doing right now. */
    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()

    fun register(runId: String, conversationId: String, job: Job) {
        jobs[runId] = job
        byConversation[conversationId] = runId
        _active.value = jobs.keys.toSet()
        job.invokeOnCompletion { unregister(runId, conversationId) }
    }

    private fun unregister(runId: String, conversationId: String) {
        jobs.remove(runId)
        byConversation.remove(conversationId, runId)
        _active.value = jobs.keys.toSet()
        if (jobs.isEmpty()) _status.value = null
    }

    /** Updates the floating HUD label. Ignored for runs that already ended. */
    fun report(runId: String, label: String) {
        if (jobs.containsKey(runId)) _status.value = label
    }

    fun activeRunFor(conversationId: String): String? = byConversation[conversationId]

    fun isActive(runId: String): Boolean = jobs.containsKey(runId)

    /** Cooperative cancellation. The executor records the terminal state. */
    fun cancel(runId: String): Boolean {
        val job = jobs[runId] ?: return false
        job.cancel()
        return true
    }

    fun cancelConversation(conversationId: String): Boolean =
        byConversation[conversationId]?.let { cancel(it) } ?: false

    fun cancelAll() {
        jobs.values.forEach { it.cancel() }
    }
}
