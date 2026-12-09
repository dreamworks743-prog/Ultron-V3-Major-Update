package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.DeviceActionResult
import com.ultron.assistant.domain.tools.DeviceGateway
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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

/** Builds the standard success/failure pair so every tool reports identically. */
private fun result(
    call: ToolCall,
    toolId: String,
    started: Long,
    finished: Long,
    res: DeviceActionResult,
    extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}
): ToolResult = if (res.ok) {
    ToolResult(
        callId = call.callId,
        toolId = toolId,
        status = ToolStatus.SUCCESS,
        data = buildJsonObject {
            put("message", res.message)
            res.detail?.let { put("detail", it) }
            extra()
        },
        evidence = buildJsonObject { res.detail?.let { put("reference", it) } },
        startedAt = started,
        finishedAt = finished
    )
} else {
    ToolResult(
        callId = call.callId,
        toolId = toolId,
        status = ToolStatus.FAILED,
        data = buildJsonObject { put("message", res.message) },
        error = ToolError("$toolId.failed", res.message, "execute"),
        startedAt = started,
        finishedAt = finished
    )
}

class ContactsSearchTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "contacts.search",
        version = "1.0.0",
        title = "Search contacts",
        description = "Searches the phone's address book by name and returns matching names with phone numbers.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string"); put("description", "Name or part of a name") }
                putJsonObject("limit") { put("type", "integer") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("query")) })
        },
        requiredPermissions = listOf("contacts.read"),
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val query = call.input["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val limit = (call.input["limit"]?.jsonPrimitive?.intOrNull ?: 5).coerceIn(1, 20)
        val found = device.searchContacts(query, limit)
        return found.fold(
            onSuccess = { matches ->
                ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.SUCCESS,
                    data = buildJsonObject {
                        put("count", matches.size)
                        put(
                            "contacts",
                            buildJsonArray {
                                matches.forEach { m ->
                                    add(buildJsonObject {
                                        put("name", m.name)
                                        put("number", m.number)
                                    })
                                }
                            }
                        )
                    },
                    evidence = buildJsonObject { put("matched", matches.size) },
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            },
            onFailure = { err ->
                ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.FAILED,
                    data = JsonObject(emptyMap()),
                    error = ToolError("contacts.search_failed", err.message ?: "Contacts lookup failed", "execute"),
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            }
        )
    }
}

class PhoneCallTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "phone.call",
        version = "1.0.0",
        title = "Call a contact",
        description = "Calls a contact by name or dials a raw phone number. Falls back to opening the dialer when the Phone permission is not granted.",
        risk = RiskLevel.EXTERNAL,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("name_or_number") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("name_or_number")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val target = call.input["name_or_number"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val res = device.call(target)
        return result(call, manifest.id, started, clock.nowMillis(), res)
    }
}

class CommsSendMessageTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "comms.send_message",
        version = "1.0.0",
        title = "Send a message",
        description = "Sends an SMS, a WhatsApp message, an email, or opens the share sheet, addressed by contact name or number.",
        risk = RiskLevel.EXTERNAL,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("to") { put("type", "string"); put("description", "Contact name or phone number") }
                putJsonObject("message") { put("type", "string") }
                putJsonObject("channel") {
                    put("type", "string")
                    put("description", "sms (default), whatsapp, email, or share")
                }
            }
            put("required", buildJsonArray {
                add(JsonPrimitive("to"))
                add(JsonPrimitive("message"))
            })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 15,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val to = call.input["to"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val message = call.input["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val channel = call.input["channel"]?.jsonPrimitive?.contentOrNull
        val res = device.sendMessage(to, message, channel)
        return result(call, manifest.id, started, clock.nowMillis(), res) {
            put("channel", channel ?: "sms")
        }
    }
}

class DeviceControlTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "device.control",
        version = "1.0.0",
        title = "Control the phone",
        description = "Changes volume, brightness, ringer mode, Do Not Disturb, or sends media play/pause/next keys.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("action") {
                    put("type", "string")
                    put(
                        "description",
                        "volume_up, volume_down, set_volume, mute, unmute, ringer_silent, ringer_vibrate, " +
                            "ringer_normal, play, pause, next, previous, brightness, dnd_on, dnd_off"
                    )
                }
                putJsonObject("value") {
                    put("type", "integer")
                    put("description", "Percentage 0-100 for set_volume and brightness")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("action")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val action = call.input["action"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val value = call.input["value"]?.jsonPrimitive?.intOrNull
        val res = device.controlDevice(action, value)
        return result(call, manifest.id, started, clock.nowMillis(), res) {
            put("action", action)
        }
    }
}

class CalendarManageTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "calendar.manage",
        version = "1.0.0",
        title = "Create a calendar event",
        description = "Opens the system calendar with a new event prefilled (title, start, duration, location). The user confirms Save in the calendar app.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("title") { put("type", "string") }
                putJsonObject("start_millis") {
                    put("type", "integer")
                    put("description", "Epoch millis. Omit to start one hour from now.")
                }
                putJsonObject("duration_minutes") { put("type", "integer") }
                putJsonObject("location") { put("type", "string") }
                putJsonObject("all_day") { put("type", "boolean") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("title")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val title = call.input["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val start = call.input["start_millis"]?.jsonPrimitive?.longOrNull
        val duration = call.input["duration_minutes"]?.jsonPrimitive?.intOrNull ?: 60
        val location = call.input["location"]?.jsonPrimitive?.contentOrNull
        val allDay = call.input["all_day"]?.jsonPrimitive?.booleanOrNull ?: false
        val res = device.manageCalendar(title, start, duration, location, allDay)
        return result(call, manifest.id, started, clock.nowMillis(), res) {
            put("title", title)
            put("duration_minutes", duration)
        }
    }
}

class NavigationMapsTool @Inject constructor(
    private val device: DeviceGateway,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "navigation.maps",
        version = "1.0.0",
        title = "Navigate or search the map",
        description = "Starts turn-by-turn driving navigation or opens a map search for a destination.",
        risk = RiskLevel.EXTERNAL,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("destination") { put("type", "string") }
                putJsonObject("mode") {
                    put("type", "string")
                    put("description", "drive for turn-by-turn navigation, otherwise a map search")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("destination")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 10,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val destination = call.input["destination"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val mode = call.input["mode"]?.jsonPrimitive?.contentOrNull
        val res = device.navigateTo(destination, mode)
        return result(call, manifest.id, started, clock.nowMillis(), res)
    }
}
