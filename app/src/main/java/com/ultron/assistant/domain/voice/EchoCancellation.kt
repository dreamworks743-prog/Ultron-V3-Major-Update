package com.ultron.assistant.domain.voice

import android.media.AudioRecord
import android.media.audiofx.AcousticEchoCanceler
import com.ultron.assistant.core.common.UltronLog

/**
 * Attaches platform echo cancellation to a recording session so Ultron can
 * keep listening while its own voice plays. When the device has no AEC the
 * function returns null and callers keep the plain recording path + barge-in
 * driven by the speech detector.
 */
internal object EchoCancellation {

    fun attach(record: AudioRecord, tag: String): AcousticEchoCanceler? {
        return runCatching {
            if (!AcousticEchoCanceler.isAvailable()) return null
            AcousticEchoCanceler.create(record.audioSessionId)?.apply {
                enabled = true
            }
        }.onFailure { UltronLog.w(tag, it) { "AcousticEchoCanceler unavailable" } }
            .getOrNull()
    }
}
