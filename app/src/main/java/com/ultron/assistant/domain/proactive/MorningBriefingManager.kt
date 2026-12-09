package com.ultron.assistant.domain.proactive

import com.ultron.assistant.data.cron.CronScheduler
import com.ultron.assistant.data.cron.CronTask
import com.ultron.assistant.data.cron.CronTaskStore
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Morning briefing scheduler.
 *
 * Rather than a second background pipeline, the briefing is a normal cron
 * task. That means it uses the same RunExecutor, tools, memory and Telegram
 * relay as everything else — and the user can see, edit or delete it in the
 * Scheduled Tasks screen like any other task.
 */
@Singleton
class MorningBriefingManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: CronTaskStore,
    private val scheduler: CronScheduler
) {

    fun isEnabled(): Boolean = store.get(TASK_ID)?.isActive == true

    /** Creates or refreshes the daily briefing at the next [hour]:00 local time. */
    fun enable(hour: Int = DEFAULT_HOUR, relayToTelegram: Boolean = false): CronTask {
        val task = CronTask(
            id = TASK_ID,
            title = "Morning briefing",
            prompt = PROMPT,
            type = CronTaskStore.RECURRING,
            schedule = CronTaskStore.DAILY,
            nextRunAt = nextOccurrence(hour),
            isActive = true,
            relayToTelegram = relayToTelegram
        )
        store.upsert(task)
        scheduler.schedule(task)
        return task
    }

    fun disable() {
        val existing = store.get(TASK_ID) ?: return
        store.upsert(existing.copy(isActive = false))
        scheduler.cancel(TASK_ID)
    }

    /** Re-arms the task on app start if the user left it on. */
    fun sync() {
        val existing = store.get(TASK_ID) ?: return
        if (existing.isActive) scheduler.schedule(existing)
    }

    private fun nextOccurrence(hour: Int): Long {
        val now = Calendar.getInstance()
        val target = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (!target.after(now)) target.add(Calendar.DAY_OF_YEAR, 1)
        return target.timeInMillis
    }

    companion object {
        const val TASK_ID = "morning_briefing"
        const val DEFAULT_HOUR = 8

        private const val PROMPT =
            "Give me my morning briefing in under 30 seconds. Use tools to check today's calendar events, " +
                "my unread important notifications, and my active scheduled tasks. Add one short line of " +
                "notable news if a search is available. Be concise, friendly, and read it aloud naturally."
    }
}
