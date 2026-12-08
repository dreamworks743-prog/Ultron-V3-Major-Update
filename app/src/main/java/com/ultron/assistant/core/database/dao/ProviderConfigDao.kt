package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.ultron.assistant.core.database.entity.ProviderConfigEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProviderConfigDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(config: ProviderConfigEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(vararg configs: ProviderConfigEntity)

    @Update
    suspend fun update(config: ProviderConfigEntity)

    @Delete
    suspend fun delete(config: ProviderConfigEntity)

    @Query("DELETE FROM provider_configs")
    suspend fun deleteAll()

    @Query("SELECT * FROM provider_configs ORDER BY type, display_name")
    suspend fun all(): List<ProviderConfigEntity>

    @Query("SELECT * FROM provider_configs WHERE enabled = 1 ORDER BY type, display_name")
    suspend fun enabledConfigs(): List<ProviderConfigEntity>

    @Query("SELECT * FROM provider_configs WHERE id = :id")
    suspend fun findById(id: String): ProviderConfigEntity?

    @Query("SELECT * FROM provider_configs WHERE type = :type")
    suspend fun findByType(type: String): List<ProviderConfigEntity>

    @Query("SELECT COUNT(*) FROM provider_configs WHERE type = :type")
    suspend fun countByType(type: String): Int

    @Query("SELECT * FROM provider_configs ORDER BY type, display_name")
    fun watchAll(): Flow<List<ProviderConfigEntity>>
}
