package com.ultron.assistant.data.tools

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Entity(tableName = "reminder_drafts")
data class ReminderDraftEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    val title: String,
    val notes: String?,
    @ColumnInfo(name = "due_iso") val dueIso: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Dao
interface ReminderDraftDao {
    @Insert suspend fun insert(entity: ReminderDraftEntity)
    @Query("SELECT COUNT(*) FROM reminder_drafts WHERE id = :id")
    suspend fun count(id: String): Int
    @Query("SELECT * FROM reminder_drafts WHERE conversation_id = :conversationId ORDER BY created_at DESC")
    suspend fun forConversation(conversationId: String): List<ReminderDraftEntity>
    @Query("SELECT * FROM reminder_drafts ORDER BY created_at ASC")
    suspend fun allForExport(): List<ReminderDraftEntity>
}

@Singleton
class ReminderDraftStore @Inject constructor(
    private val dao: ReminderDraftDao
) {
    suspend fun create(
        conversationId: String,
        title: String,
        notes: String?,
        dueIso: String?,
        createdAt: Long
    ): String {
        val id = "rmd_" + UUID.randomUUID().toString().take(12)
        dao.insert(ReminderDraftEntity(id, conversationId, title, notes, dueIso, createdAt))
        return id
    }

    suspend fun exists(id: String): Boolean = dao.count(id) > 0
}
