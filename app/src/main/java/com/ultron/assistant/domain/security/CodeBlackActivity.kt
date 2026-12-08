package com.ultron.assistant.domain.security

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.ToneGenerator
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.ultron.assistant.R
import com.ultron.assistant.core.common.UltronEmoji
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.math.sqrt

/**
 * Code Black — deceptive kernel-panic lockout activity.
 *
 * Shows a fake kernel panic screen to deter snoopers. Can be disarmed by:
 * 1. Entering the correct voice/text passphrase, OR
 * 2. Four rapid taps in the top-right corner (four-tap gesture).
 *
 * Never enables itself silently. Launch is always user-initiated via settings.
 */
@AndroidEntryPoint
class CodeBlackActivity : ComponentActivity(), SensorEventListener {

    @Inject lateinit var codeBlack: CodeBlackLockout

    // UI
    private lateinit var panicTitle: TextView
    private lateinit var panicSubtitle: TextView
    private lateinit var passphraseInput: EditText
    private lateinit var disarmButton: Button
    private lateinit var hintText: TextView
    private lateinit var scanlineView: View

    // Sensors for the 4-tap gesture (top-right corner)
    private lateinit var sensorManager: SensorManager
    private var tapCount = 0
    private var lastTapTime = 0L
    private val TAP_WINDOW_MS = 3000L
    private val TOP_RIGHT_Y_THRESHOLD = 0.2f // top 20% of screen
    private val TOP_RIGHT_X_THRESHOLD = 0.8f // right 20% of screen

    // Tone generator for disarm feedback (no raw audio asset needed)
    private lateinit var toneGenerator: ToneGenerator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Lock the screen: keep on, dismiss keyguard, fullscreen
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        // API 33+ replacements for deprecated FLAG_SHOW_WHEN_LOCKED / FLAG_TURN_SCREEN_ON
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        setContentView(R.layout.activity_code_black)

        toneGenerator = ToneGenerator(android.media.AudioManager.STREAM_ALARM, 100)

        bindViews()
        setupSensors()

        // Register back-pressed callback once in onCreate to block escape
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Intentionally block back press until disarmed
            }
        })

        UltronLog.d(TAG) { "${UltronEmoji.LOCK} Code Black lockout activated" }
    }

    override fun onResume() {
        super.onResume()
        accelerometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        toneGenerator.release()
    }

    // Block all hardware keys — cannot escape
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        return true // consume all key events
    }

    private val accelerometer: Sensor?
        get() {
            val sm = getSystemService(SENSOR_SERVICE) as SensorManager
            return sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.also {
                UltronLog.d(TAG) { "Accelerometer available" }
            }
        }

    private fun bindViews() {
        panicTitle = findViewById(R.id.code_black_title)
        panicSubtitle = findViewById(R.id.code_black_subtitle)
        passphraseInput = findViewById(R.id.code_black_passphrase)
        disarmButton = findViewById(R.id.code_black_disarm)
        hintText = findViewById(R.id.code_black_hint)
        scanlineView = findViewById(R.id.code_black_scanlines)

        // Apply scanlines overlay
        scanlineView.setBackgroundResource(R.drawable.code_black_scanlines)

        disarmButton.setOnClickListener {
            attemptDisarm(passphraseInput.text.toString())
        }

        // Passphrase hint showing suggested passphrase formats
        hintText.text = "${UltronEmoji.VOICE} Say passphrase or type it, then tap DISARM"
    }

    private fun setupSensors() {
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
    }

    /**
     * Attempts to disarm Code Black with a passphrase.
     */
    private fun attemptDisarm(passphrase: String) {
        if (passphrase.isBlank()) {
            passphraseInput.error = "Enter passphrase"
            return
        }

        if (codeBlack.checkDisarmPhrase(passphrase)) {
            UltronLog.i(TAG) { "${UltronEmoji.UNLOCK} Code Black disarmed via passphrase" }
            playDisarmSound()
            codeBlack.deactivate()
            finish()
        } else {
            UltronLog.w(TAG) { "${UltronEmoji.LOCK} Incorrect passphrase attempt" }
            passphraseInput.error = "Incorrect passphrase"
            passphraseInput.selectAll()
            codeBlack.recordTouchAttempt(
                0f, 0f,
                resources.displayMetrics.widthPixels,
                resources.displayMetrics.heightPixels
            )
        }
    }

    private fun playDisarmSound() {
        try {
            toneGenerator.startTone(ToneGenerator.TONE_CDMA_ABBR_ALERT, 200)
        } catch (e: Exception) {
            UltronLog.w(TAG, e) { "Disarm sound unavailable" }
        }
    }

    // ── SensorEventListener ──
    // Used for the 4-tap top-right corner gesture to disarm.

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]

        // Simple shake/tap detection: sudden acceleration spike
        val acceleration = sqrt(x * x + y * y + z * z)
        if (acceleration > 15.0) { // m/s^2 threshold for a tap/shake
            val now = System.currentTimeMillis()
            if (now - lastTapTime > 500L) {
                // Debounce taps
                lastTapTime = now
                tapCount++
                UltronLog.d(TAG) { "Tap $tapCount detected" }

                if (tapCount >= 4) {
                    // Four-tap gesture disarms Code Black
                    UltronLog.i(TAG) { "${UltronEmoji.UNLOCK} Code Black disarmed via 4-tap gesture" }
                    codeBlack.deactivate()
                    playDisarmSound()
                    finish()
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not used
    }

    // ── Touch-based 4-tap gesture (top-right corner) ──
    override fun onTouchEvent(event: MotionEvent?): Boolean {
        val x = event?.x ?: 0f
        val y = event?.y ?: 0f
        val width = resources.displayMetrics.widthPixels.toFloat()
        val height = resources.displayMetrics.heightPixels.toFloat()

        if (x > width * TOP_RIGHT_X_THRESHOLD && y < height * TOP_RIGHT_Y_THRESHOLD) {
            if (event?.action == MotionEvent.ACTION_DOWN) {
                val now = System.currentTimeMillis()
                if (now - lastTapTime > TAP_WINDOW_MS) {
                    tapCount = 0 // reset window
                }
                lastTapTime = now
                tapCount++

                if (tapCount >= 4) {
                    UltronLog.i(TAG) { "${UltronEmoji.UNLOCK} Code Black disarmed via 4-tap screen gesture" }
                    codeBlack.deactivate()
                    playDisarmSound()
                    finish()
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    private val TAG = "CodeBlackActivity"
}
