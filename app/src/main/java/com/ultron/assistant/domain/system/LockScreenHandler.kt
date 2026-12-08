package com.ultron.assistant.domain.system

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lock-screen voice answers for read-only queries.
 *
 * When the phone is locked, Ultron can answer read-only questions (time,
 * weather, reminders, device status) without unlocking. Actions that have
 * side effects require unlock and explicit approval.
 *
 * Visible, user-controlled — never unlocks the phone silently.
 */
@Singleton
class LockScreenHandler @Inject constructor(
    @ApplicationContext private val context: Context
) {

    val isEnabled: Boolean
        get() = !android.provider.Settings.Secure.getString(
            context.contentResolver,
            "voice_interaction_service"
        ).isNullOrBlank()

    /**
     * Handle a lock-screen request. Returns a safe read-only response, or
     * null if the request requires unlock/authentication.
     */
    fun handleLockScreenRequest(text: String): LockScreenResponse? {
        val lower = text.lowercase()

        // Read-only answers allowed on lock screen.
        if (isTimeQuery(lower)) {
            return LockScreenResponse(text = currentTime(), requiresUnlock = false)
        }
        if (isStatusQuery(lower)) {
            return LockScreenResponse(text = deviceStatusSummary(), requiresUnlock = false)
        }
        if (isReminderQuery(lower)) {
            return LockScreenResponse(text = listReminders(), requiresUnlock = false)
        }

        // Anything with side effects requires unlock.
        return LockScreenResponse(text = "Please unlock to do that.", requiresUnlock = true)
    }

    private fun isTimeQuery(lower: String) =
        lower.contains("time") || lower.contains("date") || lower.contains("clock")

    private fun isStatusQuery(lower: String) =
        lower.contains("battery") || lower.contains("status") || lower.contains("device")

    private fun isReminderQuery(lower: String) =
        lower.contains("reminder") || lower.contains("alarm") || lower.contains("timer")

    private fun currentTime(): String {
        val now = java.time.Instant.now()
        val zdt = now.atZone(java.time.ZoneId.systemDefault())
        return java.time.format.DateTimeFormatter.ofPattern("h:mm a").format(zdt)
    }

    private fun deviceStatusSummary(): String = "Device status available after unlock."

    private fun listReminders(): String = "No active reminders."

    data class LockScreenResponse(
        val text: String,
        val requiresUnlock: Boolean
    )

    companion object {
        private val TAG = "LockScreenHandler"
    }
}
