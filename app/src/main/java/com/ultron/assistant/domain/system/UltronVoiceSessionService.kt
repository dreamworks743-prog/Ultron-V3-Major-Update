package com.ultron.assistant.domain.system

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import com.ultron.assistant.MainActivity
import com.ultron.assistant.core.common.UltronLog

/**
 * Session surface for the system assistant gesture.
 *
 * There is no second chat UI: the session opens the ordinary Ultron chat with
 * the microphone ready, so the assistant gesture and the app share one brain,
 * one history and one permission model.
 */
class UltronVoiceSession(context: Context) : VoiceInteractionSession(context) {

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        runCatching {
            startVoiceActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(EXTRA_FROM_ASSISTANT, true)
            )
        }.onFailure { UltronLog.w(TAG, it) { "could not start Ultron from the assistant session" } }
        hide()
    }

    companion object {
        private const val TAG = "UltronVoiceSession"
        const val EXTRA_FROM_ASSISTANT = "from_assistant"
    }
}

class UltronVoiceSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = UltronVoiceSession(this)
}
