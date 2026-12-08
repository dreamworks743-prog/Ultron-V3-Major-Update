package com.ultron.assistant.domain.tools

/**
 * Everything a tool may touch, handed in explicitly. A tool receives only this,
 * never a DI graph, so its blast radius is exactly what the context exposes and
 * nothing more. This is the sandbox boundary for the in-process tools.
 */
data class ToolContext(
    val runId: String,
    val conversationId: String,
    val deviceId: String,
    /** Monotonic deadline in epoch millis; a tool must stop by this time. */
    val deadlineAtMillis: Long,
    val dryRun: Boolean = false
)
