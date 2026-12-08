package com.ultron.assistant.domain.tools

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * The declared contract of a tool. The registry validates every field at
 * startup; a tool whose manifest is inconsistent is rejected rather than
 * shipped, because a half-declared tool is how a dangerous call slips through
 * as if it were safe.
 */
@Serializable
data class ToolManifest(
    val id: String,
    val version: String,
    val title: String,
    val description: String,
    val risk: RiskLevel,
    /** JSON Schema object the input is validated against. */
    val inputSchema: JsonObject,
    val requiredPermissions: List<String> = emptyList(),
    val approval: ApprovalMode,
    val timeoutSeconds: Int,
    val idempotent: Boolean,
    val supportsDryRun: Boolean = false
) {
    init {
        require(id.matches(ID_PATTERN)) { "tool id '$id' must be lowercase dotted, e.g. time.now" }
        require(version.isNotBlank()) { "tool $id has no version" }
        require(timeoutSeconds in 1..600) { "tool $id timeout must be 1..600s" }
        require(title.isNotBlank() && description.isNotBlank()) { "tool $id needs title and description" }
        if (approval == ApprovalMode.NEVER) {
            require(!risk.requiresApproval) {
                "tool $id is risk $risk but declares approval=NEVER; that is a contradiction"
            }
        }
    }

    companion object {
        val ID_PATTERN = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
    }
}

@Serializable
enum class ApprovalMode {
    /** Never requires approval. Legal only for READ_ONLY. */
    NEVER,

    /** Requires approval every time it is proposed. */
    ALWAYS,

    /** Approve once per conversation, then remember for this tool. */
    ONCE_PER_CONVERSATION
}
