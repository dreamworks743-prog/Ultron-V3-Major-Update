package com.ultron.assistant.domain.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.ultron.assistant.core.common.UltronLog
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SMS & Email Notification Triage.
 *
 * Listens to system notifications and triages SMS and email messages aloud.
 * Requires BIND_NOTIFICATION_LISTENER_SERVICE permission, granted by the user
 * in Settings → Apps → Special app access → Notification access.
 *
 * Ultron never reads notifications silently — the user must enable the
 * listener explicitly.
 */
@Singleton
class NotificationTriageService @Inject constructor(
    private val activeNotifications: ActiveNotificationStore,
    private val otpDetector: OtpDetector
) {

    private val _enabled = androidx.lifecycle.MutableLiveData(false)
    val enabled: androidx.lifecycle.LiveData<Boolean> = _enabled

    private val _recentNotifications = androidx.lifecycle.MutableLiveData<List<TriageItem>>(emptyList())
    val recentNotifications: androidx.lifecycle.LiveData<List<TriageItem>> = _recentNotifications

    private var listenerBridge: NotificationListenerBridge? = null

    fun setBridge(bridge: NotificationListenerBridge) {
        this.listenerBridge = bridge
    }

    fun enable(): Boolean {
        // The actual enabling happens in system Settings; this just marks
        // Ultron's internal state as ready to receive notifications.
        _enabled.value = true
        UltronLog.i(TAG) { "Notification triage enabled" }
        return true
    }

    fun disable() {
        _enabled.value = false
        _recentNotifications.value = emptyList()
        UltronLog.i(TAG) { "Notification triage disabled" }
    }

    fun isEnabled(): Boolean = _enabled.value == true

    /** Called by the NotificationListenerService when a new notification arrives. */
    fun onNotificationReceived(sbn: StatusBarNotification) {
        if (_enabled.value != true) return

        val packageName = sbn.packageName
        val notification = sbn.notification
        val title = notification.extras?.getString(Notification.EXTRA_TITLE) ?: ""
        val text = notification.extras?.getString(Notification.EXTRA_TEXT) ?: ""

        // Only triage SMS, email, and messaging apps
        val isTriageable = isTriageableApp(packageName)
        if (!isTriageable) return

        val item = TriageItem(
            id = sbn.key,
            packageName = packageName,
            title = title,
            body = text,
            receivedAt = sbn.postTime,
            isRead = false
        )

        val current = _recentNotifications.value.orEmpty()
        val updated = (listOf(item) + current).take(50) // Keep last 50
        _recentNotifications.value = updated

        runCatching { otpDetector.scan(sbn) }
            .onFailure { UltronLog.w(TAG, it) { "OTP scan failed" } }
        UltronLog.v(TAG) { "Notification triaged: $packageName — $title" }
    }

    fun activeSummary(): List<ActiveNotification> = activeNotifications.summary()

    fun replyInline(keyOrSender: String, message: String): Result<String> =
        activeNotifications.reply(keyOrSender, message)

    /** Get spoken summary of recent unread triage items. */
    fun getSpokenSummary(): String {
        val items = _recentNotifications.value.orEmpty()
        val unread = items.filter { !it.isRead }
        if (unread.isEmpty()) {
            return "No unread messages."
        }
        val summary = unread.take(5).joinToString("; ") { item ->
            "${item.packageName}: ${item.title}"
        }
        return "You have ${unread.size} unread message(s): $summary"
    }

    private fun isTriageableApp(packageName: String): Boolean {
        val triageablePackages = listOf(
            "com.android.mms",
            "com.android.messaging",
            "com.google.android.apps.messages",
            "com.whatsapp",
            "com.google.android.gm",
            "com.microsoft.outlook",
            "com.telegram",
            "com.facebook.orca"
        )
        return triageablePackages.any { packageName.contains(it, ignoreCase = true) }
    }

    companion object {
        private const val TAG = "NotificationTriage"
    }
}

/** A triaged notification item. */
data class TriageItem(
    val id: String,
    val packageName: String,
    val title: String,
    val body: String,
    val receivedAt: Long,
    val isRead: Boolean
)

/**
 * Bridge between the Android NotificationListenerService and Ultron's internal
 * service. It must be a concrete class: Android instantiates it reflectively,
 * so an `abstract` declaration crashes with InstantiationException the moment
 * the user grants notification access.
 */
@dagger.hilt.android.AndroidEntryPoint
class NotificationListenerBridge : NotificationListenerService() {

    @Inject lateinit var triageService: NotificationTriageService
    @Inject lateinit var activeNotifications: ActiveNotificationStore

    override fun onListenerConnected() {
        super.onListenerConnected()
        triageService.enable()
        activeNotifications.refreshFromService(this)
        UltronLog.i(TAG_BRIDGE) { "Notification listener connected" }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        triageService.disable()
        UltronLog.i(TAG_BRIDGE) { "Notification listener disconnected" }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, sbt: RankingMap?) {
        super.onNotificationPosted(sbn, sbt)
        triageService.onNotificationReceived(sbn)
        activeNotifications.onPosted(this, sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        super.onNotificationRemoved(sbn)
        activeNotifications.onRemoved(sbn.key)
    }

    private companion object {
        const val TAG_BRIDGE = "NotificationListener"
    }
}
