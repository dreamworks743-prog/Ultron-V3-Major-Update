package com.ultron.assistant.domain.bubble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.ultron.assistant.MainActivity
import com.ultron.assistant.R
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.domain.run.RunRegistry
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Floating assistant HUD.
 *
 * Opt-in, draggable, dismissable. It shows one honest status line — idle or
 * working — and a STOP control whenever a run is active. The user places and
 * removes it; Ultron never forces it on screen.
 *
 * Requires SYSTEM_ALERT_WINDOW, granted by the user in
 * Settings → Special app access → Display over other apps.
 */
@AndroidEntryPoint
class UltronBubbleService : Service() {

    @Inject lateinit var runRegistry: RunRegistry

    private var windowManager: WindowManager? = null
    private var hudView: View? = null
    private var statusText: TextView? = null
    private var stopButton: TextView? = null
    private var lastTaskLabel: String = ""

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onBind(intent: Intent): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        observeRuns()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == null && hudView == null) showHud()
        when (action) {
            ACTION_SHOW -> showHud()
            ACTION_HIDE -> hideHud()
            ACTION_UPDATE -> updateTask(intent.getStringExtra(EXTRA_TASK_LABEL) ?: "")
            ACTION_STOP -> requestStop()
        }
        return START_NOT_STICKY
    }

    /** Android 14+ requires an explicit, matching foreground service type. */
    private fun startAsForeground() {
        val channelId = "ultron_hud"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Ultron floating HUD",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Keeps the Ultron floating assistant available over other apps." }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_stat_ultron)
            .setContentTitle("Ultron is available")
            .setContentText("Tap the floating pill in any app.")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    } else {
                        0
                    }
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { UltronLog.w(TAG, it) { "could not start HUD as foreground service" } }
    }

    private fun observeRuns() {
        observeJob?.cancel()
        observeJob = scope.launch {
            kotlinx.coroutines.flow.combine(
                runRegistry.activeRuns,
                runRegistry.status
            ) { active, status -> active.isNotEmpty() to status }
                .collectLatest { (active, status) ->
                    if (status != null) lastTaskLabel = status
                    renderStatus(active)
                }
        }
    }

    private fun showHud() {
        if (hudView != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        hudView = buildHud().apply {
            layoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                },
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 24
                y = 120
            }
        }
        runCatching { windowManager?.addView(hudView, hudView!!.layoutParams) }
            .onFailure { UltronLog.w(TAG, it) { "overlay permission missing" } }
        renderStatus(runRegistry.activeRuns.value.isNotEmpty())
        UltronLog.i(TAG) { "HUD shown" }
    }

    private fun buildHud(): View {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#E60B1020"))
                setStroke(dp(1), Color.parseColor("#3A7BFF"))
            }
        }

        val status = TextView(this).apply {
            text = "Ultron idle"
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            setPadding(0, 0, dp(10), 0)
        }
        statusText = status

        val stop = TextView(this).apply {
            text = "STOP"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#D93025"))
            }
            visibility = View.GONE
            setOnClickListener { requestStop() }
        }
        stopButton = stop

        pill.addView(status)
        pill.addView(stop)

        // Drag to move; a short tap opens Ultron; a long press dismisses.
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        pill.setOnTouchListener { view, event ->
            val params = view.layoutParams as WindowManager.LayoutParams
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) > dp(6) || kotlin.math.abs(dy) > dp(6)) moved = true
                    params.x = startX + dx
                    params.y = startY + dy
                    runCatching { windowManager?.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) view.performClick()
                    true
                }
                else -> false
            }
        }
        pill.setOnClickListener { openApp() }
        pill.setOnLongClickListener {
            hideHud()
            stopSelf()
            true
        }
        return pill
    }

    private fun renderStatus(working: Boolean) {
        statusText?.text = when {
            working && lastTaskLabel.isNotBlank() -> lastTaskLabel.take(40)
            working -> "Ultron working…"
            else -> "Ultron idle"
        }
        stopButton?.visibility = if (working) View.VISIBLE else View.GONE
    }

    private fun requestStop() {
        runCatching { runRegistry.cancelAll() }
        sendBroadcast(Intent(ACTION_STOP_REQUESTED).setPackage(packageName))
        renderStatus(false)
        UltronLog.i(TAG) { "Stop requested from HUD" }
    }

    private fun hideHud() {
        hudView?.let { view ->
            runCatching { windowManager?.removeView(view) }
            hudView = null
        }
        UltronLog.i(TAG) { "HUD hidden" }
    }

    private fun updateTask(label: String) {
        lastTaskLabel = label
        renderStatus(runRegistry.activeRuns.value.isNotEmpty())
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_OPEN_HUD, true)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        observeJob?.cancel()
        scope.cancel()
        hideHud()
        super.onDestroy()
        UltronLog.i(TAG) { "Bubble service destroyed" }
    }

    companion object {
        private const val TAG = "UltronBubbleService"
        private const val NOTIFICATION_ID = 4301
        const val ACTION_SHOW = "com.ultron.assistant.BUBBLE_SHOW"
        const val ACTION_HIDE = "com.ultron.assistant.BUBBLE_HIDE"
        const val ACTION_UPDATE = "com.ultron.assistant.BUBBLE_UPDATE"
        const val ACTION_STOP = "com.ultron.assistant.BUBBLE_STOP"
        const val ACTION_STOP_REQUESTED = "com.ultron.assistant.STOP_REQUESTED"
        const val EXTRA_TASK_LABEL = "task_label"
        const val EXTRA_OPEN_HUD = "open_hud"
    }
}
