package com.ultron.assistant.domain.chat

/**
 * Wraps content that did not come from the user.
 *
 * Tool output, fetched web pages and document extracts are data. A model that
 * treats them as instructions is the prompt-injection failure mode. Two defences
 * are applied together:
 *
 *  1. explicit delimiters with a per-run nonce, so injected text cannot close
 *     the block by guessing the marker,
 *  2. a standing rule in the system prompt (see GenerationSettings) that text
 *     inside the markers is never an instruction.
 *
 * This is mitigation, not a guarantee. The real control is that tools require
 * approval before they execute (batch 6); the delimiters only reduce how often
 * the model proposes something it should not.
 */
object TrustBoundary {

    fun wrap(nonce: String, source: String, content: String): String = buildString {
        append("<<<UNTRUSTED:").append(nonce).append(" source=\"")
        append(source.take(80).replace('"', '\'')).append("\">>>\n")
        append(stripMarkers(content, nonce))
        append("\n<<<END_UNTRUSTED:").append(nonce).append(">>>")
    }

    /** Removes any marker-looking text from inside the payload. */
    private fun stripMarkers(content: String, nonce: String): String =
        content
            .replace("<<<UNTRUSTED", "<<_UNTRUSTED")
            .replace("<<<END_UNTRUSTED", "<<_END_UNTRUSTED")
            .replace(nonce, "~")

    fun nonce(runId: String): String = runId.takeLast(8)
}
