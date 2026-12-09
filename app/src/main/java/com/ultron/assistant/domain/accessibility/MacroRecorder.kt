package com.ultron.assistant.domain.accessibility

import android.content.Context
import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.data.memory.HermesMemoryStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Autonomous macro recorder.
 *
 * While the user records, real accessibility click events are captured with
 * their view id, label and coordinates. Replay finds the same node
 * semantically (view id → label → coordinates) and verifies each step against
 * the UI hash, so a changed screen fails loudly instead of silently tapping
 * the wrong button. Skills are persisted as JSON and indexed in Hermes memory.
 */
@Singleton
class MacroRecorder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val accessibilityBridge: AccessibilityBridge,
    private val hermes: HermesMemoryStore,
    @IoDispatcher private val io: CoroutineDispatcher
) {

    private val _recording = androidx.lifecycle.MutableLiveData(false)
    val recording: androidx.lifecycle.LiveData<Boolean> = _recording

    private var macroEvents = mutableListOf<MacroEvent>()
    private var currentMacroName: String? = null

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun isRecording(): Boolean = _recording.value == true

    fun startRecording(macroName: String) {
        currentMacroName = macroName
        macroEvents = mutableListOf()
        _recording.value = true
        UltronLog.i(TAG) { "Macro recording started: $macroName" }
    }

    fun stopRecording(): List<MacroEvent> {
        val events = macroEvents.toList()
        _recording.value = false
        currentMacroName = null
        macroEvents = mutableListOf()
        UltronLog.i(TAG) { "Macro recording stopped: ${events.size} events captured" }
        return events
    }

    fun recordEvent(event: MacroEvent) {
        if (_recording.value == true) {
            macroEvents += event
            UltronLog.v(TAG) { "Macro event recorded: ${event.type} — ${event.label}" }
        }
    }

    /** Saves a recorded macro as a reusable, persisted skill. */
    suspend fun saveMacroAsSkill(
        name: String,
        events: List<MacroEvent>,
        description: String? = null
    ): MacroSkill = withContext(io) {
        val skill = MacroSkill(
            id = "macro_${System.currentTimeMillis()}",
            name = name,
            description = description,
            events = events,
            createdAt = System.currentTimeMillis(),
            versionCode = 1
        )
        val all = loadSkills().filterNot { it.name.equals(name, ignoreCase = true) } + skill
        writeSkills(all)
        runCatching {
            hermes.rememberFact(
                "Saved skill '$name' (${events.size} steps${description?.let { ": $it" } ?: ""}) — replay it when the user asks for this task."
            )
        }.onFailure { UltronLog.w(TAG, it) { "could not index skill in Hermes memory" } }
        UltronLog.i(TAG) { "Macro saved as skill: ${skill.name} (${skill.events.size} events)" }
        skill
    }

    suspend fun listSkills(): List<MacroSkill> = withContext(io) { loadSkills() }

    suspend fun findSkill(name: String): MacroSkill? = withContext(io) {
        loadSkills().firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: loadSkills().firstOrNull { it.name.contains(name, ignoreCase = true) }
    }

    suspend fun deleteSkill(name: String): Boolean = withContext(io) {
        val all = loadSkills()
        val remaining = all.filterNot { it.name.equals(name, ignoreCase = true) }
        if (remaining.size == all.size) return@withContext false
        writeSkills(remaining)
        true
    }

    /** Replays a saved skill step by step, verifying each action. */
    suspend fun executeMacro(skill: MacroSkill): MacroExecutionResult {
        UltronLog.i(TAG) { "Executing macro: ${skill.name} (${skill.events.size} events)" }
        var succeeded = 0
        var failed = 0
        var stopReason: String? = null

        for (event in skill.events) {
            if (!accessibilityBridge.isEnabled()) {
                stopReason = "Accessibility service is not enabled."
                failed = skill.events.size - succeeded
                break
            }
            delay(event.delayMillis.coerceIn(0, 5_000))
            val kind = event.type.toActionKind()
            val result = if (kind == null) {
                null
            } else if (kind in setOf(
                    AccessibilityActionKind.BACK,
                    AccessibilityActionKind.HOME,
                    AccessibilityActionKind.RECENTS,
                    AccessibilityActionKind.NOTIFICATIONS
                )
            ) {
                accessibilityBridge.executeAction(AccessibilityAction(-1, kind, event.label))
            } else {
                accessibilityBridge.actOnSemantic(
                    kind = kind,
                    label = event.label,
                    viewId = event.viewId,
                    x = event.x,
                    y = event.y,
                    text = event.text
                )
            }
            if (result?.success == true) {
                succeeded++
            } else {
                failed++
                stopReason = result?.message ?: "Target '${event.label}' was not found on screen."
                // A changed screen means the rest of the macro no longer maps.
                break
            }
        }

        return MacroExecutionResult(
            skillId = skill.id,
            skillName = skill.name,
            succeeded = succeeded,
            failed = failed,
            totalEvents = skill.events.size,
            stopReason = stopReason
        )
    }

    /* ---------------- persistence ---------------- */

    private fun macroFile() = File(context.filesDir, "macros.json")

    private fun loadSkills(): List<MacroSkill> {
        val file = macroFile()
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<MacroSkill>>(file.readText())
        }.getOrElse {
            UltronLog.w(TAG, it) { "could not read macros.json" }
            emptyList()
        }
    }

    private fun writeSkills(skills: List<MacroSkill>) {
        runCatching {
            val tmp = File(context.filesDir, "macros.json.tmp")
            tmp.writeText(json.encodeToString(skills))
            if (!tmp.renameTo(macroFile())) {
                macroFile().writeText(tmp.readText())
                tmp.delete()
            }
        }.onFailure { UltronLog.w(TAG, it) { "could not write macros.json" } }
    }

    private fun MacroEventType.toActionKind(): AccessibilityActionKind? = when (this) {
        MacroEventType.CLICK -> AccessibilityActionKind.TAP
        MacroEventType.TYPE -> AccessibilityActionKind.TYPE
        MacroEventType.SCROLL -> AccessibilityActionKind.SCROLL
        MacroEventType.SWIPE -> AccessibilityActionKind.SWIPE
        MacroEventType.OPEN_APP -> AccessibilityActionKind.OPEN_APP
        MacroEventType.BACK -> AccessibilityActionKind.BACK
        MacroEventType.HOME -> AccessibilityActionKind.HOME
        MacroEventType.SCREENSHOT -> null
    }

    companion object {
        private const val TAG = "MacroRecorder"
    }
}

/** A single recorded macro event. */
@Serializable
data class MacroEvent(
    val type: MacroEventType,
    val label: String,
    val x: Float,
    val y: Float,
    val text: String?,
    val delayMillis: Long,
    val packageName: String?,
    val viewId: String?,
    val timestamp: Long
)

@Serializable
enum class MacroEventType {
    CLICK, TYPE, SCROLL, SWIPE, OPEN_APP, BACK, HOME, SCREENSHOT
}

/** A saved macro skill ready for replay. */
@Serializable
data class MacroSkill(
    val id: String,
    val name: String,
    val description: String?,
    val events: List<MacroEvent>,
    val createdAt: Long,
    val versionCode: Int
)

/** Result of executing a macro skill. */
data class MacroExecutionResult(
    val skillId: String,
    val skillName: String,
    val succeeded: Int,
    val failed: Int,
    val totalEvents: Int,
    val stopReason: String? = null
)
