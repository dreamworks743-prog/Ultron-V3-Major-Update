package com.ultron.assistant.domain.routing

import com.ultron.assistant.domain.chat.TokenEstimator
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Classifies a request from signals that are facts, not guesses.
 *
 * Hard signals (always trusted):
 *  - an attached image means VISION,
 *  - the caller explicitly asking for tools means TOOL_USE,
 *  - the estimated prompt size means LONG_INPUT.
 *
 * Soft signal (used only for CODING): keyword and code-fence detection. It is
 * deliberately conservative and it never blocks anything. The worst outcome of
 * a wrong CODING verdict is a preference for a different model when several are
 * available; it can never make a request fail. Anything stronger than that
 * would need real intent detection, which means a model call, which this class
 * exists to avoid.
 */
@Singleton
class TaskClassifier @Inject constructor() {

    fun classify(
        userText: String,
        hasImages: Boolean,
        toolsRequested: Boolean,
        historyTokens: Int = 0
    ): Requirements {
        val promptTokens = TokenEstimator.estimate(userText) + historyTokens

        val kind = when {
            hasImages -> TaskKind.VISION
            toolsRequested -> TaskKind.TOOL_USE
            promptTokens >= LONG_INPUT_TOKENS -> TaskKind.LONG_INPUT
            looksLikeCode(userText) -> TaskKind.CODING
            else -> TaskKind.CHAT
        }

        return Requirements(
            needsVision = hasImages,
            needsTools = toolsRequested,
            minContextTokens = requiredContext(promptTokens),
            kind = kind
        )
    }

    /**
     * Prompt plus headroom for the answer, rounded up to the next common
     * context size. Asking for exactly the prompt size would leave no room to
     * reply.
     */
    private fun requiredContext(promptTokens: Int): Int {
        val needed = promptTokens + ANSWER_HEADROOM_TOKENS
        return CONTEXT_LADDER.firstOrNull { it >= needed } ?: needed
    }

    private fun looksLikeCode(text: String): Boolean {
        if (text.contains("```")) return true
        val lower = text.lowercase()
        val keywordHits = CODE_KEYWORDS.count { lower.contains(it) }
        if (keywordHits >= 2) return true
        // A single strong verb plus a language name, e.g. "refactor this Kotlin".
        val hasVerb = CODE_VERBS.any { lower.contains(it) }
        val hasLanguage = LANGUAGES.any { lower.contains(it) }
        return hasVerb && hasLanguage
    }

    companion object {
        const val LONG_INPUT_TOKENS = 6_000
        const val ANSWER_HEADROOM_TOKENS = 1_024

        val CONTEXT_LADDER = listOf(4_096, 8_192, 16_384, 32_768, 65_536, 131_072)

        private val CODE_VERBS = listOf(
            "refactor", "debug", "compile", "implement", "stack trace",
            "unit test", "write a function", "fix this error"
        )
        private val LANGUAGES = listOf(
            "kotlin", "java", "python", "typescript", "javascript", "rust",
            "sql", "bash", "gradle", "c++", "swift", "go "
        )
        private val CODE_KEYWORDS = CODE_VERBS + LANGUAGES + listOf(
            "function", "class ", "import ", "npm ", "git ", "exception",
            "null pointer", "segfault", "traceback"
        )
    }
}
