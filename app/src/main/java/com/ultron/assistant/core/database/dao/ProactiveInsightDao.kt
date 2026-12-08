package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ultron.assistant.core.database.entity.ProactiveInsightEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProactiveInsightDao {

    @Query("SELECT * FROM proactive_insights ORDER BY updated_at DESC LIMIT :limit")
    fun observeAll(limit: Int = 50): Flow<List<ProactiveInsightEntity>>

    @Query("SELECT * FROM proactive_insights WHERE status = 'OPEN' ORDER BY updated_at DESC LIMIT :limit")
    suspend fun openInsights(limit: Int = 20): List<ProactiveInsightEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ProactiveInsightEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ProactiveInsightEntity>)

    @Query("UPDATE proactive_insights SET status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAt: Long)

    @Query("DELETE FROM proactive_insights WHERE status = 'DISMISSED'")
    suspend fun purgeDismissed(): Int
}
