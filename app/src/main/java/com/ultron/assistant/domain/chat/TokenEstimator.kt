package com.ultron.assistant.domain.chat

/**
 * Character-based token estimate.
 *
 * Every number this produces is an estimate and is labelled as such everywhere
 * it reaches the UI. Running a real BPE tokenizer on device would add a model
 * download per architecture for a value used only to decide what to trim.
 *
 * Calibration: for English, GPT-style and Llama-style tokenizers average
 * roughly 3.8 to 4.2 characters per token; 4.0 is used. CJK characters are
 * close to one token each, so they are counted separately. The estimator is
 * deliberately biased high (+10%) because an under-estimate causes a server
 * side truncation, which is worse than trimming one extra message locally.
 */
object TokenEstimator {

    private const val CHARS_PER_TOKEN = 4.0
    private const val SAFETY_FACTOR = 1.10

    /** Per-message framing cost: role markers, separators, end-of-turn tokens. */
    const val MESSAGE_OVERHEAD_TOKENS = 4

    fun estimate(text: String): Int {
        if (text.isEmpty()) return 0
        var cjk = 0
        var other = 0
        for (ch in text) {
            if (isCjk(ch)) cjk++ else other++
        }
        val raw = cjk + (other / CHARS_PER_TOKEN)
        return Math.ceil(raw * SAFETY_FACTOR).toInt().coerceAtLeast(1)
    }

    fun estimateMessage(text: String): Int = estimate(text) + MESSAGE_OVERHEAD_TOKENS

    private fun isCjk(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x4E00..0x9FFF) ||   // CJK unified ideographs
            (code in 0x3040..0x30FF) ||      // hiragana + katakana
            (code in 0xAC00..0xD7AF) ||      // hangul syllables
            (code in 0x3400..0x4DBF)         // CJK extension A
    }
}
