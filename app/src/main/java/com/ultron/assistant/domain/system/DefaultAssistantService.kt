package com.ultron.assistant.domain.system

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import com.ultron.assistant.core.common.UltronLog

/**
 * Voice interaction service that makes Ultron available as a default
 * digital assistant candidate (long-press home / gesture).
 *
 * The user chooses Ultron in system Settings → Apps → Default apps →
 * Digital assistant app. Ultron never sets itself silently.
 */
class DefaultAssistantService : VoiceInteractionService() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        UltronLog.i(TAG) { "Default assistant service started" }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        UltronLog.i(TAG) { "Default assistant service destroyed" }
    }

    companion object {
        private val TAG = "DefaultAssistantService"
    }
}
