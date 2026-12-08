package com.ultron.assistant.domain.share

import android.content.Context
import android.content.Intent
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Share → Ultron target.
 *
 * The user shares a passage/URL from any app; Ultron offers read aloud /
 * summarize / draft reply / create event. User reviews and can copy back.
 * Works with the assistant switched off; no mic/phone-control permission
 * needed for read-only share. Shared items stay out of task history (privacy).
 */
@Singleton
class ShareTargetHandler @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val _pending = androidx.lifecycle.MutableLiveData<SharedItem?>(null)
    val pending: androidx.lifecycle.LiveData<SharedItem?> = _pending

    fun handleSharedIntent(intent: Intent): SharedItem? {
        val action = intent.action ?: return null
        val type = intent.type

        val item = when {
            action == Intent.ACTION_SEND && type?.startsWith("text/") == true -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return null
                SharedItem(
                    kind = SharedItemKind.TEXT,
                    text = text,
                    title = intent.getStringExtra(Intent.EXTRA_TITLE),
                    url = intent.dataString
                )
            }
            action == Intent.ACTION_SEND && type?.startsWith("image/") == true -> {
                @Suppress("DEPRECATION")
                val uri = intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                SharedItem(kind = SharedItemKind.IMAGE, uri = uri)
            }
            else -> null
        } ?: return null

        _pending.value = item
        return item
    }

    fun consumePending(): SharedItem? = _pending.value?.also { _pending.value = null }

    data class SharedItem(
        val kind: SharedItemKind,
        val text: String? = null,
        val title: String? = null,
        val url: String? = null,
        val uri: android.net.Uri? = null
    )

    enum class SharedItemKind { TEXT, IMAGE }

    companion object {
        private val TAG = "ShareTargetHandler"
    }
}
