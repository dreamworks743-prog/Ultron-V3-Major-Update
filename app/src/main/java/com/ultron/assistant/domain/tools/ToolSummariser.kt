package com.ultron.assistant.domain.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/** Turns a tool call into one plain line for the approval screen. */
@Singleton
class ToolSummariser @Inject constructor() {
    fun summarise(toolId: String, input: JsonObject): String = when (toolId) {
        "reminder.create_draft" ->
            "Create a reminder draft: \"${input["title"]?.jsonPrimitive?.content ?: "(untitled)"}\""
        "http.fetch_allowlisted" ->
            "Fetch ${input["url"]?.jsonPrimitive?.content ?: "a URL"}"
        "system.improvement_propose" ->
            "Save improvement proposal: \"${input["title"]?.jsonPrimitive?.content ?: "(untitled)"}\""
        else -> "Run $toolId"
    }
}
