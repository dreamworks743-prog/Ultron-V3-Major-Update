package com.ultron.assistant.data.run

import com.ultron.assistant.core.database.entity.RunEventEntity
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.domain.model.RunEventType
import com.ultron.assistant.domain.run.RunTimelineEntry
import com.ultron.assistant.domain.run.TimelineSeverity
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject

class RunTimelineMapper @Inject constructor() {
    fun map(entity: RunEventEntity): RunTimelineEntry {
        val type = runCatching {
            RunEventType.valueOf(entity.type)
        }.getOrDefault(RunEventType.RUN_FAILED)

        val payload = runCatching {
            UltronJson.parseToJsonElement(entity.payloadJson).jsonObject
        }.getOrDefault(JsonObject(emptyMap()))

        return RunTimelineEntry(
            id = entity.seq,
            runId = entity.runId,
            sequence = entity.seq,
            type = type,
            createdAt = entity.createdAt,
            summary = summary(type, payload),
            detail = detail(payload),
            stage = payload.string("stage"),
            severity = severity(type)
        )
    }

    private fun summary(
        type: RunEventType,
        payload: JsonObject
    ): String = when (type) {
        RunEventType.RUN_STARTED -> "Run started"
        RunEventType.RUN_STATE_CHANGED ->
            "State changed to ${payload.string("state") ?: "unknown"}"
        RunEventType.MESSAGE_DELTA -> "Model response streamed"
        RunEventType.MESSAGE_COMPLETED -> "Model response completed"
        RunEventType.TOOL_PROPOSED ->
            "Proposed ${payload.string("toolId") ?: "tool"}"
        RunEventType.TOOL_AWAITING_APPROVAL -> "Waiting for approval"
        RunEventType.TOOL_DECISION ->
            "Tool ${payload.string("decision")?.lowercase() ?: "decision recorded"}"
        RunEventType.TOOL_STARTED ->
            "Started ${payload.string("toolId") ?: "tool"}"
        RunEventType.TOOL_OBSERVED ->
            "Observed ${payload.string("toolId") ?: "tool result"}"
        RunEventType.TOOL_FAILED ->
            "Tool failed: ${payload.string("message") ?: "unknown error"}"
        RunEventType.RUN_VERIFYING -> "Verifying result"
        RunEventType.RUN_COMPLETED -> "Run completed"
        RunEventType.RUN_FAILED ->
            "Run failed: ${payload.string("message") ?: "unknown error"}"
        RunEventType.RUN_CANCELLED -> "Run cancelled"
        RunEventType.DEGRADED ->
            "Degraded: ${payload.string("message") ?: payload.string("reason") ?: "reduced capability"}"
        RunEventType.BUDGET_WARNING ->
            "Budget warning: ${payload.string("message") ?: payload.string("reason") ?: "limit approaching"}"
    }

    private fun detail(payload: JsonObject): String? =
        payload.string("message")
            ?: payload.string("reason")
            ?: payload.string("code")

    private fun severity(type: RunEventType): TimelineSeverity = when (type) {
        RunEventType.RUN_COMPLETED -> TimelineSeverity.SUCCESS
        RunEventType.RUN_FAILED,
        RunEventType.TOOL_FAILED -> TimelineSeverity.ERROR
        RunEventType.TOOL_AWAITING_APPROVAL,
        RunEventType.DEGRADED,
        RunEventType.BUDGET_WARNING -> TimelineSeverity.WARNING
        else -> TimelineSeverity.INFO
    }

    private fun JsonObject.string(key: String): String? =
        get(key)?.jsonPrimitive?.contentOrNull
}
