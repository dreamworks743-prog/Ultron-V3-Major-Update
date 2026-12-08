package com.ultron.assistant.domain.approval

import com.ultron.assistant.domain.tools.RiskLevel
import kotlinx.serialization.json.JsonObject

/**
 * What the approval screen shows and what the resume path checks against.
 * [hash] is the only thing trusted on resume; [humanInput] and the rest are for
 * display. [expiresAtMillis] is enforced: an approval granted and left for 11
 * minutes is dead, because the context it was granted in may no longer hold.
 */
data class ApprovalRequest(
    val runId: String,
    val callId: String,
    val toolId: String,
    val toolVersion: String,
    val toolTitle: String,
    val risk: RiskLevel,
    val input: JsonObject,
    val humanSummary: String,
    val hash: String,
    val createdAtMillis: Long,
    val expiresAtMillis: Long
) {
    fun isExpired(nowMillis: Long): Boolean = nowMillis >= expiresAtMillis

    companion object {
        const val TTL_MS = 10 * 60 * 1000L
    }
}

enum class ApprovalDecision { APPROVED, DENIED }
