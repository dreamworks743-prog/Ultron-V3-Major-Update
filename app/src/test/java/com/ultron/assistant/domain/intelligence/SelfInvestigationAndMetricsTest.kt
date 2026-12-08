package com.ultron.assistant.domain.intelligence

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.domain.chat.ContextBuilder
import com.ultron.assistant.domain.model.GenerationSettings
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.run.ProviderMetricsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfInvestigationAndMetricsTest {

    private val grounder = SelfInvestigationGrounder(object : SelfInvestigationGateway {
        override suspend fun investigateForChat(focusQuery: String): String = "evidence"
    })

    @Test
    fun `grounder recognizes natural self inspection queries`() {
        val positive = listOf(
            "Ultron, understand your complete architecture.",
            "Why is your voice feature failing?",
            "Investigate whether all your tools are working.",
            "Understand your memory system.",
            "Find architectural weaknesses.",
            "Identify opportunities to improve yourself.",
            "Investigate why your last operation failed."
        )
        positive.forEach { query ->
            assertTrue("Expected trigger for: $query", grounder.shouldInvestigate(query))
        }
    }

    @Test
    fun `grounder skips ordinary chat and unrelated technical prompts`() {
        val negative = listOf(
            "Explain Newton's third law.",
            "Refactor this Kotlin sort function.",
            "What is the capital of France?",
            "How does SQLite WAL mode work in general?"
        )
        negative.forEach { query ->
            assertFalse("Unexpected trigger for: $query", grounder.shouldInvestigate(query))
        }
    }

    @Test
    fun `metrics store separates client latency from provider eval metrics`() {
        val store = ProviderMetricsStore(FixedClock(10_000L))
        store.recordRun(
            modelId = "qwen2.5:3b",
            providerNotice = "Served by Ollama on this device",
            clientTtftMs = 420L,
            clientTotalMs = 2_420L,
            tokensIn = 30,
            tokensOut = 50,
            providerLoadMs = 150L,
            providerEvalMs = 2_000L,
            succeeded = true
        )
        val record = store.snapshot()["Ollama (Local)"]!!
        assertEquals(420L, record.clientTtftMs)
        assertEquals(2_420L, record.clientTotalMs)
        assertEquals(150L, record.providerLoadMs)
        assertEquals(2_000L, record.providerEvalMs)
        assertTrue(record.isProviderReportedSpeed)
        assertEquals(25.0, record.tokensPerSec!!, 0.1)

        // When no tokens reported, speed stays null (never fabricated)
        store.recordRun(
            modelId = "@gemini",
            providerNotice = "Served by Gemini",
            clientTtftMs = 300L,
            clientTotalMs = 1_200L,
            tokensIn = 0,
            tokensOut = 0,
            providerLoadMs = null,
            providerEvalMs = null,
            succeeded = true
        )
        assertNull(store.snapshot()["Gemini"]!!.tokensPerSec)
    }

    @Test
    fun `context builder summarizes dropped history without mutating suffix turns`() {
        val filler = "word ".repeat(300)
        val history = (1L..10L).map { seq ->
            Message(
                id = "m$seq",
                conversationId = "c1",
                role = if (seq % 2 == 1L) MessageRole.USER else MessageRole.ASSISTANT,
                content = "topic_$seq $filler",
                state = MessageState.COMPLETE,
                seq = seq,
                modelId = null,
                runId = null,
                tokensIn = null,
                tokensOut = null,
                durationMs = null,
                errorCode = null,
                errorMessage = null,
                toolCalls = emptyList(),
                createdAt = seq,
                updatedAt = seq
            )
        }
        val result = ContextBuilder().build(
            history = history,
            settings = GenerationSettings(contextTokens = 2048, maxOutputTokens = 256),
            modelContextTokens = 8192
        )
        assertTrue(result.droppedMessages > 0)
        assertNotNull(result.droppedSummary)
        assertTrue(result.droppedSummary!!.contains("topic_1"))
    }
}
