package com.ultron.assistant

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.data.proactive.ProactiveScheduler
import com.ultron.assistant.data.startup.StartupReconciler
import com.ultron.assistant.data.sync.ModelSyncScheduler
import com.ultron.assistant.domain.health.ConnectionStateHolder
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltAndroidApp
class UltronApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var startupReconciler: StartupReconciler
    @Inject lateinit var modelSync: ModelSyncScheduler
    @Inject lateinit var proactiveScheduler: ProactiveScheduler
    @Inject lateinit var connection: ConnectionStateHolder
    @Inject lateinit var registry: com.ultron.assistant.domain.run.RunRegistry
    @Inject lateinit var runService: com.ultron.assistant.service.ActiveRunServiceController
    @Inject @com.ultron.assistant.core.common.ApplicationScope lateinit var appScope: kotlinx.coroutines.CoroutineScope
    @Inject lateinit var crashLog: com.ultron.assistant.data.diagnostics.CrashLogStore
    @Inject lateinit var cronScheduler: com.ultron.assistant.data.cron.CronScheduler

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) android.util.Log.INFO else android.util.Log.ERROR)
            .build()

    override fun onCreate() {
        super.onCreate()
        installCrashHandler()

        // Repair anything a process death left behind, then bring the catalogue
        // and the connection state up to date. All three are off the main
        // thread; the UI renders from the database and updates when they land.
        startupReconciler.runAsync()
        runCatching {
            modelSync.syncNow()
            modelSync.ensurePeriodic()
        }.onFailure { UltronLog.w("UltronApp", it) { "could not schedule model sync" } }
        connection.refreshAsync()

        // Re-check local Ollama and cloud readiness whenever Ultron returns to foreground.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                connection.refreshAsync()
            }
        })

        // A foreground service keeps a long generation alive when the user
        // leaves the app. It stops itself when the run reaches a terminal state.
        appScope.launch {
            runCatching { proactiveScheduler.syncWithSettings() }
                .onFailure { UltronLog.w("UltronApp", it) { "could not sync proactive scheduler" } }
            runCatching { cronScheduler.syncAll() }
                .onFailure { UltronLog.w("UltronApp", it) { "could not sync cron tasks" } }
            var previous = emptySet<String>()
            registry.activeRuns.collect { now ->
                val added = now - previous
                previous = now
                added.firstOrNull()?.let { runId ->
                    runCatching { runService.start(runId) }
                        .onFailure { UltronLog.w("UltronApp", it) { "could not start the run service" } }
                }
            }
        }
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            UltronLog.e("UncaughtException", throwable) { "crash on ${thread.name}" }
            crashLog.writeSynchronously(throwable, System.currentTimeMillis())
            previous?.uncaughtException(thread, throwable)
        }
    }
}
