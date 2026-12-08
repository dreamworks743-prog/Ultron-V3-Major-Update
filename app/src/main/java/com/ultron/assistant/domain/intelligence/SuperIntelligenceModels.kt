package com.ultron.assistant.domain.intelligence

enum class ReadinessLevel {
    READY,
    NEEDS_ATTENTION,
    DEGRADED,
    UNVERIFIED
}

data class ReadinessSummary(
    val level: ReadinessLevel,
    val headline: String,
    val subheadline: String,
    val verifiedAt: Long?
)

enum class CapabilityAvailability {
    AVAILABLE,
    LIMITED,
    UNAVAILABLE
}

/**
 * Explicit 6-state capability truth taxonomy matching the Ultron Blueprint.
 */
enum class CapabilityTruthState(val label: String) {
    VERIFIED_WORKING("Verified working"),
    PARTIALLY_WORKING("Partially working"),
    IMPLEMENTED_BUT_UNVERIFIED("Implemented (needs device test)"),
    NOT_IMPLEMENTED("Not implemented"),
    BLOCKED("Blocked by setup/permission"),
    UNKNOWN("Unknown")
}

enum class CapabilityActionKind {
    NONE,
    REQUEST_MIC,
    REQUEST_NOTIFICATIONS,
    OPEN_SETTINGS,
    SETUP_LOCAL_OLLAMA,
    RECONNECT_LOCAL,
    OPEN_ANTIGEM
}

data class VerifiedCapability(
    val id: String,
    val title: String,
    val availability: CapabilityAvailability,
    val plainSummary: String,
    val progressDetail: String,
    val actionKind: CapabilityActionKind = CapabilityActionKind.NONE,
    val truthState: CapabilityTruthState = when (availability) {
        CapabilityAvailability.AVAILABLE -> CapabilityTruthState.VERIFIED_WORKING
        CapabilityAvailability.LIMITED -> CapabilityTruthState.PARTIALLY_WORKING
        CapabilityAvailability.UNAVAILABLE -> CapabilityTruthState.BLOCKED
    },
    val governanceLevel: Int = 0
)

enum class FindingSeverity {
    ATTENTION,
    OPPORTUNITY,
    ISSUE
}

data class WorthKnowingFinding(
    val id: String,
    val severity: FindingSeverity,
    val title: String,
    val explanation: String,
    val actionLabel: String,
    val actionKind: CapabilityActionKind,
    val chatInvestigationPrompt: String? = null
)

data class ImprovementHighlight(
    val id: String,
    val title: String,
    val userBenefit: String,
    val recordedAt: Long
)

data class PrivacyTransparencySummary(
    val rememberedCategories: List<String>,
    val activePermissions: List<String>,
    val storageSummary: String
)

data class SourceSnapshotIdentity(
    val versionName: String = "",
    val versionCode: Int = 1,
    val snapshotHash: String = "",
    val sourceFileCount: Int = 0,
    val unitTestFileCount: Int = 0,
    val toolCount: Int = 0,
    val excludedPaths: List<String> = emptyList()
)

data class SourceVaultEntry(
    val id: String,
    val path: String,
    val layer: String,
    val symbol: String,
    val deps: List<String>,
    val methods: List<String>,
    val summary: String,
    val sha: String,
    val lineCount: Int,
    val excerpt: String
)

data class SuperIntelligenceSnapshot(
    val readiness: ReadinessSummary = ReadinessSummary(
        level = ReadinessLevel.UNVERIFIED,
        headline = "Checking Ultron readiness…",
        subheadline = "Running a live check across capabilities and connections.",
        verifiedAt = null
    ),
    val capabilities: List<VerifiedCapability> = emptyList(),
    val truthMatrix: List<VerifiedCapability> = emptyList(),
    val findings: List<WorthKnowingFinding> = emptyList(),
    val improvements: List<ImprovementHighlight> = emptyList(),
    val privacy: PrivacyTransparencySummary = PrivacyTransparencySummary(
        rememberedCategories = emptyList(),
        activePermissions = emptyList(),
        storageSummary = ""
    ),
    val snapshotIdentity: SourceSnapshotIdentity = SourceSnapshotIdentity(),
    val isChecking: Boolean = true,
    val hasVerifiedYet: Boolean = false
)
