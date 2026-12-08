package com.ultron.assistant.domain.repository

import com.ultron.assistant.domain.model.Run
import com.ultron.assistant.domain.model.RunEvent
import com.ultron.assistant.domain.model.RunEventType
import com.ultron.assistant.domain.model.RunState
import com.ultron.assistant.domain.model.RunTrigger
import com.ultron.assistant.domain.run.RunSummary
import com.ultron.assistant.domain.run.RunTimelineEntry
import kotlinx.coroutines.flow.Flow

/**
 * Durable run state. The first group is the write side used by RunExecutor and
 * StartupReconciler; the second group is the read side used by the run
 * timeline screen and the chat overflow menu.
 */
interface RunRepository {

    /* ----- write side ----- */

    suspend fun start(
        runId: String,
        conversationId: String,
        messageId: String?,
        modelId: String?,
        trigger: RunTrigger
    )

    suspend fun setState(runId: String, state: RunState)

    suspend fun finish(
        runId: String,
        state: RunState,
        errorCode: String? = null,
        errorMessage: String? = null,
        tokensIn: Int = 0,
        tokensOut: Int = 0
    )

    suspend fun requestCancel(runId: String)

    suspend fun incrementModelCalls(runId: String)

    suspend fun event(runId: String, type: RunEventType, payloadJson: String = "{}"): Long

    suspend fun get(runId: String): Run?

    fun observe(runId: String): Flow<Run?>

    fun observeEvents(runId: String): Flow<List<RunEvent>>

    suspend fun nonTerminal(): List<Run>

    suspend fun purgeEventsOlderThan(cutoffMillis: Long): Int

    /* ----- read side for the UI ----- */

    fun observeRuns(conversationId: String): Flow<List<RunSummary>>

    fun observeRun(runId: String): Flow<RunSummary?>

    fun observeTimeline(runId: String): Flow<List<RunTimelineEntry>>

    suspend fun findRun(runId: String): RunSummary?

    suspend fun deleteAll()
}
