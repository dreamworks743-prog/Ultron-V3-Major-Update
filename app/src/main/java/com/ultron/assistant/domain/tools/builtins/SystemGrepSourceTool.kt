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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject
import kotlin.text.Regex

/**
 * Cross-file source search for Source Consciousness. Ultron can grep its own
 * bundled source for symbols, patterns, TODO comments, hardcoded strings,
 * error codes, or any text pattern—across every bundled Kotlin/Gradle/Manifest
 * file—returning file:line matches with context.
 */
class SystemGrepSourceTool @Inject constructor(
    private val archRepo: ArchKnowledgeRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "system.grep_source",
        version = "1.0.0",
        title = "Grep Ultron source code",
        description = "Searches Ultron's bundled source vault for a regex or literal pattern across all files, returning file:line matches with surrounding context. Use this to find every reference to a symbol, error code, permission, or TODO.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("pattern") { put("type", "string") }
                putJsonObject("isRegex") { put("type", "boolean") }
                putJsonObject("contextLines") { put("type", "integer") }
                putJsonObject("maxMatches") { put("type", "integer") }
            }
            put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("pattern")) })
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 15,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val pattern = call.input["pattern"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (pattern.isBlank()) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = buildJsonObject {
                    put("error", "pattern is required")
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }

        val isRegex = call.input["isRegex"]?.jsonPrimitive?.booleanOrNull ?: false
        val contextLines = (call.input["contextLines"]?.jsonPrimitive?.intOrNull ?: 2).coerceIn(0, 10)
        val maxMatches = (call.input["maxMatches"]?.jsonPrimitive?.intOrNull ?: 50).coerceIn(1, 200)

        val regex = if (isRegex) {
            runCatching { Regex(pattern) }.getOrDefault(Regex(Regex.escape(pattern)))
        } else {
            Regex(Regex.escape(pattern))
        }

        val files = archRepo.readFullSource("*", limit = 200)
        val matches = mutableListOf<Map<String, Any?>>()
        var totalMatchCount = 0

        for (file in files) {
            if (totalMatchCount >= maxMatches) break
            val lines = file.content.lines()
            val fileMatches = mutableListOf<Map<String, Any?>>()
            for ((idx, line) in lines.withIndex()) {
                if (totalMatchCount >= maxMatches) break
                val matchResult = regex.find(line)
                if (matchResult != null) {
                    totalMatchCount++
                    val contextStart = (idx - contextLines).coerceAtLeast(0)
                    val contextEnd = (idx + contextLines + 1).coerceAtMost(lines.size)
                    val context = lines.subList(contextStart, contextEnd)
                        .mapIndexed { cIdx, cLine ->
                            val prefix = if (contextStart + cIdx == idx) ">> " else "   "
                            "${contextStart + cIdx + 1}:$prefix$cLine"
                        }
                        .joinToString("\n")
                    fileMatches += mapOf(
                        "lineNumber" to idx + 1,
                        "line" to line,
                        "match" to matchResult.value,
                        "context" to context
                    )
                }
            }
            if (fileMatches.isNotEmpty()) {
                matches += mapOf(
                    "path" to file.path,
                    "symbol" to file.symbol,
                    "layer" to file.layer,
                    "matchCount" to fileMatches.size,
                    "matches" to fileMatches
                )
            }
        }

        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("pattern", pattern)
                put("isRegex", isRegex)
                put("totalMatchCount", totalMatchCount)
                put("filesWithMatches", matches.size)
                put("results", buildJsonArray {
                    matches.forEach { r ->
                        addJsonObject {
                            put("path", r["path"]?.toString().orEmpty())
                            put("symbol", r["symbol"]?.toString().orEmpty())
                            put("layer", r["layer"]?.toString().orEmpty())
                            put("matchCount", (r["matchCount"] as? Number)?.toInt() ?: 0)
                            put("matches", buildJsonArray {
                                (r["matches"] as List<Map<String, Any?>>).forEach { m ->
                                    addJsonObject {
                                        put("lineNumber", (m["lineNumber"] as? Number)?.toInt() ?: 0)
                                        put("line", m["line"]?.toString().orEmpty())
                                        put("match", m["match"]?.toString().orEmpty())
                                        put("context", m["context"]?.toString().orEmpty())
                                    }
                                }
                            })
                        }
                    }
                })
                put("hint", "Use system.read_source_full with a path to read any matched file completely with line numbers.")
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
