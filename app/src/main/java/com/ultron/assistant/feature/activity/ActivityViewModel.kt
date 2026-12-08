package com.ultron.assistant.feature.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.data.proactive.ProactiveScheduler
import com.ultron.assistant.domain.planner.PlanRepository
import com.ultron.assistant.domain.planner.TaskPlan
import com.ultron.assistant.domain.proactive.ProactiveInsight
import com.ultron.assistant.domain.proactive.ProactiveInsightStatus
import com.ultron.assistant.domain.proactive.ProactiveRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ActivityUiState(
    val proactiveEnabled: Boolean = false,
    val quietStartHour: Int = 22,
    val quietEndHour: Int = 7,
    val insights: List<ProactiveInsight> = emptyList(),
    val plans: List<TaskPlan> = emptyList(),
    val runningReview: Boolean = false,
    val statusNotice: String? = null
)

sealed interface ActivityAction {
    data class SetProactiveEnabled(val enabled: Boolean) : ActivityAction
    data object RunReviewNow : ActivityAction
    data class MarkInsightStatus(val id: String, val status: ProactiveInsightStatus) : ActivityAction
    data object ClearDismissedInsights : ActivityAction
}

@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val proactive: ProactiveRepository,
    private val scheduler: ProactiveScheduler,
    plansRepo: PlanRepository
) : ViewModel() {

    private val local = MutableStateFlow(false to (null as String?))

    val state: StateFlow<ActivityUiState> = combine(
        settings.settings,
        proactive.observeAll(50),
        plansRepo.observeRecent(30),
        local
    ) { appSettings, insightList, planList, (running, notice) ->
        ActivityUiState(
            proactiveEnabled = appSettings.proactiveEnabled,
            quietStartHour = appSettings.proactiveQuietStartHour,
            quietEndHour = appSettings.proactiveQuietEndHour,
            insights = insightList,
            plans = planList,
            runningReview = running,
            statusNotice = notice
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ActivityUiState()
    )

    fun onAction(action: ActivityAction) {
        when (action) {
            is ActivityAction.SetProactiveEnabled -> viewModelScope.launch {
                settings.setProactiveEnabled(action.enabled)
                scheduler.syncWithSettings()
                local.update {
                    it.first to if (action.enabled) {
                        "Proactive scheduler enabled (battery-safe periodic checks)."
                    } else {
                        "Proactive scheduler paused."
                    }
                }
            }
            ActivityAction.RunReviewNow -> viewModelScope.launch {
                local.update { true to null }
                val summary = proactive.runReview(respectQuietHours = false)
                local.update { false to summary.note }
            }
            is ActivityAction.MarkInsightStatus -> viewModelScope.launch {
                proactive.updateStatus(action.id, action.status)
            }
            ActivityAction.ClearDismissedInsights -> viewModelScope.launch {
                val cleared = proactive.clearDismissed()
                local.update { it.first to "Cleared $cleared dismissed item(s)." }
            }
        }
    }
}
