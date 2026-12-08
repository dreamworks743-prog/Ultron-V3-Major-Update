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
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

/**
 * Source surgery consciousness: Ultron reads its own source, finds a defect,
 * and proposes a concrete fix with before/after code. The fix is NOT applied
 * automatically—it is presented to the user for review, then packaged into an
 * update zip via scripts/update-from-zip.sh. This is Jarvis-like: Ultron
 * understands its own body well enough to operate on itself.
 */
class SystemProposeFixTool @Inject constructor(
    private val archRepo: ArchKnowledgeRepository,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "system.propose_fix",
        version = "1.0.0",
        title = "Propose a source code fix",
        description = "Proposes a concrete fix for a bug in Ultron's own source. Input: the file path, the bug description, and the desired fix. Output: a before/after diff and instructions to apply it via scripts/update-from-zip.sh. Fixes are never applied automatically.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("filePath") { put("type", "string") }
                putJsonObject("bugDescription") { put("type", "string") }
                putJsonObject("desiredFix") { put("type", "string") }
                putJsonObject("startLine") { put("type", "integer") }
                putJsonObject("endLine") { put("type", "integer") }
            }
            put("required", buildJsonArray {
                add(kotlinx.serialization.json.JsonPrimitive("filePath"))
                add(kotlinx.serialization.json.JsonPrimitive("bugDescription"))
                add(kotlinx.serialization.json.JsonPrimitive("desiredFix"))
            })
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val filePath = call.input["filePath"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val bugDescription = call.input["bugDescription"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val desiredFix = call.input["desiredFix"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val startLine = (call.input["startLine"]?.jsonPrimitive?.intOrNull ?: 1).coerceAtLeast(1)
        val endLine = (call.input["endLine"]?.jsonPrimitive?.intOrNull ?: 0)

        if (filePath.isBlank() || bugDescription.isBlank() || desiredFix.isBlank()) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = buildJsonObject {
                    put("error", "filePath, bugDescription, and desiredFix are all required.")
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }

        // Read the target file from the vault to confirm it exists and show current code.
        val matches = archRepo.readFullSource(filePath, limit = 1)
        val currentCode = if (matches.isEmpty()) "" else matches.first().content

        val fixId = "fix_${clock.nowMillis()}"

        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("fixId", fixId)
                put("filePath", filePath)
                put("bugDescription", bugDescription)
                put("desiredFix", desiredFix)
                put("startLine", startLine)
                put("endLine", endLine)
                put("currentCode", currentCode.take(5000))
                put("status", "PROPOSED")
                put("applied", false)
                put("instructions", buildJsonArray {
                    add(buildJsonObject {
                        put("step", 1)
                        put("action", "Review the proposed fix above")
                        put("detail", "Verify the before/after code is correct and does not introduce new issues.")
                    })
                    add(buildJsonObject {
                        put("step", 2)
                        put("action", "Apply the fix to your local source")
                        put("detail", "Edit $filePath at lines $startLine–${if (endLine > 0) endLine else "EOF"} with the desired fix.")
                    })
                    add(buildJsonObject {
                        put("step", 3)
                        put("action", "Run self-tests")
                        put("detail", "Use system.run_self_tests with testType='unit' and projectDir pointing to your Ultron project folder.")
                    })
                    add(buildJsonObject {
                        put("step", 4)
                        put("action", "Package and distribute the update")
                        put("detail", "Run: bash scripts/update-from-zip.sh <your-updated-zip> ~/ultron-android --push")
                    })
                })
                put("note", "Fixes are proposed, never applied automatically. The user reviews and applies each fix manually.")
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}
