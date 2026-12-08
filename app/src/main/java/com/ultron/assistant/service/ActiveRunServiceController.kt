package com.ultron.assistant.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActiveRunServiceController @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun start(runId: String) {
        ContextCompat.startForegroundService(
            context,
            Intent(context, ActiveRunService::class.java).apply {
                putExtra(ActiveRunNotification.EXTRA_RUN_ID, runId)
            }
        )
    }

    fun stop() {
        runCatching {
            context.stopService(
                Intent(context, ActiveRunService::class.java)
            )
        }
    }
}
