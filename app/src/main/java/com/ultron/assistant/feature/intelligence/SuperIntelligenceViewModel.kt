package com.ultron.assistant.feature.intelligence

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.domain.intelligence.BodyReportGenerator
import com.ultron.assistant.data.intelligence.PendingChatPromptBus
import com.ultron.assistant.data.intelligence.SelfKnowledgeEngine
import com.ultron.assistant.domain.intelligence.SelfTestEngine
import com.ultron.assistant.data.termux.OllamaSetup
import com.ultron.assistant.data.termux.SetupState
import com.ultron.assistant.data.termux.TermuxBridge
import com.ultron.assistant.domain.intelligence.BodyReport
import com.ultron.assistant.domain.intelligence.FixVerificationReport
import com.ultron.assistant.domain.intelligence.SelfTestResult
import com.ultron.assistant.domain.intelligence.SuperIntelligenceSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LocalSetupUiState(
    val running: Boolean = false,
    val title: String? = null,
    val detail: String? = null,
    val fraction: Float? = null,
    val error: String? = null
)

data class BodyReportUiState(
    val report: BodyReport? = null,
    val generating: Boolean = false,
    val error: String? = null
)

data class SelfTestUiState(
    val result: SelfTestResult? = null,
    val running: Boolean = false,
    val error: String? = null,
    val previousResult: SelfTestResult? = null,
    val verification: FixVerificationReport? = null
)

data class SuperIntelligenceUiState(
    val snapshot: SuperIntelligenceSnapshot = SuperIntelligenceSnapshot(),
    val localSetup: LocalSetupUiState = LocalSetupUiState(),
    val bodyReport: BodyReportUiState = BodyReportUiState(),
    val selfTest: SelfTestUiState = SelfTestUiState()
)

sealed interface SuperIntelligenceAction {
    data object RunFreshCheck : SuperIntelligenceAction
    data object SetupLocalOllama : SuperIntelligenceAction
    data object CancelLocalSetup : SuperIntelligenceAction
    data object OpenAntiGem : SuperIntelligenceAction
    data class InvestigateInChat(val prompt: String) : SuperIntelligenceAction
    data object DismissSetupError : SuperIntelligenceAction
    data object GenerateBodyReport : SuperIntelligenceAction
    data object RunSelfTest : SuperIntelligenceAction
    data object DismissSelfTest : SuperIntelligenceAction
}

@HiltViewModel
class SuperIntelligenceViewModel @Inject constructor(
    private val engine: SelfKnowledgeEngine,
    private val bodyReportGenerator: BodyReportGenerator,
    private val selfTestEngine: SelfTestEngine,
    private val ollamaSetup: OllamaSetup,
    private val termux: TermuxBridge,
    private val promptBus: PendingChatPromptBus
) : ViewModel() {

    private val _state = MutableStateFlow(SuperIntelligenceUiState())
    val state: StateFlow<SuperIntelligenceUiState> = _state.asStateFlow()

    private var checkJob: Job? = null
    private var setupJob: Job? = null
    private var bodyReportJob: Job? = null
    private var selfTestJob: Job? = null

    init {
        runFreshCheck()
    }

    fun onAction(action: SuperIntelligenceAction) {
        when (action) {
            SuperIntelligenceAction.RunFreshCheck -> runFreshCheck()
            SuperIntelligenceAction.SetupLocalOllama -> startLocalSetup()
            SuperIntelligenceAction.CancelLocalSetup -> {
                setupJob?.cancel()
                _state.update { it.copy(localSetup = LocalSetupUiState()) }
            }
            SuperIntelligenceAction.OpenAntiGem -> {
                if (!termux.openTerminal()) {
                    _state.update {
                        it.copy(localSetup = it.localSetup.copy(error = "Could not open AntiGem on this device."))
                    }
                }
            }
            is SuperIntelligenceAction.InvestigateInChat -> {
                promptBus.enqueue(action.prompt)
            }
            SuperIntelligenceAction.DismissSetupError -> {
                _state.update { it.copy(localSetup = it.localSetup.copy(error = null)) }
            }
            SuperIntelligenceAction.GenerateBodyReport -> generateBodyReport()
            SuperIntelligenceAction.RunSelfTest -> runSelfTest()
            SuperIntelligenceAction.DismissSelfTest -> {
                _state.update { it.copy(selfTest = SelfTestUiState()) }
            }
        }
    }

    private fun runFreshCheck() {
        checkJob?.cancel()
        checkJob = viewModelScope.launch {
            _state.update { it.copy(snapshot = it.snapshot.copy(isChecking = true)) }
            val result = engine.verifyAllAndSnapshot()
            _state.update { it.copy(snapshot = result) }
        }
    }

    private fun startLocalSetup() {
        if (_state.value.localSetup.running) return
        setupJob = viewModelScope.launch {
            _state.update {
                it.copy(localSetup = LocalSetupUiState(running = true, title = "Checking AntiGem environment", fraction = 0.08f))
            }
            try {
                ollamaSetup.run().collect { event ->
                    when (event) {
                        is SetupState.Step -> _state.update {
                            it.copy(
                                localSetup = LocalSetupUiState(
                                    running = true,
                                    title = event.title,
                                    detail = event.detail,
                                    fraction = event.fraction
                                )
                            )
                        }
                        is SetupState.Done -> {
                            _state.update {
                                it.copy(localSetup = LocalSetupUiState(running = false, title = event.message))
                            }
                            runFreshCheck()
                        }
                        is SetupState.Failed -> {
                            _state.update {
                                it.copy(localSetup = LocalSetupUiState(running = false, error = event.reason))
                            }
                            runFreshCheck()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(localSetup = LocalSetupUiState(running = false, error = e.message ?: "Local setup failed."))
                }
            }
        }
    }

    private fun generateBodyReport() {
        bodyReportJob?.cancel()
        bodyReportJob = viewModelScope.launch {
            _state.update { it.copy(bodyReport = it.bodyReport.copy(generating = true, error = null)) }
            try {
                val report = bodyReportGenerator.generateBodyReport()
                _state.update { it.copy(bodyReport = BodyReportUiState(report = report, generating = false)) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(bodyReport = BodyReportUiState(generating = false, error = e.message ?: "Could not generate body report."))
                }
            }
        }
    }

    private fun runSelfTest() {
        selfTestJob?.cancel()
        val previous = _state.value.selfTest.result
        selfTestJob = viewModelScope.launch {
            _state.update { it.copy(selfTest = it.selfTest.copy(running = true, error = null, previousResult = previous)) }
            try {
                val result = selfTestEngine.runSelfTest()
                val verification = if (previous != null) {
                    selfTestEngine.verifyFixes(previous, result)
                } else {
                    null
                }
                _state.update { it.copy(selfTest = SelfTestUiState(result = result, running = false, verification = verification)) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(selfTest = SelfTestUiState(running = false, error = e.message ?: "Self-test failed."))
                }
            }
        }
    }
}
