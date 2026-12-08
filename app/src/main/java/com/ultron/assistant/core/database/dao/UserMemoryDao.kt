package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ultron.assistant.core.database.entity.UserMemoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserMemoryDao {

    @Query("SELECT * FROM user_memory ORDER BY importance DESC, updated_at DESC")
    fun observeAll(): Flow<List<UserMemoryEntity>>

    @Query("SELECT * FROM user_memory ORDER BY importance DESC, updated_at DESC LIMIT :limit")
    suspend fun topRecent(limit: Int = 50): List<UserMemoryEntity>

    @Query("SELECT * FROM user_memory ORDER BY updated_at DESC")
    suspend fun allForExport(): List<UserMemoryEntity>

    @Query(
        """
        SELECT * FROM user_memory
        WHERE (:scope = '' OR scope = :scope)
          AND (content LIKE '%' || :query || '%'
           OR category LIKE '%' || :query || '%'
           OR fact_key LIKE '%' || :query || '%')
        ORDER BY importance DESC, updated_at DESC
        LIMIT :limit
        """
    )
    suspend fun search(query: String, scope: String, limit: Int = 15): List<UserMemoryEntity>

    @Query("SELECT * FROM user_memory WHERE fact_key = :factKey AND scope = :scope LIMIT 1")
    suspend fun findByKey(factKey: String, scope: String): UserMemoryEntity?

    @Query("SELECT * FROM user_memory WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): UserMemoryEntity?

    @Query("SELECT * FROM user_memory WHERE scope = :scope ORDER BY importance DESC, updated_at DESC LIMIT :limit")
    suspend fun topRecentForScope(scope: String, limit: Int = 50): List<UserMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UserMemoryEntity)

    @Query("DELETE FROM user_memory WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query(
        """
        DELETE FROM user_memory
        WHERE fact_key = :query
           OR LOWER(content) LIKE '%' || LOWER(:query) || '%'
        """
    )
    suspend fun deleteMatching(query: String): Int
}
