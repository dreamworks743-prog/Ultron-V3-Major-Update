package com.ultron.assistant.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Searchable internal architecture knowledge built from the source repository.
 * Never rendered directly to end users; queried internally by Super Intelligence.
 */
@Entity(
    tableName = "arch_knowledge",
    indices = [Index("module_layer"), Index("symbol_name")]
)
data class ArchKnowledgeEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "module_layer") val moduleLayer: String,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "symbol_name") val symbolName: String,
    val summary: String,
    @ColumnInfo(name = "dependencies_json") val dependenciesJson: String,
    @ColumnInfo(name = "symbols_json") val symbolsJson: String,
    @ColumnInfo(name = "content_sha") val contentSha: String,
    @ColumnInfo(name = "version_code") val versionCode: Int,
    @ColumnInfo(name = "indexed_at") val indexedAt: Long
)

/**
 * Persisted result of verified runtime capability checks.
 */
@Entity(tableName = "capability_registry")
data class CapabilityRecordEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "user_title") val userTitle: String,
    @ColumnInfo(name = "user_summary") val userSummary: String,
    val status: String,
    @ColumnInfo(name = "evidence_detail") val evidenceDetail: String,
    @ColumnInfo(name = "required_permission") val requiredPermission: String?,
    @ColumnInfo(name = "action_kind") val actionKind: String?,
    @ColumnInfo(name = "verified_at") val verifiedAt: Long,
    @ColumnInfo(name = "version_code") val versionCode: Int
)

/**
 * Version-aware technical memory: verified user-facing improvements, root-cause
 * diagnoses, and controlled self-improvement proposals awaiting review.
 */
@Entity(
    tableName = "technical_memory",
    indices = [Index("kind"), Index("status")]
)
data class TechnicalMemoryEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val title: String,
    @ColumnInfo(name = "user_benefit") val userBenefit: String,
    @ColumnInfo(name = "internal_evidence") val internalEvidence: String,
    val status: String,
    @ColumnInfo(name = "version_code") val versionCode: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)
