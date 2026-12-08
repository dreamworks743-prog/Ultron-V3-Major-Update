package com.ultron.assistant.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persistent personal Jarvis memory stored locally in SQLite so Ultron recalls
 * user facts, preferences, routines, and aliases across conversations.
 */
@Entity(
    tableName = "user_memory",
    indices = [
        Index("category"),
        Index("fact_key")
    ]
)
data class UserMemoryEntity(
    @PrimaryKey val id: String,
    val category: String,
    @ColumnInfo(name = "fact_key") val factKey: String,
    val content: String,
    val importance: Int = 3,
    val provenance: String = "user",
    val confidence: Int = 100,
    val scope: String = "global",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)
