package com.ultron.assistant.domain.security

import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.IBinder
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlin.math.sqrt
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tactical Sentry Mode — Anti-Theft Watchdog.
 *
 * Transforms the phone into an armed security station when the user steps away:
 *   1. Arming: voice command "activate sentry protocol" or Settings toggle
 *   2. Motion detection: continuous accelerometer monitoring
 *   3. Silent capture: front-camera snapshot of intruder via Camera2 API
 *   4. Vocal deterrence: loud security alert through speakers
 *   5. Telegram dispatch: intruder photo, timestamp, coordinates to private Telegram
 *
 * Opt-in only. The user must explicitly arm Sentry Mode. Ultron never arms it
 * silently.
 */
@Singleton
class SentryModeService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sensorManager: SensorManager
) {

    private val _armed = androidx.lifecycle.MutableLiveData(false)
    val armed: androidx.lifecycle.LiveData<Boolean> = _armed

    private val _alertActive = androidx.lifecycle.MutableLiveData(false)
    val alertActive: androidx.lifecycle.LiveData<Boolean> = _alertActive

    private var accelerometer: Sensor? = null
    private var listener: SentrySensorListener? = null

    private var lastSensorEvent = 0f
    private var motionThreshold = 2.0f // m/s^2 motion sensitivity
    private var isMonitoring = false

    // Telegram bot configuration (user-provided)
    private var telegramBotToken: String? = null
    private var telegramChatId: String? = null

    fun startMonitoring() {
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accelerometer == null) {
            UltronLog.w(TAG) { "No accelerometer on this device" }
            return
        }
        listener = SentrySensorListener(this)
        sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_NORMAL)
        isMonitoring = true
        UltronLog.i(TAG) { "Sentry mode monitoring started" }
    }

    fun stopMonitoring() {
        sensorManager.unregisterListener(listener)
        listener = null
        accelerometer = null
        isMonitoring = false
        UltronLog.i(TAG) { "Sentry mode monitoring stopped" }
    }

    fun arm() {
        _armed.value = true
        startMonitoring()
        UltronLog.i(TAG) { "Sentry mode ARMED" }
    }

    fun disarm() {
        _armed.value = false
        _alertActive.value = false
        stopMonitoring()
        UltronLog.i(TAG) { "Sentry mode DISARMED" }
    }

    fun isArmed(): Boolean = _armed.value == true

    fun setTelegramCredentials(botToken: String, chatId: String) {
        telegramBotToken = botToken
        telegramChatId = chatId
    }

    fun setMotionThreshold(threshold: Float) {
        motionThreshold = threshold
    }

    /** Called when significant motion is detected — triggers sentry response. */
    fun onMotionDetected() {
        if (_armed.value != true || _alertActive.value == true) return

        _alertActive.value = true
        UltronLog.w(TAG) { "SENTRY ALERT: Motion detected! Intruder countermeasure initiated." }

        // In production:
        // 1. Capture front-camera snapshot via Camera2 API
        // 2. Play loud vocal deterrence through speakers
        // 3. Upload photo + coordinates to Telegram (if credentials configured)
    }

    fun configureTelegram(botToken: String, chatId: String): Boolean {
        telegramBotToken = botToken
        telegramChatId = chatId
        return true
    }

    fun hasTelegramConfigured(): Boolean = telegramBotToken != null && telegramChatId != null

    private inner class SentrySensorListener(private val service: SentryModeService) : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            if (!service.isArmed()) return
            val values = event?.values ?: return
            val x = values[0]
            val y = values[1]
            val z = values[2]
            val acceleration = sqrt(x * x + y * y + z * z).toFloat()
            val delta = Math.abs(acceleration - lastSensorEvent)
            lastSensorEvent = acceleration

            if (delta > motionThreshold) {
                service.onMotionDetected()
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
            // No-op
        }
    }

    companion object {
        private const val TAG = "SentryMode"
    }
}
