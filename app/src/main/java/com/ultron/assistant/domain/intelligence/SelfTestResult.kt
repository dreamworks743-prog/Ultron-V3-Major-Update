package com.ultron.assistant.domain.intelligence

/**
 * Result of one self-test check performed by Ultron on itself.
 *
 * Each check is classified by evidence strength so Ultron never pretends
 * something works without proof:
 *   - VERIFIED: Ultron ran the check and observed a pass
 *   - FAILED: Ultron ran the check and observed a failure
 *   - SKIPPED: Ultron could not run the check (no device, no SDK, etc.)
 *   - ASSUMED: Ultron has not run the check; this is an assumption only
 */
enum class SelfTestEvidence(val label: String) {
    VERIFIED("Verified"),
    FAILED("Failed"),
    SKIPPED("Skipped — could not run"),
    ASSUMED("Assumed — not yet tested");
}

/**
 * A single self-test check with its result and evidence.
 */
data class SelfTestCheck(
    val id: String,
    val title: String,
    val category: SelfTestCategory,
    val evidence: SelfTestEvidence,
    val detail: String,
    val canRetry: Boolean = true,
    val fixPrompt: String? = null
)

/**
 * Categories of self-test checks.
 */
enum class SelfTestCategory {
    SOURCE_CODE,        // Does source compile? Are files present?
    ENVIRONMENT,        // Permissions, services, SDK, device
    UNIT_TESTS,         // Can JVM unit tests run?
    CAPABILITIES,       // Do features actually work?
    CONNECTIONS,        // Can providers be reached?
    STORAGE,            // Is Room/Datastore working?
    VOICE,              // Mic, STT, TTS available?
}

/**
 * Full result of a "test yourself" run.
 */
data class SelfTestResult(
    val runId: String,
    val startedAt: Long,
    val completedAt: Long?,
    val overallStatus: SelfTestOverallStatus,
    val checks: List<SelfTestCheck>,
    val problems: List<SelfTestProblem>,
    val antigravityPrompt: String?,
    val deviceInfo: DeviceSnapshot
)

enum class SelfTestOverallStatus {
    ALL_PASS,           // Every check verified
    SOME_FAIL,          // Some checks failed
    CRITICAL_FAIL,      // Critical checks failed
    PARTIAL_SKIP,       // Some checks could not run
    NO_TESTS_RUN        // Nothing could be tested
}

/**
 * A problem found during self-testing, with enough detail to generate a fix prompt.
 */
data class SelfTestProblem(
    val id: String,
    val title: String,
    val category: SelfTestCategory,
    val severity: ProblemSeverity,
    val description: String,
    val evidence: SelfTestEvidence,
    val affectedFiles: List<String>,
    val suggestedFix: String?,
    val autoFixable: Boolean
)

enum class ProblemSeverity {
    MINOR,      // Cosmetic or non-blocking
    MODERATE,   // Feature works but degraded
    MAJOR,      // Feature broken
    CRITICAL    // App cannot function
}

/**
 * Snapshot of the device/environment at test time.
 */
data class DeviceSnapshot(
    val sdkInt: Int,
    val hasAndroidSdk: Boolean,
    val hasGradle: Boolean,
    val hasAdb: Boolean,
    val micPermission: Boolean,
    val notificationPermission: Boolean,
    val accessibilityServiceEnabled: Boolean,
    val storageAvailable: Boolean,
    val memoryAvailableMb: Long,
    val notes: List<String>
)

/**
 * Record of a verification run stored in internal memory for post-update comparison.
 */
data class VerificationRecord(
    val id: String,
    val versionCode: Int,
    val versionName: String,
    val runId: String,
    val overallStatus: SelfTestOverallStatus,
    val passedChecks: Int,
    val failedChecks: Int,
    val skippedChecks: Int,
    val assumedChecks: Int,
    val problemCount: Int,
    val verifiedAt: Long,
    val notes: String
)
