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
 * Lets Ultron inspect its own bundled sanitized read-only source files
 * from the build-time Source Vault by filename, path, symbol, or keyword.
 */
class SystemReadSourceTool @Inject constructor(
    private val archRepo: ArchKnowledgeRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "system.read_source",
        version = "1.0.0",
        title = "Read Ultron source file",
        description = "Reads complete sanitized read-only Kotlin/Gradle/Manifest source files from Ultron's bundled Source Vault (pass query='*' to list all file paths, or pass a filename/symbol/topic like 'GeminiAdapter' or 'RunExecutor.kt').",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string") }
                putJsonObject("startLine") { put("type", "integer") }
                putJsonObject("maxLines") { put("type", "integer") }
            }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val query = call.input["query"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val startLine = (call.input["startLine"]?.jsonPrimitive?.intOrNull ?: 1).coerceAtLeast(1)
        val maxLines = (call.input["maxLines"]?.jsonPrimitive?.intOrNull ?: 250).coerceIn(20, 500)

        if (query.isBlank() || query == "*") {
            val paths = archRepo.allSourcePaths()
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject {
                    put("totalFiles", paths.size)
                    put("files", buildJsonArray { paths.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }

        val matches = archRepo.readFullSource(query, limit = 10)
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("query", query)
                put("matchCount", matches.size)
                put("sources", buildJsonArray {
                    matches.forEach { file ->
                        val lines = file.content.lines()
                        val zeroStart = (startLine - 1).coerceAtMost(lines.size)
                        val endExclusive = (zeroStart + maxLines).coerceAtMost(lines.size)
                        val slice = lines.subList(zeroStart, endExclusive)
                            .mapIndexed { idx, line -> "${zeroStart + idx + 1}: $line" }
                            .joinToString("\n")
                        addJsonObject {
                            put("path", file.path)
                            put("symbol", file.symbol)
                            put("layer", file.layer)
                            put("sha", file.sha)
                            put("totalLines", file.lineCount)
                            put("showingLines", "${zeroStart + 1}..$endExclusive")
                            put("content", slice)
                        }
                    }
                })
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
