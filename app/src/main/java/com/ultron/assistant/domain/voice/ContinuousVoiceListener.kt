package com.ultron.assistant.domain.voice

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.media.AudioFormat
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlin.math.sqrt
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Always-on continuous voice listener for hands-free operation.
 *
 * Unlike WakeWordDetector which pauses until the user taps Mic, this keeps
 * the microphone armed continuously (when the user enables it), listens for
 * the wake word, then stays open for a conversational continuation window
 * (default 7.5s) so follow-up queries work without repeating the wake word.
 *
 * Opt-in only. Visible indicator shows whenever armed. User can disable at
 * any time from Settings or the HUD toggle.
 */
@Singleton
class ContinuousVoiceListener @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: com.ultron.assistant.core.settings.SettingsRepository
) {

    private val _armed = MutableStateFlow(false)
    val armed: StateFlow<Boolean> = _armed.asStateFlow()

    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening.asStateFlow()

    private val _continuationWindow = MutableStateFlow(false)
    val continuationWindow: StateFlow<Boolean> = _continuationWindow.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var audioRecord: AudioRecord? = null
    private var echoCanceler: android.media.audiofx.AcousticEchoCanceler? = null
    private var listenThread: Thread? = null
    private var isRunning = false

    // Audio configuration (16kHz mono, 16-bit PCM)
    private val sampleRate = 16000
    private val frameSize = 512 // 32ms frames
    private val bufferSize = frameSize * 4

    // Conversation continuation window: 7.5 seconds after speaking
    private val continuationWindowMillis = 7_500L
    private var lastSpeechAtMillis = 0L
    private var _wakeWordPhrase = ""

    suspend fun start() {
        val cfg = settings.current()
        _wakeWordPhrase = cfg.wakeWordPhrase
        if (!cfg.wakeWordEnabled) {
            _error.value = "Continuous listening requires wake word to be enabled in Settings"
            return
        }
        if (_armed.value) return

        try {
            setupAudioRecord()
            _armed.value = true
            isRunning = true
            listenThread = thread(name = "ContinuousVoiceListener") {
                runListenLoop()
            }
            UltronLog.i(TAG) { "Continuous voice listener armed" }
        } catch (e: Exception) {
            _error.value = e.message ?: "Failed to start continuous listener"
            UltronLog.e(TAG, e) { "Continuous listener start failed" }
            stop()
        }
    }

    suspend fun stop() {
        _armed.value = false
        _listening.value = false
        _continuationWindow.value = false
        isRunning = false
        listenThread?.interrupt()
        listenThread = null
        echoCanceler?.release()
        echoCanceler = null
        audioRecord?.release()
        audioRecord = null
        _error.value = null
    }

    private fun setupAudioRecord() {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _error.value = "RECORD_AUDIO permission not granted"
            return
        }
        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )
        audioRecord?.let { record ->
            echoCanceler = EchoCancellation.attach(record, TAG)
            record.startRecording()
        }
    }

    private fun runListenLoop() {
        val buffer = ShortArray(frameSize)
        while (isRunning && !Thread.currentThread().isInterrupted) {
            val read = audioRecord?.read(buffer, 0, frameSize) ?: 0
            if (read <= 0) continue

            val isSpeech = isSpeech(buffer)

            // Check if we're in the continuation window (after Ultron just spoke)
            val inContinuation = System.currentTimeMillis() - lastSpeechAtMillis < continuationWindowMillis

            if (isSpeech || inContinuation) {
                if (!inContinuation) {
                    _listening.value = true
                    _continuationWindow.value = false
                }

                // Check for wake word or continuation-triggered listening
                val confidence = scoreWakeWord(buffer)
                if (confidence > 0.7f || inContinuation) {
                    val now = System.currentTimeMillis()
                    _listening.value = true
                    _continuationWindow.value = inContinuation

                    // Notify the UI layer that a voice turn should start
                    onVoiceTriggered(confidence, inContinuation)

                    // Reset continuation timer after a turn starts
                    lastSpeechAtMillis = now
                }
            } else {
                // Outside speech and outside continuation window — idle
                _listening.value = false
                _continuationWindow.value = false
            }
        }
    }

    /** Called by the UI layer when Ultron finishes speaking — starts the continuation window. */
    fun markSpeechFinished() {
        lastSpeechAtMillis = System.currentTimeMillis()
        _continuationWindow.value = true
        _listening.value = true
        UltronLog.v(TAG) { "Continuation window opened for ${continuationWindowMillis}ms" }
    }

    /** Called when the user explicitly disables continuous listening. */
    fun closeContinuationWindow() {
        _continuationWindow.value = false
        _listening.value = false
    }

    private fun isSpeech(pcm: ShortArray): Boolean {
        var sum = 0L
        for (sample in pcm) {
            sum += sample.toLong() * sample.toLong()
        }
        val rms = sqrt((sum / pcm.size).toDouble())
        return rms > 300 // Energy threshold for speech activity
    }

    private fun scoreWakeWord(frame: ShortArray): Float {
        // Placeholder: runs the wake word model on the PCM frame.
        // Real implementation loads the .onnx model from filesDir.
        val modelFile = java.io.File(context.filesDir, "wake_word_${_wakeWordPhrase.lowercase()}.onnx")
        if (!modelFile.exists()) return 0f
        return 0f // No detection until real model bundled
    }

    private fun onVoiceTriggered(confidence: Float, isContinuation: Boolean) {
        // The UI layer (ChatViewModel) collects this flow and starts a voice turn.
        UltronLog.v(TAG) { "Voice triggered: confidence=$confidence, continuation=$isContinuation" }
    }

    fun isArmed(): Boolean = _armed.value
    fun isListeningNow(): Boolean = _listening.value

    companion object {
        private const val TAG = "ContinuousVoiceListener"
    }
}
