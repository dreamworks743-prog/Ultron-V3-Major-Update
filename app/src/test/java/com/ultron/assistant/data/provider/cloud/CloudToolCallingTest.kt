package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.settings.ApiKeys
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.domain.model.GenerationSettings
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.provider.ChatChunk
import com.ultron.assistant.domain.provider.ChatRequest
import com.ultron.assistant.domain.provider.ChatTurn
import com.ultron.assistant.domain.provider.StopReason
import com.ultron.assistant.domain.provider.ToolSchema
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudToolCallingTest {

    private val schemas = listOf(
        ToolSchema(
            name = "http.fetch_allowlisted",
            description = "Fetch web content",
            parametersJson = """{"type":"object","additionalProperties":false,"properties":{"url":{"type":"string","pattern":"^https?://"}},"required":["url"]}"""
        ),
        ToolSchema(
            name = "time.now",
            description = "Current time",
            parametersJson = """{"type":"object","additionalProperties":false}"""
        )
    )

    private fun secretsWith(keys: ApiKeys): SecretStore = mockk {
        every { current() } returns keys
    }

    @Test
    fun `groq streams split openai tool call deltas and handles round 2 tool results`() = runTest {
        var capturedBody = ""
        val engine = MockEngine { req ->
            capturedBody = (req.body as? TextContent)?.text.orEmpty()
            respond(
                content = ByteReadChannel(
                    "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"name\":\"http__fetch_allowlisted\",\"arguments\":\"{\\\"url\\\":\\\"https://\"}}]}}]}\n\n" +
                        "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"example.com\\\"}\"}}]},\"finish_reason\":\"tool_calls\"}]}\n\n" +
                        "data: [DONE]\n\n"
                ),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream")
            )
        }
        val groq = GroqAdapter(CloudHttp(HttpClient(engine)), secretsWith(ApiKeys(groq = "gsk_tool")))
        val req = ChatRequest(
            modelId = "@groq",
            turns = listOf(
                ChatTurn(MessageRole.USER, "Check time and example.com"),
                ChatTurn(MessageRole.TOOL, "{\"iso\":\"2026-12-08\"}", toolName = "time.now")
            ),
            settings = GenerationSettings(),
            tools = schemas,
            requestId = "req_tool_1"
        )

        val chunks = groq.stream(req, explicitModel = null).toList()
        assertTrue(capturedBody.contains("\"http__fetch_allowlisted\""))
        assertTrue(capturedBody.contains("\"time__now\""))
        assertTrue(capturedBody.contains("[Tool result: time.now]"))

        val toolsChunk = chunks.filterIsInstance<ChatChunk.Tools>().single()
        assertEquals(1, toolsChunk.proposals.size)
        assertEquals("http.fetch_allowlisted", toolsChunk.proposals[0].toolName)
        assertEquals("\"https://example.com\"", toolsChunk.proposals[0].arguments["url"].toString())
        val done = chunks.filterIsInstance<ChatChunk.Done>().single()
        assertEquals(StopReason.TOOL_CALLS, done.stopReason)
    }

    @Test
    fun `gemini sanitizes schemas and parses functionCall parts cleanly`() = runTest {
        var capturedBody = ""
        val engine = MockEngine { req ->
            capturedBody = (req.body as? TextContent)?.text.orEmpty()
            respond(
                content = ByteReadChannel(
                    "data: {\"candidates\":[{\"content\":{\"parts\":[{\"functionCall\":{\"name\":\"time__now\",\"args\":{}}}]},\"finishReason\":\"STOP\"}],\"usageMetadata\":{\"promptTokenCount\":20,\"candidatesTokenCount\":5}}\n\n"
                ),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream")
            )
        }
        val gemini = GeminiAdapter(CloudHttp(HttpClient(engine)), secretsWith(ApiKeys(gemini = "AIzaTest")))
        val req = ChatRequest(
            modelId = "@gemini",
            turns = listOf(ChatTurn(MessageRole.USER, "What time is it?")),
            settings = GenerationSettings(),
            tools = schemas,
            requestId = "req_gem_tool"
        )

        val chunks = gemini.stream(req, explicitModel = null).toList()
        assertTrue(capturedBody.contains("functionDeclarations"))
        assertFalse(capturedBody.contains("additionalProperties"))
        assertFalse(capturedBody.contains("\"pattern\""))

        val toolsChunk = chunks.filterIsInstance<ChatChunk.Tools>().single()
        assertEquals("time.now", toolsChunk.proposals.single().toolName)
        assertEquals(StopReason.TOOL_CALLS, chunks.filterIsInstance<ChatChunk.Done>().single().stopReason)
    }

    @Test
    fun `ollama cloud native stream parses object tool calls and returns TOOL_CALLS`() = runTest {
        var capturedBody = ""
        val engine = MockEngine { req ->
            capturedBody = (req.body as? TextContent)?.text.orEmpty()
            respond(
                content = ByteReadChannel(
                    """{"model":"glm-5.3-flash","message":{"role":"assistant","content":"","tool_calls":[{"function":{"name":"time__now","arguments":{},"index":0}}]},"done":true,"done_reason":"stop"}"""
                ),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/x-ndjson")
            )
        }
        val ollamaCloud = OllamaCloudAdapter(HttpClient(engine), secretsWith(ApiKeys(ollamaCloud = "olc_tool")))
        val req = ChatRequest(
            modelId = "@ollama_cloud/glm-5.3-flash",
            turns = listOf(ChatTurn(MessageRole.USER, "Tell me the time")),
            settings = GenerationSettings(),
            tools = schemas,
            requestId = "req_olc_tool"
        )

        val chunks = ollamaCloud.stream(req, explicitModel = "glm-5.3-flash").toList()
        assertTrue(capturedBody.contains("\"tools\""))
        assertEquals("time.now", chunks.filterIsInstance<ChatChunk.Tools>().single().proposals.single().toolName)
        assertEquals(StopReason.TOOL_CALLS, chunks.filterIsInstance<ChatChunk.Done>().single().stopReason)
    }
}
