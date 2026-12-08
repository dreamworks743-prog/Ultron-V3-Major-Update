package com.ultron.assistant.feature.runs

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.domain.repository.RunRepository
import com.ultron.assistant.domain.run.RunSummary
import com.ultron.assistant.domain.run.RunTimelineEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class RunTimelineUiState(
    val run: RunSummary? = null,
    val entries: List<RunTimelineEntry> = emptyList(),
    val loading: Boolean = true
)

@HiltViewModel
class RunTimelineViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    repository: RunRepository
) : ViewModel() {

    private val runId: String = savedStateHandle.get<String>("runId").orEmpty()

    val state: StateFlow<RunTimelineUiState> = combine(
        repository.observeRun(runId),
        repository.observeTimeline(runId)
    ) { run, entries ->
        RunTimelineUiState(
            run = run,
            entries = entries,
            loading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RunTimelineUiState()
    )
}
