package com.ultron.assistant.domain.routing

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.repository.ModelRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chooses the model for a run.
 *
 * Rule order, applied top to bottom, first match wins:
 *
 *  1. An explicit per-request override is obeyed. If it cannot serve the
 *     request, the run is blocked with the reason: Ultron never silently
 *     substitutes a different model for one the user named. Being overruled
 *     without being told is worse than an error message.
 *  2. The conversation's pinned model, if it satisfies the requirements.
 *  3. The globally selected model, if it satisfies the requirements.
 *  4. Automatic selection from the cached catalogue, scored by fitness.
 *  5. Nothing fits: a typed error naming exactly what is missing.
 *
 * Every decision carries a human-readable [RoutingDecision.reason] that is
 * written to the run timeline, so "why did it use that model" is always
 * answerable after the fact.
 */
@Singleton
class ModelRouter @Inject constructor(
    private val models: ModelRepository,
    private val gate: CapabilityGate
) {

    data class RoutingDecision(
        val modelId: String,
        val reason: String,
        val automatic: Boolean,
        val degradations: List<String>
    )

    suspend fun route(
        requirements: Requirements,
        explicitModelId: String?,
        conversationModelId: String?,
        selectedModelId: String?,
        catalogue: List<ModelRef>,
        allowCloudFallback: Boolean = false
    ): UltronResult<RoutingDecision> {

        if (catalogue.isEmpty()) {
            return UltronResult.Err(
                UltronError.Validation(
                    "No models are available. Configure a cloud key or install a local model in Ollama."
                )
            )
        }

        explicitModelId?.let { id ->
            val model = catalogue.firstOrNull { it.id == id }
                ?: return UltronResult.Err(
                    UltronError.Validation("The model '$id' is not on the server any more.")
                )
            return decideFor(model, requirements, "Chosen by you for this message", automatic = false)
        }

        val localSelected = (conversationModelId ?: selectedModelId)?.let { !it.startsWith("@") } ?: false
        val enforceLocalOnly = localSelected && !allowCloudFallback

        conversationModelId
            ?.let { id -> catalogue.firstOrNull { it.id == id } }
            ?.let { model ->
                val resolved = resolve(model, requirements)
                if (gate.satisfies(resolved, requirements)) {
                    return decideFor(resolved, requirements, "Pinned to this conversation", automatic = false)
                }
                if (enforceLocalOnly) {
                    val localPool = catalogue.filterNot { it.id.startsWith("@") }
                    return automatic(requirements, localPool, localOnly = true)
                }
                UltronLog.i(TAG) { "conversation model ${model.id} cannot serve ${requirements.kind}; routing automatically" }
            }

        selectedModelId
            ?.let { id -> catalogue.firstOrNull { it.id == id } }
            ?.let { model ->
                val resolved = resolve(model, requirements)
                if (gate.satisfies(resolved, requirements)) {
                    return decideFor(resolved, requirements, "Your selected model", automatic = false)
                }
                if (enforceLocalOnly) {
                    val localPool = catalogue.filterNot { it.id.startsWith("@") }
                    return automatic(requirements, localPool, localOnly = true)
                }
            }

        val pool = if (enforceLocalOnly) catalogue.filterNot { it.id.startsWith("@") } else catalogue
        return automatic(requirements, pool, localOnly = enforceLocalOnly)
    }

    /* ---------------- automatic selection ---------------- */

    private suspend fun automatic(
        requirements: Requirements,
        catalogue: List<ModelRef>,
        localOnly: Boolean = false
    ): UltronResult<RoutingDecision> {

        // Verify only the candidates that could matter. For a vision or tool
        // request every unverified model is a candidate; for plain chat none
        // need verifying, so the common case makes zero network calls.
        val pool = if (requirements.needsVision || requirements.needsTools) {
            catalogue.map { resolve(it, requirements) }
        } else {
            catalogue
        }

        val eligible = pool.filter { gate.satisfies(it, requirements) }
        if (eligible.isEmpty()) {
            val baseMsg = missingCapabilityMessage(requirements)
            val msg = if (localOnly) {
                "$baseMsg Local-only privacy kept your message off cloud providers."
            } else {
                baseMsg
            }
            return UltronResult.Err(UltronError.Validation(msg))
        }

        val tier = ModelTierRouter.tierFor(requirements, localOnly)
        val best = eligible.maxWithOrNull(
            compareBy({ score(it, requirements, tier) }, { -it.sizeBytes })
        )!!
        return decideFor(
            best,
            requirements,
            "Chosen automatically for a ${requirements.kind.label()} task (${tier.label} tier)",
            automatic = true
        )
    }

    /**
     * Fitness score. Higher is better; ties are broken by the smaller model,
     * because on local hardware a smaller model that satisfies the requirements
     * answers sooner and that is almost always what the user wants.
     *
     *   +40  context window comfortably covers the request
     *   +20  context window covers it exactly or nearly
     *   +15  vision, when vision is needed
     *   +15  tools, when tools are needed
     *   +10  a coding-oriented family for a coding task
     *   +5   capabilities verified (prefer the known over the assumed)
     */
    private fun score(model: ModelRef, requirements: Requirements, tier: ModelTier): Int {
        var score = 0
        val caps = model.capabilities

        when {
            caps.contextTokens >= requirements.minContextTokens * 2 -> score += 40
            caps.contextTokens >= requirements.minContextTokens -> score += 20
        }
        if (requirements.needsVision && caps.imageInput) score += 15
        if (requirements.needsTools && caps.toolCalling) score += 15
        if (requirements.kind == TaskKind.CODING && model.looksLikeCoder()) score += 10
        if (caps.verified) score += 5
        score += ModelTierRouter.fitnessBonus(model, tier)

        return score
    }

    private fun ModelRef.looksLikeCoder(): Boolean {
        val haystack = (displayName + " " + (family ?: "")).lowercase()
        return CODER_HINTS.any { haystack.contains(it) }
    }

    /** Fetches real capabilities when the gate needs them. Falls back to cached. */
    private suspend fun resolve(model: ModelRef, requirements: Requirements): ModelRef {
        if (model.capabilities.verified) return model
        if (!requirements.needsVision && !requirements.needsTools) return model
        return models.verifyCapabilities(model.id).getOrNull() ?: model
    }

    private suspend fun decideFor(
        model: ModelRef,
        requirements: Requirements,
        reason: String,
        automatic: Boolean
    ): UltronResult<RoutingDecision> {
        var candidate = model
        var decision = gate.evaluate(candidate, requirements)

        if (decision is CapabilityGate.Decision.NeedsVerification) {
            candidate = models.verifyCapabilities(candidate.id).getOrNull() ?: candidate
            decision = gate.evaluate(candidate, requirements)
            if (decision is CapabilityGate.Decision.NeedsVerification) {
                // Verification itself failed (server unreachable). Do not pretend.
                return UltronResult.Err(
                    UltronError.Unreachable(
                        "Ultron could not check what ${candidate.displayName} supports. " +
                            "Check the server and try again."
                    )
                )
            }
        }

        return when (val d = decision) {
            is CapabilityGate.Decision.Allowed ->
                UltronResult.Ok(RoutingDecision(candidate.id, reason, automatic, emptyList()))

            is CapabilityGate.Decision.Degraded ->
                UltronResult.Ok(RoutingDecision(candidate.id, reason, automatic, d.reasons))

            is CapabilityGate.Decision.Blocked ->
                UltronResult.Err(UltronError.Validation("${d.reason} ${d.remediation}"))

            CapabilityGate.Decision.NeedsVerification ->
                UltronResult.Err(UltronError.Internal("Gate loop: verification did not settle"))
        }
    }

    private fun missingCapabilityMessage(requirements: Requirements): String = when {
        requirements.needsVision ->
            "None of the installed models can read images. Choose a vision-capable model or add a Gemini key."
        requirements.needsTools ->
            "None of the installed local models report tool support yet."
        else ->
            "No installed model can serve this request."
    }

    private fun TaskKind.label(): String = when (this) {
        TaskKind.CHAT -> "chat"
        TaskKind.CODING -> "coding"
        TaskKind.VISION -> "image"
        TaskKind.LONG_INPUT -> "long-input"
        TaskKind.TOOL_USE -> "tool"
    }

    companion object {
        const val TAG = "ModelRouter"
        private val CODER_HINTS = listOf("coder", "code", "deepseek", "starcoder", "codellama", "qwen2.5-coder")
    }
}
