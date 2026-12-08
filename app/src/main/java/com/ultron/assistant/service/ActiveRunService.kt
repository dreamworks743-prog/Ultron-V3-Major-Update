package com.ultron.assistant.service

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.domain.model.RunState
import com.ultron.assistant.domain.repository.RunRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

@AndroidEntryPoint
class ActiveRunService : Service() {

    @Inject lateinit var runs: RunRepository
    @Inject lateinit var executor: com.ultron.assistant.domain.run.RunExecutor
    @Inject lateinit var notification: ActiveRunNotification

    private val serviceScope = CoroutineScope(SupervisorJob())
    private var observeJob: Job? = null
    private var activeRunId: String? = null

    override fun onCreate() {
        super.onCreate()
        runCatching { notification.createChannel() }
            .onFailure { UltronLog.w(TAG, it) { "failed to create notification channel" } }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        val runId = intent?.getStringExtra(ActiveRunNotification.EXTRA_RUN_ID)

        if (intent?.action == ACTION_CANCEL) {
            // Stop must cancel the running job, not only mark the row; the
            // service stays up until that has happened.
            serviceScope.launch {
                try {
                    if (runId != null) executor.cancel(runId)
                } finally {
                    stopSelfSafely()
                }
            }
            return START_NOT_STICKY
        }

        val startedForeground = enterForeground(
            runId = runId ?: "pending",
            stateText = "Starting",
            progressText = "Working"
        )

        if (runId == null || !startedForeground) {
            stopSelfSafely()
            return START_NOT_STICKY
        }

        activeRunId = runId

        observeJob?.cancel()
        observeJob = serviceScope.launch {
            runs.observeRun(runId)
                .filterNotNull()
                .collect { run ->
                    if (run.state.isTerminal) {
                        stopSelfSafely()
                    } else {
                        runCatching {
                            getSystemService(NotificationManager::class.java)?.notify(
                                ActiveRunNotification.NOTIFICATION_ID,
                                notification.build(
                                    runId = run.id,
                                    stateText = run.state.displayName(),
                                    progressText =
                                        "${run.modelCalls} model • ${run.toolCalls} tool"
                                )
                            )
                        }.onFailure { UltronLog.w(TAG, it) { "failed to update run notification" } }
                    }
                }
        }

        return START_NOT_STICKY
    }

    private fun enterForeground(
        runId: String,
        stateText: String,
        progressText: String
    ): Boolean = runCatching {
        val notif = notification.build(
            runId = runId,
            stateText = stateText,
            progressText = progressText
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                ActiveRunNotification.NOTIFICATION_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(ActiveRunNotification.NOTIFICATION_ID, notif)
        }
        true
    }.onFailure {
        UltronLog.w(TAG, it) { "startForeground failed" }
    }.getOrDefault(false)

    private fun stopSelfSafely() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
    }

    override fun onDestroy() {
        observeJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ActiveRunService"
        const val ACTION_CANCEL =
            "com.ultron.assistant.action.CANCEL_RUN"
    }
}

private fun RunState.displayName(): String =
    name.lowercase()
        .replace('_', ' ')
        .replaceFirstChar(Char::uppercase)
