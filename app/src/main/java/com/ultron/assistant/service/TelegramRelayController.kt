package com.ultron.assistant.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Starts and stops the 24/7 Telegram relay foreground service. */
@Singleton
class TelegramRelayController @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun start() {
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, TelegramRelayService::class.java)
            )
        }
    }

    fun stop() {
        runCatching {
            context.stopService(Intent(context, TelegramRelayService::class.java))
        }
    }
}
