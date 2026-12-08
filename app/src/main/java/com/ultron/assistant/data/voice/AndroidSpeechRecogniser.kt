package com.ultron.assistant.data.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.ultron.assistant.core.common.MainDispatcher
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.permission.PermissionChecker
import com.ultron.assistant.core.permission.UltronPermission
import com.ultron.assistant.domain.voice.SpeechFailure
import com.ultron.assistant.domain.voice.SpeechRecogniser
import com.ultron.assistant.domain.voice.SpeechResult
import com.ultron.assistant.domain.voice.VoiceAvailability
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * Wraps Android's on-device SpeechRecognizer. It must be created and used on
 * the main thread, which is why the flow hops to the main dispatcher inside
 * callbackFlow and the caller is free to collect from anywhere.
 */
@Singleton
class AndroidSpeechRecogniser @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissions: PermissionChecker,
    @MainDispatcher private val mainDispatcher: CoroutineDispatcher
) : SpeechRecogniser {

    override fun availability(): VoiceAvailability = when {
        !SpeechRecognizer.isRecognitionAvailable(context) ->
            VoiceAvailability.Unavailable(
                "This device has no speech recogniser. Install a speech service such as Google app, then reopen Ultron."
            )
        else -> VoiceAvailability.Available
    }

    override fun listen(languageTag: String): Flow<SpeechResult> = callbackFlow {
        if (!permissions.isGranted(UltronPermission.MICROPHONE)) {
            trySend(SpeechResult.Failed(SpeechFailure.NO_PERMISSION, "Microphone access has not been granted."))
            close()
            return@callbackFlow
        }

        if (availability() !is VoiceAvailability.Available) {
            trySend(SpeechResult.Failed(SpeechFailure.NOT_AVAILABLE, "No speech recogniser is available."))
            close()
            return@callbackFlow
        }

        val recogniser = runCatching {
            withContext(mainDispatcher) {
                // Use the on-device recogniser when the platform supports it, so
                // speech stays on the device. Otherwise fall back to the system
                // recogniser, which may send audio to the network (disclosed in
                // availability / settings; never silent for a local-only request).
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
                ) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
            }
        }.getOrElse { error ->
            UltronLog.w(TAG, error) { "create recogniser failed" }
            trySend(SpeechResult.Failed(SpeechFailure.NOT_AVAILABLE, messageFor(SpeechFailure.NOT_AVAILABLE)))
            close()
            return@callbackFlow
        }

        var speechEndedAtMs: Long? = null

        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                trySend(SpeechResult.Listening)
            }

            override fun onRmsChanged(rmsdB: Float) {
                trySend(SpeechResult.Level(rmsdB))
            }

            override fun onPartialResults(partialResults: Bundle?) {
                firstText(partialResults)?.let { trySend(SpeechResult.Partial(it)) }
            }

            override fun onResults(results: Bundle?) {
                val text = firstText(results)
                if (text.isNullOrBlank()) {
                    trySend(SpeechResult.Failed(SpeechFailure.NO_MATCH, "Nothing was recognised."))
                } else {
                    trySend(SpeechResult.Final(text, speechEndedAtMs ?: System.currentTimeMillis()))
                }
                close()
            }

            override fun onError(error: Int) {
                val failure = when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechFailure.NO_PERMISSION
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechFailure.NO_MATCH
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> SpeechFailure.NETWORK
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> SpeechFailure.BUSY
                    SpeechRecognizer.ERROR_CLIENT -> SpeechFailure.UNKNOWN
                    else -> SpeechFailure.UNKNOWN
                }
                trySend(SpeechResult.Failed(failure, messageFor(failure)))
                close()
            }

            override fun onBeginningOfSpeech() = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                speechEndedAtMs = System.currentTimeMillis()
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }

        runCatching {
            withContext(mainDispatcher) {
                recogniser.setRecognitionListener(listener)
                recogniser.startListening(intentFor(languageTag))
            }
        }.onFailure { error ->
            UltronLog.w(TAG, error) { "startListening failed" }
            trySend(SpeechResult.Failed(SpeechFailure.UNKNOWN, error.message ?: messageFor(SpeechFailure.UNKNOWN)))
            close()
        }

        awaitClose {
            // Must also run on main; destroy() from another thread throws.
            Runnable {
                runCatching {
                    recogniser.stopListening()
                    recogniser.destroy()
                }.onFailure { UltronLog.w(TAG) { "recogniser cleanup failed: ${it.message}" } }
            }.let { cleanup ->
                android.os.Handler(android.os.Looper.getMainLooper()).post(cleanup)
            }
        }
    }.flowOn(mainDispatcher)

    private fun intentFor(languageTag: String) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // Prefer on-device recognition where the platform supports it, so
            // speech is not sent to a cloud service the user did not choose.
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }

    private fun firstText(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private fun messageFor(failure: SpeechFailure) = when (failure) {
        SpeechFailure.NO_PERMISSION -> "Microphone access has not been granted."
        SpeechFailure.NOT_AVAILABLE -> "No speech recogniser is available on this device."
        SpeechFailure.NO_MATCH -> "Nothing was recognised. Try again closer to the microphone."
        SpeechFailure.NETWORK -> "The speech service could not be reached."
        SpeechFailure.BUSY -> "The speech recogniser is busy. Try again in a moment."
        SpeechFailure.TIMEOUT -> "Listening timed out."
        SpeechFailure.UNKNOWN -> "Speech recognition failed."
    }

    companion object { const val TAG = "SpeechRecogniser" }
}
