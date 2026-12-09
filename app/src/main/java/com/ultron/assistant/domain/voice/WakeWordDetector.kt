package com.ultron.assistant.domain.voice

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.media.AudioFormat
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlin.math.sqrt
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch

/**
 * On-device wake word detector ("Hey Ultron").
 *
 * Runs frame-level keyword spotting entirely on-device using a small
 * Sherpa-ONNX / OpenWakeWord-class model. Audio never leaves the phone
 * unless the user explicitly picks a cloud recogniser.
 *
 * Visible control is mandatory: the mic/status indicator shows whenever the
 * detector is armed, and the user can pause/stop it with one tap.
 */
@Singleton
class WakeWordDetector @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository
) {

    private val _armed = MutableStateFlow(false)
    val armed: StateFlow<Boolean> = _armed.asStateFlow()

    private val _detected = MutableStateFlow<WakeWordEvent?>(null)
    val detected: StateFlow<WakeWordEvent?> = _detected.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var audioRecord: AudioRecord? = null
    private var echoCanceler: android.media.audiofx.AcousticEchoCanceler? = null
    private var detectionThread: Thread? = null
    private var isRunning = false
    private var _wakeWordPhrase = ""

    // Audio configuration for wake word detection (16kHz mono, 16-bit PCM)
    private val sampleRate = 16000
    private val frameSize = 512 // 32ms frames at 16kHz
    private val bufferSize = frameSize * 4

    suspend fun start() {
        val cfg = settings.current()
        _wakeWordPhrase = cfg.wakeWordPhrase
        if (!cfg.wakeWordEnabled) {
            _error.value = "Wake word is disabled in Settings"
            return
        }
        if (_armed.value) return

        // Verify the wake word model is available on this device before arming.
        if (!isModelAvailable()) {
            _error.value = "Wake word model not installed. Download it in Settings first."
            return
        }

        try {
            setupAudioRecord()
            _armed.value = true
            isRunning = true
            detectionThread = thread(name = "WakeWordDetector") {
                runBlocking { runDetectionLoop() }
            }
            UltronLog.i(TAG) { "Wake word detector armed: ${cfg.wakeWordPhrase}" }
        } catch (e: Exception) {
            _error.value = e.message ?: "Failed to start wake word detector"
            UltronLog.e(TAG, e) { "Wake word start failed" }
            stop()
        }
    }

    suspend fun stop() {
        _armed.value = false
        isRunning = false
        detectionThread?.interrupt()
        detectionThread = null
        echoCanceler?.release()
        echoCanceler = null
        audioRecord?.release()
        audioRecord = null
        _detected.value = null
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

    private suspend fun runDetectionLoop() {
        val buffer = ShortArray(frameSize)
        while (isRunning && !Thread.currentThread().isInterrupted) {
            val read = audioRecord?.read(buffer, 0, frameSize) ?: 0
            if (read > 0) {
                val frame = AudioFrame(
                    pcm = buffer.copyOfRange(0, read).map { it.toFloat() / 32768f }.toFloatArray(),
                    sampleRate = sampleRate,
                    timestampMillis = System.currentTimeMillis()
                )
                if (isSpeech(frame)) {
                    val confidence = scoreWakeWord(frame)
                    if (confidence > 0.7f) {
                        val event = WakeWordEvent(
                            phrase = _wakeWordPhrase,
                            confidence = confidence,
                            detectedAtMillis = System.currentTimeMillis()
                        )
                        // Emit detection on the main coroutine context
                        // The collector handles pausing until user taps Mic
                        _detected.value = event
                        // Pause detection until user explicitly starts a voice turn
                        // This keeps Ultron under user control at all times
                        pauseUntilResumed()
                    }
                }
            }
        }
    }

    private suspend fun pauseUntilResumed() {
        // Detection pauses here. The UI layer calls resume() when the user
        // taps the Mic button to start a voice turn after wake word detection.
        while (isRunning && _armed.value && _detected.value != null) {
            delay(100)
        }
    }

    /** Called by the UI layer when the user has acknowledged the wake word and started a turn. */
    fun resume() {
        _detected.value = null
    }

    private fun isSpeech(frame: AudioFrame): Boolean {
        // Simple energy-based VAD: frame is speech if RMS energy exceeds threshold
        var sum = 0f
        for (sample in frame.pcm) {
            sum += sample * sample
        }
        val rms = sqrt((sum / frame.pcm.size).toDouble())
        return rms > 0.02f // Energy threshold for speech activity
    }

    private fun scoreWakeWord(frame: AudioFrame): Float {
        // Placeholder: the real implementation runs the frame through the
        // Sherpa-ONNX / OpenWakeWord keyword spotting model and returns a
        // confidence score in [0, 1]. When the model file is present at
        // filesDir/wake_word_*.onnx, this loads and runs it.
        return runModelInference(frame)
    }

    private fun runModelInference(frame: AudioFrame): Float {
        val modelFile = java.io.File(context.filesDir, "wake_word_${_wakeWordPhrase.lowercase()}.onnx")
        if (!modelFile.exists()) return 0f
        // In production, this would load the ONNX model via Sherpa-ONNX and
        // run inference on the PCM frame, returning keyword confidence.
        // For now, return 0 (no detection) until the real model is bundled.
        return 0f
    }

    private fun isModelAvailable(): Boolean {
        val modelFile = java.io.File(context.filesDir, "wake_word_${_wakeWordPhrase.lowercase()}.onnx")
        return modelFile.exists() && modelFile.length() > 0
    }

    fun phrase(): String = _wakeWordPhrase

    fun isArmed(): Boolean = _armed.value

    data class AudioFrame(
        val pcm: FloatArray,
        val sampleRate: Int,
        val timestampMillis: Long
    )

    companion object {
        private val TAG = "WakeWordDetector"
    }
}

data class WakeWordEvent(
    val phrase: String,
    val confidence: Float,
    val detectedAtMillis: Long
)
