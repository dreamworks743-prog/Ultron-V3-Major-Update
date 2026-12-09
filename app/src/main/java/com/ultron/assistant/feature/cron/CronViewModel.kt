package com.ultron.assistant.feature.cron

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.data.cron.CronSchedule
import com.ultron.assistant.data.cron.CronScheduler
import com.ultron.assistant.data.cron.CronTask
import com.ultron.assistant.data.cron.CronTaskStore
import com.ultron.assistant.domain.proactive.MorningBriefingManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CronTaskRow(
    val id: String,
    val title: String,
    val prompt: String,
    val type: String,
    val schedule: String,
    val scheduleLabel: String,
    val isActive: Boolean,
    val relayToTelegram: Boolean,
    val lastRunAt: Long?
)

data class CronUiState(
    val tasks: List<CronTaskRow> = emptyList(),
    val drafts: List<CronDraft> = emptyList(),
    val briefingEnabled: Boolean = false
)

data class CronDraft(
    val id: String,
    val title: String = "",
    val prompt: String = "",
    val schedule: String = CronTaskStore.DAILY,
    val oneShot: Boolean = false,
    val relayToTelegram: Boolean = false
)

@HiltViewModel
class CronViewModel @Inject constructor(
    private val store: CronTaskStore,
    private val scheduler: CronScheduler,
    private val briefings: MorningBriefingManager
) : ViewModel() {

    private val drafts = kotlinx.coroutines.flow.MutableStateFlow<List<CronDraft>>(emptyList())

    val state: StateFlow<CronUiState> = kotlinx.coroutines.flow.combine(store.tasks, drafts) { tasks, drafts ->
        CronUiState(
            tasks = tasks.map { it.toRow() },
            drafts = drafts,
            briefingEnabled = tasks.any {
                it.id == MorningBriefingManager.TASK_ID && it.isActive
            }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CronUiState())

    fun addDraft() {
        drafts.value = drafts.value + CronDraft(id = java.util.UUID.randomUUID().toString())
    }

    fun updateDraft(id: String, transform: (CronDraft) -> CronDraft) {
        drafts.value = drafts.value.map { if (it.id == id) transform(it) else it }
    }

    fun removeDraft(id: String) {
        drafts.value = drafts.value.filterNot { it.id == id }
    }

    fun saveDraft(id: String) {
        val draft = drafts.value.firstOrNull { it.id == id } ?: return
        if (draft.prompt.isBlank()) return
        viewModelScope.launch {
            val existing = store.get(draft.id)
            val now = System.currentTimeMillis()
            val nextRunAt = if (draft.oneShot) now else now + CronSchedule.intervalMillis(draft.schedule)
            val task = CronTask(
                id = draft.id,
                title = draft.title.ifBlank { draft.prompt.take(48) },
                prompt = draft.prompt,
                type = if (draft.oneShot) CronTaskStore.ONE_SHOT else CronTaskStore.RECURRING,
                schedule = draft.schedule,
                nextRunAt = nextRunAt,
                isActive = true,
                lastRunAt = existing?.lastRunAt,
                relayToTelegram = draft.relayToTelegram
            )
            store.upsert(task)
            scheduler.schedule(task)
            drafts.value = drafts.value.filterNot { it.id == id }
        }
    }

    fun toggle(id: String) {
        val task = store.get(id) ?: return
        val updated = task.copy(isActive = !task.isActive)
        store.upsert(updated)
        if (updated.isActive) scheduler.schedule(updated) else scheduler.cancel(updated.id)
    }

    fun runNow(id: String) {
        val task = store.get(id) ?: return
        scheduler.schedule(task.copy(nextRunAt = System.currentTimeMillis(), isActive = true))
    }

    fun remove(id: String) {
        scheduler.cancel(id)
        store.remove(id)
    }

    fun edit(id: String) {
        val task = store.get(id) ?: return
        val draft = CronDraft(
            id = task.id,
            title = task.title,
            prompt = task.prompt,
            schedule = task.schedule,
            oneShot = task.type == CronTaskStore.ONE_SHOT,
            relayToTelegram = task.relayToTelegram
        )
        drafts.value = drafts.value.filterNot { it.id == id } + draft
    }

    fun toggleMorningBriefing() {
        if (briefings.isEnabled()) briefings.disable() else briefings.enable()
    }

    private fun CronTask.toRow() = CronTaskRow(
        id = id,
        title = title,
        prompt = prompt,
        type = type,
        schedule = schedule,
        scheduleLabel = CronSchedule.label(schedule),
        isActive = isActive,
        relayToTelegram = relayToTelegram,
        lastRunAt = lastRunAt
    )
}
