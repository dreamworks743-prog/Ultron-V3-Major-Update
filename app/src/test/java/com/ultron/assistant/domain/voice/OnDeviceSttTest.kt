package com.ultron.assistant.domain.voice

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDeviceSttTest {

    @Test
    fun `audio frame holds pcm sample rate and timestamp`() {
        val pcm = floatArrayOf(0.1f, -0.2f, 0.3f)
        val frame = OnDeviceStt.AudioFrame(
            pcm = pcm,
            sampleRate = 16000,
            timestampMillis = 1_700_000_000_000L
        )
        assertEquals(3, frame.pcm.size)
        assertEquals(16000, frame.sampleRate)
        assertEquals(1_700_000_000_000L, frame.timestampMillis)
    }

    @Test
    fun `vad energy threshold classifies silent pcm as non-speech`() {
        assertFalse(isSpeechEnergy(shortArrayOf(0, 0, 0, 0)))
    }

    @Test
    fun `vad energy threshold classifies loud pcm as speech`() {
        assertTrue(isSpeechEnergy(shortArrayOf(3000, 3000, 3000, 3000)))
    }

    @Test
    fun `vad energy threshold boundary at 300 RMS is not speech`() {
        // RMS exactly 300 → not above 300 threshold → not speech
        assertFalse(isSpeechEnergy(shortArrayOf(300, 300, 300, 300)))
    }

    // Mirror the private energy threshold used by OnDeviceStt.isSpeech
    private fun isSpeechEnergy(pcm: ShortArray): Boolean {
        var sum = 0L
        for (sample in pcm) {
            sum += sample.toLong() * sample.toLong()
        }
        val rms = sqrt((sum / pcm.size).toDouble())
        return rms > 300
    }
}
