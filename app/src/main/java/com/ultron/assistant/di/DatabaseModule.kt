package com.ultron.assistant.di

import android.content.Context
import androidx.room.Room
import com.ultron.assistant.core.database.UltronDatabase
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
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides @Singleton
    fun database(@ApplicationContext context: Context): UltronDatabase =
        Room.databaseBuilder(context, UltronDatabase::class.java, UltronDatabase.NAME)
            .addMigrations(
                UltronDatabase.MIGRATION_1_2,
                UltronDatabase.MIGRATION_2_3,
                UltronDatabase.MIGRATION_3_4
            )
            // fallbackToDestructiveMigration is intentionally absent.
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .build()

    @Provides fun conversationDao(db: UltronDatabase): ConversationDao = db.conversationDao()
    @Provides fun messageDao(db: UltronDatabase): MessageDao = db.messageDao()
    @Provides fun runDao(db: UltronDatabase): RunDao = db.runDao()
    @Provides fun outboxDao(db: UltronDatabase): OutboxDao = db.outboxDao()
    @Provides fun modelCacheDao(db: UltronDatabase): ModelCacheDao = db.modelCacheDao()
    @Provides fun attachmentDao(db: UltronDatabase): com.ultron.assistant.data.attachment.AttachmentDao = db.attachmentDao()
    @Provides fun reminderDraftDao(db: UltronDatabase): com.ultron.assistant.data.tools.ReminderDraftDao = db.reminderDraftDao()
    @Provides fun knowledgeDao(db: UltronDatabase): KnowledgeDao = db.knowledgeDao()
    @Provides fun userMemoryDao(db: UltronDatabase): UserMemoryDao = db.userMemoryDao()
    @Provides fun auditEventDao(db: UltronDatabase): AuditEventDao = db.auditEventDao()
    @Provides fun taskPlanDao(db: UltronDatabase): TaskPlanDao = db.taskPlanDao()
    @Provides fun proactiveInsightDao(db: UltronDatabase): ProactiveInsightDao = db.proactiveInsightDao()
}
