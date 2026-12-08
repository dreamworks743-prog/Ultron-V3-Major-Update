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
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

class SystemArchitectureTool @Inject constructor(
    private val archRepo: ArchKnowledgeRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "system.architecture_lookup",
        version = "1.0.0",
        title = "Look up Ultron internal architecture",
        description = "Searches Ultron's internal architecture knowledge index for modules, layers, and relationships.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string") }
            }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val query = call.input["query"]?.jsonPrimitive?.content.orEmpty()
        val overview = archRepo.overview()
        val hits = archRepo.searchArchitecture(query, limit = 12)
        val sourcePreviews = archRepo.readFullSource(query, limit = 3).associateBy { it.path }
        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("version", "${overview.versionName} (${overview.versionCode})")
                put("indexedModules", overview.indexedModules)
                put("unitTestFiles", overview.unitTestCount)
                put("hint", "Call system.read_source with any path or symbol to read the full source file.")
                put("layers", buildJsonObject {
                    overview.layerCounts.forEach { (k, v) -> put(k, v) }
                })
                put("matches", buildJsonArray {
                    hits.forEach { hit ->
                        addJsonObject {
                            put("path", hit.filePath)
                            put("symbol", hit.symbolName)
                            put("layer", hit.moduleLayer)
                            put("summary", hit.summary)
                            put("dependencies", hit.dependenciesJson)
                            sourcePreviews[hit.filePath]?.let { src ->
                                put("preview", src.content.take(1500))
                            }
                        }
                    }
                })
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
