package com.ultron.assistant.data.proactive

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.ultron.assistant.core.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates battery-friendly periodic proactive reviews without tight background loops.
 */
@Singleton
class ProactiveScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository
) {
    private val workManager get() = WorkManager.getInstance(context)

    private val backgroundConstraints = Constraints.Builder()
        .setRequiresBatteryNotLow(true)
        .build()

    suspend fun syncWithSettings() {
        if (settings.current().proactiveEnabled) {
            ensurePeriodic()
        } else {
            cancelAll()
        }
    }

    fun ensurePeriodic() {
        val request = PeriodicWorkRequestBuilder<ProactiveReviewWorker>(6, TimeUnit.HOURS)
            .setConstraints(backgroundConstraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .addTag(TAG_PROACTIVE)
            .build()
        workManager.enqueueUniquePeriodicWork(
            WORK_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun triggerOnceNow() {
        val request = OneTimeWorkRequestBuilder<ProactiveReviewWorker>()
            .addTag(TAG_PROACTIVE)
            .build()
        workManager.enqueueUniqueWork(WORK_ONE_SHOT, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancelAll() {
        workManager.cancelAllWorkByTag(TAG_PROACTIVE)
    }

    companion object {
        const val WORK_ONE_SHOT = "ultron_proactive_review_once"
        const val WORK_PERIODIC = "ultron_proactive_review_periodic"
        const val TAG_PROACTIVE = "proactive_review"
    }
}
