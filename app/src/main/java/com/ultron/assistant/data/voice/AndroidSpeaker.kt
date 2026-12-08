package com.ultron.assistant.data.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.domain.voice.Speaker
import com.ultron.assistant.domain.voice.SpeechText
import com.ultron.assistant.domain.voice.VoiceAvailability
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single reused Android TextToSpeech instance with ordered utterance queueing (`QUEUE_ADD`),
 * transient AudioFocus acquisition/release, and safe barge-in stop without re-init overhead.
 */
@Singleton
class AndroidSpeaker @Inject constructor(
    @ApplicationContext context: Context
) : Speaker {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val focusLock = Any()
    private var activeFocusRequest: AudioFocusRequest? = null

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    @Volatile
    private var onStartCallback: ((String) -> Unit)? = null

    @Volatile
    private var onDoneCallback: ((String) -> Unit)? = null

    private val pendingIds = Collections.synchronizedSet(linkedSetOf<String>())
    private val preInitQueue = Collections.synchronizedList(mutableListOf<Triple<String, String, String>>())

    private var ready = false
    private var initFailed = false

    private val tts: TextToSpeech? = createTts(context)

    private fun createTts(context: Context): TextToSpeech? = runCatching {
        TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                val queued = synchronized(preInitQueue) {
                    preInitQueue.toList().also { preInitQueue.clear() }
                }
                queued.forEachIndexed { idx, (uttId, text, tag) ->
                    val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                    dispatchToTts(uttId, text, tag, mode)
                }
            } else {
                initFailed = true
                synchronized(pendingIds) { pendingIds.clear() }
                UltronLog.w(TAG) { "TextToSpeech init failed with status $status" }
            }
        }.apply {
            setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                    if (utteranceId != null) onStartCallback?.invoke(utteranceId)
                }

                override fun onDone(utteranceId: String?) {
                    handleUtteranceComplete(utteranceId)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    handleUtteranceComplete(utteranceId)
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    handleUtteranceComplete(utteranceId)
                }
            })
        }
    }.onFailure {
        initFailed = true
        UltronLog.w(TAG, it) { "TextToSpeech unavailable on this device" }
    }.getOrNull()

    override fun availability(): VoiceAvailability = when {
        initFailed || tts == null -> VoiceAvailability.Unavailable("Text to speech is not available on this device.")
        else -> VoiceAvailability.Available
    }

    override fun setUtteranceCallbacks(
        onStart: ((utteranceId: String) -> Unit)?,
        onDone: ((utteranceId: String) -> Unit)?
    ) {
        onStartCallback = onStart
        onDoneCallback = onDone
    }

    override fun speak(text: String, languageTag: String) {
        val speakable = SpeechText.forSpeech(text)
        if (speakable.isBlank()) return
        val engine = tts ?: return

        synchronized(pendingIds) {
            pendingIds.clear()
            pendingIds.add(UTTERANCE_ID)
        }
        if (!ready) {
            if (!initFailed) {
                synchronized(preInitQueue) {
                    preInitQueue.clear()
                    preInitQueue += Triple(UTTERANCE_ID, speakable, languageTag)
                }
            }
            return
        }
        dispatchToTts(UTTERANCE_ID, speakable, languageTag, TextToSpeech.QUEUE_FLUSH, engine)
    }

    override fun enqueue(utteranceId: String, text: String, languageTag: String) {
        val speakable = SpeechText.forSpeech(text)
        if (speakable.isBlank()) return
        val engine = tts ?: return

        val wasIdle = synchronized(pendingIds) {
            val emptyBefore = pendingIds.isEmpty()
            pendingIds.add(utteranceId)
            emptyBefore
        }
        if (!ready) {
            if (!initFailed) {
                synchronized(preInitQueue) {
                    preInitQueue += Triple(utteranceId, speakable, languageTag)
                }
            }
            return
        }
        val mode = if (wasIdle) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        dispatchToTts(utteranceId, speakable, languageTag, mode, engine)
    }

    override fun stop() {
        synchronized(preInitQueue) { preInitQueue.clear() }
        synchronized(pendingIds) { pendingIds.clear() }
        if (ready) runCatching { tts?.stop() }
        abandonFocus()
        _isSpeaking.value = false
    }

    override fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
    }

    private fun dispatchToTts(
        utteranceId: String,
        speakable: String,
        languageTag: String,
        queueMode: Int,
        engine: TextToSpeech? = tts
    ) {
        val target = engine ?: return
        requestFocus()
        runCatching {
            val locale = Locale.forLanguageTag(languageTag)
            if (target.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                target.language = locale
            }
            target.speak(speakable, queueMode, null, utteranceId)
        }.onFailure {
            handleUtteranceComplete(utteranceId)
            UltronLog.w(TAG, it) { "TextToSpeech dispatch failed" }
        }
    }

    private fun handleUtteranceComplete(utteranceId: String?) {
        val emptyAfter = synchronized(pendingIds) {
            if (utteranceId != null) pendingIds.remove(utteranceId)
            pendingIds.isEmpty()
        }
        if (emptyAfter) {
            _isSpeaking.value = false
            abandonFocus()
        }
        if (utteranceId != null) {
            onDoneCallback?.invoke(utteranceId)
        }
    }

    private fun requestFocus() {
        val am = audioManager ?: return
        synchronized(focusLock) {
            if (activeFocusRequest != null) return
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .build()
            runCatching {
                am.requestAudioFocus(req)
                activeFocusRequest = req
            }
        }
    }

    private fun abandonFocus() {
        val am = audioManager ?: return
        synchronized(focusLock) {
            activeFocusRequest?.let { req ->
                runCatching { am.abandonAudioFocusRequest(req) }
                activeFocusRequest = null
            }
        }
    }

    companion object {
        const val TAG = "AndroidSpeaker"
        const val UTTERANCE_ID = "ultron.reply"
    }
}
