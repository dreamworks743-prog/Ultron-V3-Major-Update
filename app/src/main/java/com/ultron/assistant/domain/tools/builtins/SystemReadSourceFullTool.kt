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

/**
 * Full Source Consciousness tool: reads COMPLETE, secret-redacted source files
 * line by line from Ultron's bundled Source Vault. No excerpt caps, no 3-file
 * limits—this is Ultron seeing its own body in full detail, the foundation of
 * Jarvis-like self-awareness.
 *
 * Pass `query="*"` to list all bundled source paths. Pass a filename, symbol,
 * or topic to read the matching file(s) in full with line numbers.
 */
class SystemReadSourceFullTool @Inject constructor(
    private val archRepo: ArchKnowledgeRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "system.read_source_full",
        version = "1.0.0",
        title = "Read Ultron full source (consciousness)",
        description = "Reads complete secret-redacted Kotlin/Gradle/Manifest source files from Ultron's bundled Source Vault with line numbers. Use query='*' to list all files. This is Ultron's full self-view—no excerpt caps, no artificial limits.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string") }
                putJsonObject("startLine") { put("type", "integer") }
                putJsonObject("maxLines") { put("type", "integer") }
                putJsonObject("includeHidden") { put("type", "boolean") }
            }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 15,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val query = call.input["query"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val startLine = (call.input["startLine"]?.jsonPrimitive?.intOrNull ?: 1).coerceAtLeast(1)
        val maxLines = (call.input["maxLines"]?.jsonPrimitive?.intOrNull ?: 2000).coerceIn(1, 10000)

        if (query.isBlank() || query == "*") {
            val paths = archRepo.allSourcePaths()
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject {
                    put("totalFiles", paths.size)
                    put("fullSourceVault", true)
                    put("files", buildJsonArray { paths.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
                    put("hint", "Pass a path or symbol (e.g. 'RunExecutor.kt', 'system.read_source_full') to read that file in full with line numbers.")
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }

        val matches = archRepo.readFullSource(query, limit = 25)
        if (matches.isEmpty()) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject {
                    put("query", query)
                    put("matchCount", 0)
                    put("sources", buildJsonArray {})
                    put("hint", "No matching source file found. Try query='*' to list all bundled files, or use a filename/symbol like 'ChatViewModel' or 'RunExecutor.kt'.")
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }

        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("query", query)
                put("matchCount", matches.size)
                put("fullSourceVault", true)
                put("sources", buildJsonArray {
                    matches.forEach { file ->
                        val lines = file.content.lines()
                        val totalLines = lines.size
                        val zeroStart = (startLine - 1).coerceAtMost(totalLines.coerceAtLeast(1) - 1)
                        val endExclusive = (zeroStart + maxLines).coerceAtMost(totalLines)
                        val slice = if (totalLines == 0) "" else
                            lines.subList(zeroStart, endExclusive)
                                .mapIndexed { idx, line -> "${zeroStart + idx + 1}: $line" }
                                .joinToString("\n")
                        addJsonObject {
                            put("path", file.path)
                            put("symbol", file.symbol)
                            put("layer", file.layer)
                            put("sha", file.sha)
                            put("totalLines", totalLines)
                            put("showingLines", "${zeroStart + 1}..$endExclusive")
                            put("content", slice)
                            put("hasMore", endExclusive < totalLines)
                        }
                    }
                })
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
