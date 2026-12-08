package com.ultron.assistant.domain.mode

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.repository.UserMemoryRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Voice-built modes & routines.
 *
 * The user creates a mode by voice: "Create a rest mode: Do Not Disturb,
 * lowest brightness, 20% volume." Ultron works out the steps, reads them
 * back, and the user confirms. Runs with no model — deterministic steps only.
 *
 * Triggers (offered, never silent): time schedule, NFC tag, car Bluetooth,
 * charger connected, home Wi-Fi. Ultron can suggest ("you start rest mode at
 * 11 pm most nights — make it automatic?") but never enables silently.
 *
 * Undo: "turn off rest mode" restores previous state. If a step fails,
 * Ultron says which step and offers continue/cancel.
 */
@Singleton
class ModeRouter @Inject constructor(
    private val memories: UserMemoryRepository,
    private val clock: UltronClock
) {

    private val _activeModes = androidx.lifecycle.MutableLiveData<Set<String>>(emptySet())
    val activeModes: androidx.lifecycle.LiveData<Set<String>> = _activeModes

    suspend fun listModes(): List<Mode> {
        return memories.listAll(100)
            .filter { it.category == "mode" }
            .map { m ->
                Mode(
                    id = m.key,
                    name = m.content.take(60),
                    steps = parseSteps(m.content),
                    trigger = m.content.substringAfter("trigger:").takeIf { it.isNotEmpty() },
                    enabled = m.importance >= 4
                )
            }
    }

    suspend fun createMode(name: String, steps: String, trigger: String?): Mode {
        val id = "mode_${clock.nowMillis()}"
        val saved = memories.remember(
            content = name + " | $steps | trigger:$trigger",
            category = "mode",
            importance = 4,
            provenance = "user",
            key = id
        )
        return Mode(id = saved.id ?: id, name = name, steps = parseSteps(steps), trigger = trigger, enabled = true)
    }

    suspend fun toggleMode(modeId: String): Boolean {
        val modes = listModes()
        val target = modes.firstOrNull { it.id == modeId } ?: return false
        val nextEnabled = !target.enabled

        // Persist the toggle.
        val all = memories.listAll(100)
        for (m in all) {
            if (m.key == modeId || m.id == modeId) {
                memories.remember(
                    content = m.content,
                    category = m.category,
                    importance = if (nextEnabled) 4 else 1,
                    provenance = m.provenance,
                    key = m.key,
                    scope = m.scope
                )
                break
            }
        }

        _activeModes.value = if (nextEnabled) {
            _activeModes.value.orEmpty() + modeId
        } else {
            _activeModes.value.orEmpty() - modeId
        }
        return nextEnabled
    }

    private fun parseSteps(raw: String): List<ModeStep> {
        return raw.split("|").drop(1).mapNotNull { part ->
            val trimmed = part.trim()
            if (trimmed.startsWith("trigger:")) return@mapNotNull null
            val kv = trimmed.split("=", limit = 2)
            if (kv.size == 2) {
                ModeStep(action = kv[0].trim(), value = kv[1].trim())
            } else {
                ModeStep(action = trimmed, value = "")
            }
        }
    }

    fun activeModeNames(): Set<String> = _activeModes.value.orEmpty()
}

data class Mode(
    val id: String,
    val name: String,
    val steps: List<ModeStep>,
    val trigger: String?,
    val enabled: Boolean
)

data class ModeStep(
    val action: String,
    val value: String
)
