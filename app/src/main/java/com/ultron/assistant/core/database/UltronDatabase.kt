package com.ultron.assistant.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.ultron.assistant.core.database.dao.AuditEventDao
import com.ultron.assistant.core.database.dao.ConversationDao
import com.ultron.assistant.core.database.dao.KnowledgeDao
import com.ultron.assistant.core.database.dao.MessageDao
import com.ultron.assistant.core.database.dao.ModelCacheDao
import com.ultron.assistant.core.database.dao.OutboxDao
import com.ultron.assistant.core.database.dao.ProactiveInsightDao
import com.ultron.assistant.core.database.dao.RunDao
import com.ultron.assistant.core.database.dao.TaskPlanDao
import com.ultron.assistant.core.database.dao.UserMemoryDao
import com.ultron.assistant.core.database.entity.ArchKnowledgeEntity
import com.ultron.assistant.core.database.entity.AuditEventEntity
import com.ultron.assistant.core.database.entity.CapabilityRecordEntity
import com.ultron.assistant.core.database.entity.ConversationEntity
import com.ultron.assistant.core.database.entity.MessageEntity
import com.ultron.assistant.core.database.entity.ModelCacheEntity
import com.ultron.assistant.core.database.entity.OutboxEntity
import com.ultron.assistant.core.database.entity.ProactiveInsightEntity
import com.ultron.assistant.core.database.entity.RunEntity
import com.ultron.assistant.core.database.entity.RunEventEntity
import com.ultron.assistant.core.database.entity.TaskPlanEntity
import com.ultron.assistant.core.database.entity.TechnicalMemoryEntity
import com.ultron.assistant.core.database.entity.UserMemoryEntity
import com.ultron.assistant.data.attachment.AttachmentDao
import com.ultron.assistant.data.export.DatabaseSnapshot
import com.ultron.assistant.data.attachment.AttachmentEntity
import com.ultron.assistant.data.tools.ReminderDraftDao
import com.ultron.assistant.data.tools.ReminderDraftEntity

/**
 * Schema version 1: the complete schema of this application id.
 *
 * Ultron v2 ships under a new application id, so it installs next to the old
 * app with an empty database; there is no migration chain to carry. From the
 * next schema change onward every bump needs a written Migration and a test:
 * destructive migration is never enabled, not even in debug, because losing a
 * user's conversations to a schema bump is unacceptable in an app whose whole
 * point is memory.
 */
@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        RunEntity::class,
        RunEventEntity::class,
        OutboxEntity::class,
        ModelCacheEntity::class,
        AttachmentEntity::class,
        ReminderDraftEntity::class,
        ArchKnowledgeEntity::class,
        CapabilityRecordEntity::class,
        TechnicalMemoryEntity::class,
        UserMemoryEntity::class,
        AuditEventEntity::class,
        TaskPlanEntity::class,
        ProactiveInsightEntity::class
    ],
    version = 4,
    exportSchema = true
)
@TypeConverters(UltronTypeConverters::class)
abstract class UltronDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun runDao(): RunDao
    abstract fun outboxDao(): OutboxDao
    abstract fun modelCacheDao(): ModelCacheDao
    abstract fun attachmentDao(): AttachmentDao
    abstract fun reminderDraftDao(): ReminderDraftDao
    abstract fun knowledgeDao(): KnowledgeDao
    abstract fun userMemoryDao(): UserMemoryDao
    abstract fun auditEventDao(): AuditEventDao
    abstract fun taskPlanDao(): TaskPlanDao
    abstract fun proactiveInsightDao(): ProactiveInsightDao

    /**
     * Consistent read of every row the exporter needs. Runs as a plain suspend
     * call so Room keeps it off the main thread; the data volume is small
     * enough (one phone's history) to load in memory.
     */
    suspend fun exportSnapshot(): DatabaseSnapshot = DatabaseSnapshot(
        conversations = conversationDao().allForExport(),
        messages = messageDao().allForExport(),
        attachments = attachmentDao().allForExport(),
        reminderDrafts = reminderDraftDao().allForExport(),
        runs = runDao().allForExport(),
        runEvents = runDao().allEventsForExport(),
        userMemories = userMemoryDao().allForExport()
    )

    companion object {
        const val NAME = "ultron.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `arch_knowledge` (
                        `id` TEXT NOT NULL,
                        `module_layer` TEXT NOT NULL,
                        `file_path` TEXT NOT NULL,
                        `symbol_name` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `dependencies_json` TEXT NOT NULL,
                        `symbols_json` TEXT NOT NULL,
                        `content_sha` TEXT NOT NULL,
                        `version_code` INTEGER NOT NULL,
                        `indexed_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_arch_knowledge_module_layer` ON `arch_knowledge` (`module_layer`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_arch_knowledge_symbol_name` ON `arch_knowledge` (`symbol_name`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `capability_registry` (
                        `id` TEXT NOT NULL,
                        `user_title` TEXT NOT NULL,
                        `user_summary` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `evidence_detail` TEXT NOT NULL,
                        `required_permission` TEXT,
                        `action_kind` TEXT,
                        `verified_at` INTEGER NOT NULL,
                        `version_code` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `technical_memory` (
                        `id` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `user_benefit` TEXT NOT NULL,
                        `internal_evidence` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `version_code` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_technical_memory_kind` ON `technical_memory` (`kind`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_technical_memory_status` ON `technical_memory` (`status`)"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_memory` (
                        `id` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `fact_key` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `importance` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_user_memory_category` ON `user_memory` (`category`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_user_memory_fact_key` ON `user_memory` (`fact_key`)"
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `user_memory` ADD COLUMN `provenance` TEXT NOT NULL DEFAULT 'user'"
                )
                db.execSQL(
                    "ALTER TABLE `user_memory` ADD COLUMN `confidence` INTEGER NOT NULL DEFAULT 100"
                )
                db.execSQL(
                    "ALTER TABLE `user_memory` ADD COLUMN `scope` TEXT NOT NULL DEFAULT 'global'"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `audit_events` (
                        `id` TEXT NOT NULL,
                        `run_id` TEXT NOT NULL,
                        `conversation_id` TEXT NOT NULL,
                        `tool_id` TEXT NOT NULL,
                        `governance_level` INTEGER NOT NULL,
                        `approval_hash` TEXT,
                        `policy_outcome` TEXT NOT NULL,
                        `execution_status` TEXT NOT NULL,
                        `verification_status` TEXT NOT NULL,
                        `detail` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_events_run_id` ON `audit_events` (`run_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_events_created_at` ON `audit_events` (`created_at`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_events_tool_id` ON `audit_events` (`tool_id`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `task_plans` (
                        `id` TEXT NOT NULL,
                        `run_id` TEXT NOT NULL,
                        `conversation_id` TEXT NOT NULL,
                        `goal` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `failure_category` TEXT,
                        `verification_summary` TEXT,
                        `steps_json` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_plans_run_id` ON `task_plans` (`run_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_plans_conversation_id` ON `task_plans` (`conversation_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_plans_updated_at` ON `task_plans` (`updated_at`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `proactive_insights` (
                        `id` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `recommended_action` TEXT,
                        `status` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_proactive_insights_status` ON `proactive_insights` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_proactive_insights_updated_at` ON `proactive_insights` (`updated_at`)")
            }
        }
    }
}
