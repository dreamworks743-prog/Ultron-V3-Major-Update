package com.ultron.assistant.domain.security

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Code Black" Tactical Deceptive Lockout.
 *
 * A cinema-grade simulated kernel panic screen designed to stop phone snoopers
 * and prying friends. When activated, the entire screen locks behind an ominous
 * military kernel panic terminal with CRT scanlines, memory dumps, and siren
 * alerts. Any touch attempt triggers haptic vibrations and an escalating
 * warning counter.
 *
 * Disarm methods:
 *   - Voice passphrase: "override alpha", "stand down ultron", "abuzar protocol", "disarm"
 *   - Hidden gesture: 4 rapid taps in the top-right corner
 *   - Emergency override: double-tap or long-press the override slider
 *
 * Opt-in only. The user must explicitly activate Code Black from Settings or
 * via voice command. Ultron never activates it silently.
 */
@Singleton
class CodeBlackLockout @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val _active = androidx.lifecycle.MutableLiveData(false)
    val active: androidx.lifecycle.LiveData<Boolean> = _active

    private var tamperCount = 0
    private var lastTapTime = 0L
    private var tapCount = 0
    private var isArmed = false

    // Voice passphrases that disarm Code Black
    private val disarmPassphrases = listOf(
        "override alpha",
        "stand down ultron",
        "abuzar protocol",
        "disarm"
    )

    /** Activate Code Black lockout. Launches the Code Black activity. */
    fun activate(): Boolean {
        if (isArmed) return false
        isArmed = true
        tamperCount = 0
        tapCount = 0
        lastTapTime = 0L

        val intent = Intent(context, CodeBlackActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            _active.value = true
            UltronLog.i(TAG) { "Code Black lockout activated" }
            true
        }.getOrDefault(false)
    }

    /** Deactivate Code Black lockout. */
    fun deactivate() {
        isArmed = false
        tamperCount = 0
        tapCount = 0
        lastTapTime = 0L
        _active.value = false
        UltronLog.i(TAG) { "Code Black lockout deactivated" }
    }

    /** Check if a spoken phrase matches a disarm passphrase. */
    fun checkDisarmPhrase(spokenText: String): Boolean {
        val lower = spokenText.lowercase().trim()
        return disarmPassphrases.any { lower.contains(it) }
    }

    /** Record a touch/tap attempt for tamper detection. */
    fun recordTouchAttempt(x: Float, y: Float, screenWidth: Int, screenHeight: Int) {
        if (!isArmed) return

        // 4 rapid taps in top-right corner disarms
        val now = System.currentTimeMillis()
        val isTopRight = x > screenWidth * 0.8f && y < screenHeight * 0.2f

        if (isTopRight) {
            if (now - lastTapTime < 1000L) {
                tapCount++
                if (tapCount >= 4) {
                    deactivate()
                    UltronLog.i(TAG) { "Code Black disarmed via 4-tap gesture" }
                    return
                }
            } else {
                tapCount = 1
            }
            lastTapTime = now
        } else {
            tapCount = 0
        }

        // Any other touch increments tamper counter
        tamperCount++
        UltronLog.w(TAG) { "Tamper attempt #$tamperCount detected" }
    }

    fun getTamperCount(): Int = tamperCount

    fun isArmedNow(): Boolean = isArmed

    companion object {
        private const val TAG = "CodeBlackLockout"
    }
}


