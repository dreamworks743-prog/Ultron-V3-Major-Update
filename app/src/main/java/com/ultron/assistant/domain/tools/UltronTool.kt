package com.ultron.assistant.domain.tools

/**
 * The interface every built-in tool implements. [manifest] is static and
 * validated once; [execute] does the work inside the deadline in the context.
 *
 * A tool must never throw for an expected failure: it returns a ToolResult with
 * status FAILED and a ToolError. Throwing is reserved for genuine bugs, which
 * the pipeline catches and turns into a FAILED result so one broken tool cannot
 * crash a run.
 */
interface UltronTool {
    val manifest: ToolManifest

    suspend fun execute(call: ToolCall, context: ToolContext): ToolResult
}
