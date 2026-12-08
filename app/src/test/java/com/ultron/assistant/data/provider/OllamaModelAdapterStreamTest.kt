package com.ultron.assistant.data.provider

import app.cash.turbine.test
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.network.OllamaApi
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.domain.model.GenerationSettings
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.ChatTurn
import com.ultron.assistant.domain.provider.StopReason
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OllamaModelAdapterStreamTest {

    private fun adapterFor(body: String, status: HttpStatusCode = HttpStatusCode.OK): OllamaModelAdapter {
        val engine = MockEngine {
            respond(
                content = ByteReadChannel(body),
                status = status,
                headers = headersOf("Content-Type", "application/x-ndjson")
            )
        }
        val client = HttpClient(engine) {
            expectSuccess = false
            install(ContentNegotiation) { json(UltronJson) }
        }
        val api = OllamaApi(client) { "http://test:11434" }
        return OllamaModelAdapter(api, Dispatchers.Unconfined)
    }

    private val request = ChatRequest(
        modelId = "llama3.2",
        turns = listOf(ChatTurn(MessageRole.USER, "hi")),
        settings = GenerationSettings(),
        requestId = "req_1"
    )

    @Test
    fun `text deltas then done with usage`() = runTest {
        val body = """
            {"model":"llama3.2","message":{"role":"assistant","content":"Hel"},"done":false}

            {"model":"llama3.2","message":{"role":"assistant","content":"lo"},"done":false}
            {"model":"llama3.2","message":{"role":"assistant","content":""},"done":true,"done_reason":"stop","prompt_eval_count":12,"eval_count":2,"total_duration":1500000000}
        """.trimIndent()

        adapterFor(body).streamChat(request).test {
            assertEquals(ChatChunk.Text("Hel"), awaitItem())
            assertEquals(ChatChunk.Text("lo"), awaitItem())
            val done = awaitItem() as ChatChunk.Done
            assertEquals(StopReason.STOP, done.stopReason)
            assertEquals(12, done.usage!!.tokensIn)
            assertEquals(2, done.usage!!.tokensOut)
            assertEquals(1500, done.usage!!.totalDurationMs)
            awaitComplete()
        }
    }

    @Test
    fun `tool calls are emitted once before done`() = runTest {
        val body = """
            {"message":{"role":"assistant","content":"","tool_calls":[{"function":{"name":"time.now","arguments":{"tz":"UTC"}}}]},"done":false}
            {"message":{"role":"assistant","content":""},"done":true,"done_reason":"stop"}
        """.trimIndent()

        adapterFor(body).streamChat(request).test {
            val tools = awaitItem() as ChatChunk.Tools
            assertEquals("time.now", tools.proposals[0].toolName)
            val done = awaitItem() as ChatChunk.Done
            assertEquals(StopReason.TOOL_CALLS, done.stopReason)
            awaitComplete()
        }
    }

    @Test
    fun `thinking chunks are separated from text`() = runTest {
        val body = """
            {"message":{"role":"assistant","content":"","thinking":"let me"},"done":false}
            {"message":{"role":"assistant","content":"42"},"done":true}
        """.trimIndent()

        adapterFor(body).streamChat(request).test {
            assertEquals(ChatChunk.Thinking("let me"), awaitItem())
            assertEquals(ChatChunk.Text("42"), awaitItem())
            assertTrue(awaitItem() is ChatChunk.Done)
            awaitComplete()
        }
    }

    @Test
    fun `stream without done marker is a contract error`() = runTest {
        val body = """{"message":{"role":"assistant","content":"partial"},"done":false}"""
        adapterFor(body).streamChat(request).test {
            assertEquals(ChatChunk.Text("partial"), awaitItem())
            val e = awaitError()
            assertTrue(e is UltronError.ProviderContract)
        }
    }

    @Test
    fun `inline error field becomes transient provider error`() = runTest {
        val body = """{"error":"model is loading"}"""
        adapterFor(body).streamChat(request).test {
            val e = awaitError()
            assertTrue(e is UltronError.TransientProvider)
        }
    }

    @Test
    fun `404 means model not pulled and is a validation error`() = runTest {
        val body = """{"error":"model 'nope' not found"}"""
        adapterFor(body, HttpStatusCode.NotFound).streamChat(request).test {
            val e = awaitError()
            assertTrue(e is UltronError.Validation)
            assertTrue(e.message!!.contains("not found"))
        }
    }

    @Test
    fun `503 is transient and retryable`() = runTest {
        adapterFor("""{"error":"busy"}""", HttpStatusCode.ServiceUnavailable)
            .streamChat(request).test {
                val e = awaitError() as UltronError
                assertTrue(e.retryable)
                assertEquals("transient_provider", e.code)
            }
    }
}
