package com.ultron.assistant.feature.devstudio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.core.database.dao.RunDao
import com.ultron.assistant.core.database.entity.TechnicalMemoryEntity
import com.ultron.assistant.data.diagnostics.CrashLogStore
import com.ultron.assistant.data.diagnostics.CrashRecord
import com.ultron.assistant.data.intelligence.ArchKnowledgeRepository
import com.ultron.assistant.data.intelligence.SelfKnowledgeEngine
import com.ultron.assistant.domain.intelligence.CapabilityTruthState
import com.ultron.assistant.domain.intelligence.RepairBriefGenerator
import com.ultron.assistant.domain.intelligence.SourceVaultEntry
import com.ultron.assistant.domain.intelligence.SuperIntelligenceSnapshot
import com.ultron.assistant.domain.policy.AuditRepository
import com.ultron.assistant.domain.policy.AuditStats
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DeveloperIssueItem(
    val id: String,
    val title: String,
    val severity: String,
    val evidence: String,
    val expected: String,
    val modules: List<String> = emptyList(),
    val repairBriefMarkdown: String
)

data class DeveloperStudioUiState(
    val selectedTab: Int = 0,
    val snapshot: SuperIntelligenceSnapshot = SuperIntelligenceSnapshot(),
    val auditStats: AuditStats = AuditStats(),
    val verificationHistory: List<TechnicalMemoryEntity> = emptyList(),
    val issues: List<DeveloperIssueItem> = emptyList(),
    val vaultQuery: String = "",
    val vaultEntries: List<SourceVaultEntry> = emptyList(),
    val runningSuite: Boolean = false,
    val notice: String? = null
)

sealed interface DeveloperStudioAction {
    data class SelectTab(val tab: Int) : DeveloperStudioAction
    data object RunLiveDiagnostics : DeveloperStudioAction
    data class SearchVault(val query: String) : DeveloperStudioAction
    data class CopiedBrief(val title: String) : DeveloperStudioAction
    data object DismissNotice : DeveloperStudioAction
}

@HiltViewModel
class DeveloperStudioViewModel @Inject constructor(
    private val engine: SelfKnowledgeEngine,
    private val archRepo: ArchKnowledgeRepository,
    private val runDao: RunDao,
    private val crashLogs: CrashLogStore,
    private val auditRepo: AuditRepository
) : ViewModel() {

    private val _state = MutableStateFlow(DeveloperStudioUiState())
    val state: StateFlow<DeveloperStudioUiState> = _state.asStateFlow()

    init {
        refreshAll(recordVerification = false)
    }

    fun onAction(action: DeveloperStudioAction) {
        when (action) {
            is DeveloperStudioAction.SelectTab ->
                _state.update { it.copy(selectedTab = action.tab) }
            DeveloperStudioAction.RunLiveDiagnostics ->
                refreshAll(recordVerification = true)
            is DeveloperStudioAction.SearchVault -> {
                _state.update { it.copy(vaultQuery = action.query) }
                viewModelScope.launch {
                    val hits = loadVaultWithFullContent(action.query)
                    _state.update { it.copy(vaultEntries = hits) }
                }
            }
            is DeveloperStudioAction.CopiedBrief ->
                _state.update { it.copy(notice = "Copied repair brief for \"${action.title}\" to clipboard.") }
            DeveloperStudioAction.DismissNotice ->
                _state.update { it.copy(notice = null) }
        }
    }

    private fun refreshAll(recordVerification: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(runningSuite = true) }
            val snapshot = engine.verifyAllAndSnapshot()
            val stats = auditRepo.stats()
            val identity = snapshot.snapshotIdentity

            if (recordVerification) {
                val matrix = snapshot.truthMatrix
                val verifiedCount = matrix.count { it.truthState == CapabilityTruthState.VERIFIED_WORKING }
                val partialCount = matrix.count {
                    it.truthState == CapabilityTruthState.PARTIALLY_WORKING ||
                        it.truthState == CapabilityTruthState.IMPLEMENTED_BUT_UNVERIFIED
                }
                val blockedCount = matrix.count { it.truthState == CapabilityTruthState.BLOCKED }
                archRepo.recordVerificationRun(
                    title = "Build v${identity.versionName} (${identity.versionCode}) capability snapshot",
                    userBenefit = "$verifiedCount verified working, $partialCount partial/unverified, $blockedCount blocked",
                    internalEvidence = "snapshot=${identity.snapshotHash}; readiness=${snapshot.readiness.level}; auditVerified=${stats.verifiedEvents}/${stats.totalEvents}; this is a capability snapshot, not an executed test suite",
                    status = snapshot.readiness.level.name
                )
            }

            val history = archRepo.verificationHistory(limit = 15)
            val failedRuns = runDao.recentFailedRuns(limit = 6)
            val crashes = crashLogs.list().take(5)
            val currentVault = loadVaultWithFullContent(_state.value.vaultQuery)

            val builtIssues = buildList {
                failedRuns.forEach { fail ->
                    val ev = "runId=${fail.id}, model=${fail.modelId ?: "auto"}, errorCode=${fail.errorCode}, message=${fail.errorMessage}"
                    add(
                        DeveloperIssueItem(
                            id = "fail_${fail.id}",
                            title = "Run failed on ${fail.modelId ?: "auto"}",
                            severity = "ERROR",
                            evidence = ev,
                            expected = "Run completes cleanly or degrades gracefully with actionable recovery.",
                            modules = listOf("domain/run/RunExecutor.kt", "data/provider/CompositeModelAdapter.kt"),
                            repairBriefMarkdown = RepairBriefGenerator.generateMarkdown(
                                title = "Investigate failed run (${fail.errorCode ?: "unknown"})",
                                versionName = identity.versionName,
                                versionCode = identity.versionCode,
                                snapshotHash = identity.snapshotHash,
                                expectedBehaviour = "Conversation run completes cleanly or triggers bounded fallback cleanly.",
                                actualEvidence = ev,
                                affectedModules = listOf("domain/run/RunExecutor.kt", "data/provider/CompositeModelAdapter.kt")
                            )
                        )
                    )
                }
                crashes.forEach { crash: CrashRecord ->
                    val ev = "${crash.exceptionType}: ${crash.message.orEmpty()}\n${crash.stackTrace.take(500)}"
                    add(
                        DeveloperIssueItem(
                            id = "crash_${crash.id}",
                            title = crash.exceptionType.substringAfterLast('.'),
                            severity = "CRASH",
                            evidence = ev,
                            expected = "Application handles edge cases without uncaught exceptions.",
                            modules = emptyList(),
                            repairBriefMarkdown = RepairBriefGenerator.generateMarkdown(
                                title = "Fix uncaught ${crash.exceptionType.substringAfterLast('.')}",
                                versionName = identity.versionName,
                                versionCode = identity.versionCode,
                                snapshotHash = identity.snapshotHash,
                                expectedBehaviour = "Zero uncaught exceptions during user flows.",
                                actualEvidence = ev
                            )
                        )
                    )
                }
            }

            _state.update {
                it.copy(
                    snapshot = snapshot,
                    auditStats = stats,
                    verificationHistory = history,
                    issues = builtIssues,
                    vaultEntries = currentVault,
                    runningSuite = false,
                    notice = if (recordVerification) "Capability snapshot refreshed — a snapshot, not a test suite." else it.notice
                )
            }
        }
    }

    private suspend fun loadVaultWithFullContent(query: String): List<SourceVaultEntry> {
        val entries = archRepo.searchVault(query, limit = 30)
        val fullByPath = archRepo.readFullSource(query, limit = 8).associateBy { it.path }
        return entries.map { entry ->
            val full = fullByPath[entry.path]?.content
            if (!full.isNullOrBlank()) entry.copy(excerpt = full.take(8_000)) else entry
        }
    }
}
