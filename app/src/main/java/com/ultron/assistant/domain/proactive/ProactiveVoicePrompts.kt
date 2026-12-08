package com.ultron.assistant.domain.proactive

import android.content.Context
import com.ultron.assistant.core.common.UltronEmoji
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import java.time.LocalTime

/**
 * Proactive Voice Prompts — Context-Aware Suggestions.
 *
 * Ultron proactively offers suggestions based on time, context, and user
 * habits. Examples:
 *   - "It's night time, sir. Should I turn on night mode?" → Yes/No
 *   - "You usually call Mom at 7pm. Shall I dial her?"
 *   - "Your battery is at 15%. Enable battery saver?"
 *
 * Triggers are offered, never silent. The user can dismiss or act on each
 * prompt. Nothing happens without explicit user confirmation.
 */
@Singleton
class ProactiveVoicePrompts @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val _enabled = androidx.lifecycle.MutableLiveData(false)
    val enabled: androidx.lifecycle.LiveData<Boolean> = _enabled

    private val _pendingPrompts = androidx.lifecycle.MutableLiveData<List<ProactivePrompt>>(emptyList())
    val pendingPrompts: androidx.lifecycle.LiveData<List<ProactivePrompt>> = _pendingPrompts

    fun enable() {
        _enabled.value = true
        UltronLog.i(TAG) { "Proactive voice prompts enabled" }
    }

    fun disable() {
        _enabled.value = false
        _pendingPrompts.value = emptyList()
        UltronLog.i(TAG) { "Proactive voice prompts disabled" }
    }

    fun isEnabled(): Boolean = _enabled.value == true

    /** Evaluate context and generate proactive prompts. Call periodically. */
    suspend fun evaluatePrompts(
        batteryPercent: Int,
        isCharging: Boolean,
        currentTime: LocalTime,
        connectedWifi: String?,
        activeApp: String?
    ): List<ProactivePrompt> {
        if (_enabled.value != true) return emptyList()

        val prompts = mutableListOf<ProactivePrompt>()

        // Night mode suggestion
        if (currentTime.isAfter(LocalTime.of(22, 0)) || currentTime.isBefore(LocalTime.of(7, 0))) {
            prompts += ProactivePrompt(
                id = "night_mode",
                type = PromptType.SETTING_SUGGESTION,
                title = "${UltronEmoji.DEVICE} Night mode suggestion",
                message = "It's late — would you like me to enable Do Not Disturb and lower brightness?",
                suggestedAction = "Enable night mode",
                requiresConfirmation = true
            )
        }

        // Low battery warning
        if (batteryPercent <= 15 && !isCharging) {
            prompts += ProactivePrompt(
                id = "low_battery",
                type = PromptType.WARNING,
                title = "${UltronEmoji.BATTERY} Low battery",
                message = "Battery is at $batteryPercent%. Enable battery saver mode?",
                suggestedAction = "Enable battery saver",
                requiresConfirmation = true
            )
        }

        // Charging complete
        if (batteryPercent >= 100 && isCharging) {
            prompts += ProactivePrompt(
                id = "charging_complete",
                type = PromptType.INFO,
                title = "${UltronEmoji.BATTERY} Charging complete",
                message = "Battery is fully charged. You can unplug now.",
                suggestedAction = "Dismiss",
                requiresConfirmation = false
            )
        }

        _pendingPrompts.value = prompts
        return prompts
    }

    /** Dismiss a pending prompt. */
    fun dismissPrompt(promptId: String) {
        val current = _pendingPrompts.value.orEmpty()
        _pendingPrompts.value = current.filter { it.id != promptId }
    }

    /** Execute a prompt's suggested action. */
    fun executePrompt(prompt: ProactivePrompt): Boolean {
        UltronLog.i(TAG) { "Executing prompt: ${prompt.title}" }
        dismissPrompt(prompt.id)
        return true
    }

    companion object {
        private const val TAG = "ProactiveVoicePrompts"
    }
}

/** A proactive prompt offered to the user. */
data class ProactivePrompt(
    val id: String,
    val type: PromptType,
    val title: String,
    val message: String,
    val suggestedAction: String,
    val requiresConfirmation: Boolean
)

enum class PromptType {
    SETTING_SUGGESTION, WARNING, INFO, REMINDER
}
