package com.ultron.assistant.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.core.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val STEP_TITLES = listOf(
    "Welcome to Ultron",
    "Voice input (mic)",
    "Wake word — “Hey Ultron”",
    "Voice ID — speaker verification",
    "Default assistant",
    "Battery & background",
    "All set!"
)

private val STEP_DESCRIPTIONS = listOf(
    "Trust-first, user-in-control AI assistant. Everything runs locally unless you choose a cloud provider.",
    "Ultron can listen when you tap the mic. Voice input is optional.",
    "Wake word is opt-in with a visible indicator and one-tap pause.",
    "Voice ID is opt-in and local only. Enrollment data never leaves your phone.",
    "Register Ultron as your default digital assistant — your choice, never silent.",
    "A foreground service runs only while a generation is in progress.",
    "Ultron is ready. Change anything anytime in Settings."
)

private val STEP_LABELS = listOf(
    "Welcome",
    "Mic permission",
    "Wake word",
    "Voice ID",
    "Default assistant",
    "Battery & background",
    "Done"
)

data class WalkthroughUiState(
    val currentStep: Int = 0,
    val totalSteps: Int = STEP_TITLES.size,
    val micEnabled: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    val voiceIdEnabled: Boolean = false,
    val defaultAssistantEnabled: Boolean = false,
    val backgroundEnabled: Boolean = false,
    val error: String? = null
) {
    val current = WalkthroughStep(
        title = STEP_TITLES[currentStep],
        description = STEP_DESCRIPTIONS[currentStep]
    )
    val isLastStep: Boolean get() = currentStep == totalSteps - 1
    val currentStepComplete: Boolean get() = when (currentStep) {
        0 -> true // Welcome always complete
        1 -> true // Mic is optional
        2 -> true // Wake word is optional
        3 -> true // Voice ID is optional
        4 -> true // Default assistant is optional
        5 -> true // Background is optional
        6 -> true // Done
        else -> false
    }
    val stepStates: List<WalkthroughStepState> = buildList {
        for (i in STEP_LABELS.indices) {
            val done = when (i) {
                0 -> currentStep > 0
                1 -> micEnabled || currentStep > 1
                2 -> wakeWordEnabled || currentStep > 2
                3 -> voiceIdEnabled || currentStep > 3
                4 -> defaultAssistantEnabled || currentStep > 4
                5 -> backgroundEnabled || currentStep > 5
                6 -> currentStep >= 6
                else -> false
            }
            add(WalkthroughStepState(step = i, label = STEP_LABELS[i], done = done))
        }
    }
}

data class WalkthroughStep(
    val title: String,
    val description: String
)

@HiltViewModel
class WalkthroughViewModel @Inject constructor(
    private val repository: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow(WalkthroughUiState())
    val state: StateFlow<WalkthroughUiState> = _state.asStateFlow()

    fun nextStep() {
        val current = _state.value
        if (current.currentStep < current.totalSteps - 1) {
            _state.update { it.copy(currentStep = it.currentStep + 1) }
        }
    }

    fun previousStep() {
        val current = _state.value
        if (current.currentStep > 0) {
            _state.update { it.copy(currentStep = it.currentStep - 1) }
        }
    }

    fun setMicEnabled(enabled: Boolean) {
        _state.update { it.copy(micEnabled = enabled) }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        _state.update { it.copy(wakeWordEnabled = enabled) }
        viewModelScope.launch { repository.setWakeWordEnabled(enabled) }
    }

    fun setVoiceIdEnabled(enabled: Boolean) {
        _state.update { it.copy(voiceIdEnabled = enabled) }
        viewModelScope.launch { repository.setVoiceIdEnrolled(enabled) }
    }

    fun setDefaultAssistantEnabled(enabled: Boolean) {
        _state.update { it.copy(defaultAssistantEnabled = enabled) }
        viewModelScope.launch { repository.setDefaultAssistantRegistered(enabled) }
    }

    fun setBackgroundEnabled(enabled: Boolean) {
        _state.update { it.copy(backgroundEnabled = enabled) }
    }

    fun completeWalkthrough() {
        viewModelScope.launch { repository.setOnboarded(true) }
    }
}
