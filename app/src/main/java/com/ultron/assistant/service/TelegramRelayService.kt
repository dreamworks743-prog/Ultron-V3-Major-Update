package com.ultron.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.ultron.assistant.MainActivity
import com.ultron.assistant.R
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.data.persona.PersonaStore
import com.ultron.assistant.data.telegram.TelegramApi
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.repository.ConversationRepository
import com.ultron.assistant.domain.repository.MessageRepository
import com.ultron.assistant.domain.run.RunExecutor
import com.ultron.assistant.domain.run.RunRequest
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The 24/7 Telegram relay.
 *
 * The service skips messages that arrived before it started, then long-polls
 * `getUpdates`. Only messages from the configured chat id are accepted, so a
 * stranger who finds the bot cannot drive the phone. Authorized text is fed to
 * the normal [RunExecutor], which means the remote turn gets the same memory,
 * tools and routing as a local one; the reply is polled out of the message
 * store and sent back in 4,000-character chunks.
 */
@AndroidEntryPoint
class TelegramRelayService : Service() {

    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var executor: RunExecutor
    @Inject lateinit var conversations: ConversationRepository
    @Inject lateinit var messages: MessageRepository
    @Inject lateinit var personaStore: PersonaStore
    @Inject lateinit var api: TelegramApi

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    private var lastUpdateId: Long? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRelay()
            return START_NOT_STICKY
        }
        if (!enterForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (loop == null) {
            loop = scope.launch { runLoop() }
        }
        return START_STICKY
    }

    private suspend fun runLoop() {
        val config = settings.current()
        val token = config.telegramBotToken.trim()
        val allowedChat = config.telegramChatId.trim()
        if (token.isEmpty() || allowedChat.isEmpty()) {
            UltronLog.w(TAG) { "relay started without token/chat id" }
            stopRelay()
            return
        }
        val me = api.getMe(token)
        if (me.isFailure) {
            UltronLog.w(TAG) { "getMe failed: ${me.exceptionOrNull()?.message}" }
            stopRelay()
            return
        }
        updateNotification("Connected as @${me.getOrNull()}")

        // Discard anything that was already waiting, so the bot never replies to
        // yesterday's backlog when the user turns it on.
        lastUpdateId = api.skipStale(token)?.plus(1)

        while (scope.isActive) {
            val updates = runCatching {
                api.getUpdates(token, lastUpdateId, timeoutSeconds = 25)
            }.getOrElse {
                UltronLog.w(TAG) { "getUpdates failed: ${it.message}" }
                delay(3_000)
                emptyList()
            }
            for (update in updates) {
                lastUpdateId = update.updateId + 1
                if (update.chatId != allowedChat) {
                    UltronLog.w(TAG) { "ignoring message from unauthorized chat ${update.chatId}" }
                    continue
                }
                handleMessage(token, allowedChat, update.text)
            }
        }
    }

    private suspend fun handleMessage(token: String, chatId: String, text: String) {
        if (text.isBlank()) return
        updateNotification("Remote message: ${text.take(40)}")
        val conversationId = ensureConversation()
        when (val result = executor.start(
            RunRequest(
                conversationId = conversationId,
                userText = text,
                useTools = true,
                personaId = personaStore.selected.id
            )
        )) {
            is UltronResult.Err -> {
                api.sendMessage(token, chatId, "Ultron could not start: ${result.error.message}")
            }
            is UltronResult.Ok -> {
                val reply = awaitReply(result.value.assistantMessageId)
                api.sendMessage(token, chatId, reply)
                updateNotification("Relay active")
            }
        }
    }

    private suspend fun ensureConversation(): String {
        val stored = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_CONVERSATION, null)
        if (stored != null && conversations.get(stored) != null) return stored
        val modelId = settings.current().selectedModelId
        val created = conversations.create(modelId)
        val id = when (created) {
            is UltronResult.Ok -> created.value
            is UltronResult.Err -> error("Cannot create relay conversation: ${created.error.message}")
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_CONVERSATION, id).apply()
        return id
    }

    private suspend fun awaitReply(messageId: String): String {
        repeat(240) {
            val message = messages.get(messageId)
            when (message?.state) {
                MessageState.COMPLETE, MessageState.PARTIAL ->
                    return message.content.ifBlank { "(empty reply)" }
                MessageState.FAILED ->
                    return "Ultron failed to answer. Check the app for details."
                else -> Unit
            }
            delay(500)
        }
        return "Ultron is still thinking. Open the app to see the result."
    }

    private fun enterForeground(): Boolean = runCatching {
        val notification = buildNotification("Starting relay…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    }.onFailure {
        UltronLog.w(TAG) { "startForeground failed: ${it.message}" }
    }.getOrDefault(false)

    private fun updateNotification(text: String) {
        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, TelegramRelayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ultron)
            .setContentTitle("Ultron Telegram relay")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "Stop relay", stop)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Telegram relay",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps the Telegram remote relay alive"
                }
            )
        }
    }

    private fun stopRelay() {
        loop?.cancel()
        loop = null
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        loop?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "TelegramRelay"
        private const val CHANNEL_ID = "ultron_telegram_relay"
        private const val NOTIFICATION_ID = 4302
        private const val PREFS = "ultron_telegram_relay"
        private const val KEY_CONVERSATION = "relay_conversation_id"
        const val ACTION_STOP = "com.ultron.assistant.action.STOP_TELEGRAM_RELAY"
    }
}
