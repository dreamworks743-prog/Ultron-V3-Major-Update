package com.ultron.assistant.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules catalogue refreshes.
 *
 * Two jobs, on purpose:
 *  - a one-shot on app open (KEEP, so reopening the app five times in a minute
 *    does not queue five refreshes),
 *  - a periodic job every 6 hours as a safety net for a long-lived process.
 *
 * Six hours rather than one: the model list on a personal machine changes when
 * the user pulls a model, which is rare, and they can pull to refresh. A
 * frequent background poll of a LAN address that is usually asleep is pure
 * battery cost.
 */
@Singleton
class ModelSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val workManager get() = WorkManager.getInstance(context)

    private val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun syncNow() {
        val request = OneTimeWorkRequestBuilder<ModelCatalogWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_SYNC)
            .build()
        workManager.enqueueUniqueWork(WORK_ONE_SHOT, ExistingWorkPolicy.KEEP, request)
    }

    fun ensurePeriodic() {
        val request = PeriodicWorkRequestBuilder<ModelCatalogWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .addTag(TAG_SYNC)
            .build()
        workManager.enqueueUniquePeriodicWork(
            WORK_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun cancelAll() {
        workManager.cancelAllWorkByTag(TAG_SYNC)
    }

    companion object {
        const val WORK_ONE_SHOT = "ultron_model_sync_once"
        const val WORK_PERIODIC = "ultron_model_sync_periodic"
        const val TAG_SYNC = "model_sync"
    }
}
