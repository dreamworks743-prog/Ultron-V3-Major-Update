package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class ProviderHealthStats(
    val providerId: String,
    val sampleCount: Int,
    val failureCount: Int,
    val medianTtftMs: Long?,
    val p90TtftMs: Long?,
    val p95TtftMs: Long?,
    val cooldownUntilMs: Long
) {
    val failureRatePct: Double
        get() {
            val total = sampleCount + failureCount
            return if (total == 0) 0.0 else (failureCount * 100.0) / total
        }

    fun isCoolingDown(nowMs: Long): Boolean = nowMs < cooldownUntilMs
}

/**
 * Tracks real observed TTFT percentiles (Median / P90 / P95), failures, and
 * adaptive per-provider voice deadlines without fabricating latency numbers.
 */
@Singleton
class ProviderHealthTracker @Inject constructor(
    private val clock: UltronClock
) {
    private class MutableStats {
        val ttftSamples = ArrayDeque<Long>()
        var successes = 0
        var failures = 0
        var cooldownUntilMs = 0L
    }

    private val map = ConcurrentHashMap<String, MutableStats>()
    private val _stats = MutableStateFlow<Map<String, ProviderHealthStats>>(emptyMap())
    val stats: StateFlow<Map<String, ProviderHealthStats>> = _stats.asStateFlow()

    @Synchronized
    fun recordSuccess(providerId: String, ttftMs: Long?) {
        val bucket = map.getOrPut(providerId) { MutableStats() }
        bucket.successes++
        bucket.cooldownUntilMs = 0L
        if (ttftMs != null && ttftMs > 0L) {
            if (bucket.ttftSamples.size >= MAX_SAMPLES) bucket.ttftSamples.removeFirst()
            bucket.ttftSamples.addLast(ttftMs)
        }
        publish(providerId, bucket)
    }

    @Synchronized
    fun recordFailure(providerId: String, cooldownMs: Long = DEFAULT_COOLDOWN_MS) {
        val bucket = map.getOrPut(providerId) { MutableStats() }
        bucket.failures++
        if (cooldownMs > 0L) {
            bucket.cooldownUntilMs = clock.nowMillis() + cooldownMs
        }
        publish(providerId, bucket)
    }

    /**
     * Computes a justified first-token timeout from rolling P95 latency instead
     * of a brittle hardcoded 250ms cutoff that would punish healthy mobile connections.
     */
    fun adaptiveFirstTokenTimeoutMs(
        providerId: String,
        voiceMode: Boolean,
        configuredVoiceDeadlineMs: Long,
        defaultFirstTokenMs: Long
    ): Long {
        if (!voiceMode) return defaultFirstTokenMs
        val current = _stats.value[providerId]
        val p95 = current?.p95TtftMs
        return if (p95 != null && current.sampleCount >= 3) {
            val adaptive = (p95 * 1.6).toLong()
            maxOf(adaptive, configuredVoiceDeadlineMs).coerceIn(MIN_VOICE_DEADLINE_MS, MAX_VOICE_DEADLINE_MS)
        } else {
            configuredVoiceDeadlineMs.coerceIn(MIN_VOICE_DEADLINE_MS, MAX_VOICE_DEADLINE_MS)
        }
    }

    /**
     * Suggests when a secondary hedged request (when explicitly enabled) may start
     * so normal fast answers never incur double API requests.
     */
    fun hedgeDelayMs(providerId: String, configuredVoiceDeadlineMs: Long): Long {
        val p90 = _stats.value[providerId]?.p90TtftMs
        return if (p90 != null) {
            p90.coerceIn(MIN_HEDGE_DELAY_MS, (configuredVoiceDeadlineMs * 0.7).toLong().coerceAtLeast(MIN_HEDGE_DELAY_MS))
        } else {
            (configuredVoiceDeadlineMs * 0.55).toLong().coerceAtLeast(MIN_HEDGE_DELAY_MS)
        }
    }

    /**
     * Orders candidate provider IDs according to user priority while putting cooling-down
     * providers behind healthy ones.
     */
    fun rankCandidates(preferredOrder: List<String>, configuredIds: List<String>): List<String> {
        val now = clock.nowMillis()
        val snapshot = _stats.value
        val ordered = (preferredOrder.filter { it in configuredIds } + configuredIds).distinct()
        val healthy = ordered.filter { id ->
            val st = snapshot[id]
            st == null || !st.isCoolingDown(now)
        }
        val cooling = ordered.filter { it !in healthy }
        return healthy + cooling
    }

    fun snapshot(): Map<String, ProviderHealthStats> = _stats.value

    private fun publish(providerId: String, bucket: MutableStats) {
        val sorted = bucket.ttftSamples.sorted()
        val entry = ProviderHealthStats(
            providerId = providerId,
            sampleCount = bucket.successes,
            failureCount = bucket.failures,
            medianTtftMs = percentile(sorted, 0.50),
            p90TtftMs = percentile(sorted, 0.90),
            p95TtftMs = percentile(sorted, 0.95),
            cooldownUntilMs = bucket.cooldownUntilMs
        )
        _stats.update { it + (providerId to entry) }
    }

    private fun percentile(sorted: List<Long>, q: Double): Long? {
        if (sorted.isEmpty()) return null
        val rank = kotlin.math.ceil(sorted.size * q).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    companion object {
        private const val MAX_SAMPLES = 20
        private const val DEFAULT_COOLDOWN_MS = 20_000L
        private const val MIN_VOICE_DEADLINE_MS = 2_000L
        private const val MAX_VOICE_DEADLINE_MS = 12_000L
        private const val MIN_HEDGE_DELAY_MS = 1_500L
    }
}
