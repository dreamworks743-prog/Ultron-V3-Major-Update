package com.ultron.assistant.domain.intelligence

/**
 * Produces ready-to-copy Antigravity engineering repair briefs grounded in
 * observed build metadata, capabilities, and real failure/crash evidence.
 */
object RepairBriefGenerator {

    fun generateMarkdown(
        title: String,
        versionName: String,
        versionCode: Int,
        snapshotHash: String,
        expectedBehaviour: String,
        actualEvidence: String,
        affectedModules: List<String> = emptyList(),
        acceptanceCriteria: List<String> = emptyList()
    ): String = buildString {
        appendLine("# ULTRON REPAIR BRIEF — $title")
        appendLine()
        appendLine("- **Target Repository:** `ultron-android-v2` (`com.ultron.assistant`)")
        appendLine("- **Installed Build:** `v$versionName` (`versionCode=$versionCode`)")
        appendLine("- **Source Snapshot Hash:** `${snapshotHash.ifBlank { "unknown" }}`")
        appendLine()
        appendLine("## Expected Behaviour")
        appendLine(expectedBehaviour.trim())
        appendLine()
        appendLine("## Observed Evidence")
        appendLine("```text")
        appendLine(actualEvidence.trim())
        appendLine("```")
        if (affectedModules.isNotEmpty()) {
            appendLine()
            appendLine("## Relevant Modules Identified")
            affectedModules.forEach { appendLine("- `$it`") }
        }
        appendLine()
        appendLine("## Acceptance Criteria & Verification")
        if (acceptanceCriteria.isNotEmpty()) {
            acceptanceCriteria.forEach { appendLine("- [ ] $it") }
        } else {
            appendLine("- [ ] Reproduce root cause and add a deterministic unit test")
            appendLine("- [ ] Apply fix without disabling security/governance gates")
            appendLine("- [ ] Run `./gradlew testDebugUnitTest assembleDebug` cleanly")
            appendLine("- [ ] Retest inside Ultron Developer Studio Testing Centre after upgrade")
        }
    }.trim()
}
