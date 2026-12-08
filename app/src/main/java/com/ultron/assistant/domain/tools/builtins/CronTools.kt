package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.data.cron.CronSchedule
import com.ultron.assistant.data.cron.CronScheduler
import com.ultron.assistant.data.cron.CronTaskStore
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolError
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

private fun cronSchema(required: List<String>, vararg props: Pair<String, String>): JsonObject =
    buildJsonObject {
        put("type", "object")
        put("additionalProperties", false)
        putJsonObject("properties") {
            props.forEach { (name, type) -> putJsonObject(name) { put("type", type) } }
        }
        put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
    }

private fun cronStr(call: ToolCall, key: String): String =
    (call.input[key] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

class CreateCronTaskTool @Inject constructor(
    private val store: CronTaskStore,
    private val scheduler: CronScheduler,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "cron.create_task",
        version = "1.0.0",
        title = "Schedule a task",
        description = "Schedules a prompt to run later or repeatedly. schedule is every_30m, hourly, daily, or minutes:<n> (15-10080).",
        risk = RiskLevel.EXTERNAL,
        inputSchema = cronSchema(
            listOf("title", "prompt", "schedule"),
            "title" to "string",
            "prompt" to "string",
            "type" to "string",
            "schedule" to "string",
            "relay_to_telegram" to "boolean"
        ),
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 20,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val title = cronStr(call, "title")
        val prompt = cronStr(call, "prompt")
        val schedule = cronStr(call, "schedule")
        if (prompt.isBlank()) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("cron.empty_prompt", "prompt is required", "execute"),
                startedAt = started,
                finishedAt = started
            )
        }
        val type = cronStr(call, "type").ifBlank { CronTaskStore.RECURRING }
        val relay = (call.input["relay_to_telegram"] as? JsonPrimitive)?.booleanOrNull ?: false
        val now = clock.nowMillis()
        val nextRunAt = if (type == CronTaskStore.ONE_SHOT) now else now + CronSchedule.intervalMillis(schedule)
        val task = store.create(
            title = title.ifBlank { prompt.take(48) },
            prompt = prompt,
            type = type,
            schedule = schedule.ifBlank { CronTaskStore.DAILY },
            nextRunAt = nextRunAt,
            relayToTelegram = relay
        )
        if (!context.dryRun) scheduler.schedule(task)
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("id", task.id)
                put("title", task.title)
                put("type", task.type)
                put("schedule", task.schedule)
                put("next_run_at", task.nextRunAt)
                put("relay_to_telegram", task.relayToTelegram)
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}

class ListCronTasksTool @Inject constructor(
    private val store: CronTaskStore,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "cron.list_tasks",
        version = "1.0.0",
        title = "List scheduled tasks",
        description = "Lists every scheduled task with its schedule, active state and last run time.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = cronSchema(emptyList()),
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val tasks = store.tasks.value.map { task ->
            buildJsonObject {
                put("id", task.id)
                put("title", task.title)
                put("type", task.type)
                put("schedule", task.schedule)
                put("active", task.isActive)
                put("next_run_at", task.nextRunAt)
                put("last_run_at", task.lastRunAt)
                put("relay_to_telegram", task.relayToTelegram)
            }
        }
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject { put("tasks", JsonArray(tasks)) },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}

class DeleteCronTaskTool @Inject constructor(
    private val store: CronTaskStore,
    private val scheduler: CronScheduler,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "cron.delete_task",
        version = "1.0.0",
        title = "Delete a scheduled task",
        description = "Deletes a scheduled task by id and cancels its queued work. Irreversible.",
        risk = RiskLevel.DESTRUCTIVE,
        inputSchema = cronSchema(listOf("id"), "id" to "string"),
        approval = ApprovalMode.ALWAYS,
        timeoutSeconds = 15,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val id = cronStr(call, "id")
        if (store.get(id) == null) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("cron.not_found", "No task with id $id", "execute"),
                startedAt = started,
                finishedAt = started
            )
        }
        if (!context.dryRun) {
            scheduler.cancel(id)
            store.remove(id)
        }
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject { put("deleted", id) },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
