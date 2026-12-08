package com.ultron.assistant.domain.tools

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRegistryTest {

    private fun tool(id: String) = object : UltronTool {
        override val manifest = ToolManifest(
            id, "1.0.0", "t", "d", RiskLevel.READ_ONLY,
            buildJsonObject { put("type", "object") }, approval = ApprovalMode.NEVER,
            timeoutSeconds = 5, idempotent = true
        )
        override suspend fun execute(call: ToolCall, context: ToolContext) = error("unused")
    }

    @Test
    fun `registers tools and offers them`() {
        val registry = ToolRegistry(setOf(tool("a.one"), tool("b.two")))
        assertEquals(2, registry.manifests().size)
        assertTrue(registry.exists("a.one"))
    }

    @Test
    fun `duplicate ids fail construction`() {
        assertThrows(IllegalArgumentException::class.java) {
            ToolRegistry(setOf(tool("a.one"), tool("a.one")))
        }
    }

    @Test
    fun `invalid manifest id fails at manifest construction`() {
        assertThrows(IllegalArgumentException::class.java) {
            ToolManifest(
                "NotDotted", "1.0.0", "t", "d", RiskLevel.READ_ONLY,
                buildJsonObject { put("type", "object") }, approval = ApprovalMode.NEVER, timeoutSeconds = 5, idempotent = true
            )
        }
    }

    @Test
    fun `read only tool cannot declare always approval as never contradiction`() {
        // approval NEVER on a write risk must throw
        assertThrows(IllegalArgumentException::class.java) {
            ToolManifest(
                "write.thing", "1.0.0", "t", "d", RiskLevel.REVERSIBLE_WRITE,
                buildJsonObject { put("type", "object") }, approval = ApprovalMode.NEVER, timeoutSeconds = 5, idempotent = false
            )
        }
    }
}
