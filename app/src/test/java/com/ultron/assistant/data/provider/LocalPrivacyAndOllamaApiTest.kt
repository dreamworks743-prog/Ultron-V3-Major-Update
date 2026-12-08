package com.ultron.assistant.data.provider

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.network.OllamaApi
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.repository.ModelRepository
import com.ultron.assistant.domain.routing.CapabilityGate
import com.ultron.assistant.domain.routing.ModelRouter
import com.ultron.assistant.domain.routing.Requirements
import com.ultron.assistant.domain.routing.TaskKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPrivacyAndOllamaApiTest {

    private fun model(id: String, vision: Boolean) = ModelRef(
        id = id,
        displayName = id,
        family = null,
        parameterSize = null,
        quantization = null,
        sizeBytes = 1_000_000,
        modifiedAt = null,
        capabilities = ModelCapabilities(
            textInput = true,
            imageInput = vision,
            toolCalling = !id.startsWith("@"),
            thinking = false,
            embedding = false,
            contextTokens = 8192,
            verified = true
        )
    )

    private val repo = object : ModelRepository {
        override fun observeAll(): Flow<List<ModelRef>> = flowOf(emptyList())
        override suspend fun get(modelId: String): ModelRef? = null
        override suspend fun refresh() = UltronResult.Ok(emptyList<ModelRef>())
        override suspend fun verifyCapabilities(modelId: String) =
            UltronResult.Err(UltronError.Validation("unused"))
        override suspend fun health() = UltronResult.Ok("0.40.21")
        override suspend fun resolveModelId(conversationModelId: String?): String? = conversationModelId
    }

    @Test
    fun `selected local model never falls back to cloud when privacy guard is default`() = runTest {
        val router = ModelRouter(repo, CapabilityGate())
        val catalogue = listOf(model("@gemini", vision = true), model("qwen2.5:3b", vision = false))

        val blocked = router.route(
            requirements = Requirements(needsVision = true, kind = TaskKind.VISION),
            explicitModelId = null,
            conversationModelId = null,
            selectedModelId = "qwen2.5:3b",
            catalogue = catalogue,
            allowCloudFallback = false
        )
        assertTrue(blocked is UltronResult.Err)
        assertTrue((blocked as UltronResult.Err).error.message.contains("Local-only privacy"))

        val allowed = router.route(
            requirements = Requirements(needsVision = true, kind = TaskKind.VISION),
            explicitModelId = null,
            conversationModelId = null,
            selectedModelId = "qwen2.5:3b",
            catalogue = catalogue,
            allowCloudFallback = true
        )
        assertEquals("@gemini", (allowed as UltronResult.Ok).value.modelId)
    }

    @Test
    fun `ollama ps parses running models and warmModel posts empty chat messages`() = runTest {
        val seenPaths = mutableListOf<String>()
        val seenBodies = mutableListOf<String>()
        val engine = MockEngine { req ->
            seenPaths += req.url.encodedPath
            val bodyBytes = (req.body as? io.ktor.http.content.OutgoingContent.ByteArrayContent)?.bytes()
            seenBodies += bodyBytes?.decodeToString().orEmpty()
            if (req.url.encodedPath == "/api/ps") {
                respond(
                    content = """{"models":[{"name":"qwen2.5:3b","model":"qwen2.5:3b","size":2000,"size_vram":1000}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf("Content-Type", "application/json")
                )
            } else {
                respond(
                    content = """{"done":true}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf("Content-Type", "application/json")
                )
            }
        }
        val client = HttpClient(engine) {
            expectSuccess = false
            install(ContentNegotiation) { json(UltronJson) }
        }
        val api = OllamaApi(client) { "http://127.0.0.1:11434" }

        val ps = api.ps()
        assertEquals(1, ps.models.size)
        assertEquals("qwen2.5:3b", ps.models.first().name)
        assertEquals(1000L, ps.models.first().sizeVram)

        api.warmModel("qwen2.5:3b", "5m")
        assertTrue("/api/chat" in seenPaths)
        assertTrue(seenBodies.last().contains("\"messages\":[]"))
        assertTrue(seenBodies.last().contains("\"keep_alive\":\"5m\""))
    }
}
