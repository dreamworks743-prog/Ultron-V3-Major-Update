package com.ultron.assistant.domain.voice

import kotlinx.coroutines.flow.StateFlow

/**
 * Text to speech with both one-shot speak and ordered phrase queuing for overlapped
 * LLM streaming + TTS synthesis.
 */
interface Speaker {
    val isSpeaking: StateFlow<Boolean>

    fun availability(): VoiceAvailability

    fun setUtteranceCallbacks(
        onStart: ((utteranceId: String) -> Unit)?,
        onDone: ((utteranceId: String) -> Unit)?
    ) {}

    fun speak(text: String, languageTag: String)

    fun enqueue(utteranceId: String, text: String, languageTag: String) {
        speak(text, languageTag)
    }

    fun stop()

    fun shutdown()
}
