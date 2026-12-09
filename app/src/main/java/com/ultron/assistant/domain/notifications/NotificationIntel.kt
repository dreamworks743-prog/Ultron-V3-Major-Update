package com.ultron.assistant.domain.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import android.app.RemoteInput
import com.ultron.assistant.core.common.ApplicationScope
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ActiveNotification(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    val canReply: Boolean
)

/**
 * Remembers the live notifications Android has handed us, including the
 * RemoteInput actions needed to reply inline without opening the app.
 */
@Singleton
class ActiveNotificationStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val _items = MutableStateFlow<List<ActiveNotification>>(emptyList())
    val items: StateFlow<List<ActiveNotification>> = _items.asStateFlow()

    private val remoteReplies = mutableMapOf<String, List<Notification.Action>>()

    fun onPosted(service: NotificationListenerService, sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val extras = n.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras?.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras?.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty()
        val replyActions = n.actions.orEmpty().filter { it.remoteInputs?.isNotEmpty() == true }
        if (replyActions.isNotEmpty()) remoteReplies[sbn.key] = replyActions

        val item = ActiveNotification(
            key = sbn.key,
            packageName = sbn.packageName,
            appLabel = appLabel(sbn.packageName),
            title = title,
            text = text,
            postedAt = sbn.postTime,
            canReply = replyActions.isNotEmpty()
        )
        _items.value = (listOf(item) + _items.value.filterNot { it.key == item.key }).take(60)
    }

    fun onRemoved(key: String) {
        remoteReplies.remove(key)
        _items.value = _items.value.filterNot { it.key == key }
    }

    fun refreshFromService(service: NotificationListenerService) {
        runCatching {
            service.activeNotifications.orEmpty().forEach { sbn ->
                if (sbn.notification != null) onPosted(service, sbn)
            }
        }.onFailure { UltronLog.w(TAG, it) { "could not read active notifications" } }
    }

    fun find(messageKeyOrSender: String): ActiveNotification? {
        val query = messageKeyOrSender.trim()
        if (query.isBlank()) return null
        return _items.value.firstOrNull { it.key == query }
            ?: _items.value.firstOrNull { it.title.contains(query, ignoreCase = true) }
            ?: _items.value.firstOrNull { it.text.contains(query, ignoreCase = true) }
            ?: _items.value.firstOrNull { it.appLabel.contains(query, ignoreCase = true) }
    }

    /** Sends an inline RemoteInput reply entirely in the background. */
    fun reply(keyOrSender: String, message: String): Result<String> {
        val item = find(keyOrSender) ?: return Result.failure(
            IllegalStateException("No active notification matched \"$keyOrSender\".")
        )
        val actions = remoteReplies[item.key]
            ?: return Result.failure(IllegalStateException("That notification does not accept inline replies."))
        if (message.isBlank()) return Result.failure(IllegalArgumentException("Reply text is empty."))

        var lastError: Throwable? = null
        for (action in actions) {
            val inputs = action.remoteInputs ?: continue
            val intent = Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val bundle = android.os.Bundle()
            inputs.forEach { input -> bundle.putCharSequence(input.resultKey, message) }
            RemoteInput.addResultsToIntent(inputs, intent, bundle)
            val sent = runCatching { action.actionIntent.send(context, 0, intent) }
            if (sent.isSuccess) return Result.success("Replied to ${item.title.ifBlank { item.appLabel }}.")
            lastError = sent.exceptionOrNull()
        }
        return Result.failure(lastError ?: IllegalStateException("No usable reply action."))
    }

    fun summary(limit: Int = 8): List<ActiveNotification> = _items.value.take(limit)

    private fun appLabel(pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private companion object {
        const val TAG = "ActiveNotificationStore"
    }
}

/**
 * Zero-cloud OTP detection. The code never leaves the phone: it is extracted
 * locally with a regex and copied only when the user taps the notification.
 */
@Singleton
class OtpDetector @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope
) {
    private var clearJob: Job? = null

    fun scan(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty()
        val combined = "$title $body".trim()
        if (combined.isBlank()) return

        val code = extractOtp(combined) ?: return
        UltronLog.i(TAG) { "OTP detected from ${sbn.packageName}" }
        postCopyNotification(code, sbn.packageName)
    }

    fun copyToClipboard(code: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Ultron OTP", code))
        clearJob?.cancel()
        clearJob = scope.launch {
            delay(60_000)
            runCatching {
                val current = cm.primaryClip?.getItemAt(0)?.text?.toString()
                if (current == code) {
                    cm.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            }
        }
    }

    private fun postCopyNotification(code: String, sourcePackage: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "ultron_otp"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "OTP copy helper", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val copy = PendingIntent.getBroadcast(
            context,
            code.hashCode(),
            Intent(context, OtpCopyReceiver::class.java)
                .setAction(OtpCopyReceiver.ACTION_COPY_OTP)
                .putExtra(OtpCopyReceiver.EXTRA_OTP, code),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(com.ultron.assistant.R.drawable.ic_stat_ultron)
            .setContentTitle("Verification code: $code")
            .setContentText("Tap to copy. Ultron never uploads codes. Clipboard clears in 60s.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(0, "Copy OTP $code", copy)
            .build()
        runCatching { manager.notify(sourcePackage.hashCode() and 0x0fffffff, notification) }
    }

    companion object {
        private const val TAG = "OtpDetector"
        private val OTP_PATTERN = Regex("""(?i)(?:otp|code|pin|verification|verify|passcode)\D{0,24}(\d{4,8})""")
        private val LOOSE_PATTERN = Regex("""(?:^|\D)(\d{4,8})(?:\D|$)""")
        private val OTP_CONTEXT = listOf("otp", "code", "verif", "login", "sign in", "pin", "passcode")

        fun extractOtp(text: String): String? {
            OTP_PATTERN.find(text)?.groupValues?.getOrNull(1)?.let { return it }
            val lower = text.lowercase()
            if (OTP_CONTEXT.none { lower.contains(it) }) return null
            return LOOSE_PATTERN.find(text)?.groupValues?.getOrNull(1)
        }
    }
}
