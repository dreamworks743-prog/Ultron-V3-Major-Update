package com.ultron.assistant.domain.voice

import com.ultron.assistant.core.common.FixedClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceEngineTest {

    @Test
    fun `voice chunker flushes coherent first phrase without waiting for full paragraph`() {
        val chunker = VoiceChunker()
        val emitted = mutableListOf<Pair<String, String>>()

        val longUnpunctuated =
            "Here is the detailed weather forecast and travel update for your morning commute across the city center "
        longUnpunctuated.chunked(8).forEach { delta ->
            chunker.onStreamingPartialText(delta) { id, phrase -> emitted += id to phrase }
        }

        // First phrase must enqueue early while text is still streaming, before final punctuation.
        assertTrue("Expected early first-phrase flush, got $emitted", emitted.isNotEmpty())
        assertTrue(emitted.first().first.startsWith("utt_0_"))
        assertFalse(emitted.first().second.endsWith("unpunct"))

        chunker.flush { id, phrase -> emitted += id to phrase }
        val combined = emitted.joinToString(" ") { it.second }
        assertTrue(combined.contains("city center"))
    }

    @Test
    fun `voice chunker does not split decimals abbreviations urls or unclosed code blocks`() {
        val chunker = VoiceChunker()
        val emitted = mutableListOf<Pair<String, String>>()

        // 1. Decimals and abbreviations must stay intact inside their sentence
        val mixed = "Meet Dr. Smith at 3.14 p.m. near https://example.com today. Safe travels!"
        mixed.chunked(5).forEach { delta ->
            chunker.onStreamingPartialText(delta) { id, phrase -> emitted += id to phrase }
        }
        chunker.flush { id, phrase -> emitted += id to phrase }

        assertEquals(2, emitted.size)
        assertEquals("Meet Dr. Smith at 3.14 p.m. near https://example.com today.", emitted[0].second)
        assertEquals("Safe travels!", emitted[1].second)

        // 2. Unclosed code fence waits until closing backticks arrive so raw symbols are never spoken
        val fenced = VoiceChunker()
        val fencedEmitted = mutableListOf<Pair<String, String>>()
        fenced.onStreamingPartialText("Here is the fix:\n```kotlin\nval x = 1\n") { id, p ->
            fencedEmitted += id to p
        }
        // Only text before the unclosed fence could flush cleanly; raw `val x = 1` must never appear
        assertTrue(fencedEmitted.none { it.second.contains("val x") })
        fenced.onStreamingPartialText("```\nTry it now.") { id, p ->
            fencedEmitted += id to p
        }
        fenced.flush { id, p -> fencedEmitted += id to p }
        assertTrue(fencedEmitted.any { it.second.contains("Try it now.") })
    }

    @Test
    fun `barge in invalidates turn epoch and ignores stale utterance callbacks`() {
        val chunker = VoiceChunker()
        val firstTurnIds = mutableListOf<String>()
        var clearedTts = false

        chunker.onStreamingPartialText("First sentence is complete. Second part still typing") { id, _ ->
            firstTurnIds += id
        }
        assertEquals(1, firstTurnIds.size)
        val staleId = firstTurnIds.first()
        assertTrue(chunker.isCurrentTurnUtterance(staleId))

        chunker.bargeIn { clearedTts = true }
        assertTrue(clearedTts)
        assertEquals(1L, chunker.currentEpoch)
        assertFalse(chunker.isCurrentTurnUtterance(staleId))
        assertTrue(chunker.pendingUtteranceIds.isEmpty())

        // Stale done callback from previous turn must be ignored cleanly
        chunker.onUtteranceDone(staleId)
        assertEquals(0, chunker.progress.value.spoken)

        val secondTurnIds = mutableListOf<String>()
        // A bare trailing period waits for whitespace/next token to avoid splitting "3.14" or "example.com".
        chunker.onStreamingPartialText("New answer ready.") { id, _ ->
            secondTurnIds += id
        }
        assertEquals(0, secondTurnIds.size)
        chunker.onStreamingPartialText(" ") { id, _ ->
            secondTurnIds += id
        }
        assertEquals(1, secondTurnIds.size)
        assertTrue(secondTurnIds.first().startsWith("utt_1_"))
        chunker.onUtteranceDone(secondTurnIds.first())
        assertEquals(1, chunker.progress.value.spoken)
        assertEquals(1, chunker.progress.value.total)
    }

    @Test
    fun `voice latency tracker records all turn stages and computes percentiles without fabricating numbers`() {
        val clock = FixedClock(1_000L)
        val tracker = VoiceLatencyTracker(clock)

        tracker.beginTurn(turnId = "turn_1", speechEndedAtMs = 1_000L, sttFinalAtMs = 1_120L)
        tracker.markRequestPrepared("turn_1", atMs = 1_130L)
        tracker.markRequestSent("turn_1", providerLabel = "@groq", atMs = 1_140L)
        tracker.markFirstModelToken("turn_1", atMs = 1_360L)
        tracker.markFirstPhrase("turn_1", atMs = 1_430L)
        tracker.markFirstTtsEnqueued("turn_1", atMs = 1_435L)
        tracker.markFirstAudioStarted("turn_1", atMs = 1_510L)
        tracker.markPlaybackCompleted("turn_1", failed = false, atMs = 2_400L)

        val turn = tracker.getTurn("turn_1")
        assertNotNull(turn)
        assertEquals(510L, turn!!.speechEndToFirstAudioMs)
        assertEquals(220L, turn.modelTtftMs)

        // Second slower turn so median and p90 differ
        tracker.beginTurn(turnId = "turn_2", speechEndedAtMs = 5_000L, sttFinalAtMs = 5_100L)
        tracker.markRequestSent("turn_2", providerLabel = "@cerebras", atMs = 5_110L)
        tracker.markFirstModelToken("turn_2", atMs = 5_510L)
        tracker.markFirstAudioStarted("turn_2", atMs = 5_900L)
        tracker.markPlaybackCompleted("turn_2", failed = false, atMs = 6_500L)

        val summary = tracker.summary.value
        assertEquals(2, summary.sampleCount)
        assertEquals(0, summary.failureCount)
        assertNotNull(summary.medianSpeechToAudioMs)
        assertEquals(510L, summary.medianSpeechToAudioMs)
        assertEquals(220L, summary.medianTtftMs)
    }
}
