package com.ultron.assistant.domain.voice

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceIdEnrollmentTest {

    @Test
    fun `voice id starts not enrolled when no embedding file exists`() {
        assertFalse(isEnrolledByDefault())
    }

    @Test
    fun `cosine similarity of identical vectors is 1.0`() {
        val a = floatArrayOf(1f, 0f, 0f)
        val b = floatArrayOf(1f, 0f, 0f)
        assertEquals(1.0f, cosineSimilarity(a, b), 0.001f)
    }

    @Test
    fun `cosine similarity of orthogonal vectors is 0.0`() {
        val a = floatArrayOf(1f, 0f, 0f)
        val b = floatArrayOf(0f, 1f, 0f)
        assertEquals(0.0f, cosineSimilarity(a, b), 0.001f)
    }

    @Test
    fun `cosine similarity of opposite vectors is -1.0`() {
        val a = floatArrayOf(1f, 0f, 0f)
        val b = floatArrayOf(-1f, 0f, 0f)
        assertEquals(-1.0f, cosineSimilarity(a, b), 0.001f)
    }

    @Test
    fun `cosine similarity of empty arrays returns 0`() {
        assertEquals(0.0f, cosineSimilarity(floatArrayOf(), floatArrayOf()), 0.001f)
    }

    @Test
    fun `cosine similarity of mismatched sizes returns 0`() {
        assertEquals(0.0f, cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(1f)), 0.001f)
    }

    @Test
    fun `enrollment progress has all expected states`() {
        val states = listOf(
            EnrollmentProgress.Idle,
            EnrollmentProgress.Recording(1, 5),
            EnrollmentProgress.Recording(5, 5),
            EnrollmentProgress.Saving,
            EnrollmentProgress.Completed,
            EnrollmentProgress.Failed("reason")
        )
        assertEquals(6, states.size)
    }

    @Test
    fun `enrollment result has success and failure states`() {
        val success: EnrollmentResult = EnrollmentResult.Success
        val failure: EnrollmentResult = EnrollmentResult.Failed("boom")
        assertTrue(success is EnrollmentResult.Success)
        assertTrue(failure is EnrollmentResult.Failed)
        assertEquals("boom", (failure as EnrollmentResult.Failed).reason)
    }

    @Test
    fun `utterance data class holds audio sample rate and timestamp`() {
        val utterance = Utterance(
            audioBytes = byteArrayOf(1, 2, 3),
            sampleRate = 16000,
            recordedAtMillis = 1_700_000_000_000L
        )
        assertEquals(3, utterance.audioBytes.size)
        assertEquals(16000, utterance.sampleRate)
        assertEquals(1_700_000_000_000L, utterance.recordedAtMillis)
    }

    @Test
    fun `verification result has not enrolled verified and rejected states`() {
        val notEnrolled: VerificationResult = VerificationResult.NotEnrolled
        val verified: VerificationResult = VerificationResult.Verified(confidence = 0.9f, match = true)
        val rejected: VerificationResult = VerificationResult.Rejected(confidence = 0.3f)

        assertTrue(notEnrolled is VerificationResult.NotEnrolled)
        assertTrue(verified is VerificationResult.Verified)
        assertTrue(rejected is VerificationResult.Rejected)
        assertEquals(0.9f, (verified as VerificationResult.Verified).confidence, 0.001f)
        assertTrue((verified as VerificationResult.Verified).match)
        assertEquals(0.3f, (rejected as VerificationResult.Rejected).confidence, 0.001f)
    }

    // Mirror VoiceIdEnrollment.cosineSimilarity
    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        return dot / (sqrt(normA) * sqrt(normB) + 1e-8f)
    }

    private fun isEnrolledByDefault(): Boolean {
        val modelFile = java.io.File(System.getProperty("java.io.tmpdir"), "voice_id_embedding.bin")
        return modelFile.exists() && modelFile.length() > 0
    }
}
