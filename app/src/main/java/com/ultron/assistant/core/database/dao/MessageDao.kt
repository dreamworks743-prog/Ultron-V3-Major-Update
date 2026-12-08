package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.ultron.assistant.core.database.entity.MessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {

    @Query(
        """
        SELECT * FROM messages
        WHERE conversation_id = :conversationId
        ORDER BY seq ASC
        """
    )
    fun observeByConversation(conversationId: String): Flow<List<MessageEntity>>

    @Query(
        """
        SELECT * FROM messages
        WHERE conversation_id = :conversationId
        ORDER BY seq DESC
        LIMIT :limit
        """
    )
    suspend fun recent(conversationId: String, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun getById(id: String): MessageEntity?

    @Query("SELECT * FROM messages ORDER BY conversation_id ASC, seq ASC")
    suspend fun allForExport(): List<MessageEntity>

    @Query("SELECT COALESCE(MAX(seq), 0) FROM messages WHERE conversation_id = :conversationId")
    suspend fun maxSeq(conversationId: String): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(message: MessageEntity)

    @Update
    suspend fun update(message: MessageEntity)

    /**
     * Appends streamed text without reading the row first. Doing this in SQL
     * keeps a fast token stream off the main thread and avoids a read-modify-write
     * race between the stream collector and a user action.
     */
    @Query(
        """
        UPDATE messages
        SET content = content || :delta, updated_at = :now, state = 'STREAMING'
        WHERE id = :id
        """
    )
    suspend fun appendDelta(id: String, delta: String, now: Long)

    @Query(
        """
        UPDATE messages
        SET state = :state, tokens_in = :tokensIn, tokens_out = :tokensOut,
            duration_ms = :durationMs, updated_at = :now
        WHERE id = :id
        """
    )
    suspend fun markFinished(
        id: String,
        state: String,
        tokensIn: Int?,
        tokensOut: Int?,
        durationMs: Long?,
        now: Long
    )

    @Query(
        """
        UPDATE messages
        SET state = 'FAILED', error_code = :code, error_message = :message, updated_at = :now
        WHERE id = :id
        """
    )
    suspend fun markFailed(id: String, code: String, message: String, now: Long)

    @Query("UPDATE messages SET state = :state, updated_at = :now WHERE id = :id")
    suspend fun setState(id: String, state: String, now: Long)

    /**
     * Cold-start reconciliation: any message left mid-stream by a process death
     * is demoted to PARTIAL so the UI never shows a permanently spinning cursor.
     */
    @Query(
        """
        UPDATE messages
        SET state = 'PARTIAL', updated_at = :now
        WHERE state IN ('STREAMING', 'SENT') AND updated_at < :staleBefore
        """
    )
    suspend fun demoteStaleStreams(staleBefore: Long, now: Long): Int

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM messages WHERE conversation_id = :conversationId AND seq > :afterSeq")
    suspend fun deleteAfter(conversationId: String, afterSeq: Long)

    @Query(
        """
        SELECT * FROM messages
        WHERE content LIKE '%' || :query || '%' ESCAPE '\' AND role IN ('USER','ASSISTANT')
        ORDER BY created_at DESC
        LIMIT :limit
        """
    )
    suspend fun search(query: String, limit: Int = 50): List<MessageEntity>
}
