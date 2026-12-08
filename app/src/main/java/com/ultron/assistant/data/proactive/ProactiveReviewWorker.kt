package com.ultron.assistant.data.proactive

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.domain.proactive.ProactiveRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Battery-aware, quiet-hours-governed background review worker.
 * Inspects real runtime state and records observations only when enabled.
 */
@HiltWorker
class ProactiveReviewWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val settings: SettingsRepository,
    private val proactive: ProactiveRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val current = settings.current()
        if (!current.proactiveEnabled) {
            return Result.success()
        }
        return runCatching {
            val summary = proactive.runReview(respectQuietHours = true)
            UltronLog.i(TAG) { summary.note }
            Result.success()
        }.getOrElse { error ->
            UltronLog.w(TAG, error) { "proactive review failed" }
            Result.retry()
        }
    }

    companion object {
        const val TAG = "ProactiveReviewWorker"
    }
}
