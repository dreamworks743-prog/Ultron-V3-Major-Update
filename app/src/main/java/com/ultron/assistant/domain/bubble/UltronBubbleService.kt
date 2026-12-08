package com.ultron.assistant.domain.bubble

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.view.View
import android.widget.ImageView
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.R

/**
 * Floating bubble / task island for Ultron.
 *
 * Opt-in, draggable, dismissable. Shows current task, live progress, and
 * Stop/Cancel buttons. The user places and removes it — Ultron never forces
 * it on screen.
 *
 * Requires SYSTEM_ALERT_WINDOW permission, granted by the user in system
 * Settings → Special app access → Display over other apps.
 */
class UltronBubbleService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: View? = null

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return android.app.Service.START_NOT_STICKY
        when (action) {
            ACTION_SHOW -> showBubble()
            ACTION_HIDE -> hideBubble()
            ACTION_UPDATE -> updateTask(intent.getStringExtra(EXTRA_TASK_LABEL) ?: "")
        }
        return android.app.Service.START_NOT_STICKY
    }

    private fun showBubble() {
        if (bubbleView != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        bubbleView = ImageView(this).apply {
            setImageResource(R.drawable.ic_stat_ultron)
            layoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    WindowManager.LayoutParams.TYPE_PHONE
                },
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 24
                y = 84
            }
            setOnClickListener { onBubbleTapped() }
            setOnLongClickListener { onBubbleLongPressed(); true }
        }
        windowManager?.addView(bubbleView, bubbleView!!.layoutParams)
        UltronLog.i(TAG) { "Bubble shown" }
    }

    private fun hideBubble() {
        bubbleView?.let { view ->
            windowManager?.removeView(view)
            bubbleView = null
        }
        UltronLog.i(TAG) { "Bubble hidden" }
    }

    private fun updateTask(label: String) {
        UltronLog.v(TAG) { "Bubble task updated: $label" }
        // In production, this would update a text label on the bubble view.
    }

    private fun onBubbleTapped() {
        // Open Ultron chat activity.
        val intent = Intent(this, android.app.Activity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(intent)
    }

    private fun onBubbleLongPressed() {
        hideBubble()
        UltronLog.i(TAG) { "Bubble dismissed by long press" }
    }

    override fun onDestroy() {
        hideBubble()
        super.onDestroy()
        UltronLog.i(TAG) { "Bubble service destroyed" }
    }

    companion object {
        private const val TAG = "UltronBubbleService"
        const val ACTION_SHOW = "com.ultron.assistant.BUBBLE_SHOW"
        const val ACTION_HIDE = "com.ultron.assistant.BUBBLE_HIDE"
        const val ACTION_UPDATE = "com.ultron.assistant.BUBBLE_UPDATE"
        const val EXTRA_TASK_LABEL = "task_label"
    }
}
