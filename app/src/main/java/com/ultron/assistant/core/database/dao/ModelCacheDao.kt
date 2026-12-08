package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.ultron.assistant.core.database.entity.ModelCacheEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ModelCacheDao {

    @Query("SELECT * FROM model_cache ORDER BY display_name ASC")
    fun observeAll(): Flow<List<ModelCacheEntity>>

    @Query("SELECT * FROM model_cache WHERE id = :id")
    suspend fun getById(id: String): ModelCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(models: List<ModelCacheEntity>)

    @Query("DELETE FROM model_cache WHERE id NOT IN (:keepIds)")
    suspend fun deleteMissing(keepIds: List<String>)

    /**
     * Replaces the cache atomically: models removed on the server disappear
     * here in the same transaction that adds new ones, so the picker never
     * shows a model that was deleted.
     */
    @Transaction
    suspend fun replaceAll(models: List<ModelCacheEntity>) {
        upsertAll(models)
        deleteMissing(models.map { it.id })
    }

    @Query(
        """
        UPDATE model_cache
        SET cap_image = :image, cap_tools = :tools, cap_thinking = :thinking,
            cap_embedding = :embedding, context_tokens = :contextTokens,
            verified = 1, refreshed_at = :now
        WHERE id = :id
        """
    )
    suspend fun applyVerifiedCapabilities(
        id: String,
        image: Boolean,
        tools: Boolean,
        thinking: Boolean,
        embedding: Boolean,
        contextTokens: Int,
        now: Long
    )
}
