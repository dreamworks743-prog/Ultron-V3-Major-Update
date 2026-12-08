package com.ultron.assistant.di

import com.ultron.assistant.data.proactive.ProactiveRepositoryImpl
import com.ultron.assistant.data.repository.AuditRepositoryImpl
import com.ultron.assistant.data.repository.ConversationRepositoryImpl
import com.ultron.assistant.data.repository.MessageRepositoryImpl
import com.ultron.assistant.data.repository.ModelRepositoryImpl
import com.ultron.assistant.data.repository.PlanRepositoryImpl
import com.ultron.assistant.data.repository.RunRepositoryImpl
import com.ultron.assistant.data.repository.UserMemoryRepositoryImpl
import com.ultron.assistant.domain.planner.PlanRepository
import com.ultron.assistant.domain.policy.AuditRepository
import com.ultron.assistant.domain.proactive.ProactiveRepository
import com.ultron.assistant.domain.repository.ConversationRepository
import com.ultron.assistant.domain.repository.MessageRepository
import com.ultron.assistant.domain.repository.ModelRepository
import com.ultron.assistant.domain.repository.RunRepository
import com.ultron.assistant.domain.repository.UserMemoryRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    abstract fun conversations(impl: ConversationRepositoryImpl): ConversationRepository

    @Binds
    abstract fun messages(impl: MessageRepositoryImpl): MessageRepository

    @Binds
    abstract fun models(impl: ModelRepositoryImpl): ModelRepository

    @Binds
    abstract fun runs(impl: RunRepositoryImpl): RunRepository

    @Binds
    abstract fun attachments(impl: com.ultron.assistant.data.attachment.AttachmentStore): com.ultron.assistant.domain.attachment.AttachmentGateway

    @Binds
    abstract fun userMemories(impl: UserMemoryRepositoryImpl): UserMemoryRepository

    @Binds
    abstract fun auditEvents(impl: AuditRepositoryImpl): AuditRepository

    @Binds
    abstract fun taskPlans(impl: PlanRepositoryImpl): PlanRepository

    @Binds
    abstract fun proactive(impl: ProactiveRepositoryImpl): ProactiveRepository
}
