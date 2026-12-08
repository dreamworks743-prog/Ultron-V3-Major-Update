package com.ultron.assistant.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.domain.repository.ModelRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Refreshes the cached model list in the background.
 *
 * Failure handling is explicit because the default is wrong here:
 *  - a transport failure returns retry(), letting WorkManager back off,
 *  - a contract or validation failure returns failure(); retrying a wrong
 *    address every few minutes drains the battery and never succeeds,
 *  - the cache is never cleared on failure. Stale model names are far more
 *    useful than an empty picker when the laptop is simply asleep.
 */
@HiltWorker
class ModelCatalogWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val models: ModelRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return when (val result = models.refresh()) {
            is UltronResult.Ok -> {
                UltronLog.i(TAG) { "catalogue sync ok: ${result.value.size} models" }
                Result.success()
            }
            is UltronResult.Err -> {
                val error = result.error
                UltronLog.w(TAG) { "catalogue sync failed: ${error.code} ${error.message}" }
                if (error.retryable && runAttemptCount < MAX_ATTEMPTS) Result.retry()
                else Result.failure()
            }
        }
    }

    companion object {
        const val TAG = "ModelCatalogWorker"
        const val MAX_ATTEMPTS = 4
    }
}
