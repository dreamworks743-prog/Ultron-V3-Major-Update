package com.ultron.assistant.domain.routing

import com.ultron.assistant.domain.model.ModelRef

/**
 * The 4-tier hybrid brain, in one place.
 *
 *  Tier 0 — zero-LLM fast path (`JarvisFastCommandRouter`): device controls,
 *           timers, calls, maths. Handled before any model is picked.
 *  Tier 1 — fast model for ordinary chat and single tool calls.
 *  Tier 2 — heavyweight reasoning model for planning, coding and multi-step
 *           automation.
 *  Tier 3 — local-only (offline/private) when the conversation is pinned to a
 *           local model or cloud fallback is off.
 *
 * The tier never blocks a request. It only nudges automatic model selection:
 * a small, quick model for simple turns and a larger one for complex turns,
 * within whatever the capability gate already allows.
 */
enum class ModelTier(val label: String) {
    TIER_0_FAST_PATH("fast path"),
    TIER_1_FAST("fast"),
    TIER_2_REASONING("reasoning"),
    TIER_3_OFFLINE("offline")
}

object ModelTierRouter {

    fun tierFor(requirements: Requirements, localOnly: Boolean = false): ModelTier = when {
        localOnly -> ModelTier.TIER_3_OFFLINE
        requirements.complexity == TaskComplexity.COMPLEX -> ModelTier.TIER_2_REASONING
        else -> ModelTier.TIER_1_FAST
    }

    /**
     * How strongly a model fits a tier. Added to the capability score, small
     * enough that a model which genuinely cannot serve the request never wins
     * because of it.
     */
    fun fitnessBonus(model: ModelRef, tier: ModelTier): Int = when (tier) {
        ModelTier.TIER_2_REASONING -> if (model.isHeavyweight()) 8 else 0
        ModelTier.TIER_1_FAST -> if (!model.isHeavyweight()) 8 else 0
        else -> 0
    }

    /** True for models with >= 14B parameters, or >= 4 GB of weights. */
    fun ModelRef.isHeavyweight(): Boolean {
        val params = parameterSize?.let { parseParameterBillions(it) }
        if (params != null) return params >= 14.0
        return sizeBytes >= 4L * 1000 * 1000 * 1000
    }

    private fun parseParameterBillions(raw: String): Double? {
        val match = Regex("([0-9]+(?:\\.[0-9]+)?)").find(raw) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = raw.lowercase().substringAfter(match.value)
        return when {
            unit.contains("b") -> value
            unit.contains("m") -> value / 1000.0
            else -> value
        }
    }
}
