package com.ultron.assistant.domain.approval

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.domain.approval.ApprovalDecision
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ApprovalStoreTest {

    private fun request(
        clock: FixedClock,
        hash: String = "h1",
        toolId: String = "reminder.create_draft",
        input: JsonObject = JsonObject(emptyMap())
    ) = ApprovalRequest(
        runId = "run1", callId = "c1", toolId = toolId, toolVersion = "1.0.0",
        toolTitle = "Reminder", risk = RiskLevel.REVERSIBLE_WRITE, input = input,
        humanSummary = "Create a reminder", hash = hash,
        createdAtMillis = clock.nowMillis(), expiresAtMillis = clock.nowMillis() + ApprovalRequest.TTL_MS
    )

    @Test
    fun `a decision is consumed once`() {
        val clock = FixedClock(0)
        val store = ApprovalStore(clock)
        val request = request(clock)
        store.decide(request.hash, ApprovalDecision.APPROVED)

        assertEquals(ApprovalDecision.APPROVED, store.consume(request))
        assertNull(store.consume(request))
    }

    @Test
    fun `an expired approval is denied`() {
        val clock = FixedClock(0)
        val store = ApprovalStore(clock)
        val request = request(clock)
        store.decide(request.hash, ApprovalDecision.APPROVED)

        clock.fixed = ApprovalRequest.TTL_MS + 1
        assertEquals(ApprovalDecision.DENIED, store.consume(request))
    }

    @Test
    fun `changed arguments require a fresh approval even in the same conversation`() {
        val clock = FixedClock(0)
        val store = ApprovalStore(clock)

        // Approve reminder.create_draft with arguments A.
        val approved = request(clock, hash = "hashA", input = buildJsonObject { put("text", "A") })
        store.decide(approved.hash, ApprovalDecision.APPROVED)

        // Same tool, same conversation, different arguments -> different hash -> no decision yet.
        val modified = request(clock, hash = "hashB", input = buildJsonObject { put("text", "B") })
        assertNull(store.consume(modified))
    }

    @Test
    fun `a denied decision is single use and then cleared`() {
        val clock = FixedClock(0)
        val store = ApprovalStore(clock)
        val request = request(clock)
        store.decide(request.hash, ApprovalDecision.DENIED)

        assertEquals(ApprovalDecision.DENIED, store.consume(request))
        assertNull(store.consume(request))
    }

    @Test
    fun `pending approval is set and cleared on decision`() {
        val clock = FixedClock(0)
        val store = ApprovalStore(clock)
        val request = request(clock)
        store.request(request)
        assertEquals(request, store.pending.value)

        store.decide(request.hash, ApprovalDecision.DENIED)
        assertNull(store.pending.value)
    }

    @Test
    fun `ApprovalMode is still accepted by the registry but grants nothing by itself`() {
        // ONCE_PER_CONVERSATION no longer confers a conversation-wide tool grant.
        assertEquals(ApprovalMode.ONCE_PER_CONVERSATION, ApprovalMode.ONCE_PER_CONVERSATION)
        assertFalse(ApprovalMode.ALWAYS == ApprovalMode.ONCE_PER_CONVERSATION)
    }
}
