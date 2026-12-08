package com.ultron.assistant.data.cron

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class CronTask(
    val id: String,
    val title: String,
    val prompt: String,
    /** "oneShot" or "recurring". */
    val type: String = "recurring",
    /** "every_30m", "hourly", "daily", or "minutes:<n>". */
    val schedule: String = "daily",
    val nextRunAt: Long = 0L,
    val isActive: Boolean = true,
    val lastRunAt: Long? = null,
    val relayToTelegram: Boolean = false
)

/**
 * Persists scheduled AI prompts. The queue itself lives in WorkManager; this
 * store is the durable description the worker reads back by id, so a reboot or
 * process death never loses the task definition.
 */
@Singleton
class CronTaskStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences("ultron_cron", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _tasks = MutableStateFlow(load())
    val tasks: StateFlow<List<CronTask>> = _tasks.asStateFlow()

    fun get(id: String): CronTask? = _tasks.value.firstOrNull { it.id == id }

    fun upsert(task: CronTask) {
        val current = _tasks.value.toMutableList()
        val index = current.indexOfFirst { it.id == task.id }
        if (index >= 0) current[index] = task else current.add(task)
        persist(current)
    }

    fun create(
        title: String,
        prompt: String,
        type: String,
        schedule: String,
        nextRunAt: Long,
        relayToTelegram: Boolean
    ): CronTask {
        val task = CronTask(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { prompt.take(48) },
            prompt = prompt,
            type = type,
            schedule = schedule,
            nextRunAt = nextRunAt,
            relayToTelegram = relayToTelegram
        )
        upsert(task)
        return task
    }

    fun remove(id: String) {
        persist(_tasks.value.filterNot { it.id == id })
    }

    fun markRun(id: String, at: Long, nextRunAt: Long?, active: Boolean?) {
        val task = get(id) ?: return
        upsert(
            task.copy(
                lastRunAt = at,
                nextRunAt = nextRunAt ?: task.nextRunAt,
                isActive = active ?: task.isActive
            )
        )
    }

    private fun persist(list: List<CronTask>) {
        prefs.edit().putString(KEY, json.encodeToString(list)).apply()
        _tasks.value = list
    }

    private fun load(): List<CronTask> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<CronTask>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        private const val KEY = "tasks"
        const val ONE_SHOT = "oneShot"
        const val RECURRING = "recurring"
        const val EVERY_30M = "every_30m"
        const val HOURLY = "hourly"
        const val DAILY = "daily"
    }
}
