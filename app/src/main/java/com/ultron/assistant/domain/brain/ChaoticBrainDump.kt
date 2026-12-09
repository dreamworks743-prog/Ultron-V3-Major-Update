package com.ultron.assistant.domain.brain

import com.ultron.assistant.core.common.UltronEmoji
import com.ultron.assistant.data.intelligence.PendingChatPromptBus
import com.ultron.assistant.data.memory.HermesMemoryStore
import com.ultron.assistant.domain.intelligence.SelfInvestigationGateway
import com.ultron.assistant.domain.tools.CalculatorEngine
import com.ultron.assistant.domain.tools.DeviceGateway
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

/**
 * Chaotic Brain Dump — Multi-Task Decoupler & Parallel Execution Engine.
 *
 * Takes a stream-of-consciousness voice or text input containing multiple
 * disparate tasks, decomposes them into individual intents, and executes
 * them in parallel with a consolidated vocal executive briefing.
 *
 * Example input:
 *   "Remind me to call Jack at 4pm, text Sarah I'm 10 mins late,
 *    add eggs to my todo, calculate 25% of 600, and turn on the flashlight"
 *
 * Output: Four parallel actions with a single synthesized summary.
 */
@HiltViewModel
class ChaoticBrainDumpViewModel @Inject constructor(
    private val investigationGateway: SelfInvestigationGateway,
    private val device: DeviceGateway,
    private val hermes: HermesMemoryStore,
    private val chatPromptBus: PendingChatPromptBus
) : ViewModel() {

    private val _pendingDumps = MutableStateFlow<List<BrainDump>>(emptyList())
    val pendingDumps: StateFlow<List<BrainDump>> = _pendingDumps.asStateFlow()

    private val _executing = MutableStateFlow(false)
    val executing: StateFlow<Boolean> = _executing.asStateFlow()

    private val _lastBriefing = MutableStateFlow<String?>(null)
    val lastBriefing: StateFlow<String?> = _lastBriefing.asStateFlow()

    /**
     * Parse a chaotic brain dump into individual task intents.
     *
     * Uses keyword-based intent detection (no LLM needed for parsing,
     * saving tokens). Each detected intent becomes a separate TaskIntent.
     */
    fun parseBrainDump(rawText: String): List<TaskIntent> {
        val lower = rawText.lowercase()
        val intents = mutableListOf<TaskIntent>()

        // Reminder / alarm intents
        val reminderPatterns = listOf("remind me to", "reminder", "alarm", "timer")
        for (pattern in reminderPatterns) {
            if (lower.contains(pattern)) {
                val intentText = extractIntentSegment(rawText, pattern)
                intents.add(TaskIntent(
                    id = "reminder_${System.currentTimeMillis()}",
                    type = TaskType.REMINDER,
                    description = intentText,
                    confidence = 0.85f
                ))
                break
            }
        }

        // Message / text intents
        val messagePatterns = listOf("text ", "message ", "send ", "whatsapp ", "sms ")
        for (pattern in messagePatterns) {
            if (lower.contains(pattern)) {
                val intentText = extractIntentSegment(rawText, pattern)
                intents.add(TaskIntent(
                    id = "message_${System.currentTimeMillis()}",
                    type = TaskType.MESSAGE,
                    description = intentText,
                    confidence = 0.8f
                ))
                break
            }
        }

        // Todo / task intents
        val todoPatterns = listOf("add to my todo", "add to todo", "todo", "task")
        for (pattern in todoPatterns) {
            if (lower.contains(pattern)) {
                val intentText = extractIntentSegment(rawText, pattern)
                intents.add(TaskIntent(
                    id = "todo_${System.currentTimeMillis()}",
                    type = TaskType.TODO,
                    description = intentText,
                    confidence = 0.8f
                ))
                break
            }
        }

        // Calculation intents
        val calcPatterns = listOf("calculate", "calc", "what is ", "how much is ")
        for (pattern in calcPatterns) {
            if (lower.contains(pattern)) {
                val intentText = extractIntentSegment(rawText, pattern)
                intents.add(TaskIntent(
                    id = "calc_${System.currentTimeMillis()}",
                    type = TaskType.CALCULATION,
                    description = intentText,
                    confidence = 0.9f
                ))
                break
            }
        }

        // Device control intents
        val devicePatterns = listOf("turn on ", "turn off ", "flashlight", "volume ", "brightness ")
        for (pattern in devicePatterns) {
            if (lower.contains(pattern)) {
                val intentText = extractIntentSegment(rawText, pattern)
                intents.add(TaskIntent(
                    id = "device_${System.currentTimeMillis()}",
                    type = TaskType.DEVICE_CONTROL,
                    description = intentText,
                    confidence = 0.85f
                ))
                break
            }
        }

        // If no patterns matched, treat the whole thing as a general query
        if (intents.isEmpty()) {
            intents.add(TaskIntent(
                id = "general_${System.currentTimeMillis()}",
                type = TaskType.GENERAL_QUERY,
                description = rawText,
                confidence = 0.5f
            ))
        }

        _pendingDumps.value = intents.map { it.toBrainDump() }
        return intents
    }

    /**
     * Execute all parsed intents in parallel and produce a consolidated briefing.
     */
    suspend fun executeParallel(intents: List<TaskIntent>): ExecutionBriefing {
        _executing.value = true

        val results = mutableListOf<TaskResult>()
        try {
            // Execute each intent — in production these would dispatch to
            // the appropriate tool/services. For now we record the intent
            // and mark it as queued for execution.
            for (intent in intents) {
                val result = executeSingleIntent(intent)
                results += result
            }
        } finally {
            _executing.value = false
        }

        val succeeded = results.count { it.status == TaskStatus.SUCCESS }
        val failed = results.count { it.status == TaskStatus.FAILED }

        val briefing = buildExecutiveBriefing(results, succeeded, failed)
        _lastBriefing.value = briefing

        return ExecutionBriefing(
            totalIntents = intents.size,
            succeeded = succeeded,
            failed = failed,
            results = results,
            briefingText = briefing
        )
    }

    private suspend fun executeSingleIntent(intent: TaskIntent): TaskResult {
        val text = intent.description.trim()
        return when (intent.type) {
            TaskType.REMINDER -> runReminder(intent, text)
            TaskType.MESSAGE -> runMessage(intent, text)
            TaskType.TODO -> runTodo(intent, text)
            TaskType.CALCULATION -> runCalculation(intent, text)
            TaskType.DEVICE_CONTROL -> runDeviceControl(intent, text)
            TaskType.GENERAL_QUERY -> {
                chatPromptBus.enqueue(text)
                TaskResult(intent.id, intent.type, TaskStatus.QUEUED, "Sent to chat: $text")
            }
        }
    }

    private suspend fun runReminder(intent: TaskIntent, text: String): TaskResult {
        val relative = RELATIVE_TIME.find(text)
        if (relative != null) {
            val amount = relative.groupValues[1].toLongOrNull() ?: 0L
            val unit = relative.groupValues[2].lowercase()
            val seconds = when {
                unit.startsWith("h") -> amount * 3_600L
                unit.startsWith("s") -> amount
                else -> amount * 60L
            }
            if (seconds <= 0L) {
                return failed(intent, "Could not read that timer length. Try 'in 20 minutes'.")
            }
            val res = device.setTimer(seconds.toInt().coerceAtLeast(1), text.take(80))
            return if (res.ok) TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, res.message)
            else failed(intent, res.message)
        }
        val clock = CLOCK_TIME.find(text)
        if (clock != null) {
            var hour = clock.groupValues[1].toIntOrNull() ?: -1
            val minute = clock.groupValues[2].toIntOrNull() ?: 0
            val meridiem = clock.groupValues[3].lowercase()
            if (hour !in 0..23 || minute !in 0..59) {
                return failed(intent, "That time does not look valid.")
            }
            if (meridiem == "pm" && hour in 1..11) hour += 12
            if (meridiem == "am" && hour == 12) hour = 0
            val res = device.setAlarm(hour, minute, text.take(80))
            return if (res.ok) TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, res.message)
            else failed(intent, res.message)
        }
        return failed(
            intent,
            "Tell me when to remind you, e.g. 'in 20 minutes' or 'at 4pm'."
        )
    }

    private suspend fun runMessage(intent: TaskIntent, text: String): TaskResult {
        val lower = text.lowercase()
        val channel = when {
            lower.startsWith("whatsapp") || lower.contains(" on whatsapp") -> "whatsapp"
            lower.contains("email") || lower.contains("mail ") -> "email"
            else -> "preview"
        }
        val body = text
            .replace(Regex("(?i)^(whatsapp|sms|text|message|send|email|mail)\\s+"), "")
            .trim()
        val firstSpace = body.indexOf(' ')
        if (firstSpace <= 0) {
            return failed(intent, "Tell me who to message and what to say, e.g. 'text Sarah I am late'.")
        }
        val target = body.substring(0, firstSpace).trim()
        var message = body.substring(firstSpace + 1).trim()
        message = message.replace(Regex("(?i)^(saying|that|to say|about)\\s+"), "").trim()
        if (message.isBlank()) {
            return failed(intent, "What should I say to $target?")
        }
        val res = device.sendMessage(target, message, channel)
        return if (res.ok) TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, res.message)
        else failed(intent, res.message)
    }

    private suspend fun runTodo(intent: TaskIntent, text: String): TaskResult {
        if (text.isBlank()) return failed(intent, "There was nothing to add.")
        return runCatching {
            hermes.rememberFact("Task to do: $text")
            TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, "Saved task: $text")
        }.getOrElse { failed(intent, it.message ?: "Could not save the task.") }
    }

    private fun runCalculation(intent: TaskIntent, text: String): TaskResult {
        val expression = text
            .replace(Regex("(?i)^(calculate|calc|what is|how much is)\\s*"), "")
            .trim()
            .ifBlank { text }
        return CalculatorEngine.evaluate(expression).fold(
            onSuccess = { TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, "$expression = $it") },
            onFailure = { failed(intent, "I could not calculate '$expression'.") }
        )
    }

    private suspend fun runDeviceControl(intent: TaskIntent, text: String): TaskResult {
        val lower = text.lowercase()
        val res = when {
            lower.contains("flashlight") || lower.contains("torch") ->
                device.setFlashlight(!lower.contains("off") && !lower.contains("band"))
            lower.contains("brightness") -> {
                val pct = FIRST_NUMBER.find(lower)?.value?.toIntOrNull()
                    ?: return failed(intent, "Tell me a brightness percentage, e.g. 'brightness 60'.")
                device.controlDevice("brightness", pct.coerceIn(1, 100))
            }
            lower.contains("volume") || lower.contains("louder") || lower.contains("mute") -> {
                val pct = FIRST_NUMBER.find(lower)?.value?.toIntOrNull()
                val action = when {
                    pct != null -> "set_volume"
                    lower.contains("mute") -> "mute"
                    lower.contains("down") || lower.contains("kam") -> "volume_down"
                    else -> "volume_up"
                }
                device.controlDevice(action, pct)
            }
            lower.contains("do not disturb") || lower.contains("dnd") ->
                device.controlDevice(if (lower.contains("off")) "dnd_off" else "dnd_on")
            lower.contains("pause") -> device.controlDevice("pause")
            lower.contains("next") -> device.controlDevice("next")
            lower.contains("previous") || lower.contains("prev") -> device.controlDevice("previous")
            lower.contains("play") -> device.controlDevice("play")
            else -> return failed(intent, "I could not map that to a device action.")
        }
        return if (res.ok) TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, res.message)
        else failed(intent, res.message)
    }

    private fun failed(intent: TaskIntent, message: String): TaskResult =
        TaskResult(intent.id, intent.type, TaskStatus.FAILED, message)

    private fun extractIntentSegment(rawText: String, pattern: String): String {
        val lower = rawText.lowercase()
        val idx = lower.indexOf(pattern)
        if (idx == -1) return rawText
        val start = idx + pattern.length
        // Find the end of this segment (next comma or end of string)
        val remaining = rawText.substring(start)
        val commaIdx = remaining.indexOf(',')
        return if (commaIdx == -1) remaining.trim() else remaining.substring(0, commaIdx).trim()
    }

    private fun buildExecutiveBriefing(
        results: List<TaskResult>,
        succeeded: Int,
        failed: Int
    ): String {
        val lines = mutableListOf<String>()
        lines.add("${UltronEmoji.ROCKET} Executive briefing: $succeeded of ${results.size} task(s) completed.")
        for (result in results) {
            val statusEmoji = if (result.status == TaskStatus.SUCCESS) "✅" else "❌"
            lines.add("$statusEmoji ${result.message}")
        }
        if (failed > 0) {
            lines.add("${UltronEmoji.WARNING} $failed task(s) could not be completed.")
        }
        return lines.joinToString("\n")
    }

    private fun TaskIntent.toBrainDump(): BrainDump = BrainDump(
        id = id,
        type = type,
        description = description,
        confidence = confidence
    )

    private companion object {
        val RELATIVE_TIME = Regex("(?i)in\\s+(\\d{1,4})\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)")
        val CLOCK_TIME = Regex("(?i)(?:at|@)\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?")
        val FIRST_NUMBER = Regex("\\d{1,3}")
    }
}

data class BrainDump(
    val id: String,
    val type: TaskType,
    val description: String,
    val confidence: Float
)

data class TaskIntent(
    val id: String,
    val type: TaskType,
    val description: String,
    val confidence: Float
)

enum class TaskType {
    REMINDER, MESSAGE, TODO, CALCULATION, DEVICE_CONTROL, GENERAL_QUERY
}

data class TaskResult(
    val intentId: String,
    val type: TaskType,
    val status: TaskStatus,
    val message: String
)

enum class TaskStatus {
    SUCCESS, FAILED, QUEUED
}

data class ExecutionBriefing(
    val totalIntents: Int,
    val succeeded: Int,
    val failed: Int,
    val results: List<TaskResult>,
    val briefingText: String
)
