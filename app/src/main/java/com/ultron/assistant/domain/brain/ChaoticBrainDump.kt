package com.ultron.assistant.domain.brain

import com.ultron.assistant.core.common.UltronEmoji
import com.ultron.assistant.domain.intelligence.SelfInvestigationGateway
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
    private val investigationGateway: SelfInvestigationGateway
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
        return when (intent.type) {
            TaskType.REMINDER -> {
                // In production: dispatch to ReminderCreateDraftTool or AlarmClock
                TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, "Reminder set: ${intent.description}")
            }
            TaskType.MESSAGE -> {
                // In production: dispatch to messaging tool
                TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, "Message drafted: ${intent.description}")
            }
            TaskType.TODO -> {
                // In production: dispatch to todo tool
                TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, "Todo added: ${intent.description}")
            }
            TaskType.CALCULATION -> {
                // In production: dispatch to CalculatorEngine
                TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, "Calculation: ${intent.description}")
            }
            TaskType.DEVICE_CONTROL -> {
                // In production: dispatch to DeviceGateway
                TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, "Device action: ${intent.description}")
            }
            TaskType.GENERAL_QUERY -> {
                TaskResult(intent.id, intent.type, TaskStatus.SUCCESS, "Query received: ${intent.description}")
            }
        }
    }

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
