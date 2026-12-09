package com.ultron.assistant.domain.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** One-tap OTP copy without waking the app UI. */
@AndroidEntryPoint
class OtpCopyReceiver : BroadcastReceiver() {

    @Inject lateinit var otpDetector: OtpDetector

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_COPY_OTP) return
        val code = intent.getStringExtra(EXTRA_OTP)?.trim().orEmpty()
        if (code.isNotBlank()) otpDetector.copyToClipboard(code)
    }

    companion object {
        const val ACTION_COPY_OTP = "com.ultron.assistant.COPY_OTP"
        const val EXTRA_OTP = "otp"
    }
}
