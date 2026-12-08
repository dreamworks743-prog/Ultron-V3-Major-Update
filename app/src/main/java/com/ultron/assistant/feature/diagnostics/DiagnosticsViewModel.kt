package com.ultron.assistant.feature.diagnostics

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.data.diagnostics.CrashLogStore
import com.ultron.assistant.data.diagnostics.CrashRecord
import com.ultron.assistant.domain.repository.RunRepository
import com.ultron.assistant.domain.run.RunSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DiagnosticsUiState(
    val runs: List<RunSummary> = emptyList(),
    val crashes: List<CrashRecord> = emptyList()
)

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    runs: RunRepository,
    private val crashLog: CrashLogStore
) : ViewModel() {

    private val conversationId: String = savedStateHandle.get<String>("conversationId").orEmpty()
    private val crashes = MutableStateFlow(emptyList<CrashRecord>())

    val state: StateFlow<DiagnosticsUiState> = combine(
        runs.observeRuns(conversationId),
        crashes
    ) { runList, crashList -> DiagnosticsUiState(runList, crashList) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiagnosticsUiState())

    init {
        viewModelScope.launch { crashes.value = crashLog.list() }
    }
}
