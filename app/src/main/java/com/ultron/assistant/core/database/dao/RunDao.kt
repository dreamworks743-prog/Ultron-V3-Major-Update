package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.ultron.assistant.core.database.entity.RunEntity
import com.ultron.assistant.core.database.entity.RunEventEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RunDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRun(run: RunEntity)

    @Query("SELECT * FROM runs WHERE id = :id")
    suspend fun getRun(id: String): RunEntity?

    @Query("SELECT * FROM runs WHERE id = :id")
    fun observeRun(id: String): Flow<RunEntity?>

    @Query(
        """
        SELECT * FROM runs
        WHERE state NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
        ORDER BY started_at ASC
        """
    )
    suspend fun nonTerminalRuns(): List<RunEntity>

    @Query("UPDATE runs SET state = :state WHERE id = :id")
    suspend fun setState(id: String, state: String)

    @Query("UPDATE runs SET cancel_requested_at = :now WHERE id = :id")
    suspend fun requestCancel(id: String, now: Long)

    @Query(
        """
        UPDATE runs
        SET state = :state, finished_at = :now, error_code = :code, error_message = :message,
            tokens_in = :tokensIn, tokens_out = :tokensOut
        WHERE id = :id
        """
    )
    suspend fun finish(
        id: String,
        state: String,
        now: Long,
        code: String?,
        message: String?,
        tokensIn: Int,
        tokensOut: Int
    )

    @Query("UPDATE runs SET model_calls = model_calls + 1 WHERE id = :id")
    suspend fun incrementModelCalls(id: String)

    /* ----- events ----- */

    @Query("SELECT COALESCE(MAX(seq), 0) FROM run_events WHERE run_id = :runId")
    suspend fun maxEventSeq(runId: String): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEvent(event: RunEventEntity)

    /**
     * Assigns the next sequence number and inserts in one transaction. The
     * unique primary key (run_id, seq) turns a concurrent second writer into a
     * loud constraint violation instead of a silent gap.
     */
    @Transaction
    suspend fun appendEvent(
        runId: String,
        type: String,
        payloadJson: String,
        now: Long
    ): Long {
        val next = maxEventSeq(runId) + 1
        insertEvent(
            RunEventEntity(
                runId = runId,
                seq = next,
                type = type,
                payloadJson = payloadJson,
                createdAt = now
            )
        )
        return next
    }

    @Query("SELECT * FROM run_events WHERE run_id = :runId ORDER BY seq ASC")
    fun observeEvents(runId: String): Flow<List<RunEventEntity>>

    @Query("SELECT * FROM run_events WHERE run_id = :runId AND seq > :afterSeq ORDER BY seq ASC")
    suspend fun eventsAfter(runId: String, afterSeq: Long): List<RunEventEntity>

    @Query("DELETE FROM run_events WHERE created_at < :before")
    suspend fun purgeEventsBefore(before: Long): Int

    /* ----- run history / timeline ----- */

    @Query("SELECT * FROM runs WHERE conversation_id = :conversationId ORDER BY started_at DESC")
    fun observeForConversation(conversationId: String): Flow<List<RunEntity>>

    @Query("SELECT * FROM runs WHERE state = 'FAILED' ORDER BY started_at DESC LIMIT :limit")
    suspend fun recentFailedRuns(limit: Int = 5): List<RunEntity>

    @Query("SELECT * FROM runs ORDER BY started_at DESC LIMIT :limit")
    suspend fun recentRuns(limit: Int = 10): List<RunEntity>

    @Query("SELECT * FROM runs ORDER BY started_at ASC")
    suspend fun allForExport(): List<RunEntity>

    @Query("SELECT * FROM run_events ORDER BY run_id ASC, seq ASC")
    suspend fun allEventsForExport(): List<RunEventEntity>

    @Query("DELETE FROM runs")
    suspend fun deleteAllRuns()

    @Query("DELETE FROM run_events")
    suspend fun deleteAllEvents()
}
