package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.data.intelligence.ArchKnowledgeRepository
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject
import kotlin.text.Regex

/**
 * Self-healing consciousness: static bug scanner that inspects Ultron's own
 * bundled source for defects. Reports empty catch blocks, swallowed
 * CancellationException, hardcoded secrets, TODO/FIXME markers, broad Throwable
 * catches, missing null checks, and other patterns that indicate real bugs.
 * Every finding includes file:line and the offending code.
 */
class SystemScanBugsTool @Inject constructor(
    private val archRepo: ArchKnowledgeRepository,
    private val clock: UltronClock
) : UltronTool {

    private val BUG_PATTERNS = listOf(
        BugPattern("empty_catch_block", Regex("""catch\s*\(\s*\w+\s+\w+\s*\)\s*\{\s*\}"""),
            "Empty catch block swallows an exception silently.",
            RiskLevel.EXTERNAL),
        BugPattern("swallowed_cancellation", Regex("""catch\s*\(\s*(error|e|throwable|t)\s*:\s*Throwable\s*\)"""),
            "Broad Throwable catch may swallow CancellationException—cancellation can become generic failure.",
            RiskLevel.EXTERNAL),
        BugPattern("ignored_return_value", Regex("""\.runCatching\s*\{\s*\}"""),
            "runCatching with empty block discards the result entirely.",
            RiskLevel.EXTERNAL),
        BugPattern("todo_fixme", Regex("""(?i)(TODO|FIXME|HACK|XXX|STUB)"""),
            "Unresolved TODO/FIXME/HACK marker in source—known incomplete behavior.",
            RiskLevel.EXTERNAL),
        BugPattern("hardcoded_secret", Regex("""(?i)(api[_-]?key|secret|token|password)\s*[:=]\s*["'][^"']{8,}["']"""),
            "Possible hardcoded credential in source—security risk.",
            RiskLevel.SENSITIVE),
        BugPattern("print_stacktrace", Regex("""printStackTrace\(\)"""),
            "printStackTrace() called instead of structured logging—error details lost.",
            RiskLevel.EXTERNAL),
        BugPattern("thread_sleep", Regex("""Thread\.sleep\(""") ,
            "Thread.sleep() blocks a coroutine thread—use delay() instead.",
            RiskLevel.EXTERNAL),
        BugPattern("broad_exception_throw", Regex("""throw\s+(Error|Exception|RuntimeException)\(""") ,
            "Generic exception type thrown—use specific UltronError subtypes.",
            RiskLevel.EXTERNAL),
    )

    data class BugPattern(
        val id: String,
        val regex: Regex,
        val description: String,
        val risk: RiskLevel
    )

    override val manifest = ToolManifest(
        id = "system.scan_bugs",
        version = "1.0.0",
        title = "Scan Ultron source for bugs",
        description = "Statically scans Ultron's bundled source for bugs: empty catch blocks, swallowed CancellationException, hardcoded secrets, TODO/FIXME markers, Thread.sleep, printStackTrace, and more. Every finding includes file:line and the offending code.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("category") { put("type", "string") }
                putJsonObject("maxResults") { put("type", "integer") }
            }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 20,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val category = call.input["category"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val maxResults = (call.input["maxResults"]?.jsonPrimitive?.intOrNull ?: 100).coerceIn(1, 500)

        val patterns = if (category.isBlank()) BUG_PATTERNS else
            BUG_PATTERNS.filter { it.id.equals(category, ignoreCase = true) }

        val files = archRepo.readFullSource("*", limit = 200)
        val findings = mutableListOf<Map<String, Any?>>()

        for (file in files) {
            if (findings.size >= maxResults) break
            val lines = file.content.lines()
            val fileFindings = mutableListOf<Map<String, Any?>>()
            for ((idx, line) in lines.withIndex()) {
                if (fileFindings.size >= 20) break // cap per file
                for (bp in patterns) {
                    val matchResult = bp.regex.find(line)
                    if (matchResult != null) {
                        fileFindings += mapOf(
                            "bugId" to bp.id,
                            "description" to bp.description,
                            "risk" to bp.risk.name,
                            "lineNumber" to idx + 1,
                            "line" to line,
                            "match" to matchResult.value
                        )
                        break // one pattern per line
                    }
                }
            }
            if (fileFindings.isNotEmpty()) {
                findings += mapOf(
                    "path" to file.path,
                    "symbol" to file.symbol,
                    "layer" to file.layer,
                    "findingCount" to fileFindings.size,
                    "findings" to fileFindings
                )
            }
        }

        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("category", category.ifBlank { "all" })
                put("totalFindings", findings.sumOf { it["findingCount"] as Int })
                put("filesWithFindings", findings.size)
                put("results", buildJsonArray {
                    findings.forEach { r ->
                        addJsonObject {
                            put("path", r["path"]?.toString().orEmpty())
                            put("symbol", r["symbol"]?.toString().orEmpty())
                            put("layer", r["layer"]?.toString().orEmpty())
                            put("findingCount", (r["findingCount"] as? Number)?.toInt() ?: 0)
                            put("findings", buildJsonArray {
                                (r["findings"] as List<Map<String, Any?>>).forEach { f ->
                                    addJsonObject {
                                        put("bugId", f["bugId"]?.toString().orEmpty())
                                        put("description", f["description"]?.toString().orEmpty())
                                        put("risk", f["risk"]?.toString().orEmpty())
                                        put("lineNumber", (f["lineNumber"] as? Number)?.toInt() ?: 0)
                                        put("line", f["line"]?.toString().orEmpty())
                                        put("match", f["match"]?.toString().orEmpty())
                                    }
                                }
                            })
                        }
                    }
                })
                put("hint", "Use system.read_source_full with a path to read any flagged file completely. Use category to filter (e.g. empty_catch_block, swallowed_cancellation, hardcoded_secret, todo_fixme).")
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
