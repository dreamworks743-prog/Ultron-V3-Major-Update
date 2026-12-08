package com.ultron.assistant.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * A typed intent produced by a model. It is never executed on arrival: batch 6
 * puts it through the twelve-stage validation pipeline first.
 *
 * [argumentsRaw] keeps the exact bytes the model produced so the approval hash
 * can be computed over normalised input while the original stays auditable.
 */
@Serializable
data class ToolProposal(
    val index: Int,
    val toolName: String,
    val arguments: JsonObject,
    val argumentsRaw: String
)

enum class ToolRisk {
    READ_ONLY,
    REVERSIBLE_WRITE,
    EXTERNAL_COMMUNICATION,
    DESTRUCTIVE,
    FINANCIAL_SECURITY,
    PROHIBITED
}
