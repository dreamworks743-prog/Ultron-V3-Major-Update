package com.ultron.assistant.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskClassifierTest {

    private val classifier = TaskClassifier()

    @Test
    fun `plain question is chat`() {
        val r = classifier.classify("What is the capital of France?", false, false)
        assertEquals(TaskKind.CHAT, r.kind)
        assertFalse(r.needsVision)
        assertFalse(r.needsTools)
    }

    @Test
    fun `an image always wins over everything else`() {
        val r = classifier.classify("refactor this kotlin code", hasImages = true, toolsRequested = true)
        assertEquals(TaskKind.VISION, r.kind)
        assertTrue(r.needsVision)
    }

    @Test
    fun `explicit tool request is tool use`() {
        val r = classifier.classify("what time is it", false, toolsRequested = true)
        assertEquals(TaskKind.TOOL_USE, r.kind)
        assertTrue(r.needsTools)
    }

    @Test
    fun `code fence is enough for coding`() {
        val r = classifier.classify("fix this:\n```\nval x =\n```", false, false)
        assertEquals(TaskKind.CODING, r.kind)
    }

    @Test
    fun `verb plus language is coding`() {
        assertEquals(TaskKind.CODING, classifier.classify("refactor this Kotlin for me", false, false).kind)
    }

    @Test
    fun `one weak keyword alone is not coding`() {
        assertEquals(TaskKind.CHAT, classifier.classify("I went to a class today", false, false).kind)
    }

    @Test
    fun `very long prompt is long input`() {
        val long = "word ".repeat(8_000)
        assertEquals(TaskKind.LONG_INPUT, classifier.classify(long, false, false).kind)
    }

    @Test
    fun `required context climbs the ladder and leaves room to answer`() {
        val r = classifier.classify("hi", false, false)
        assertEquals(4_096, r.minContextTokens)

        val medium = classifier.classify("word ".repeat(4_000), false, false)
        assertTrue(medium.minContextTokens >= 8_192)
        assertTrue(medium.minContextTokens in TaskClassifier.CONTEXT_LADDER)
    }

    @Test
    fun `history tokens count towards the context requirement`() {
        val withoutHistory = classifier.classify("short", false, false, historyTokens = 0)
        val withHistory = classifier.classify("short", false, false, historyTokens = 20_000)
        assertTrue(withHistory.minContextTokens > withoutHistory.minContextTokens)
    }
}
