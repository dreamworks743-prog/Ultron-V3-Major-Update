package com.ultron.assistant.data.repository

import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.database.dao.RunDao
import com.ultron.assistant.core.database.entity.RunEntity
import com.ultron.assistant.data.mapper.toDomain
import com.ultron.assistant.data.run.RunTimelineMapper
import com.ultron.assistant.domain.model.Run
import com.ultron.assistant.domain.model.RunEvent
import com.ultron.assistant.domain.model.RunEventType
import com.ultron.assistant.domain.model.RunState
import com.ultron.assistant.domain.model.RunTrigger
import com.ultron.assistant.domain.repository.RunRepository
import com.ultron.assistant.domain.run.RunSummary
import com.ultron.assistant.domain.run.RunTimelineEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RunRepositoryImpl @Inject constructor(
    private val dao: RunDao,
    private val clock: UltronClock,
    private val timelineMapper: RunTimelineMapper,
    @IoDispatcher private val io: CoroutineDispatcher
) : RunRepository {

    override suspend fun start(
        runId: String,
        conversationId: String,
        messageId: String?,
        modelId: String?,
        trigger: RunTrigger
    ) = withContext(io) {
        dao.insertRun(
            RunEntity(
                id = runId,
                conversationId = conversationId,
                messageId = messageId,
                state = RunState.RECEIVED.name,
                trigger = trigger.name,
                modelId = modelId,
                startedAt = clock.nowMillis(),
                finishedAt = null,
                cancelRequestedAt = null,
                errorCode = null,
                errorMessage = null
            )
        )
        dao.appendEvent(runId, RunEventType.RUN_STARTED.name, "{}", clock.nowMillis())
        Unit
    }

    override suspend fun setState(runId: String, state: RunState) = withContext(io) {
        dao.setState(runId, state.name)
        dao.appendEvent(
            runId,
            RunEventType.RUN_STATE_CHANGED.name,
            """{"state":"${state.name}"}""",
            clock.nowMillis()
        )
        Unit
    }

    /**
     * NonCancellable: a run that is being cancelled must still record how it
     * ended. Without this the terminal write is itself cancelled and the run
     * stays non-terminal forever.
     */
    override suspend fun finish(
        runId: String,
        state: RunState,
        errorCode: String?,
        errorMessage: String?,
        tokensIn: Int,
        tokensOut: Int
    ) = withContext(io + NonCancellable) {
        val now = clock.nowMillis()
        dao.finish(runId, state.name, now, errorCode, errorMessage, tokensIn, tokensOut)
        val type = when (state) {
            RunState.COMPLETED -> RunEventType.RUN_COMPLETED
            RunState.CANCELLED -> RunEventType.RUN_CANCELLED
            else -> RunEventType.RUN_FAILED
        }
        dao.appendEvent(runId, type.name, payload(errorCode, errorMessage), now)
        Unit
    }

    override suspend fun requestCancel(runId: String) = withContext(io + NonCancellable) {
        dao.requestCancel(runId, clock.nowMillis())
    }

    override suspend fun incrementModelCalls(runId: String) = withContext(io) {
        dao.incrementModelCalls(runId)
    }

    override suspend fun event(runId: String, type: RunEventType, payloadJson: String): Long =
        withContext(io + NonCancellable) {
            dao.appendEvent(runId, type.name, payloadJson, clock.nowMillis())
        }

    override suspend fun get(runId: String): Run? = withContext(io) { dao.getRun(runId)?.toDomain() }

    override fun observe(runId: String): Flow<Run?> = dao.observeRun(runId).map { it?.toDomain() }

    override fun observeEvents(runId: String): Flow<List<RunEvent>> =
        dao.observeEvents(runId).map { list -> list.map { it.toDomain() } }

    override suspend fun nonTerminal(): List<Run> =
        withContext(io) { dao.nonTerminalRuns().map { it.toDomain() } }

    override suspend fun purgeEventsOlderThan(cutoffMillis: Long): Int =
        withContext(io) { dao.purgeEventsBefore(cutoffMillis) }

    override fun observeRuns(conversationId: String): Flow<List<RunSummary>> =
        dao.observeForConversation(conversationId).map { list -> list.map { it.toSummary() } }

    override fun observeRun(runId: String): Flow<RunSummary?> =
        dao.observeRun(runId).map { it?.toSummary() }

    override fun observeTimeline(runId: String): Flow<List<RunTimelineEntry>> =
        dao.observeEvents(runId).map { list -> list.map(timelineMapper::map) }

    override suspend fun findRun(runId: String): RunSummary? =
        withContext(io) { dao.getRun(runId)?.toSummary() }

    override suspend fun deleteAll() = withContext(io) {
        dao.deleteAllEvents()
        dao.deleteAllRuns()
    }

    private fun RunEntity.toSummary() = RunSummary(
        id = id,
        conversationId = conversationId,
        state = enumValueOrNull<RunState>(state) ?: RunState.FAILED,
        modelId = modelId,
        startedAt = startedAt,
        finishedAt = finishedAt,
        modelCalls = modelCalls,
        toolCalls = toolCalls,
        inputTokens = tokensIn.toLong(),
        outputTokens = tokensOut.toLong(),
        failureMessage = errorMessage
    )

    private inline fun <reified E : Enum<E>> enumValueOrNull(name: String): E? =
        enumValues<E>().firstOrNull { it.name == name }

    private fun payload(code: String?, message: String?): String = buildString {
        append("{")
        if (code != null) append("\"code\":\"").append(code.jsonEscape()).append("\"")
        if (code != null && message != null) append(",")
        if (message != null) append("\"message\":\"").append(message.jsonEscape()).append("\"")
        append("}")
    }

    private fun String.jsonEscape(): String =
        replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").take(500)
}
