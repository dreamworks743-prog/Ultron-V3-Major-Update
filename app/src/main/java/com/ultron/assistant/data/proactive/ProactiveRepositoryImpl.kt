package com.ultron.assistant.data.proactive

import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.database.dao.ProactiveInsightDao
import com.ultron.assistant.core.database.dao.RunDao
import com.ultron.assistant.core.database.dao.TaskPlanDao
import com.ultron.assistant.core.database.entity.ProactiveInsightEntity
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.data.diagnostics.CrashLogStore
import com.ultron.assistant.domain.health.ConnectionStateHolder
import com.ultron.assistant.domain.health.ServerStatus
import com.ultron.assistant.domain.planner.PlanStatus
import com.ultron.assistant.domain.proactive.ProactiveInsight
import com.ultron.assistant.domain.proactive.ProactiveInsightStatus
import com.ultron.assistant.domain.proactive.ProactivePolicy
import com.ultron.assistant.domain.proactive.ProactiveRepository
import com.ultron.assistant.domain.proactive.ProactiveReviewSummary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProactiveRepositoryImpl @Inject constructor(
    private val dao: ProactiveInsightDao,
    private val runDao: RunDao,
    private val planDao: TaskPlanDao,
    private val crashLogs: CrashLogStore,
    private val settings: SettingsRepository,
    private val secrets: SecretStore,
    private val connection: ConnectionStateHolder,
    private val clock: UltronClock,
    @IoDispatcher private val io: CoroutineDispatcher
) : ProactiveRepository {

    override fun observeAll(limit: Int): Flow<List<ProactiveInsight>> =
        dao.observeAll(limit).map { rows -> rows.map { it.toDomain() } }

    override suspend fun updateStatus(id: String, status: ProactiveInsightStatus) = withContext(io) {
        dao.updateStatus(id, status.name, clock.nowMillis())
    }

    override suspend fun clearDismissed(): Int = withContext(io) {
        dao.purgeDismissed()
    }

    override suspend fun runReview(respectQuietHours: Boolean): ProactiveReviewSummary = withContext(io) {
        val now = clock.nowMillis()
        val appSettings = settings.current()
        val currentHour = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).hour

        if (respectQuietHours &&
            ProactivePolicy.isWithinQuietHours(
                hourOfDay = currentHour,
                quietStartHour = appSettings.proactiveQuietStartHour,
                quietEndHour = appSettings.proactiveQuietEndHour
            )
        ) {
            return@withContext ProactiveReviewSummary(
                skippedQuietHours = true,
                insightsRecorded = 0,
                note = "Skipped review during quiet hours (${appSettings.proactiveQuietStartHour}:00–${appSettings.proactiveQuietEndHour}:00)."
            )
        }

        val failedRuns = runDao.recentFailedRuns(limit = 5)
        val recentPlans = planDao.recent(limit = 10)
        val crashes = crashLogs.list()
        val keys = secrets.current()
        val serverStatus = connection.status.value
        val existingOpen = dao.openInsights(limit = 30).associateBy { it.id }

        val candidates = mutableListOf<ProactiveInsightEntity>()

        if (!keys.hasAnyCloud && serverStatus !is ServerStatus.Ready) {
            candidates += makeInsight(
                id = "insight_no_provider",
                kind = "connectivity",
                title = "No AI provider connected",
                summary = "Add a cloud API key in Settings or connect local Ollama in AntiGem Termux so Ultron can answer outside instant local commands.",
                recommendedAction = "Open Settings to configure an AI provider",
                source = "proactive.provider_check",
                existing = existingOpen["insight_no_provider"],
                now = now
            )
        }

        failedRuns.firstOrNull()?.let { latestFail ->
            val id = "insight_failed_run_${latestFail.id}"
            candidates += makeInsight(
                id = id,
                kind = "reliability",
                title = "Recent run failed (${latestFail.modelId ?: "auto"})",
                summary = latestFail.errorMessage?.take(180) ?: "Error code: ${latestFail.errorCode ?: "unknown"}",
                recommendedAction = "Inspect in Developer Studio or ask Ultron to investigate failures",
                source = "proactive.run_history",
                existing = existingOpen[id],
                now = now
            )
        }

        recentPlans.firstOrNull {
            it.status == PlanStatus.FAILED.name || it.status == PlanStatus.PARTIAL.name
        }?.let { incomplete ->
            val id = "insight_plan_${incomplete.id}"
            candidates += makeInsight(
                id = id,
                kind = "plan_followup",
                title = "Incomplete multi-step plan",
                summary = "Goal \"${incomplete.goal.take(90)}\" ended with status ${incomplete.status}.",
                recommendedAction = "Review step results in Activity or retry the task",
                source = "proactive.plan_monitor",
                existing = existingOpen[id],
                now = now
            )
        }

        if (crashes.isNotEmpty()) {
            val top = crashes.first()
            val id = "insight_crash_${top.occurredAt}"
            candidates += makeInsight(
                id = id,
                kind = "crash",
                title = "Recorded app crash (${top.exceptionType})",
                summary = top.message?.take(180) ?: "Crash log captured on device.",
                recommendedAction = "Generate a repair brief inside Developer Studio",
                source = "proactive.crash_log",
                existing = existingOpen[id],
                now = now
            )
        }

        if (candidates.isNotEmpty()) {
            dao.upsertAll(candidates)
        }

        val summary = if (candidates.isEmpty()) {
            "Review complete: no unresolved failures, crashes, or provider blockers found."
        } else {
            "Review complete: recorded ${candidates.size} actionable observation(s)."
        }

        ProactiveReviewSummary(
            skippedQuietHours = false,
            insightsRecorded = candidates.size,
            note = summary
        )
    }

    private fun makeInsight(
        id: String,
        kind: String,
        title: String,
        summary: String,
        recommendedAction: String?,
        source: String,
        existing: ProactiveInsightEntity?,
        now: Long
    ) = ProactiveInsightEntity(
        id = id,
        kind = kind,
        title = title,
        summary = summary,
        recommendedAction = recommendedAction,
        status = existing?.status ?: ProactiveInsightStatus.OPEN.name,
        source = source,
        createdAt = existing?.createdAt ?: now,
        updatedAt = now
    )

    private fun ProactiveInsightEntity.toDomain() = ProactiveInsight(
        id = id,
        kind = kind,
        title = title,
        summary = summary,
        recommendedAction = recommendedAction,
        status = runCatching { ProactiveInsightStatus.valueOf(status) }.getOrDefault(ProactiveInsightStatus.OPEN),
        source = source,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}
