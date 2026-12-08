package com.ultron.assistant.data.cron

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges [CronTask] definitions to WorkManager.
 *
 * Recurring tasks use a real periodic request (the 15 minute floor matches
 * [CronSchedule.MIN_MINUTES]); one-shot tasks use a delayed one-time request.
 * Every task gets a stable unique name, so editing a task replaces its queue
 * entry instead of stacking duplicates.
 */
@Singleton
class CronScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: CronTaskStore
) {
    fun schedule(task: CronTask) {
        if (!task.isActive) {
            cancel(task.id)
            return
        }
        val delayMs = (task.nextRunAt - System.currentTimeMillis()).coerceAtLeast(0L)
        val data = Data.Builder().putString(CronTaskWorker.KEY_TASK_ID, task.id).build()
        val work = WorkManager.getInstance(context)

        if (task.type == CronTaskStore.ONE_SHOT) {
            val request = OneTimeWorkRequestBuilder<CronTaskWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(data)
                .build()
            work.enqueueUniqueWork(uniqueName(task.id), ExistingWorkPolicy.REPLACE, request)
        } else {
            val minutes = CronSchedule.intervalMillis(task.schedule) / 60_000L
            val request = PeriodicWorkRequestBuilder<CronTaskWorker>(minutes, TimeUnit.MINUTES)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(data)
                .build()
            work.enqueueUniquePeriodicWork(
                uniqueName(task.id),
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }

    fun cancel(taskId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(taskId))
    }

    /** Re-enqueues every stored task; safe to call on every app start. */
    fun syncAll() {
        store.tasks.value.forEach { schedule(it) }
    }

    private fun uniqueName(taskId: String): String = "ultron_cron_$taskId"
}
