package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.accessibility.AccessibilityAction
import com.ultron.assistant.domain.accessibility.AccessibilityActionKind
import com.ultron.assistant.domain.accessibility.AccessibilityBridge
import com.ultron.assistant.domain.accessibility.MacroRecorder
import com.ultron.assistant.domain.accessibility.ProtectedContent
import com.ultron.assistant.domain.accessibility.ScreenSnapshot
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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

private fun screenFail(
    call: ToolCall,
    toolId: String,
    started: Long,
    now: Long,
    code: String,
    message: String
): ToolResult = ToolResult(
    callId = call.callId,
    toolId = toolId,
    status = ToolStatus.FAILED,
    data = buildJsonObject { put("message", message) },
    error = ToolError(code, message, "execute"),
    startedAt = started,
    finishedAt = now
)

/**
 * Eyes: a compact, numbered snapshot of the visible screen. Numbered ids are
 * what the model may target with screen.act; they are only valid for this
 * snapshot, and a stale id is refused rather than guessed.
 */
class ScreenObserveTool @Inject constructor(
    private val bridge: AccessibilityBridge,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "screen.observe",
        version = "1.0.0",
        title = "Look at the screen",
        description = "Captures the visible UI as a numbered list of elements (text, type, clickable, editable, bounds). Password fields are masked. Use these ids with screen.act.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("limit") { put("type", "integer") }
                putJsonObject("screenshot") { put("type", "boolean") }
            }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 15,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        if (!bridge.isEnabled()) {
            return screenFail(
                call, manifest.id, started, clock.nowMillis(), "screen.disabled",
                "Accessibility is off. Ask the user to enable Ultron in Settings → Accessibility."
            )
        }
        val snapshot = bridge.snapshotScreen()
        val limit = (call.input["limit"]?.jsonPrimitive?.intOrNull ?: 60).coerceIn(1, 150)
        val nodes = snapshot.nodes.take(limit)
        val wantsShot = call.input["screenshot"]?.jsonPrimitive?.booleanOrNull == true

        var screenshotPath: String? = null
        if (wantsShot) {
            bridge.takeScreenshot(nodes).onSuccess { screenshotPath = it.absolutePath }
        }

        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = ToolStatus.SUCCESS,
            data = buildJsonObject {
                put("package", snapshot.packageName)
                put("ui_hash", snapshot.uiHash)
                put("protected_content", snapshot.protectedContent)
                put("node_count", snapshot.nodes.size)
                screenshotPath?.let { put("screenshot", it) }
                put(
                    "elements",
                    buildJsonArray {
                        nodes.forEach { n ->
                            add(buildJsonObject {
                                put("id", n.nodeId)
                                put(
                                    "label",
                                    (n.text.ifBlank { n.contentDescription }).take(120)
                                )
                                put("type", n.className.substringAfterLast('.'))
                                if (n.viewId.isNotBlank()) put("view_id", n.viewId.substringAfterLast('/'))
                                put("clickable", n.isClickable)
                                put("editable", n.isEditable)
                                put("scrollable", n.isScrollable)
                                if (n.isChecked) put("checked", true)
                                if (n.isPassword) put("password", true)
                                n.bounds?.let { b ->
                                    put("center", buildJsonArray {
                                        add(JsonPrimitive(b.centerX()))
                                        add(JsonPrimitive(b.centerY()))
                                    })
                                }
                            })
                        }
                    }
                )
            },
            evidence = buildJsonObject {
                put("ui_hash", snapshot.uiHash)
                put("package", snapshot.packageName)
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }
}

/**
 * Hands: performs one approved action on the visible screen and verifies it by
 * comparing UI hashes. Refuses password fields, and refuses UPI/payment/
 * destructive screens unless the user explicitly confirmed this call.
 */
class ScreenActTool @Inject constructor(
    private val bridge: AccessibilityBridge,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "screen.act",
        version = "1.0.0",
        title = "Act on the screen",
        description = "Taps, types, scrolls, or presses back/home on the current screen using a node id from screen.observe. Verifies the result. Refuses password, payment and destructive actions.",
        risk = RiskLevel.SENSITIVE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("action") {
                    put("type", "string")
                    put(
                        "description",
                        "tap, type, scroll, swipe, back, home, recents, screenshot"
                    )
                }
                putJsonObject("node_id") { put("type", "integer") }
                putJsonObject("target_label") {
                    put("type", "string")
                    put("description", "Used when node_id is not known; must exactly match visible text")
                }
                putJsonObject("text") { put("type", "string") }
                putJsonObject("confirm_sensitive") {
                    put("type", "boolean")
                    put("description", "Only true when the user explicitly approved this exact action")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("action")) })
        },
        approval = ApprovalMode.ALWAYS,
        timeoutSeconds = 30,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        if (!bridge.isEnabled()) {
            return screenFail(
                call, manifest.id, started, clock.nowMillis(), "screen.disabled",
                "Accessibility is off. Ask the user to enable Ultron in Settings → Accessibility."
            )
        }
        val actionName = call.input["action"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
        val kind = when (actionName) {
            "tap", "click" -> AccessibilityActionKind.TAP
            "type", "input" -> AccessibilityActionKind.TYPE
            "scroll" -> AccessibilityActionKind.SCROLL
            "swipe" -> AccessibilityActionKind.SWIPE
            "back" -> AccessibilityActionKind.BACK
            "home" -> AccessibilityActionKind.HOME
            "recents" -> AccessibilityActionKind.RECENTS
            "screenshot" -> AccessibilityActionKind.SCREENSHOT
            else -> return screenFail(
                call, manifest.id, started, clock.nowMillis(), "screen.bad_action",
                "Unknown action '$actionName'. Use tap, type, scroll, swipe, back, home, recents, or screenshot."
            )
        }

        if (kind == AccessibilityActionKind.SCREENSHOT) {
            val shot = bridge.takeScreenshot()
            return shot.fold(
                onSuccess = { file ->
                    ToolResult(
                        callId = call.callId,
                        toolId = manifest.id,
                        status = ToolStatus.SUCCESS,
                        data = buildJsonObject {
                            put("message", "Screenshot saved.")
                            put("path", file.absolutePath)
                            put("bytes", file.length())
                        },
                        evidence = buildJsonObject { put("path", file.absolutePath) },
                        startedAt = started,
                        finishedAt = clock.nowMillis()
                    )
                },
                onFailure = { err ->
                    screenFail(call, manifest.id, started, clock.nowMillis(), "screen.screenshot_failed",
                        err.message ?: "Screenshot failed.")
                }
            )
        }

        val snapshot: ScreenSnapshot = bridge.snapshotScreen()
        val nodeId = call.input["node_id"]?.jsonPrimitive?.intOrNull
        val targetLabel = call.input["target_label"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val node = snapshot.nodes.firstOrNull { nodeId != null && it.nodeId == nodeId }
            ?: snapshot.nodes.firstOrNull { targetLabel.isNotBlank() && it.text.equals(targetLabel, ignoreCase = true) }
            ?: snapshot.nodes.firstOrNull {
                targetLabel.isNotBlank() && it.contentDescription.equals(targetLabel, ignoreCase = true)
            }
            ?: if (kind in GLOBAL_KINDS) null else return screenFail(
                call, manifest.id, started, clock.nowMillis(), "screen.target_missing",
                "No element matched. Call screen.observe again and use a current id."
            )

        if (node?.isPassword == true) {
            return screenFail(
                call, manifest.id, started, clock.nowMillis(), "screen.password",
                "Ultron never types into or taps password fields."
            )
        }

        val protectedHit = node?.let { ProtectedContent.reason(it.text + " " + it.contentDescription) }
        val screenProtected = snapshot.protectedContent
        val confirmed = call.input["confirm_sensitive"]?.jsonPrimitive?.booleanOrNull == true
        if (!confirmed && (protectedHit != null || screenProtected)) {
            val reason = protectedHit ?: "payment/OTP"
            return screenFail(
                call, manifest.id, started, clock.nowMillis(), "screen.sensitive",
                "This screen looks like a $reason flow. Ultron needs the user to confirm this exact action before touching it."
            )
        }

        val target = AccessibilityAction(
            nodeId = node?.nodeId ?: -1,
            kind = kind,
            label = node?.text?.ifBlank { node.contentDescription } ?: targetLabel.ifBlank { actionName },
            bounds = node?.bounds,
            text = call.input["text"]?.jsonPrimitive?.contentOrNull
        )
        if (kind == AccessibilityActionKind.TYPE && target.text.isNullOrBlank()) {
            return screenFail(
                call, manifest.id, started, clock.nowMillis(), "screen.no_text",
                "Provide the text to type."
            )
        }

        val result = bridge.executeAction(target)
        return if (result.success) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject { put("message", result.message) },
                evidence = buildJsonObject {
                    put("before_hash", snapshot.uiHash)
                    put("after_hash", bridge.lastUiHash())
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            screenFail(call, manifest.id, started, clock.nowMillis(), "screen.action_failed", result.message)
        }
    }

    private companion object {
        val GLOBAL_KINDS = setOf(
            AccessibilityActionKind.BACK,
            AccessibilityActionKind.HOME,
            AccessibilityActionKind.RECENTS
        )
    }
}

class MacroRecordTool @Inject constructor(
    private val recorder: MacroRecorder,
    private val bridge: AccessibilityBridge,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "macro.record",
        version = "1.0.0",
        title = "Record or manage a macro",
        description = "Starts or stops recording the user's taps into a named skill, saves the captured steps, or lists and deletes saved skills.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("action") {
                    put("type", "string")
                    put("description", "start, stop, save, list, delete")
                }
                putJsonObject("name") { put("type", "string") }
                putJsonObject("description") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("action")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 20,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val action = call.input["action"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
        val name = call.input["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val description = call.input["description"]?.jsonPrimitive?.contentOrNull

        if (action == "start" && !bridge.isEnabled()) {
            return screenFail(
                call, manifest.id, started, clock.nowMillis(), "macro.disabled",
                "Macro recording needs Accessibility enabled first."
            )
        }
        return when (action) {
            "start" -> {
                if (name.isBlank()) {
                    return screenFail(call, manifest.id, started, clock.nowMillis(), "macro.no_name",
                        "Give the macro a name, e.g. 'order coffee'.")
                }
                recorder.startRecording(name)
                ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.SUCCESS,
                    data = buildJsonObject {
                        put("message", "Recording '$name'. Perform the steps now, then ask me to stop and save.")
                    },
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            }
            "stop", "save" -> {
                val captured = recorder.stopRecording()
                if (captured.isEmpty()) {
                    return screenFail(call, manifest.id, started, clock.nowMillis(), "macro.empty",
                        "No steps were recorded. Start recording, perform the steps, then save.")
                }
                val skill = recorder.saveMacroAsSkill(
                    name = name.ifBlank { "recorded_${System.currentTimeMillis()}" },
                    events = captured,
                    description = description
                )
                ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.SUCCESS,
                    data = buildJsonObject {
                        put("message", "Saved skill '${skill.name}' with ${skill.events.size} steps.")
                        put("skill_id", skill.id)
                        put("steps", skill.events.size)
                    },
                    evidence = buildJsonObject { put("skill_id", skill.id) },
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            }
            "list" -> {
                val skills = recorder.listSkills()
                ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.SUCCESS,
                    data = buildJsonObject {
                        put("count", skills.size)
                        put(
                            "skills",
                            buildJsonArray {
                                skills.forEach { s ->
                                    add(buildJsonObject {
                                        put("name", s.name)
                                        put("steps", s.events.size)
                                        s.description?.let { put("description", it) }
                                    })
                                }
                            }
                        )
                    },
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            }
            "delete" -> {
                val deleted = recorder.deleteSkill(name)
                if (!deleted) {
                    screenFail(call, manifest.id, started, clock.nowMillis(), "macro.not_found",
                        "No saved skill is named '$name'.")
                } else {
                    ToolResult(
                        callId = call.callId,
                        toolId = manifest.id,
                        status = ToolStatus.SUCCESS,
                        data = buildJsonObject { put("message", "Deleted skill '$name'.") },
                        evidence = buildJsonObject { put("skill", name) },
                        startedAt = started,
                        finishedAt = clock.nowMillis()
                    )
                }
            }
            else -> screenFail(call, manifest.id, started, clock.nowMillis(), "macro.bad_action",
                "Unknown action '$action'. Use start, stop, save, list, or delete.")
        }
    }
}

class MacroRunTool @Inject constructor(
    private val recorder: MacroRecorder,
    private val bridge: AccessibilityBridge,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "macro.run",
        version = "1.0.0",
        title = "Replay a saved skill",
        description = "Replays a saved macro skill by name, finding each recorded element again and verifying every step.",
        risk = RiskLevel.SENSITIVE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("name") { put("type", "string") }
                putJsonObject("confirm_sensitive") { put("type", "boolean") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("name")) })
        },
        approval = ApprovalMode.ALWAYS,
        timeoutSeconds = 120,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        if (!bridge.isEnabled()) {
            return screenFail(call, manifest.id, started, clock.nowMillis(), "macro.disabled",
                "Accessibility is off, so I cannot replay a skill.")
        }
        val name = call.input["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val skill = recorder.findSkill(name) ?: return screenFail(
            call, manifest.id, started, clock.nowMillis(), "macro.not_found",
            "No saved skill matches '$name'. Ask me to list skills."
        )
        val result = recorder.executeMacro(skill)
        val ok = result.failed == 0 && result.succeeded == result.totalEvents
        return if (ok) {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.SUCCESS,
                data = buildJsonObject {
                    put("message", "Replayed '${skill.name}': ${result.succeeded}/${result.totalEvents} steps verified.")
                },
                evidence = buildJsonObject {
                    put("skill_id", skill.id)
                    put("succeeded", result.succeeded)
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        } else {
            ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = buildJsonObject {
                    put("message", result.stopReason ?: "Replay stopped after ${result.succeeded} verified steps.")
                    put("succeeded", result.succeeded)
                    put("failed", result.failed)
                    put("total", result.totalEvents)
                },
                error = ToolError("macro.replay_failed", result.stopReason ?: "Replay failed", "execute"),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }
}
