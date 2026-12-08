package com.ultron.assistant.domain.router

import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.repository.ModelRepository
import com.ultron.assistant.domain.routing.CapabilityGate
import com.ultron.assistant.domain.routing.ModelRouter
import com.ultron.assistant.domain.routing.Requirements
import com.ultron.assistant.domain.routing.TaskKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionRoutingTest {

    private fun model(id: String, vision: Boolean) = ModelRef(
        id = id,
        displayName = id,
        family = null,
        parameterSize = "7B",
        quantization = "Q4_K_M",
        sizeBytes = 2_000_000_000,
        modifiedAt = null,
        capabilities = ModelCapabilities(
            imageInput = vision,
            toolCalling = false,
            contextTokens = 8192,
            verified = true
        )
    )

    private val emptyModels = object : ModelRepository {
        override fun observeAll(): Flow<List<ModelRef>> = flowOf(emptyList())
        override suspend fun get(modelId: String): ModelRef? = null
        override suspend fun refresh() = UltronResult.Ok(emptyList<ModelRef>())
        override suspend fun verifyCapabilities(modelId: String): UltronResult<ModelRef> =
            UltronResult.Ok(model(modelId, false))
        override suspend fun health() = UltronResult.Ok("0.5.0")
        override suspend fun resolveModelId(conversationModelId: String?): String? = conversationModelId
    }

    @Test
    fun `image with no vision model returns an actionable failure`() = runTest {
        val router = ModelRouter(emptyModels, CapabilityGate())
        val result = router.route(
            requirements = Requirements(needsVision = true, kind = TaskKind.VISION),
            explicitModelId = null,
            conversationModelId = null,
            selectedModelId = null,
            catalogue = listOf(model("llama3.2", vision = false))
        )
        assertTrue(result is UltronResult.Err)
        assertTrue((result as UltronResult.Err).error.message.contains("vision", ignoreCase = true))
    }

    @Test
    fun `image selects the vision model automatically`() = runTest {
        val router = ModelRouter(emptyModels, CapabilityGate())
        val result = router.route(
            requirements = Requirements(needsVision = true, kind = TaskKind.VISION),
            explicitModelId = null,
            conversationModelId = null,
            selectedModelId = null,
            catalogue = listOf(model("llama3.2", false), model("llava:7b", true))
        )
        assertTrue(result is UltronResult.Ok)
        assertEquals("llava:7b", (result as UltronResult.Ok).value.modelId)
    }

    @Test
    fun `manual text model with an image is refused not swapped`() = runTest {
        val router = ModelRouter(emptyModels, CapabilityGate())
        val result = router.route(
            requirements = Requirements(needsVision = true, kind = TaskKind.VISION),
            explicitModelId = "llama3.2",
            conversationModelId = null,
            selectedModelId = null,
            catalogue = listOf(model("llama3.2", false), model("llava:7b", true))
        )
        assertTrue(result is UltronResult.Err)
    }
}
