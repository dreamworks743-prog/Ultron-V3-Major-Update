package com.ultron.assistant.domain.voice

object SpeechText {
    private val FENCE = Regex("```[\\s\\S]*?```")
    private val INLINE_CODE = Regex("`[^`]*`")
    private val MARKDOWN_LINK = Regex("\\[([^\\]]+)]\\((https?://[^)]+)\\)")
    private val HEADING = Regex("(?m)^#{1,6}\\s+")
    private val EMPHASIS = Regex("(\\*\\*|__|\\*|_|~~)")
    private val LIST_MARKER = Regex("(?m)^\\s*[-*+]\\s+")
    const val MAX_CHARS = 4000

    fun forSpeech(text: String): String =
        text.replace(FENCE, " (code block) ")
            .replace(INLINE_CODE, " ")
            .replace(MARKDOWN_LINK, "$1")
            .replace(HEADING, "")
            .replace(LIST_MARKER, "")
            .replace(EMPHASIS, "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_CHARS)
}
