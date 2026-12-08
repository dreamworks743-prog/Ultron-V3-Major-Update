package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.gallery.ImageGeneratorService
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolError
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

/**
 * Autonomously generates an image from a prompt and saves it to
 * `Pictures/Ultron` through MediaStore. The tool is reversible (the user can
 * delete the image), so it asks once per conversation under the default policy.
 */
class GenerateImageTool @Inject constructor(
    private val generator: ImageGeneratorService,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "gallery.generate_image",
        version = "1.0.0",
        title = "Generate an image",
        description = "Creates an image from a text prompt and saves it to the device gallery under Pictures/Ultron.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("prompt") { put("type", "string") }
                putJsonObject("aspect_ratio") {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        listOf("1:1", "16:9", "9:16", "4:3", "3:4").forEach { add(JsonPrimitive(it)) }
                    })
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("prompt")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 120,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val prompt = call.input["prompt"]?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty().trim()
        val aspect = call.input["aspect_ratio"]?.let { (it as? JsonPrimitive)?.contentOrNull } ?: "1:1"
        if (prompt.isBlank()) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("gallery.empty_prompt", "prompt is empty", "execute"),
                startedAt = started,
                finishedAt = started
            )
        }
        return generator.generate(prompt, aspect).fold(
            onSuccess = { image ->
                ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.SUCCESS,
                    data = buildJsonObject {
                        put("saved_to", "Pictures/Ultron/${image.file.name}")
                        put("path", image.file.absolutePath)
                        put("content_uri", image.mediaUri?.toString() ?: "")
                        put("width", image.width)
                        put("height", image.height)
                        put("engine", image.engine)
                        put("prompt", image.prompt)
                    },
                    evidence = buildJsonObject {
                        put("file_name", image.file.name)
                        image.mediaUri?.let { put("media_uri", it.toString()) }
                    },
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            },
            onFailure = { error ->
                ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.FAILED,
                    data = JsonObject(emptyMap()),
                    error = ToolError("gallery.generate_failed", error.message ?: "Image generation failed", "execute", retryable = true),
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            }
        )
    }
}
