package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ultron.assistant.core.database.entity.OutboxEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueue(entry: OutboxEntity): Long

    @Query("SELECT * FROM outbox WHERE next_attempt_at <= :now ORDER BY created_at ASC LIMIT :limit")
    suspend fun due(now: Long, limit: Int = 10): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox")
    fun observeDepth(): Flow<Int>

    @Query("SELECT * FROM outbox WHERE idempotency_key = :key")
    suspend fun byKey(key: String): OutboxEntity?

    @Query(
        """
        UPDATE outbox
        SET attempts = attempts + 1, next_attempt_at = :nextAttemptAt, last_error = :error
        WHERE id = :id
        """
    )
    suspend fun recordFailure(id: String, nextAttemptAt: Long, error: String)

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun remove(id: String)

    @Query("DELETE FROM outbox WHERE message_id = :messageId")
    suspend fun removeForMessage(messageId: String)
}
