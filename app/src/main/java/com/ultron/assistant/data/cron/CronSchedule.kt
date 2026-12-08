package com.ultron.assistant.data.cron

/** Maps the stored schedule labels to concrete millisecond intervals. */
object CronSchedule {
    const val MIN_MINUTES = 15L
    const val MAX_MINUTES = 7L * 24 * 60

    fun intervalMillis(schedule: String): Long {
        val normalized = schedule.trim().lowercase()
        val minutes = when {
            normalized == CronTaskStore.EVERY_30M -> 30L
            normalized == CronTaskStore.HOURLY -> 60L
            normalized == CronTaskStore.DAILY -> 24L * 60
            normalized.startsWith("minutes:") ->
                normalized.removePrefix("minutes:").toLongOrNull() ?: 60L
            else -> 24L * 60
        }.coerceIn(MIN_MINUTES, MAX_MINUTES)
        return minutes * 60_000L
    }

    /** A short human label for a stored schedule. */
    fun label(schedule: String): String {
        val minutes = intervalMillis(schedule) / 60_000L
        return when {
            minutes % (24 * 60) == 0L -> "${minutes / (24 * 60)}d"
            minutes % 60 == 0L -> "${minutes / 60}h"
            else -> "${minutes}m"
        }
    }
}
