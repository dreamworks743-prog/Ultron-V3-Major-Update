package com.ultron.assistant.domain.intelligence

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Detects questions about Ultron's own source files, architecture, speed/latency,
 * capabilities, failures, tools, memory, or readiness so internal evidence and
 * bundled sanitized source code are grounded on demand without polluting normal chats.
 */
@Singleton
class SelfInvestigationGrounder @Inject constructor(
    private val gateway: SelfInvestigationGateway
) {

    fun shouldInvestigate(userText: String): Boolean {
        if (userText.isBlank()) return false
        val lower = userText.lowercase()
        if (PHRASE_TRIGGERS.any { lower.contains(it) }) return true
        if (SOURCE_FILE_MENTION.containsMatchIn(lower)) return true
        val refersToSelf = SELF_REFS.any { lower.contains(it) }
        val asksAboutSystem = SYSTEM_TOPICS.any { lower.contains(it) }
        return refersToSelf && asksAboutSystem
    }

    suspend fun gatherEvidence(userText: String): String =
        gateway.investigateForChat(userText)

    companion object {
        private val SOURCE_FILE_MENTION = Regex("""\b[a-z0-9_]+\.(kt|kts|xml)\b""")

        private val PHRASE_TRIGGERS = listOf(
            "super intelligence",
            "developer studio",
            "source code",
            "source file",
            "source files",
            "source vault",
            "full source",
            "see source",
            "read source",
            "read_source_full",
            "see your code",
            "check your code",
            "replying slow",
            "replying to slow",
            "replying too slow",
            "replying so slow",
            "reply slow",
            "why so slow",
            "architectural weaknesses",
            "improve yourself",
            "opportunities to improve",
            "last operation failed",
            "understand your complete architecture",
            "understand your architecture",
            "understand your memory system",
            "why is your voice feature failing",
            "all your tools are working",
            "local ollama connected",
            "how's your new body",
            "how is your new body",
            "hows your new body",
            "how's your body",
            "what can you actually do",
            "inspect yourself",
            "source consciousness",
            "pure consciousness",
            "jarvis",
            "know yourself",
            "know your code",
            "read your source",
            "see your source",
            "your own source",
            "self test",
            "self-test",
            "run self test",
            "scan for bugs",
            "bug scan",
            "source integrity",
            "verify your source",
            "grep your source",
            "find bugs in your code"
        )

        private val SELF_REFS = listOf(
            "your ", "you ", "you'", "yourself", "u ", "ur ", "ultron", "are you", "new body", "this app"
        )

        private val SYSTEM_TOPICS = listOf(
            "source", "code", "codebase", "file", "files", "slow", "fast", "speed", "latency",
            "tok/s", "problem", "bug", "architecture", "voice", "tool", "tools", "capability",
            "capabilities", "memory", "weakness", "improve", "fail", "failing", "failed",
            "crash", "error", "ollama", "provider", "gemini", "groq", "cerebras", "nvidia",
            "ready", "readiness", "permission", "diagnos", "body", "planner", "proactive",
            "audit", "repo", "project"
        )
    }
}
