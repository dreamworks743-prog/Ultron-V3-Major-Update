package com.ultron.assistant.domain.routing

/**
 * The coarse task categories routing cares about. Deliberately few: every
 * category must change at least one routing or capability decision, otherwise
 * it is decoration.
 *
 *  CHAT        ordinary conversation, the default
 *  CODING      write, explain, fix or review code
 *  VISION      the turn contains an image
 *  LONG_INPUT  the prompt alone is large relative to any available context
 *  TOOL_USE    the request needs a tool to be answerable truthfully
 */
enum class TaskKind {
    CHAT, CODING, VISION, LONG_INPUT, TOOL_USE
}

/**
 * What a model must be able to do to serve this request. Produced by the
 * classifier, consumed by the gate. Nothing else in the app invents one.
 */
data class Requirements(
    val needsVision: Boolean = false,
    val needsTools: Boolean = false,
    val minContextTokens: Int = 0,
    val kind: TaskKind = TaskKind.CHAT,
    /** Drives the fast-vs-reasoning half of the 4-tier model router. */
    val complexity: TaskComplexity = TaskComplexity.SIMPLE
)

/** Coarse effort signal: how much thinking the turn plausibly needs. */
enum class TaskComplexity {
    SIMPLE, COMPLEX
}
