package com.ultron.assistant.domain.approval

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.domain.tools.ApprovalMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds the one pending approval and exact-invocation decisions. In-memory on
 * purpose for v0.1: an approval must not survive a process restart, because the
 * user who granted it is no longer necessarily present. A killed run resumes as
 * AWAITING_APPROVAL and asks again.
 *
 * Approval is bound to one exact invocation: call ID, tool ID/version, the
 * canonical argument hash, conversation/run identity, a short TTL and a
 * single-use decision. There is no conversation-wide tool grant: a later call
 * to the same tool with different arguments always requires a fresh approval.
 */
@Singleton
class ApprovalStore @Inject constructor(
    private val clock: UltronClock
) {
    private val _pending = MutableStateFlow<ApprovalRequest?>(null)
    val pending: StateFlow<ApprovalRequest?> = _pending.asStateFlow()

    /** hash -> decision, for the run currently waiting. Cleared on consume. */
    private val decisions = mutableMapOf<String, ApprovalDecision>()

    fun request(request: ApprovalRequest) {
        _pending.update { request }
    }

    /**
     * Records a decision for the exact invocation hash. No conversation-level
     * grant is stored: approval of one call never authorises another call to
     * the same tool, even within the same conversation.
     */
    fun decide(hash: String, decision: ApprovalDecision) {
        decisions[hash] = decision
        _pending.update { current -> if (current?.hash == hash) null else current }
    }

    /**
     * Resolves a hash to a decision, enforcing expiry. Returns null when no
     * decision exists yet (still waiting). A decision is single-use: it is
     * removed once read, so a stale decision cannot authorise a second call.
     */
    fun consume(request: ApprovalRequest): ApprovalDecision? {
        if (request.isExpired(clock.nowMillis())) {
            decisions.remove(request.hash)
            return ApprovalDecision.DENIED
        }
        return decisions.remove(request.hash)
    }

    fun clearForRun(runId: String) {
        _pending.update { current -> if (current?.runId == runId) null else current }
    }
}
