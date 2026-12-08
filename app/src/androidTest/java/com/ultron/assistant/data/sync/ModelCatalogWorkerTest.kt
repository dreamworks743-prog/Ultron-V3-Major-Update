package com.ultron.assistant.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.repository.ModelRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ModelCatalogWorkerTest {

    private fun repo(result: UltronResult<List<ModelRef>>) = object : ModelRepository {
        override fun observeAll(): Flow<List<ModelRef>> = flowOf(emptyList())
        override suspend fun get(modelId: String): ModelRef? = null
        override suspend fun refresh() = result
        override suspend fun verifyCapabilities(modelId: String) =
            UltronResult.Err(UltronError.Validation("no"))
        override suspend fun health() = UltronResult.Ok("0.5.0")
        override suspend fun resolveModelId(conversationModelId: String?) = null
    }

    private fun worker(repo: ModelRepository, attempt: Int = 0) =
        TestListenableWorkerBuilder<ModelCatalogWorker>(ApplicationProvider.getApplicationContext<Context>())
            .setRunAttemptCount(attempt)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ): ListenableWorker = ModelCatalogWorker(appContext, workerParameters, repo)
            })
            .build()

    @Test
    fun successfulRefreshSucceeds() = runBlocking {
        val result = worker(repo(UltronResult.Ok(emptyList()))).doWork()
        assertTrue(result is ListenableWorker.Result.Success)
    }

    @Test
    fun transientFailureRetries() = runBlocking {
        val result = worker(repo(UltronResult.Err(UltronError.Unreachable("down")))).doWork()
        assertTrue(result is ListenableWorker.Result.Retry)
    }

    @Test
    fun permanentFailureDoesNotRetry() = runBlocking {
        val result = worker(repo(UltronResult.Err(UltronError.Validation("bad address")))).doWork()
        assertTrue(result is ListenableWorker.Result.Failure)
    }

    @Test
    fun retryCeilingIsRespected() = runBlocking {
        val result = worker(
            repo(UltronResult.Err(UltronError.Unreachable("down"))),
            attempt = ModelCatalogWorker.MAX_ATTEMPTS
        ).doWork()
        assertTrue(result is ListenableWorker.Result.Failure)
    }
}
