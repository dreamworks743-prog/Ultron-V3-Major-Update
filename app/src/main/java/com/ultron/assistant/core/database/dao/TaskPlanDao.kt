package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ultron.assistant.core.database.entity.TaskPlanEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskPlanDao {

    @Query("SELECT * FROM task_plans ORDER BY updated_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<TaskPlanEntity>>

    @Query("SELECT * FROM task_plans WHERE conversation_id = :conversationId ORDER BY updated_at DESC LIMIT :limit")
    fun observeForConversation(conversationId: String, limit: Int = 20): Flow<List<TaskPlanEntity>>

    @Query("SELECT * FROM task_plans WHERE run_id = :runId LIMIT 1")
    suspend fun getByRunId(runId: String): TaskPlanEntity?

    @Query("SELECT * FROM task_plans ORDER BY updated_at DESC LIMIT :limit")
    suspend fun recent(limit: Int = 25): List<TaskPlanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TaskPlanEntity)
}
