package com.ultron.assistant.domain.voice

import kotlinx.coroutines.flow.Flow

/**
 * Speech to text as a cold flow: collecting starts listening, cancelling the
 * collection stops it. There is no start/stop pair to leak, and a cancelled
 * run cannot leave the microphone open.
 */
interface SpeechRecogniser {
    fun availability(): VoiceAvailability

    /**
     * Emits partial transcripts as they arrive and one Final before completing.
     * Errors are emitted as [SpeechResult.Failed], never thrown, so the UI
     * always has something honest to show.
     */
    fun listen(languageTag: String): Flow<SpeechResult>
}

sealed interface SpeechResult {
    data class Partial(val text: String) : SpeechResult
    data class Final(val text: String, val speechEndedAtMs: Long? = null) : SpeechResult
    data class Failed(val code: SpeechFailure, val message: String) : SpeechResult
    /** Emitted once when the recogniser is actually capturing audio. */
    data object Listening : SpeechResult
    data class Level(val rms: Float) : SpeechResult
}

enum class SpeechFailure {
    NO_PERMISSION,
    NOT_AVAILABLE,
    NO_MATCH,
    NETWORK,
    BUSY,
    TIMEOUT,
    UNKNOWN
}

sealed interface VoiceAvailability {
    data object Available : VoiceAvailability
    data class Unavailable(val reason: String) : VoiceAvailability
}
