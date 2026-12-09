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
import com.ultron.assistant.domain.proactive.MorningBriefingManager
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
    @Inject lateinit var morningBriefing: MorningBriefingManager

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) android.util.Log.INFO else android.util.Log.ERROR)
            .build()

    override fun onCreate() {
        super.onCreate()
        installCrashHandler()

        // Only the repair pass is urgent: it fixes rows a process death left
        // mid-flight. Everything else waits 1.5 s so the first Compose frame
        // renders before background work competes for the main thread.
        startupReconciler.runAsync()

        var lastConnectionCheckAt = 0L
        fun refreshConnectionIfStale() {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastConnectionCheckAt < CONNECTION_COOLDOWN_MS) return
            lastConnectionCheckAt = now
            connection.refreshAsync()
        }
        refreshConnectionIfStale()

        // Re-check local Ollama and cloud readiness when Ultron returns to the
        // foreground, but at most once per 30 seconds.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                refreshConnectionIfStale()
            }
        })

        // A foreground service keeps a long generation alive when the user
        // leaves the app. It stops itself when the run reaches a terminal state.
        appScope.launch {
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

        appScope.launch {
            kotlinx.coroutines.delay(STARTUP_DEFER_MS)
            runCatching {
                modelSync.syncNow()
                modelSync.ensurePeriodic()
            }.onFailure { UltronLog.w("UltronApp", it) { "could not schedule model sync" } }
            runCatching { proactiveScheduler.syncWithSettings() }
                .onFailure { UltronLog.w("UltronApp", it) { "could not sync proactive scheduler" } }
            runCatching { cronScheduler.syncAll() }
                .onFailure { UltronLog.w("UltronApp", it) { "could not sync cron tasks" } }
            runCatching { morningBriefing.sync() }
                .onFailure { UltronLog.w("UltronApp", it) { "could not sync morning briefing" } }
        }
    }

    private companion object {
        const val STARTUP_DEFER_MS = 1_500L
        const val CONNECTION_COOLDOWN_MS = 30_000L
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
