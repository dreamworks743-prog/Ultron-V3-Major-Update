package com.ultron.assistant.domain.bubble

import android.content.Context
import android.content.Intent
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Controls the floating bubble / task island.
 *
 * The bubble is opt-in: the user must grant SYSTEM_ALERT_WINDOW in system
 * settings, and opt in from Ultron's settings. Ultron never forces the
 * bubble on screen.
 */
@Singleton
class BubbleController @Inject constructor(
    @ApplicationContext private val context: Context
) {

    /** Whether the user has granted the draw-over-other-apps permission. */
    fun canDrawOverlays(): Boolean =
        Settings.canDrawOverlays(context)

    /** Open system settings so the user can grant the overlay permission. */
    fun requestOverlayPermission(): Boolean {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            .setData(android.net.Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun showBubble(taskLabel: String) {
        val intent = Intent(context, UltronBubbleService::class.java).apply {
            action = UltronBubbleService.ACTION_SHOW
            putExtra(UltronBubbleService.EXTRA_TASK_LABEL, taskLabel)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun hideBubble() {
        val intent = Intent(context, UltronBubbleService::class.java).apply {
            action = UltronBubbleService.ACTION_HIDE
        }
        context.startService(intent)
    }

    fun updateTask(taskLabel: String) {
        val intent = Intent(context, UltronBubbleService::class.java).apply {
            action = UltronBubbleService.ACTION_UPDATE
            putExtra(UltronBubbleService.EXTRA_TASK_LABEL, taskLabel)
        }
        context.startService(intent)
    }

    companion object {
        private const val TAG = "BubbleController"
    }
}
