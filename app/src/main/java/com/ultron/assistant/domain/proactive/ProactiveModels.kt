package com.ultron.assistant.domain.proactive

import kotlinx.coroutines.flow.Flow

enum class ProactiveInsightStatus {
    OPEN,
    ACKNOWLEDGED,
    DISMISSED,
    RESOLVED
}

data class ProactiveInsight(
    val id: String,
    val kind: String,
    val title: String,
    val summary: String,
    val recommendedAction: String?,
    val status: ProactiveInsightStatus,
    val source: String,
    val createdAt: Long,
    val updatedAt: Long
)

object ProactivePolicy {
    /**
     * Checks whether [hourOfDay] (0..23) falls inside [quietStartHour, quietEndHour),
     * handling overnight wrap-around ranges such as 22 -> 7 cleanly.
     */
    fun isWithinQuietHours(hourOfDay: Int, quietStartHour: Int, quietEndHour: Int): Boolean {
        val h = hourOfDay.coerceIn(0, 23)
        val start = quietStartHour.coerceIn(0, 23)
        val end = quietEndHour.coerceIn(0, 23)
        return when {
            start == end -> false
            start < end -> h in start until end
            else -> h >= start || h < end
        }
    }
}

data class ProactiveReviewSummary(
    val skippedQuietHours: Boolean,
    val insightsRecorded: Int,
    val note: String
)

interface ProactiveRepository {
    fun observeAll(limit: Int = 50): Flow<List<ProactiveInsight>>
    suspend fun updateStatus(id: String, status: ProactiveInsightStatus)
    suspend fun clearDismissed(): Int
    suspend fun runReview(respectQuietHours: Boolean = true): ProactiveReviewSummary
}
