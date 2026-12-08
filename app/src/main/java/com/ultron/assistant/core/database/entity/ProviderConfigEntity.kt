package com.ultron.assistant.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "provider_configs", indices = [Index("type")])
data class ProviderConfigEntity(
    @PrimaryKey val id: String,
    val type: String,
    val display_name: String,
    @ColumnInfo(name = "base_url") val baseUrl: String?,
    @ColumnInfo(name = "default_model") val defaultModel: String?,
    val enabled: Boolean = false
)
