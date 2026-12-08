package com.ultron.assistant.domain.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Default digital assistant registration (long-press home / gesture).
 *
 * Ultron registers as a candidate default assistant. The user chooses it in
 * system settings — Ultron never sets itself silently.
 */
@Singleton
class DefaultAssistant @Inject constructor(
    @ApplicationContext private val context: Context
) {

    val isDefault: Boolean
        get() {
            val current = Settings.Secure.getString(
                context.contentResolver,
                "voice_interaction_service"
            )
            return current == componentName.flattenToString()
        }

    val componentName: ComponentName =
        ComponentName(context, DefaultAssistantService::class.java)

    fun promptUserToSetDefault(): Boolean {
        val intent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    companion object {
        private val TAG = "DefaultAssistant"
    }
}
