package com.ultron.assistant.domain.routing

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.repository.ModelRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRouterTest {

    private fun model(
        id: String,
        vision: Boolean = false,
        tools: Boolean = false,
        context: Int = 8192,
        verified: Boolean = true,
        size: Long = 2_000_000_000,
        family: String? = null
    ) = ModelRef(
        id = id, displayName = id, family = family, parameterSize = null, quantization = null,
        sizeBytes = size, modifiedAt = null,
        capabilities = ModelCapabilities(true, vision, tools, false, false, context, verified)
    )

    /** Returns verified capabilities for whatever the test says the server knows. */
    private class FakeModels(
        private val verifiedById: Map<String, ModelRef> = emptyMap(),
        private val verificationFails: Boolean = false
    ) : ModelRepository {
        var verifyCalls = 0
        override fun observeAll(): Flow<List<ModelRef>> = flowOf(emptyList())
        override suspend fun get(modelId: String) = verifiedById[modelId]
        override suspend fun refresh() = UltronResult.Ok(emptyList<ModelRef>())
        override suspend fun verifyCapabilities(modelId: String): UltronResult<ModelRef> {
            verifyCalls++
            if (verificationFails) return UltronResult.Err(UltronError.Unreachable("down"))
            return verifiedById[modelId]?.let { UltronResult.Ok(it) }
                ?: UltronResult.Err(UltronError.Validation("unknown"))
        }
        override suspend fun health() = UltronResult.Ok("0.5.0")
        override suspend fun resolveModelId(conversationModelId: String?) = conversationModelId
    }

    private fun router(models: ModelRepository) = ModelRouter(models, CapabilityGate())

    @Test
    fun `empty catalogue produces an actionable error`() = runTest {
        val result = router(FakeModels()).route(Requirements(), null, null, null, emptyList())
        val error = (result as UltronResult.Err).error
        assertTrue(error.message.contains("No models are available"))
    }

    @Test
    fun `explicit override is obeyed`() = runTest {
        val catalogue = listOf(model("a"), model("b"))
        val result = router(FakeModels()).route(Requirements(), "b", "a", "a", catalogue)
        val decision = (result as UltronResult.Ok).value
        assertEquals("b", decision.modelId)
        assertFalse(decision.automatic)
    }

    @Test
    fun `explicit override that cannot serve the request fails loudly instead of substituting`() = runTest {
        val catalogue = listOf(model("text-only"), model("vision-model", vision = true))
        val result = router(FakeModels()).route(
            Requirements(needsVision = true), "text-only", null, null, catalogue
        )
        assertTrue(result is UltronResult.Err)
        assertTrue((result as UltronResult.Err).error.message.contains("cannot read images"))
    }

    @Test
    fun `unknown override model is reported as removed`() = runTest {
        val result = router(FakeModels()).route(Requirements(), "ghost", null, null, listOf(model("a")))
        assertTrue((result as UltronResult.Err).error.message.contains("not on the server"))
    }

    @Test
    fun `conversation model wins over the global selection`() = runTest {
        val catalogue = listOf(model("pinned"), model("global"))
        val result = router(FakeModels()).route(Requirements(), null, "pinned", "global", catalogue)
        assertEquals("pinned", (result as UltronResult.Ok).value.modelId)
    }

    @Test
    fun `conversation model that cannot serve falls through to automatic`() = runTest {
        val catalogue = listOf(model("pinned"), model("seer", vision = true))
        val result = router(FakeModels()).route(
            Requirements(needsVision = true), null, "pinned", null, catalogue
        )
        val decision = (result as UltronResult.Ok).value
        assertEquals("seer", decision.modelId)
        assertTrue(decision.automatic)
    }

    @Test
    fun `plain chat never triggers a verification call`() = runTest {
        val models = FakeModels()
        val catalogue = listOf(model("a", verified = false), model("b", verified = false))
        router(models).route(Requirements(), null, null, null, catalogue)
        assertEquals(0, models.verifyCalls)
    }

    @Test
    fun `vision request verifies unknown models then picks the capable one`() = runTest {
        val unverified = model("maybe-seer", verified = false)
        val models = FakeModels(mapOf("maybe-seer" to model("maybe-seer", vision = true)))
        val result = router(models).route(
            Requirements(needsVision = true), null, null, null, listOf(unverified)
        )
        assertEquals("maybe-seer", (result as UltronResult.Ok).value.modelId)
        assertTrue(models.verifyCalls > 0)
    }

    @Test
    fun `verification failure is reported as unreachable not as unsupported`() = runTest {
        val models = FakeModels(verificationFails = true)
        val result = router(models).route(
            Requirements(needsVision = true), "unknown-caps", null, null,
            listOf(model("unknown-caps", verified = false))
        )
        assertTrue((result as UltronResult.Err).error is UltronError.Unreachable)
    }

    @Test
    fun `no capable model explains missing tool capability`() = runTest {
        val result = router(FakeModels()).route(
            Requirements(needsTools = true), null, null, null, listOf(model("plain"))
        )
        assertTrue((result as UltronResult.Err).error.message.contains("tool", ignoreCase = true))
    }

    @Test
    fun `larger context wins when the request is long`() = runTest {
        val catalogue = listOf(model("small", context = 4096), model("big", context = 131_072))
        val result = router(FakeModels()).route(
            Requirements(minContextTokens = 32_768, kind = TaskKind.LONG_INPUT),
            null, null, null, catalogue
        )
        assertEquals("big", (result as UltronResult.Ok).value.modelId)
    }

    @Test
    fun `coding task prefers a coder family when context is equal`() = runTest {
        val catalogue = listOf(model("general", size = 4_000_000_000), model("qwen2.5-coder", size = 4_000_000_000))
        val result = router(FakeModels()).route(
            Requirements(kind = TaskKind.CODING, minContextTokens = 4096), null, null, null, catalogue
        )
        assertEquals("qwen2.5-coder", (result as UltronResult.Ok).value.modelId)
    }

    @Test
    fun `equal scores break towards the smaller faster model`() = runTest {
        val catalogue = listOf(
            model("large", size = 40_000_000_000),
            model("small", size = 2_000_000_000)
        )
        val result = router(FakeModels()).route(
            Requirements(minContextTokens = 4096), null, null, null, catalogue
        )
        assertEquals("small", (result as UltronResult.Ok).value.modelId)
    }

    @Test
    fun `degradations are carried into the decision not swallowed`() = runTest {
        val result = router(FakeModels()).route(
            Requirements(minContextTokens = 65_536), null, null, "tiny",
            listOf(model("tiny", context = 4096))
        )
        val decision = (result as UltronResult.Ok).value
        assertEquals("tiny", decision.modelId)
        assertTrue(decision.degradations.any { it.contains("trimmed") })
    }

    @Test
    fun `every decision carries a human readable reason`() = runTest {
        val catalogue = listOf(model("a"))
        val explicit = router(FakeModels()).route(Requirements(), "a", null, null, catalogue)
        val auto = router(FakeModels()).route(Requirements(), null, null, null, catalogue)
        assertTrue((explicit as UltronResult.Ok).value.reason.isNotBlank())
        assertTrue((auto as UltronResult.Ok).value.reason.contains("automatically"))
    }
}
