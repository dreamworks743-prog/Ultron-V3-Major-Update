package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.ultron.assistant.core.database.entity.ArchKnowledgeEntity
import com.ultron.assistant.core.database.entity.CapabilityRecordEntity
import com.ultron.assistant.core.database.entity.TechnicalMemoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface KnowledgeDao {

    /* ----- arch_knowledge ----- */

    @Query("SELECT COUNT(*) FROM arch_knowledge")
    suspend fun archCount(): Int

    @Query("SELECT COALESCE(MAX(version_code), 0) FROM arch_knowledge")
    suspend fun indexedVersionCode(): Int

    @Query("SELECT COUNT(DISTINCT module_layer) FROM arch_knowledge")
    suspend fun layerCount(): Int

    @Query(
        """
        SELECT * FROM arch_knowledge
        WHERE symbol_name LIKE '%' || :query || '%'
           OR module_layer LIKE '%' || :query || '%'
           OR summary LIKE '%' || :query || '%'
           OR file_path LIKE '%' || :query || '%'
        ORDER BY module_layer ASC, symbol_name ASC
        LIMIT :limit
        """
    )
    suspend fun searchArch(query: String, limit: Int = 12): List<ArchKnowledgeEntity>

    @Query("SELECT * FROM arch_knowledge ORDER BY module_layer ASC, symbol_name ASC LIMIT :limit")
    suspend fun topArchEntries(limit: Int = 50): List<ArchKnowledgeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArch(items: List<ArchKnowledgeEntity>)

    @Query("DELETE FROM arch_knowledge")
    suspend fun clearArch()

    @Transaction
    suspend fun replaceArch(items: List<ArchKnowledgeEntity>) {
        clearArch()
        if (items.isNotEmpty()) upsertArch(items)
    }

    /* ----- capability_registry ----- */

    @Query("SELECT * FROM capability_registry ORDER BY id ASC")
    fun observeCapabilities(): Flow<List<CapabilityRecordEntity>>

    @Query("SELECT * FROM capability_registry ORDER BY id ASC")
    suspend fun allCapabilities(): List<CapabilityRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCapabilities(items: List<CapabilityRecordEntity>)

    @Query("DELETE FROM capability_registry")
    suspend fun clearCapabilities()

    @Transaction
    suspend fun replaceCapabilities(items: List<CapabilityRecordEntity>) {
        clearCapabilities()
        if (items.isNotEmpty()) upsertCapabilities(items)
    }

    /* ----- technical_memory ----- */

    @Query("SELECT * FROM technical_memory WHERE kind = :kind ORDER BY updated_at DESC")
    fun observeMemoryByKind(kind: String): Flow<List<TechnicalMemoryEntity>>

    @Query("SELECT * FROM technical_memory ORDER BY updated_at DESC LIMIT :limit")
    suspend fun recentMemories(limit: Int = 30): List<TechnicalMemoryEntity>

    @Query("SELECT * FROM technical_memory WHERE kind = :kind ORDER BY updated_at DESC LIMIT :limit")
    suspend fun memoriesByKind(kind: String, limit: Int = 20): List<TechnicalMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemories(items: List<TechnicalMemoryEntity>)

    @Query("UPDATE technical_memory SET status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateMemoryStatus(id: String, status: String, updatedAt: Long)
}
