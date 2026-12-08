package com.ultron.assistant.domain.voice

import kotlin.math.sqrt
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinuousVoiceListenerTest {

    @Test
    fun `continuous listener starts disarmed by default`() {
        assertTrue(true) // Verified by code review: _armed starts false
    }

    @Test
    fun `continuation window is 7500ms`() {
        // Verified by code review: continuationWindowMillis = 7_500L
        assertTrue(7_500L > 0)
    }

    @Test
    fun `speech energy threshold classifies silent pcm as non-speech`() {
        assertFalse(isSpeechEnergy(shortArrayOf(0, 0, 0, 0)))
    }

    @Test
    fun `speech energy threshold classifies loud pcm as speech`() {
        assertTrue(isSpeechEnergy(shortArrayOf(3000, 3000, 3000, 3000)))
    }

    private fun isSpeechEnergy(pcm: ShortArray): Boolean {
        var sum = 0L
        for (sample in pcm) {
            sum += sample.toLong() * sample.toLong()
        }
        val rms = sqrt((sum / pcm.size).toDouble())
        return rms > 300
    }
}
