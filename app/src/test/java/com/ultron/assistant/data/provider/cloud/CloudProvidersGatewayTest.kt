package com.ultron.assistant.data.provider.cloud

import app.cash.turbine.test
import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.network.OllamaApi
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.core.settings.ApiKeys
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.core.settings.UltronSettings
import com.ultron.assistant.data.provider.CompositeModelAdapter
import com.ultron.assistant.data.provider.OllamaModelAdapter
import com.ultron.assistant.domain.model.GenerationSettings
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.ChatTurn
import com.ultron.assistant.domain.provider.StopReason
import com.ultron.assistant.testing.FakeSettingsRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudProvidersGatewayTest {

    private fun secretsWith(keys: ApiKeys): SecretStore = mockk {
        every { current() } returns keys
    }

    private fun chatRequest(modelId: String = "@auto", voiceMode: Boolean = false) = ChatRequest(
        modelId = modelId,
        turns = listOf(ChatTurn(MessageRole.USER, "Say hello cleanly.")),
        settings = GenerationSettings(),
        requestId = "req_cloud_1",
        voiceMode = voiceMode
    )

    @Test
    fun `ollama cloud discovers catalog from https ollama com with bearer header and zero localhost dependency`() = runTest {
        val seenUrls = mutableListOf<String>()
        val seenAuth = mutableListOf<String?>()
        val engine = MockEngine { req ->
            seenUrls += req.url.toString()
            seenAuth += req.headers[HttpHeaders.Authorization]
            when (req.url.encodedPath) {
                "/api/tags" -> respond(
                    content = """{"models":[{"name":"gpt-oss:120b-cloud"},{"name":"qwen3-coder:480b-cloud"},{"name":"gemini-3-flash-preview"}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json")
                )
                "/api/chat" -> respond(
                    content = ByteReadChannel(
                        """
                        {"model":"gemini-3-flash-preview","message":{"role":"assistant","content":"Hello "},"done":false}
                        {"model":"gemini-3-flash-preview","message":{"role":"assistant","content":"from cloud."},"done":false}
                        {"model":"gemini-3-flash-preview","message":{"role":"assistant","content":""},"done":true,"done_reason":"stop","prompt_eval_count":10,"eval_count":3,"total_duration":420000000}
                        """.trimIndent()
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/x-ndjson")
                )
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val http = HttpClient(engine) {
            expectSuccess = false
            install(ContentNegotiation) { json(UltronJson) }
        }
        val adapter = OllamaCloudAdapter(http, secretsWith(ApiKeys(ollamaCloud = "olc_test_secret_123")))

        val validation = adapter.validateKey("olc_test_secret_123")
        assertTrue(validation is UltronResult.Ok)
        val ranked = (validation as UltronResult.Ok).value
        assertEquals("gemini-3-flash-preview", ranked.first())

        adapter.stream(chatRequest("@ollama_cloud"), explicitModel = null).test {
            assertEquals(ChatChunk.Text("Hello "), awaitItem())
            assertEquals(ChatChunk.Text("from cloud."), awaitItem())
            val done = awaitItem() as ChatChunk.Done
            assertEquals(StopReason.STOP, done.stopReason)
            assertEquals(10, done.usage?.tokensIn)
            assertEquals(3, done.usage?.tokensOut)
            awaitComplete()
        }

        assertTrue(seenUrls.isNotEmpty())
        assertTrue(seenUrls.all { it.startsWith("https://ollama.com/") })
        assertTrue(seenUrls.none { it.contains("127.0.0.1") || it.contains("localhost") })
        assertTrue(seenAuth.all { it == "Bearer olc_test_secret_123" })
    }

    @Test
    fun `cerebras sends max_completion_tokens and discovers models dynamically`() = runTest {
        var chatBody = ""
        val engine = MockEngine { req ->
            when (req.url.encodedPath) {
                "/v1/models" -> respond(
                    content = """{"data":[{"id":"qwen-3-32b"},{"id":"llama3.1-8b"}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json")
                )
                "/v1/chat/completions" -> {
                    chatBody = (req.body as? io.ktor.http.content.TextContent)?.text
                        ?: (req.body as? io.ktor.http.content.OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString()
                        ?: ""
                    respond(
                        content = ByteReadChannel(
                            "data: {\"choices\":[{\"delta\":{\"content\":\"Fast \"}}]}\n\n" +
                                "data: {\"choices\":[{\"delta\":{\"content\":\"reply.\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":8,\"completion_tokens\":2,\"completion_time\":0.05,\"total_time\":0.09}}\n\n" +
                                "data: [DONE]\n\n"
                        ),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "text/event-stream")
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val client = HttpClient(engine) { expectSuccess = false }
        val adapter = CerebrasAdapter(CloudHttp(client), secretsWith(ApiKeys(cerebras = "csk-test-123")))

        val models = adapter.rankedModels()
        assertEquals("llama3.1-8b", models.first())

        val chunks = adapter.stream(chatRequest("@cerebras"), explicitModel = null).toList()
        assertEquals("Fast reply.", chunks.filterIsInstance<ChatChunk.Text>().joinToString("") { it.text })
        val done = chunks.filterIsInstance<ChatChunk.Done>().single()
        assertEquals(50L, done.usage?.evalDurationMs)
        assertTrue(chatBody.contains("\"max_completion_tokens\""))
        assertFalse(chatBody.contains("\"max_tokens\""))
    }

    @Test
    fun `openrouter filters strictly free models and rejects explicit paid model IDs`() = runTest {
        val rawJson = UltronJson.parseToJsonElement(
            """
            {
              "data": [
                {"id":"openai/gpt-4o","name":"GPT-4o","pricing":{"prompt":"0.0000025","completion":"0.00001"},"context_length":128000,"architecture":{"input_modalities":["text","image"]},"supported_parameters":["tools"]},
                {"id":"meta-llama/llama-3.3-70b-instruct:free","name":"Llama 3.3 Free","pricing":{"prompt":"0","completion":"0"},"context_length":65536,"architecture":{"input_modalities":["text"]},"supported_parameters":[]},
                {"id":"openrouter/free","name":"Free Router","pricing":{"prompt":"0","completion":"0"},"context_length":32768}
              ]
            }
            """.trimIndent()
        ) as JsonObject
        val parsed = CloudParsers.parseOpenRouterModels(rawJson)
        val freeIds = parsed.filter { it.isFree }.map { it.id }
        assertEquals(2, freeIds.size)
        assertFalse(freeIds.contains("openai/gpt-4o"))

        val engine = MockEngine { respond("""{"data":[]}""", HttpStatusCode.OK) }
        val adapter = OpenRouterAdapter(CloudHttp(HttpClient(engine)), secretsWith(ApiKeys(openRouter = "sk-or-v1-test")))
        var validationError: Throwable? = null
        try {
            adapter.stream(chatRequest("@openrouter/openai/gpt-4o"), explicitModel = "openai/gpt-4o").toList()
        } catch (t: Throwable) {
            validationError = t
        }
        assertTrue(validationError is UltronError.Validation)
    }

    @Test
    fun `provider health tracker computes percentiles and avoids sub-second false timeouts`() {
        val clock = FixedClock(10_000L)
        val tracker = ProviderHealthTracker(clock)

        listOf(320L, 410L, 520L, 610L, 1_100L).forEach { tracker.recordSuccess("groq", it) }
        val stats = tracker.snapshot()["groq"]
        assertNotNull(stats)
        assertEquals(520L, stats!!.medianTtftMs)
        assertEquals(1_100L, stats.p95TtftMs)

        // Adaptive voice deadline should respect configured floor and P95 headroom (never brittle 250ms).
        val adaptive = tracker.adaptiveFirstTokenTimeoutMs(
            providerId = "groq",
            voiceMode = true,
            configuredVoiceDeadlineMs = 4_500L,
            defaultFirstTokenMs = 15_000L
        )
        assertTrue(adaptive >= 4_500L)

        // Cooling-down provider moves behind healthy providers.
        tracker.recordFailure("groq", cooldownMs = 20_000L)
        val ordered = tracker.rankCandidates(
            preferredOrder = listOf("groq", "cerebras", "ollama_cloud"),
            configuredIds = listOf("groq", "cerebras", "ollama_cloud")
        )
        assertEquals(listOf("cerebras", "ollama_cloud", "groq"), ordered)
    }

    @Test
    fun `composite gateway falls back on 429 before first token`() = runBlocking {
        var cerebrasCalls = 0
        val engine = MockEngine { req ->
            when {
                req.url.host == "api.groq.com" && req.url.encodedPath.endsWith("/models") -> respond(
                    """{"data":[{"id":"llama-3.1-8b-instant"}]}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json")
                )
                req.url.host == "api.groq.com" && req.url.encodedPath.endsWith("/chat/completions") -> respond(
                    """{"error":{"message":"rate limit"}}""",
                    HttpStatusCode.TooManyRequests,
                    headersOf(HttpHeaders.ContentType, "application/json")
                )
                req.url.host == "api.cerebras.ai" && req.url.encodedPath.endsWith("/models") -> respond(
                    """{"data":[{"id":"llama3.1-8b"}]}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json")
                )
                req.url.host == "api.cerebras.ai" && req.url.encodedPath.endsWith("/chat/completions") -> {
                    cerebrasCalls++
                    if (cerebrasCalls == 1) {
                        respond(
                            ByteReadChannel(
                                "data: {\"choices\":[{\"delta\":{\"content\":\"Cerebras recovered.\"},\"finish_reason\":\"stop\"}]}\n\n" +
                                    "data: [DONE]\n\n"
                            ),
                            HttpStatusCode.OK,
                            headersOf(HttpHeaders.ContentType, "text/event-stream")
                        )
                    } else {
                        // Emit partial text then terminate abnormally without [DONE] vs HTTP 500 error test below:
                        // Simulate direct @cerebras single-shot partial stream then failure.
                        respond(
                            ByteReadChannel("data: {\"choices\":[{\"delta\":{\"content\":\"Partial answer \"}}]}\n\n"),
                            HttpStatusCode.OK,
                            headersOf(HttpHeaders.ContentType, "text/event-stream")
                        )
                    }
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val client = HttpClient(engine) {
            expectSuccess = false
            install(ContentNegotiation) { json(UltronJson) }
        }
        val secrets = secretsWith(ApiKeys(groq = "gsk_1", cerebras = "csk-2"))
        val cloudHttp = CloudHttp(client)
        val settingsRepo = FakeSettingsRepository(
            UltronSettings(preferredCloudOrder = listOf("groq", "cerebras"))
        )
        val clock = FixedClock(1_000L)
        val healthTracker = ProviderHealthTracker(clock)
        val ollamaAdapter = OllamaModelAdapter(OllamaApi(client) { "http://127.0.0.1:11434" }, Dispatchers.Unconfined)

        val gateway = CompositeModelAdapter(
            ollama = ollamaAdapter,
            gemini = GeminiAdapter(cloudHttp, secrets),
            nvidia = NvidiaAdapter(cloudHttp, secrets),
            groq = GroqAdapter(cloudHttp, secrets),
            cerebras = CerebrasAdapter(cloudHttp, secrets),
            ollamaCloud = OllamaCloudAdapter(client, secrets),
            openRouter = OpenRouterAdapter(cloudHttp, secrets),
            secrets = secrets,
            settingsRepo = settingsRepo,
            healthTracker = healthTracker,
            clock = clock,
            preconnect = mockk(relaxed = true)
        )

        val chunks = gateway.streamChat(chatRequest("@auto", voiceMode = true)).toList()
        assertTrue(chunks.any { it is ChatChunk.Notice && it.message.contains("Cerebras") })
        assertEquals("Cerebras recovered.", chunks.filterIsInstance<ChatChunk.Text>().joinToString("") { it.text })
        assertTrue(chunks.any { it is ChatChunk.Done && it.stopReason == StopReason.STOP })
        assertTrue((healthTracker.snapshot()["groq"]?.failureCount ?: 0) >= 1)
    }

    @Test
    fun `composite gateway stops instead of splicing a second response after partial text`() = runTest {
        var groqCalls = 0
        var cerebrasCalls = 0
        val mockGroq = mockk<GroqAdapter>()
        val mockCerebras = mockk<CerebrasAdapter>()
        val mockGemini = mockk<GeminiAdapter>(relaxed = true)
        val mockNvidia = mockk<NvidiaAdapter>(relaxed = true)
        val mockOllamaCloud = mockk<OllamaCloudAdapter>(relaxed = true)
        val mockOpenRouter = mockk<OpenRouterAdapter>(relaxed = true)
        val mockOllama = mockk<OllamaModelAdapter>(relaxed = true)

        every { mockGroq.isConfigured } returns true
        every { mockCerebras.isConfigured } returns true
        every { mockGemini.isConfigured } returns false
        every { mockNvidia.isConfigured } returns false
        every { mockOllamaCloud.isConfigured } returns false
        every { mockOpenRouter.isConfigured } returns false
        every { mockGroq.stream(any(), any()) } answers {
            groqCalls++
            kotlinx.coroutines.flow.flow {
                emit(ChatChunk.Text("Partial output "))
                throw UltronError.TransientProvider("stream dropped", 503)
            }
        }
        every { mockCerebras.stream(any(), any()) } answers {
            cerebrasCalls++
            kotlinx.coroutines.flow.flow {
                emit(ChatChunk.Text("Fallback text"))
                emit(ChatChunk.Done(null, StopReason.STOP))
            }
        }

        val clock = FixedClock(1_000L)
        val gateway = CompositeModelAdapter(
            ollama = mockOllama,
            gemini = mockGemini,
            nvidia = mockNvidia,
            groq = mockGroq,
            cerebras = mockCerebras,
            ollamaCloud = mockOllamaCloud,
            openRouter = mockOpenRouter,
            secrets = secretsWith(ApiKeys(groq = "gsk_1", cerebras = "csk-2")),
            settingsRepo = FakeSettingsRepository(UltronSettings(preferredCloudOrder = listOf("groq", "cerebras"))),
            healthTracker = ProviderHealthTracker(clock),
            clock = clock,
            preconnect = mockk(relaxed = true)
        )

        val chunks = mutableListOf<ChatChunk>()
        var caught: Throwable? = null
        try {
            gateway.streamChat(chatRequest("@auto", voiceMode = true)).collect { chunks += it }
        } catch (t: Throwable) {
            caught = t
        }
        assertEquals(1, groqCalls)
        assertEquals(0, cerebrasCalls)
        assertEquals(listOf("Partial output "), chunks.filterIsInstance<ChatChunk.Text>().map { it.text })
        assertTrue(chunks.any { it is ChatChunk.Notice && it.message == "Served by Groq" })
        assertNotNull(caught)
    }

    @Test
    fun `ollama cloud validateKey rejects invalid credentials on usage endpoint even when tags is public`() = runTest {
        val engine = MockEngine { req ->
            when (req.url.encodedPath) {
                "/api/usage" -> respond("""{"error":"invalid credentials"}""", HttpStatusCode.Unauthorized)
                "/api/tags" -> respond("""{"models":[{"name":"glm-5.3-flash"}]}""", HttpStatusCode.OK)
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val adapter = OllamaCloudAdapter(HttpClient(engine), secretsWith(ApiKeys()))
        val res = adapter.validateKey("bad_key")
        assertTrue(res is UltronResult.Err)
        assertTrue((res as UltronResult.Err).error is UltronError.Authorisation)
    }

    @Test
    fun `ollama cloud filters v1 models capabilities and falls back pre-output to chat completions`() = runTest {
        var nativeBody = ""
        var v1ChatCalled = false
        val engine = MockEngine { req ->
            when (req.url.encodedPath) {
                "/api/usage" -> respond("""{"usage":[]}""", HttpStatusCode.OK)
                "/v1/models" -> respond(
                    content = """
                    {
                      "models":[
                        {"slug":"clef:27b","supported_in_api":false,"visibility":"hide"},
                        {"slug":"glm-5.3-flash","supported_in_api":true,"visibility":"list","context_window":1048576,"input_modalities":["text","image"],"supported_reasoning_levels":[{"effort":"low"},{"effort":"high"}]}
                      ]
                    }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json")
                )
                "/api/chat" -> {
                    nativeBody = (req.body as? io.ktor.http.content.TextContent)?.text.orEmpty()
                    // Simulate object-shaped error line or upstream 502 contract before output
                    respond(
                        content = ByteReadChannel("""{"error":{"message":"upstream runner mismatch"}}"""),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-ndjson")
                    )
                }
                "/v1/chat/completions" -> {
                    v1ChatCalled = true
                    respond(
                        content = ByteReadChannel(
                            "data: {\"choices\":[{\"delta\":{\"content\":\"Recovered via v1.\"},\"finish_reason\":\"stop\"}]}\n\n" +
                                "data: [DONE]\n\n"
                        ),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "text/event-stream")
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val adapter = OllamaCloudAdapter(HttpClient(engine), secretsWith(ApiKeys(ollamaCloud = "olc_valid")))
        val validated = adapter.validateKey("olc_valid") as UltronResult.Ok
        assertEquals(listOf("glm-5.3-flash"), validated.value)
        assertTrue(adapter.cachedMeta()["glm-5.3-flash"]?.supportsVision == true)
        assertEquals(1_048_576, adapter.cachedMeta()["glm-5.3-flash"]?.contextTokens)

        val chunks = adapter.stream(chatRequest("@ollama_cloud/glm-5.3-flash"), explicitModel = "glm-5.3-flash").toList()
        assertTrue(v1ChatCalled)
        assertTrue(nativeBody.contains("\"think\":\"low\""))
        assertEquals("Recovered via v1.", chunks.filterIsInstance<ChatChunk.Text>().joinToString("") { it.text })
    }

    @Test
    fun `nvidia and openrouter reject invalid keys despite public models and support live rankings`() = runTest {
        val engine = MockEngine { req ->
            when {
                req.url.host == "integrate.api.nvidia.com" && req.url.encodedPath == "/v1/models" -> respond(
                    """{"data":[{"id":"nvidia/nemotron-3.5-lightning-30b-a3b"},{"id":"nvidia/embed-qa-4"}]}""",
                    HttpStatusCode.OK
                )
                req.url.host == "integrate.api.nvidia.com" && req.url.encodedPath == "/v1/chat/completions" -> respond(
                    """{"status":403,"title":"Forbidden","detail":"Authorization failed"}""",
                    HttpStatusCode.Forbidden
                )
                req.url.host == "openrouter.ai" && req.url.encodedPath == "/api/v1/key" -> respond(
                    """{"error":{"message":"Invalid key","code":401}}""",
                    HttpStatusCode.Unauthorized
                )
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val cloudHttp = CloudHttp(HttpClient(engine))
        val nvidia = NvidiaAdapter(cloudHttp, secretsWith(ApiKeys()))
        val nvRes = nvidia.validateKey("nvapi-bad")
        assertTrue(nvRes is UltronResult.Err && nvRes.error is UltronError.Authorisation)

        val openRouter = OpenRouterAdapter(cloudHttp, secretsWith(ApiKeys()))
        val orRes = openRouter.validateKey("sk-or-bad")
        assertTrue(orRes is UltronResult.Err && orRes.error is UltronError.Authorisation)

        val rankedNv = CloudRanking.rankNvidia(listOf("nvidia/embed-qa-4", "nvidia/nemotron-3.5-lightning-30b-a3b", "z-ai/glm-5.3-flash"))
        assertEquals(listOf("nvidia/nemotron-3.5-lightning-30b-a3b", "z-ai/glm-5.3-flash"), rankedNv)

        assertTrue(CloudHttpException("Ollama Cloud", 402, "credits exhausted").toUltron() is UltronError.Authorisation)
        assertTrue(CloudHttpException("NVIDIA", 410, "model retired").toUltron() is UltronError.Validation)
        assertEquals("Wrong API Key", CloudParsers.apiError("""{"message":"Wrong API Key","code":"wrong_api_key"}"""))
    }
}
