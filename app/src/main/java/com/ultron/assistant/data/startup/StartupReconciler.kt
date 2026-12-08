package com.ultron.assistant.data.startup

import com.ultron.assistant.core.common.ApplicationScope
import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.database.dao.MessageDao
import com.ultron.assistant.domain.model.RunState
import com.ultron.assistant.domain.repository.RunRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Repairs state left behind by a process death.
 *
 * Two things can be inconsistent at cold start:
 *  - messages stuck in STREAMING or SENT, which would render a cursor that
 *    never stops,
 *  - runs left non-terminal, which would block new runs in that conversation.
 *
 * Both are resolved honestly: the text that survived is kept and labelled
 * PARTIAL, and the run is closed as FAILED with a recoverable reason. Nothing
 * is auto-resumed in v0.1; silently re-sending a prompt the user may not want
 * to pay for again is a decision that belongs to the user.
 */
@Singleton
class StartupReconciler @Inject constructor(
    private val messageDao: MessageDao,
    private val runs: RunRepository,
    private val clock: UltronClock,
    @IoDispatcher private val io: CoroutineDispatcher,
    @ApplicationScope private val scope: CoroutineScope
) {

    fun runAsync() {
        scope.launch {
            try {
                reconcile()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                UltronLog.e(TAG, t) { "startup reconcile failed" }
            }
        }
    }

    suspend fun reconcile(): Int = withContext(io) {
        val now = clock.nowMillis()

        val demoted = messageDao.demoteStaleStreams(
            staleBefore = now - STALE_AFTER_MS,
            now = now
        )

        val orphans = runs.nonTerminal()
        orphans.forEach { run ->
            runs.finish(
                runId = run.id,
                state = RunState.FAILED,
                errorCode = "interrupted",
                errorMessage = "Ultron closed before this finished.",
                tokensIn = run.tokensIn,
                tokensOut = run.tokensOut
            )
        }

        val purged = runs.purgeEventsOlderThan(now - EVENT_RETENTION_MS)

        UltronLog.i(TAG) {
            "startup reconcile: $demoted message(s) demoted, ${orphans.size} run(s) closed, $purged event(s) purged"
        }
        demoted + orphans.size
    }

    companion object {
        const val TAG = "StartupReconciler"
        /** A stream untouched for this long cannot be live: the process restarted. */
        const val STALE_AFTER_MS = 60_000L
        const val EVENT_RETENTION_MS = 30L * 24 * 60 * 60 * 1000
    }
}
