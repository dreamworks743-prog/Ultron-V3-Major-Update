package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.CalculatorEngine
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolError
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

class CalculatorTool @Inject constructor(
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "calc.eval",
        version = "1.0.0",
        title = "Exact calculator",
        description = "Evaluates arithmetic expressions (+, -, *, /, %, ^, parentheses, percentages) exactly.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("expression") { put("type", "string") }
            }
            putJsonArray("required") { add(kotlinx.serialization.json.JsonPrimitive("expression")) }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 5,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val expr = call.input["expression"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return CalculatorEngine.evaluate(expr).fold(
            onSuccess = { result ->
                ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.SUCCESS,
                    data = buildJsonObject {
                        put("expression", expr)
                        put("result", result)
                    },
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
                    error = ToolError("calc.invalid", err.message ?: "Invalid math expression", "execute"),
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            }
        )
    }
}
