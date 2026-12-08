package com.ultron.assistant.domain.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

data class ChunkProgress(
    val spoken: Int = 0,
    val total: Int = 0
)

/**
 * Smart streaming text-to-phrase chunker for zero-silence voice playback.
 *
 * Balances two constraints cleanly:
 *  - Flush the first speakable phrase fast so TTS starts while the LLM still generates.
 *  - Never split inside words, decimal numbers, abbreviations (Dr., e.g., v2.0),
 *    URLs, filenames, inline code spans, or unclosed code blocks.
 *  - Track monotonic turn epochs so barge-in cancellation drops any stale audio chunks.
 */
class VoiceChunker {

    private val lock = Any()
    private val buffer = StringBuilder()
    private val pendingIds = linkedSetOf<String>()
    private val epochCounter = AtomicLong(0L)
    private var seq = 0
    private var totalQueued = 0
    private var spokenCount = 0

    private val _progress = MutableStateFlow(ChunkProgress())
    val progress: StateFlow<ChunkProgress> = _progress.asStateFlow()

    val pendingUtteranceIds: Set<String>
        get() = synchronized(lock) { pendingIds.toSet() }

    val currentEpoch: Long
        get() = epochCounter.get()

    fun isCurrentTurnUtterance(utteranceId: String): Boolean {
        val prefix = "utt_${epochCounter.get()}_"
        return utteranceId.startsWith(prefix)
    }

    fun onStreamingPartialText(
        delta: String,
        onEnqueueChunk: (utteranceId: String, phrase: String) -> Unit
    ) {
        if (delta.isEmpty()) return
        val toEmit = mutableListOf<Pair<String, String>>()
        synchronized(lock) {
            val epoch = epochCounter.get()
            buffer.append(delta)
            extractReadyPhrasesLocked(epoch, toEmit)
            updateProgressLocked()
        }
        toEmit.forEach { (id, text) -> onEnqueueChunk(id, text) }
    }

    fun flush(onEnqueueChunk: (utteranceId: String, phrase: String) -> Unit) {
        var remaining: Pair<String, String>? = null
        synchronized(lock) {
            val clean = SpeechText.forSpeech(buffer.toString())
            buffer.setLength(0)
            if (clean.isNotBlank()) {
                val id = nextIdLocked(epochCounter.get())
                pendingIds.add(id)
                totalQueued++
                remaining = id to clean
                updateProgressLocked()
            }
        }
        remaining?.let { (id, text) -> onEnqueueChunk(id, text) }
    }

    fun onUtteranceDone(utteranceId: String) {
        synchronized(lock) {
            if (!isCurrentTurnUtterance(utteranceId)) return
            if (pendingIds.remove(utteranceId)) {
                spokenCount++
                updateProgressLocked()
            }
        }
    }

    fun bargeIn(onClearTts: () -> Unit = {}) {
        synchronized(lock) {
            epochCounter.incrementAndGet()
            seq = 0
            buffer.setLength(0)
            pendingIds.clear()
            totalQueued = 0
            spokenCount = 0
            _progress.value = ChunkProgress()
        }
        onClearTts()
    }

    private fun extractReadyPhrasesLocked(
        epoch: Long,
        out: MutableList<Pair<String, String>>
    ) {
        while (true) {
            val raw = buffer.toString()
            if (hasUnclosedFence(raw)) return
            // Avoid splitting halfway through an inline code snippet unless buffer grows excessively large.
            if (hasUnclosedInlineCode(raw) && raw.length < MAX_CLAUSE_CHARS) return

            var splitIdx = findBoundaryIndex(raw)

            // If no punctuation arrived yet in a long continuous stream, flush cleanly at a safe
            // word boundary once we have a coherent natural phrase.
            if (splitIdx < 0) {
                val words = countWords(raw)
                val targetFirstFlush = if (totalQueued == 0) FIRST_PHRASE_SOFT_CHARS else MAX_CLAUSE_CHARS
                val minWords = if (totalQueued == 0) MIN_FIRST_FALLBACK_WORDS else MIN_SUBSEQUENT_FALLBACK_WORDS
                if ((raw.length >= targetFirstFlush || words >= SOFT_WORD_CAP) && words >= minWords) {
                    splitIdx = safeWhitespaceSplitBefore(raw, maxOf(targetFirstFlush, raw.length - 1))
                }
            }
            if (splitIdx < 0) return

            val slice = raw.substring(0, splitIdx + 1)
            buffer.delete(0, splitIdx + 1)
            val clean = SpeechText.forSpeech(slice)
            if (clean.isNotBlank()) {
                val id = nextIdLocked(epoch)
                pendingIds.add(id)
                totalQueued++
                out += id to clean
            }
        }
    }

    private fun findBoundaryIndex(text: String): Int {
        var wordsSeen = 0
        var inWord = false
        for (i in text.indices) {
            val ch = text[i]
            if (!ch.isWhitespace()) {
                if (!inWord) {
                    wordsSeen++
                    inWord = true
                }
            } else {
                inWord = false
            }

            if (ch == '\n' && wordsSeen >= 2) return i

            val next = text.getOrNull(i + 1)
            if ((ch == '.' || ch == '!' || ch == '?') && isSafeSentenceEnd(text, i)) {
                return i
            }

            if (ch == ';' && next?.isWhitespace() == true && wordsSeen >= 3) {
                return i
            }

            // Use natural comma pause earlier on the very first phrase, or once coherent later.
            val commaThresholdChars = if (totalQueued == 0) 28 else 56
            val commaThresholdWords = if (totalQueued == 0) 5 else 8
            if (ch == ',' && next?.isWhitespace() == true && i >= commaThresholdChars && wordsSeen >= commaThresholdWords) {
                // Do not split numbers like "1,000,000"
                val prev = text.getOrNull(i - 1)
                if (!(prev?.isDigit() == true && next.isDigit())) return i
            }
        }
        return -1
    }

    private fun isSafeSentenceEnd(text: String, idx: Int): Boolean {
        val ch = text[idx]
        val prev = text.getOrNull(idx - 1)
        val next = text.getOrNull(idx + 1)

        // Never split at end of string unless we know more chars arrived, OR wait for whitespace after '.'
        // For '.' followed immediately by non-whitespace (decimals 3.14, URLs, extensions foo.kt), don't split!
        if (next != null && !next.isWhitespace() && next != '"' && next != ')' && next != ']') {
            return false
        }
        if (ch == '.') {
            // Trailing '.' with no next character yet could still turn into 3.14 or example.com — wait for next token.
            if (next == null) return false
            // Decimal or version number like "2."
            if (prev?.isDigit() == true && text.getOrNull(idx + 1)?.isDigit() == true) return false

            val tokenBefore = wordBefore(text, idx).lowercase()
            if (tokenBefore in ABBREVIATIONS) return false
            // Single-letter initials like "J." or "U.S."
            if (tokenBefore.length == 1 && tokenBefore[0].isLetter()) return false
            // URLs without trailing slash, e.g. "https://example.com"
            val linePrefix = text.substring(0, idx + 1)
            val lastSpace = linePrefix.lastIndexOfAny(charArrayOf(' ', '\n', '\t'))
            val token = linePrefix.substring(lastSpace + 1).lowercase()
            if (token.startsWith("http://") || token.startsWith("https://") || token.startsWith("www.")) {
                return false
            }
        }
        return true
    }

    private fun safeWhitespaceSplitBefore(text: String, limit: Int): Int {
        val upper = limit.coerceAtMost(text.length - 1)
        for (i in upper downTo 16) {
            if (!text[i].isWhitespace()) continue
            val before = text.substring(0, i)
            val lastTokenStart = before.lastIndexOfAny(charArrayOf(' ', '\n', '\t')) + 1
            val prevWord = before.substring(lastTokenStart).lowercase()
            // Don't orphan tiny prepositions/conjunctions or leave an unclosed URL/code fragment at boundary.
            if (prevWord.startsWith("http://") || prevWord.startsWith("https://")) continue
            if (prevWord in DO_NOT_END_PHRASE_WORDS && i > 36) continue
            return i
        }
        return text.lastIndexOf(' ', upper).takeIf { it > 16 } ?: -1
    }

    private fun wordBefore(text: String, endExclusive: Int): String {
        var i = endExclusive - 1
        while (i >= 0 && text[i].isLetterOrDigit()) i--
        return text.substring(i + 1, endExclusive)
    }

    private fun countWords(text: String): Int {
        var count = 0
        var inWord = false
        for (c in text) {
            if (!c.isWhitespace()) {
                if (!inWord) {
                    count++
                    inWord = true
                }
            } else {
                inWord = false
            }
        }
        return count
    }

    private fun hasUnclosedFence(text: String): Boolean {
        var count = 0
        var idx = 0
        while (true) {
            val found = text.indexOf("```", idx)
            if (found < 0) break
            count++
            idx = found + 3
        }
        return count % 2 == 1
    }

    private fun hasUnclosedInlineCode(text: String): Boolean {
        var singleTicks = 0
        var i = 0
        while (i < text.length) {
            if (text.startsWith("```", i)) {
                i += 3
                continue
            }
            if (text[i] == '`') singleTicks++
            i++
        }
        return singleTicks % 2 == 1
    }

    private fun nextIdLocked(epoch: Long): String = "utt_${epoch}_${++seq}"

    private fun updateProgressLocked() {
        _progress.value = ChunkProgress(spoken = spokenCount, total = totalQueued)
    }

    companion object {
        private const val FIRST_PHRASE_SOFT_CHARS = 95
        private const val MAX_CLAUSE_CHARS = 150
        private const val SOFT_WORD_CAP = 16
        private const val MIN_FIRST_FALLBACK_WORDS = 8
        private const val MIN_SUBSEQUENT_FALLBACK_WORDS = 10

        private val ABBREVIATIONS = setOf(
            "dr", "mr", "mrs", "ms", "prof", "sr", "jr", "st", "vs", "etc",
            "eg", "ie", "e.g", "i.e", "u.s", "u.k", "no", "fig", "inc", "ltd"
        )

        private val DO_NOT_END_PHRASE_WORDS = setOf(
            "a", "an", "the", "to", "of", "in", "on", "for", "with", "and", "or", "by", "at", "from"
        )
    }
}
