package com.ultron.assistant.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {

    @Test
    fun `fenced code is replaced not read aloud`() {
        val input = "Here is code:\n```kotlin\nval x = 1\n```\nDone."
        val spoken = SpeechText.forSpeech(input)
        assertTrue(spoken.contains("(code block)"))
        assertTrue(!spoken.contains("val x"))
    }

    @Test
    fun `inline code is removed`() {
        assertEquals("Call now.", SpeechText.forSpeech("Call `doThing()` now."))
    }

    @Test
    fun `whitespace is collapsed`() {
        assertEquals("a b c", SpeechText.forSpeech("a\n\n  b\t\tc"))
    }

    @Test
    fun `output is capped`() {
        val long = "word ".repeat(2000)
        assertTrue(SpeechText.forSpeech(long).length <= SpeechText.MAX_CHARS)
    }
}
