package com.ultron.assistant.domain.routing

import com.ultron.assistant.domain.model.ModelRef
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decides whether one model may serve one request.
 *
 * The central rule of this file: an unverified capability is not a "no", it is
 * a "do not know yet". Treating unknown as false would hide perfectly good
 * models; treating it as true would send a tool call to a model that cannot
 * make one and produce a confident wrong answer. So the gate returns
 * [Decision.NeedsVerification] and the router resolves it with one /api/show
 * call before deciding. That call is cheap, cached forever after, and it is the
 * difference between a system that knows and a system that hopes.
 */
@Singleton
class CapabilityGate @Inject constructor() {

    sealed interface Decision {
        /** The model can serve the request as-is. */
        data object Allowed : Decision

        /**
         * Usable, but something had to give. The run proceeds and the reason is
         * recorded as a DEGRADED event and shown in the UI.
         */
        data class Degraded(val reasons: List<String>) : Decision

        /** Capabilities are unknown; verify this model and gate again. */
        data object NeedsVerification : Decision

        /** Cannot serve it. [remediation] is shown to the user verbatim. */
        data class Blocked(
            val reason: String,
            val remediation: String
        ) : Decision
    }

    fun evaluate(model: ModelRef, requirements: Requirements): Decision {
        val caps = model.capabilities

        if (requirements.needsVision && !caps.verified) return Decision.NeedsVerification
        if (requirements.needsTools && !caps.verified) return Decision.NeedsVerification

        if (requirements.needsVision && !caps.imageInput) {
            return Decision.Blocked(
                reason = "${model.displayName} cannot read images.",
                remediation = "Pick a vision model such as a llava or a *-vision build, or remove the image."
            )
        }

        if (requirements.needsTools && !caps.toolCalling) {
            return Decision.Blocked(
                reason = "${model.displayName} does not support tool calling.",
                remediation = "Pick a model that reports tool support, or ask the question without tools."
            )
        }

        if (caps.embedding && !caps.textInput) {
            return Decision.Blocked(
                reason = "${model.displayName} is an embedding model.",
                remediation = "Pick a chat model; embedding models cannot hold a conversation."
            )
        }

        val degradations = mutableListOf<String>()

        if (requirements.minContextTokens > caps.contextTokens) {
            // Not blocked: the ContextBuilder will trim to fit. The user is told
            // that trimming will happen rather than discovering it in the answer.
            degradations += "The request needs about ${requirements.minContextTokens} tokens of " +
                "context but ${model.displayName} offers ${caps.contextTokens}. Older messages " +
                "will be trimmed."
        }

        if (!caps.verified) {
            degradations += "Capabilities for ${model.displayName} are unverified."
        }

        return if (degradations.isEmpty()) Decision.Allowed else Decision.Degraded(degradations)
    }

    /** True when the model satisfies the hard requirements, ignoring degradations. */
    fun satisfies(model: ModelRef, requirements: Requirements): Boolean {
        val caps = model.capabilities
        if (requirements.needsVision && !(caps.verified && caps.imageInput)) return false
        if (requirements.needsTools && !(caps.verified && caps.toolCalling)) return false
        if (caps.embedding && !caps.textInput) return false
        return true
    }
}
