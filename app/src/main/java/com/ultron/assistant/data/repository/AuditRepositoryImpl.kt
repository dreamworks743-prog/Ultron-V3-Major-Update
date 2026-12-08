package com.ultron.assistant.data.repository

import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.database.dao.AuditEventDao
import com.ultron.assistant.core.database.entity.AuditEventEntity
import com.ultron.assistant.domain.policy.AuditEvent
import com.ultron.assistant.domain.policy.AuditRepository
import com.ultron.assistant.domain.policy.AuditStats
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuditRepositoryImpl @Inject constructor(
    private val dao: AuditEventDao,
    @IoDispatcher private val io: CoroutineDispatcher
) : AuditRepository {

    override fun observeRecent(limit: Int): Flow<List<AuditEvent>> =
        dao.observeRecent(limit).map { rows -> rows.map { it.toDomain() } }

    override suspend fun recent(limit: Int): List<AuditEvent> = withContext(io) {
        dao.recent(limit).map { it.toDomain() }
    }

    override suspend fun stats(): AuditStats = withContext(io) {
        AuditStats(
            totalEvents = dao.countAll(),
            verifiedEvents = dao.countVerified()
        )
    }

    override suspend fun record(event: AuditEvent) = withContext(io) {
        dao.insert(
            AuditEventEntity(
                id = event.id,
                runId = event.runId,
                conversationId = event.conversationId,
                toolId = event.toolId,
                governanceLevel = event.governanceLevel,
                approvalHash = event.approvalHash,
                policyOutcome = event.policyOutcome,
                executionStatus = event.executionStatus,
                verificationStatus = event.verificationStatus,
                detail = event.detail.take(400),
                createdAt = event.createdAt
            )
        )
    }

    private fun AuditEventEntity.toDomain() = AuditEvent(
        id = id,
        runId = runId,
        conversationId = conversationId,
        toolId = toolId,
        governanceLevel = governanceLevel,
        approvalHash = approvalHash,
        policyOutcome = policyOutcome,
        executionStatus = executionStatus,
        verificationStatus = verificationStatus,
        detail = detail,
        createdAt = createdAt
    )
}
