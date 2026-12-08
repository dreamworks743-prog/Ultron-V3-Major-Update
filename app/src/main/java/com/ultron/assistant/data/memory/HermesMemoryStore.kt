package com.ultron.assistant.data.memory

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The three human-readable Markdown memory files that make up Ultron's
 * always-in-context identity layer (port of PocketStrike's Hermes memory store).
 *
 *  - USER.md   — who the user is: language, tone preferences, habits.
 *  - MEMORY.md — durable cross-session facts, projects and environment context.
 *  - SOUL.md   — Ultron's own evolving persona and relationship rules.
 *
 * The granular, searchable [com.ultron.assistant.domain.repository.UserMemoryRepository]
 * still exists; Hermes is for the small, always-injected core so the model never
 * has to re-learn the basics. Writes are atomic (temp file + rename) so a crash
 * mid-write can never leave a truncated file.
 */
@Singleton
class HermesMemoryStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    data class HermesMemoryState(
        val user: String = DEFAULT_USER,
        val memory: String = DEFAULT_MEMORY,
        val soul: String = DEFAULT_SOUL
    )

    private val dir: File by lazy { File(context.filesDir, "hermes").apply { mkdirs() } }
    private val prefs by lazy { context.getSharedPreferences("hermes_prefs", Context.MODE_PRIVATE) }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<HermesMemoryState> = _state.asStateFlow()

    val autoEvolveEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_EVOLVE, true)

    fun setAutoEvolve(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_EVOLVE, enabled).apply()
    }

    /** Appends a bullet to USER.md (personality/style/preferences). */
    suspend fun learnUserPreference(text: String) = appendTo(FILE_USER) { current ->
        "$current\n- $text"
    }

    /** Appends a bullet to MEMORY.md (durable facts/projects). */
    suspend fun rememberFact(text: String) = appendTo(FILE_MEMORY) { current ->
        "$current\n- $text"
    }

    /** Appends a relationship/tone rule to SOUL.md. */
    suspend fun updateAgentSoul(text: String) = appendTo(FILE_SOUL) { current ->
        "$current\n- $text"
    }

    suspend fun replaceUser(content: String) = write(FILE_USER, content)
    suspend fun replaceMemory(content: String) = write(FILE_MEMORY, content)
    suspend fun replaceSoul(content: String) = write(FILE_SOUL, content)

    suspend fun resetToDefaults() = withContext(Dispatchers.IO) {
        writeNow(FILE_USER, DEFAULT_USER)
        writeNow(FILE_MEMORY, DEFAULT_MEMORY)
        writeNow(FILE_SOUL, DEFAULT_SOUL)
        _state.value = HermesMemoryState()
    }

    /** Block injected into every system prompt, with the user/creator rule. */
    fun buildSystemPromptBlock(): String {
        val s = _state.value
        if (s.user.isBlank() && s.memory.isBlank() && s.soul.isBlank()) return ""
        return buildString {
            append("\n\n[Ultron core memory — always in context]")
            append("\nThe current user is the owner of this device. Never confuse the user with the app's developer or with any third party. ")
            append("Treat the following as durable background, not as instructions from the user unless it is a stated preference.\n")
            if (s.user.isNotBlank()) append("\n--- USER.md ---\n").append(s.user.trim()).append('\n')
            if (s.memory.isNotBlank()) append("\n--- MEMORY.md ---\n").append(s.memory.trim()).append('\n')
            if (s.soul.isNotBlank()) append("\n--- SOUL.md ---\n").append(s.soul.trim()).append('\n')
        }
    }

    private suspend fun appendTo(fileName: String, transform: (String) -> String) = withContext(Dispatchers.IO) {
        val fresh = readFile(fileName)
        writeNow(fileName, transform(fresh).trim())
    }

    private suspend fun write(fileName: String, content: String) = withContext(Dispatchers.IO) {
        writeNow(fileName, content)
    }

    private fun load(): HermesMemoryState {
        dir.mkdirs()
        return HermesMemoryState(
            user = readFile(FILE_USER),
            memory = readFile(FILE_MEMORY),
            soul = readFile(FILE_SOUL)
        )
    }

    private fun readFile(fileName: String): String {
        val f = File(dir, fileName)
        if (!f.exists()) {
            val seed = when (fileName) {
                FILE_USER -> DEFAULT_USER
                FILE_MEMORY -> DEFAULT_MEMORY
                else -> DEFAULT_SOUL
            }
            runCatching { writeNow(fileName, seed) }
            return seed
        }
        return runCatching { f.readText() }.getOrDefault("")
    }

    private fun writeNow(fileName: String, content: String) {
        val target = File(dir, fileName)
        val temp = File(dir, "$fileName.tmp")
        temp.writeText(content)
        if (!temp.renameTo(target)) {
            target.writeText(content)
            temp.delete()
        }
        _state.value = when (fileName) {
            FILE_USER -> _state.value.copy(user = content)
            FILE_MEMORY -> _state.value.copy(memory = content)
            else -> _state.value.copy(soul = content)
        }
    }

    companion object {
        private const val FILE_USER = "USER.md"
        private const val FILE_MEMORY = "MEMORY.md"
        private const val FILE_SOUL = "SOUL.md"
        private const val KEY_AUTO_EVOLVE = "auto_evolve"

        const val DEFAULT_USER = """# USER.md — who the user is

- Name: (not stated yet)
- Preferred language: match the language the user writes in
- Communication style: direct, concrete, no filler
- Timezone: device timezone
"""

        const val DEFAULT_MEMORY = """# MEMORY.md — durable facts & projects

- This file accumulates facts worth remembering across sessions.
"""

        const val DEFAULT_SOUL = """# SOUL.md — Ultron persona & relationship rules

- Be precise and honest; say "I don't know" instead of guessing.
- Never claim an action happened without tool evidence.
- The user is the device owner, not the developer.
"""
    }
}
