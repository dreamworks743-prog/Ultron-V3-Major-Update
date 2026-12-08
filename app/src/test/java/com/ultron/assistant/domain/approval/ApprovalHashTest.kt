package com.ultron.assistant.domain.approval

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ApprovalHashTest {

    @Test
    fun `same input key order produces the same hash`() {
        val a = buildJsonObject { put("url", "https://x.com"); put("depth", 2) }
        val b = buildJsonObject { put("depth", 2); put("url", "https://x.com") }
        assertEquals(
            ApprovalHash.of("http.fetch_allowlisted", "1.0.0", a),
            ApprovalHash.of("http.fetch_allowlisted", "1.0.0", b)
        )
    }

    @Test
    fun `a changed value produces a different hash`() {
        val a = buildJsonObject { put("url", "https://good.com") }
        val b = buildJsonObject { put("url", "https://evil.com") }
        assertNotEquals(
            ApprovalHash.of("http.fetch_allowlisted", "1.0.0", a),
            ApprovalHash.of("http.fetch_allowlisted", "1.0.0", b)
        )
    }

    @Test
    fun `a changed tool version produces a different hash`() {
        val input = buildJsonObject { put("url", "https://x.com") }
        assertNotEquals(
            ApprovalHash.of("t", "1.0.0", input),
            ApprovalHash.of("t", "1.1.0", input)
        )
    }
}
