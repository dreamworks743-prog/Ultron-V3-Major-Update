package com.ultron.assistant.core.permission

import android.Manifest

/**
 * The permissions Ultron may ever ask for, named once. Tool manifests refer to
 * these ids, not to raw Android strings, so a typo in a manifest fails the
 * lookup loudly instead of silently granting nothing.
 */
enum class UltronPermission(
    val id: String,
    val androidPermission: String,
    val rationale: String
) {
    MICROPHONE(
        id = "audio.record",
        androidPermission = Manifest.permission.RECORD_AUDIO,
        rationale = "Ultron needs the microphone to turn your speech into text. Audio is processed by Android on this device."
    ),
    NOTIFICATIONS(
        id = "notifications.post",
        androidPermission = Manifest.permission.POST_NOTIFICATIONS,
        rationale = "Ultron shows a notification while a long reply is still being generated."
    );

    companion object {
        fun byId(id: String): UltronPermission? = entries.firstOrNull { it.id == id }
    }
}
