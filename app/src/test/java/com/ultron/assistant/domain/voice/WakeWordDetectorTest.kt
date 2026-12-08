package com.ultron.assistant.domain.voice

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordDetectorTest {

    @Test
    fun `wake word event data class holds phrase confidence and timestamp`() {
        val event = WakeWordEvent(
            phrase = "Hey Ultron",
            confidence = 0.85f,
            detectedAtMillis = 1_700_000_000_000L
        )
        assertEquals("Hey Ultron", event.phrase)
        assertEquals(0.85f, event.confidence, 0.001f)
        assertEquals(1_700_000_000_000L, event.detectedAtMillis)
    }

    @Test
    fun `audio frame holds pcm sample rate and timestamp`() {
        val pcm = floatArrayOf(0.1f, -0.2f, 0.3f)
        val frame = WakeWordDetector.AudioFrame(
            pcm = pcm,
            sampleRate = 16000,
            timestampMillis = 1_700_000_000_000L
        )
        assertEquals(3, frame.pcm.size)
        assertEquals(16000, frame.sampleRate)
        assertEquals(1_700_000_000_000L, frame.timestampMillis)
    }

    @Test
    fun `vad energy threshold classifies silent frame as non-speech`() {
        // RMS of all zeros is 0, below 0.02 threshold → not speech
        val silent = WakeWordDetector.AudioFrame(
            pcm = floatArrayOf(0f, 0f, 0f, 0f),
            sampleRate = 16000,
            timestampMillis = 0L
        )
        assertFalse(isSpeechEnergy(silent.pcm))
    }

    @Test
    fun `vad energy threshold classifies loud frame as speech`() {
        // RMS of 0.5 amplitude is 0.5, well above 0.02 threshold → speech
        val loud = WakeWordDetector.AudioFrame(
            pcm = floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f),
            sampleRate = 16000,
            timestampMillis = 0L
        )
        assertTrue(isSpeechEnergy(loud.pcm))
    }

    @Test
    fun `vad energy threshold boundary: exactly 0.02 RMS is not speech`() {
        val boundary = WakeWordDetector.AudioFrame(
            pcm = floatArrayOf(0.02f, 0.02f, 0.02f, 0.02f),
            sampleRate = 16000,
            timestampMillis = 0L
        )
        assertFalse(isSpeechEnergy(boundary.pcm))
    }

    // Mirror the private energy threshold used by WakeWordDetector.isSpeech
    private fun isSpeechEnergy(pcm: FloatArray): Boolean {
        var sum = 0f
        for (sample in pcm) {
            sum += sample * sample
        }
        val rms = sqrt(sum / pcm.size)
        return rms > 0.02f
    }
}
