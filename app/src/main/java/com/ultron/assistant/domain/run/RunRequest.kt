package com.ultron.assistant.domain.run

import com.ultron.assistant.domain.model.RunTrigger

data class RunRequest(
    val conversationId: String,
    /** Text the user typed. Null when resuming or regenerating. */
    val userText: String?,
    /** Persona selected when the turn was sent; overrides prompt + temperature. */
    val personaId: String? = null,
    /** When set, history is truncated after this sequence before the run starts. */
    val truncateAfterSeq: Long? = null,
    val modelIdOverride: String? = null,
    val trigger: RunTrigger = RunTrigger.USER,
    val budget: RunBudget = RunBudget.SIMPLE_CHAT,
    /** Images imported with AttachmentStore and sent with [userText]. */
    val attachmentIds: List<String> = emptyList(),
    /**
     * The user switched tools on for this message. Only models that report
     * tool calling can serve such a run; the router blocks the rest with a reason.
     */
    val useTools: Boolean = false,
    /** Set when the turn originated via Voice Mode so responses optimize for natural spoken phrases. */
    val voiceMode: Boolean = false,
    /** Client wall-clock timestamp when user speech ended (used strictly for real end-to-end latency metrics). */
    val speechEndedAtMs: Long? = null,
    /** Client wall-clock timestamp when STT finished transcribing. */
    val sttFinalAtMs: Long? = null
)

/** What the caller gets back immediately, before any token arrives. */
data class RunHandle(
    val runId: String,
    val userMessageId: String?,
    val assistantMessageId: String
)
