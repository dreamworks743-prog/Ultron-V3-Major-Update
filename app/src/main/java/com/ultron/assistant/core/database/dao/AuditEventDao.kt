package com.ultron.assistant.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ultron.assistant.core.database.entity.AuditEventEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AuditEventDao {

    @Query("SELECT * FROM audit_events ORDER BY created_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<AuditEventEntity>>

    @Query("SELECT * FROM audit_events ORDER BY created_at DESC LIMIT :limit")
    suspend fun recent(limit: Int = 100): List<AuditEventEntity>

    @Query("SELECT COUNT(*) FROM audit_events")
    suspend fun countAll(): Int

    @Query("SELECT COUNT(*) FROM audit_events WHERE verification_status = 'VERIFIED'")
    suspend fun countVerified(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: AuditEventEntity)
}
