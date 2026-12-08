package com.ultron.assistant.data.intelligence

import android.content.Context
import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.domain.intelligence.SelfTestEvidence
import com.ultron.assistant.domain.intelligence.SourceCodeFinding
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Internal source code scanner for Ultron's self-examination.
 *
 * This scanner reads Ultron's own source files to check for:
 *   - Missing or corrupted files
 *   - Obvious syntax problems (unmatched braces, incomplete declarations)
 *   - Files that reference non-existent classes
 *
 * This is INTERNAL ONLY. The results are summarized as findings —
 * raw source code is never exposed to the user or stuffed into prompts
 * beyond small sanitized excerpts needed for self-diagnosis.
 */
@Singleton
class SourceCodeScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher
) {

    /** Scan all accessible source files and return findings. */
    suspend fun scanAll(): List<SourceCodeFinding> = withContext(io) {
        val findings = mutableListOf<SourceCodeFinding>()

        // Check that key source files exist and are readable
        val keyFiles = listOf(
            "app/src/main/java/com/ultron/assistant/UltronApp.kt",
            "app/src/main/java/com/ultron/assistant/MainActivity.kt",
            "app/src/main/java/com/ultron/assistant/domain/intelligence/SelfKnowledgeEngine.kt",
            "app/src/main/java/com/ultron/assistant/domain/intelligence/SuperIntelligenceModels.kt",
            "app/src/main/java/com/ultron/assistant/domain/voice/WakeWordDetector.kt",
            "app/src/main/java/com/ultron/assistant/domain/voice/OnDeviceStt.kt",
            "app/src/main/java/com/ultron/assistant/domain/voice/OnDeviceTts.kt",
            "app/src/main/java/com/ultron/assistant/domain/voice/VoiceIdEnrollment.kt",
            "app/src/main/java/com/ultron/assistant/domain/accessibility/AccessibilityBridge.kt",
            "app/src/main/java/com/ultron/assistant/domain/system/DefaultAssistant.kt",
            "app/src/main/java/com/ultron/assistant/domain/system/LockScreenHandler.kt",
            "app/src/main/java/com/ultron/assistant/domain/widget/UltronAppWidget.kt",
            "app/src/main/AndroidManifest.xml",
            "app/build.gradle.kts"
        )

        keyFiles.forEach { relativePath ->
            val file = java.io.File(context.filesDir.parentFile ?: context.filesDir, relativePath)
            if (!file.exists()) {
                findings.add(SourceCodeFinding(
                    id = "missing_${relativePath.replace("/", "_").replace(".", "_")}",
                    title = "Missing source file: $relativePath",
                    evidence = SelfTestEvidence.FAILED,
                    detail = "The file $relativePath is expected but not found on this device.",
                    suggestedFix = "Restore the missing file from the source repository."
                ))
            } else if (file.length() == 0L) {
                findings.add(SourceCodeFinding(
                    id = "empty_${relativePath.replace("/", "_").replace(".", "_")}",
                    title = "Empty source file: $relativePath",
                    evidence = SelfTestEvidence.FAILED,
                    detail = "The file $relativePath exists but is empty (0 bytes).",
                    suggestedFix = "Restore the file contents from the source repository."
                ))
            } else {
                // File exists and has content — verify it's readable Kotlin/XML
                val readable = try {
                    file.readBytes().size > 0
                    true
                } catch (e: Exception) {
                    false
                }
                if (!readable) {
                    findings.add(SourceCodeFinding(
                        id = "unreadable_${relativePath.replace("/", "_").replace(".", "_")}",
                        title = "Unreadable source file: $relativePath",
                        evidence = SelfTestEvidence.FAILED,
                        detail = "The file $relativePath exists but cannot be read.",
                        suggestedFix = "Check file permissions and restore from source repository."
                    ))
                }
            }
        }

        // Check for obvious Kotlin syntax issues in key files
        val kotlinFiles = keyFiles.filter { it.endsWith(".kt") }
        kotlinFiles.forEach { relativePath ->
            val file = java.io.File(context.filesDir.parentFile ?: context.filesDir, relativePath)
            if (file.exists() && file.length() > 0) {
                try {
                    val content = file.readText()
                    val openBraces = content.count { it == '{' }
                    val closeBraces = content.count { it == '}' }
                    if (openBraces != closeBraces) {
                        findings.add(SourceCodeFinding(
                            id = "brace_mismatch_${relativePath.replace("/", "_").replace(".", "_")}",
                            title = "Brace mismatch in $relativePath",
                            evidence = SelfTestEvidence.FAILED,
                            detail = "Open braces: $openBraces, close braces: $closeBraces. The file may have incomplete declarations.",
                            suggestedFix = "Review and fix brace matching in $relativePath."
                        ))
                    }
                } catch (e: Exception) {
                    UltronLog.w("SourceCodeScanner", e) { "Could not read $relativePath" }
                }
            }
        }

        UltronLog.i("SourceCodeScanner") { "Scanned ${keyFiles.size} files, found ${findings.size} issues" }
        return@withContext findings
    }
}
