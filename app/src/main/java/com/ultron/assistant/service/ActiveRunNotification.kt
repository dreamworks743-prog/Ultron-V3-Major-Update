package com.ultron.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.ultron.assistant.MainActivity
import com.ultron.assistant.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActiveRunNotification @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun createChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Active AI runs",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when Ultron is generating a response."
                setShowBadge(false)
            }
        )
    }

    fun build(
        runId: String,
        stateText: String,
        progressText: String
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            context,
            10,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_RUN_ID, runId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = PendingIntent.getService(
            context,
            11,
            Intent(context, ActiveRunService::class.java).apply {
                action = ActiveRunService.ACTION_CANCEL
                putExtra(EXTRA_RUN_ID, runId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ultron)
            .setContentTitle("Ultron is working")
            .setContentText(stateText)
            .setSubText(progressText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(0, 0, true)
            .addAction(
                R.drawable.ic_stop,
                "Cancel",
                cancelIntent
            )
            .build()
    }

    companion object {
        const val CHANNEL_ID = "active_runs"
        const val NOTIFICATION_ID = 4101
        const val EXTRA_RUN_ID = "runId"
    }
}
