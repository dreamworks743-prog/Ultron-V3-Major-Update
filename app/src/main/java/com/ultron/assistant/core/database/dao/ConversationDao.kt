package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.ultron.assistant.core.database.entity.ConversationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {

    @Query(
        """
        SELECT * FROM conversations
        WHERE deleted_at IS NULL
        ORDER BY pinned DESC, updated_at DESC
        """
    )
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id AND deleted_at IS NULL")
    fun observeById(id: String): Flow<ConversationEntity?>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getById(id: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE deleted_at IS NULL ORDER BY created_at ASC")
    suspend fun allForExport(): List<ConversationEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(conversation: ConversationEntity)

    @Update
    suspend fun update(conversation: ConversationEntity)

    @Query("UPDATE conversations SET title = :title, updated_at = :now WHERE id = :id")
    suspend fun rename(id: String, title: String, now: Long)

    @Query("UPDATE conversations SET model_id = :modelId, updated_at = :now WHERE id = :id")
    suspend fun setModel(id: String, modelId: String?, now: Long)

    @Query("UPDATE conversations SET pinned = :pinned, updated_at = :now WHERE id = :id")
    suspend fun setPinned(id: String, pinned: Boolean, now: Long)

    @Query(
        """
        UPDATE conversations
        SET last_message_preview = :preview, updated_at = :now
        WHERE id = :id
        """
    )
    suspend fun touch(id: String, preview: String?, now: Long)

    /** Soft delete. The hard delete job in batch 8 removes the rows for real. */
    @Query("UPDATE conversations SET deleted_at = :now WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)

    @Query("DELETE FROM conversations WHERE deleted_at IS NOT NULL AND deleted_at < :before")
    suspend fun purgeDeletedBefore(before: Long): Int

    @Transaction
    @Query(
        """
        SELECT COUNT(*) FROM messages
        WHERE conversation_id = :id AND role IN ('USER', 'ASSISTANT')
        """
    )
    suspend fun messageCount(id: String): Int
}
