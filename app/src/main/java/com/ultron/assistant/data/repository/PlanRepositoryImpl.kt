package com.ultron.assistant.data.repository

import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.database.dao.TaskPlanDao
import com.ultron.assistant.core.database.entity.TaskPlanEntity
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.domain.planner.FailureCategory
import com.ultron.assistant.domain.planner.PlanRepository
import com.ultron.assistant.domain.planner.PlanStatus
import com.ultron.assistant.domain.planner.PlanStep
import com.ultron.assistant.domain.planner.TaskPlan
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlanRepositoryImpl @Inject constructor(
    private val dao: TaskPlanDao,
    @IoDispatcher private val io: CoroutineDispatcher
) : PlanRepository {

    override fun observeRecent(limit: Int): Flow<List<TaskPlan>> =
        dao.observeRecent(limit).map { list -> list.map { it.toDomain() } }

    override fun observeForConversation(conversationId: String, limit: Int): Flow<List<TaskPlan>> =
        dao.observeForConversation(conversationId, limit).map { list -> list.map { it.toDomain() } }

    override suspend fun getByRunId(runId: String): TaskPlan? = withContext(io) {
        dao.getByRunId(runId)?.toDomain()
    }

    override suspend fun save(plan: TaskPlan) = withContext(io) {
        dao.upsert(
            TaskPlanEntity(
                id = plan.id,
                runId = plan.runId,
                conversationId = plan.conversationId,
                goal = plan.goal,
                status = plan.status.name,
                failureCategory = plan.failureCategory?.name,
                verificationSummary = plan.verificationSummary,
                stepsJson = UltronJson.encodeToString(ListSerializer(PlanStep.serializer()), plan.steps),
                createdAt = plan.createdAt,
                updatedAt = plan.updatedAt
            )
        )
    }

    private fun TaskPlanEntity.toDomain(): TaskPlan {
        val decodedSteps = runCatching {
            UltronJson.decodeFromString(ListSerializer(PlanStep.serializer()), stepsJson)
        }.getOrDefault(emptyList())
        return TaskPlan(
            id = id,
            runId = runId,
            conversationId = conversationId,
            goal = goal,
            status = runCatching { PlanStatus.valueOf(status) }.getOrDefault(PlanStatus.PLANNED),
            failureCategory = failureCategory?.let { runCatching { FailureCategory.valueOf(it) }.getOrNull() },
            verificationSummary = verificationSummary,
            steps = decodedSteps,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }
}
