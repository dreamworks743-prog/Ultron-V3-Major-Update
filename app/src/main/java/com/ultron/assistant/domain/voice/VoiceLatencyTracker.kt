package com.ultron.assistant.domain.voice

import com.ultron.assistant.core.common.UltronClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Full 10-stage real-time timing trace for a single conversational voice turn.
 * All timestamps use device monotonic/clock values measured directly at each stage.
 */
data class VoiceTurnTimings(
    val turnId: String,
    val providerLabel: String = "",
    val speechEndedAtMs: Long? = null,
    val sttFinalAtMs: Long? = null,
    val requestPreparedAtMs: Long? = null,
    val requestSentAtMs: Long? = null,
    val firstModelTokenAtMs: Long? = null,
    val firstSpeakablePhraseAtMs: Long? = null,
    val firstTtsEnqueuedAtMs: Long? = null,
    val firstAudioStartAtMs: Long? = null,
    val playbackCompletedAtMs: Long? = null,
    val failed: Boolean = false
) {
    /** End-to-end UX metric: time from user finishing speech until audible audio begins. */
    val speechEndToFirstAudioMs: Long?
        get() = if (speechEndedAtMs != null && firstAudioStartAtMs != null && firstAudioStartAtMs >= speechEndedAtMs) {
            firstAudioStartAtMs - speechEndedAtMs
        } else {
            null
        }

    val modelTtftMs: Long?
        get() = if (requestSentAtMs != null && firstModelTokenAtMs != null && firstModelTokenAtMs >= requestSentAtMs) {
            firstModelTokenAtMs - requestSentAtMs
        } else {
            null
        }
}

data class VoiceBenchmarkSummary(
    val sampleCount: Int = 0,
    val failureCount: Int = 0,
    val medianSpeechToAudioMs: Long? = null,
    val p90SpeechToAudioMs: Long? = null,
    val p95SpeechToAudioMs: Long? = null,
    val medianTtftMs: Long? = null
) {
    val failureRatePct: Double
        get() {
            val total = sampleCount + failureCount
            return if (total == 0) 0.0 else (failureCount * 100.0) / total
        }
}

@Singleton
class VoiceLatencyTracker @Inject constructor(
    private val clock: UltronClock
) {
    private val turns = ConcurrentHashMap<String, VoiceTurnTimings>()
    private val completedTurns = ArrayDeque<VoiceTurnTimings>()

    private val _summary = MutableStateFlow(VoiceBenchmarkSummary())
    val summary: StateFlow<VoiceBenchmarkSummary> = _summary.asStateFlow()

    @Synchronized
    fun beginTurn(turnId: String, speechEndedAtMs: Long?, sttFinalAtMs: Long?) {
        turns[turnId] = VoiceTurnTimings(
            turnId = turnId,
            speechEndedAtMs = speechEndedAtMs ?: sttFinalAtMs,
            sttFinalAtMs = sttFinalAtMs
        )
    }

    @Synchronized
    fun markRequestPrepared(turnId: String, atMs: Long = clock.nowMillis()) {
        update(turnId) { it.copy(requestPreparedAtMs = it.requestPreparedAtMs ?: atMs) }
    }

    @Synchronized
    fun markRequestSent(turnId: String, providerLabel: String = "", atMs: Long = clock.nowMillis()) {
        update(turnId) {
            it.copy(
                requestSentAtMs = it.requestSentAtMs ?: atMs,
                providerLabel = providerLabel.ifBlank { it.providerLabel }
            )
        }
    }

    @Synchronized
    fun markFirstModelToken(turnId: String, atMs: Long = clock.nowMillis()) {
        update(turnId) { it.copy(firstModelTokenAtMs = it.firstModelTokenAtMs ?: atMs) }
    }

    @Synchronized
    fun markFirstPhrase(turnId: String, atMs: Long = clock.nowMillis()) {
        update(turnId) { it.copy(firstSpeakablePhraseAtMs = it.firstSpeakablePhraseAtMs ?: atMs) }
    }

    @Synchronized
    fun markFirstTtsEnqueued(turnId: String, atMs: Long = clock.nowMillis()) {
        update(turnId) { it.copy(firstTtsEnqueuedAtMs = it.firstTtsEnqueuedAtMs ?: atMs) }
    }

    @Synchronized
    fun markFirstAudioStarted(turnId: String, atMs: Long = clock.nowMillis()) {
        update(turnId) { it.copy(firstAudioStartAtMs = it.firstAudioStartAtMs ?: atMs) }
        publishSummary()
    }

    @Synchronized
    fun markPlaybackCompleted(turnId: String, failed: Boolean = false, atMs: Long = clock.nowMillis()) {
        val updated = update(turnId) {
            it.copy(playbackCompletedAtMs = atMs, failed = failed)
        } ?: return
        if (completedTurns.size >= MAX_HISTORY) completedTurns.removeFirst()
        completedTurns.addLast(updated)
        publishSummary()
    }

    fun getTurn(turnId: String): VoiceTurnTimings? = turns[turnId]

    private fun update(turnId: String, transform: (VoiceTurnTimings) -> VoiceTurnTimings): VoiceTurnTimings? {
        val current = turns[turnId] ?: return null
        val next = transform(current)
        turns[turnId] = next
        return next
    }

    private fun publishSummary() {
        val all = (completedTurns + turns.values).distinctBy { it.turnId }
        val audioDelays = all.mapNotNull { it.speechEndToFirstAudioMs }.sorted()
        val ttfts = all.mapNotNull { it.modelTtftMs }.sorted()
        val failures = all.count { it.failed }
        _summary.update {
            VoiceBenchmarkSummary(
                sampleCount = all.count { !it.failed },
                failureCount = failures,
                medianSpeechToAudioMs = percentile(audioDelays, 0.50),
                p90SpeechToAudioMs = percentile(audioDelays, 0.90),
                p95SpeechToAudioMs = percentile(audioDelays, 0.95),
                medianTtftMs = percentile(ttfts, 0.50)
            )
        }
    }

    private fun percentile(sorted: List<Long>, q: Double): Long? {
        if (sorted.isEmpty()) return null
        val rank = kotlin.math.ceil(sorted.size * q).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    companion object {
        private const val MAX_HISTORY = 30
    }
}
