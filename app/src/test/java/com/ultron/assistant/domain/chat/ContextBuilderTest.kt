package com.ultron.assistant.domain.chat

import com.ultron.assistant.domain.model.GenerationSettings
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.model.ToolProposal
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextBuilderTest {

    private val builder = ContextBuilder()

    private fun msg(
        seq: Long,
        role: MessageRole,
        content: String,
        state: MessageState = MessageState.COMPLETE,
        tools: List<ToolProposal> = emptyList()
    ) = Message(
        id = "msg_$seq",
        conversationId = "cnv_1",
        role = role,
        content = content,
        state = state,
        seq = seq,
        modelId = null,
        runId = null,
        tokensIn = null,
        tokensOut = null,
        durationMs = null,
        errorCode = null,
        errorMessage = null,
        toolCalls = tools,
        createdAt = seq,
        updatedAt = seq
    )

    private val settings = GenerationSettings(
        contextTokens = 2048,
        maxOutputTokens = 256,
        systemPrompt = "You are Ultron."
    )

    @Test
    fun `short history is passed through in order`() {
        val history = listOf(
            msg(1, MessageRole.USER, "hello"),
            msg(2, MessageRole.ASSISTANT, "hi"),
            msg(3, MessageRole.USER, "how are you")
        )
        val result = builder.build(history, settings, 8192)
        assertEquals(3, result.turns.size)
        assertEquals("hello", result.turns[0].content)
        assertEquals("how are you", result.turns[2].content)
        assertEquals(0, result.droppedMessages)
        assertFalse(result.truncatedNewest)
    }

    @Test
    fun `oldest messages are dropped first when over budget`() {
        val filler = "word ".repeat(300) // ~ 400 tokens each with margin
        val history = (1L..10L).map { seq ->
            msg(seq, if (seq % 2 == 1L) MessageRole.USER else MessageRole.ASSISTANT, filler)
        }
        val result = builder.build(history, settings, 8192)
        assertTrue(result.droppedMessages > 0)
        // The newest message always survives.
        assertEquals("msg_10".let { history.last().content }, result.turns.last().content)
        // What survives is a suffix of the history, so order is preserved.
        val kept = result.turns.size
        assertEquals(history.takeLast(kept).map { it.content }, result.turns.map { it.content })
    }

    @Test
    fun `newest message is truncated in the middle rather than dropped`() {
        val huge = "A".repeat(20_000) + " QUESTION_AT_END"
        val history = listOf(msg(1, MessageRole.USER, huge))
        val result = builder.build(history, settings, 8192)
        assertEquals(1, result.turns.size)
        assertTrue(result.truncatedNewest)
        val content = result.turns[0].content
        assertTrue(content.contains(ContextBuilder.TRUNCATION_NOTICE))
        assertTrue(content.startsWith("AAAA"))
        assertTrue(content.endsWith("QUESTION_AT_END"))
    }

    @Test
    fun `failed and pending messages are excluded`() {
        val history = listOf(
            msg(1, MessageRole.USER, "q"),
            msg(2, MessageRole.ASSISTANT, "", MessageState.FAILED),
            msg(3, MessageRole.USER, "q again", MessageState.PENDING),
            msg(4, MessageRole.USER, "q final")
        )
        val result = builder.build(history, settings, 8192)
        assertEquals(listOf("q", "q final"), result.turns.map { it.content })
    }

    @Test
    fun `partial assistant replies are marked so the model knows they were cut`() {
        val history = listOf(
            msg(1, MessageRole.USER, "explain"),
            msg(2, MessageRole.ASSISTANT, "Step one is", MessageState.PARTIAL),
            msg(3, MessageRole.USER, "continue")
        )
        val result = builder.build(history, settings, 8192)
        assertTrue(result.turns[1].content.endsWith(ContextBuilder.PARTIAL_SUFFIX))
    }

    @Test
    fun `orphaned tool turn at the front is removed`() {
        val proposal = ToolProposal(0, "time.now", JsonObject(emptyMap()), "{}")
        val filler = "word ".repeat(300)
        val history = listOf(
            msg(1, MessageRole.USER, filler),
            msg(2, MessageRole.ASSISTANT, filler, tools = listOf(proposal)),
            msg(3, MessageRole.TOOL, "12:00", tools = listOf(proposal)),
            msg(4, MessageRole.ASSISTANT, filler),
            msg(5, MessageRole.USER, filler),
            msg(6, MessageRole.ASSISTANT, filler),
            msg(7, MessageRole.USER, "now?")
        )
        // Budget small enough that message 2 is trimmed but 3 would survive.
        val tight = settings.copy(contextTokens = 1024, maxOutputTokens = 64)
        val result = builder.build(history, tight, null)
        assertFalse(result.turns.first().role == MessageRole.TOOL)
    }

    @Test
    fun `model context smaller than settings wins`() {
        val filler = "word ".repeat(300)
        val history = (1L..6L).map { msg(it, if (it % 2 == 1L) MessageRole.USER else MessageRole.ASSISTANT, filler) }
        val wide = builder.build(history, settings.copy(contextTokens = 32_000), 32_000)
        val narrow = builder.build(history, settings.copy(contextTokens = 32_000), 1024)
        assertTrue(narrow.turns.size < wide.turns.size)
    }

    @Test
    fun `empty history yields only the system cost`() {
        val result = builder.build(emptyList(), settings, 8192)
        assertTrue(result.turns.isEmpty())
        assertTrue(result.estimatedPromptTokens > 0)
    }
}
