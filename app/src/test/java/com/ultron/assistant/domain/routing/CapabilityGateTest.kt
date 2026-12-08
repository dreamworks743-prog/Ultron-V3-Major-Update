package com.ultron.assistant.domain.routing

import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityGateTest {

    private val gate = CapabilityGate()

    private fun model(
        id: String = "m",
        vision: Boolean = false,
        tools: Boolean = false,
        embedding: Boolean = false,
        text: Boolean = true,
        context: Int = 8192,
        verified: Boolean = true,
        size: Long = 1_000_000_000
    ) = ModelRef(
        id = id, displayName = id, family = null, parameterSize = null, quantization = null,
        sizeBytes = size, modifiedAt = null,
        capabilities = ModelCapabilities(text, vision, tools, false, embedding, context, verified)
    )

    @Test
    fun `plain chat on a verified model is allowed`() {
        val d = gate.evaluate(model(), Requirements(minContextTokens = 4096))
        assertEquals(CapabilityGate.Decision.Allowed, d)
    }

    @Test
    fun `vision request on an unverified model asks for verification first`() {
        val d = gate.evaluate(model(verified = false), Requirements(needsVision = true))
        assertEquals(CapabilityGate.Decision.NeedsVerification, d)
    }

    @Test
    fun `vision request on a verified text model is blocked with remediation`() {
        val d = gate.evaluate(model(vision = false), Requirements(needsVision = true))
        val blocked = d as CapabilityGate.Decision.Blocked
        assertTrue(blocked.reason.contains("cannot read images"))
        assertTrue(blocked.remediation.isNotBlank())
    }

    @Test
    fun `tool request on a model without tool support is blocked`() {
        val d = gate.evaluate(model(tools = false), Requirements(needsTools = true))
        assertTrue(d is CapabilityGate.Decision.Blocked)
    }

    @Test
    fun `embedding only model cannot chat`() {
        val d = gate.evaluate(model(embedding = true, text = false), Requirements())
        assertTrue(d is CapabilityGate.Decision.Blocked)
    }

    @Test
    fun `too little context degrades rather than blocks`() {
        val d = gate.evaluate(model(context = 4096), Requirements(minContextTokens = 32_768))
        val degraded = d as CapabilityGate.Decision.Degraded
        assertTrue(degraded.reasons.single().contains("trimmed"))
    }

    @Test
    fun `unverified capabilities degrade a plain chat request`() {
        val d = gate.evaluate(model(verified = false), Requirements(minContextTokens = 4096))
        val degraded = d as CapabilityGate.Decision.Degraded
        assertTrue(degraded.reasons.any { it.contains("unverified") })
    }

    @Test
    fun `satisfies ignores degradations but respects hard blocks`() {
        assertTrue(gate.satisfies(model(context = 1024), Requirements(minContextTokens = 32_768)))
        assertFalse(gate.satisfies(model(vision = false), Requirements(needsVision = true)))
        assertFalse(gate.satisfies(model(vision = true, verified = false), Requirements(needsVision = true)))
    }
}
