package com.ultron.assistant.data.cron

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.data.telegram.TelegramApi
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.repository.ConversationRepository
import com.ultron.assistant.domain.repository.MessageRepository
import com.ultron.assistant.domain.run.RunExecutor
import com.ultron.assistant.domain.run.RunRequest
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.delay

/**
 * Runs one scheduled prompt.
 *
 * The worker only reads the task definition by id, so a fired job always uses
 * the latest prompt text the user edited. The run reuses the ordinary
 * [RunExecutor], so tools, memory and personas behave exactly as they do in
 * the foreground; the reply is optionally forwarded back to Telegram.
 */
@HiltWorker
class CronTaskWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val store: CronTaskStore,
    private val settings: SettingsRepository,
    private val executor: RunExecutor,
    private val conversations: ConversationRepository,
    private val messages: MessageRepository,
    private val telegram: TelegramApi
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val task = store.get(taskId) ?: return Result.success()
        if (!task.isActive) return Result.success()

        return runCatching {
            val conversationId = openConversation()
            when (val started = executor.start(
                RunRequest(
                    conversationId = conversationId,
                    userText = task.prompt,
                    useTools = true
                )
            )) {
                is UltronResult.Err -> {
                    UltronLog.w(TAG) { "cron ${task.id} failed to start: ${started.error.message}" }
                    Result.retry()
                }
                is UltronResult.Ok -> {
                    val reply = awaitReply(started.value.assistantMessageId)
                    if (task.relayToTelegram) {
                        val config = settings.current()
                        if (config.telegramBotToken.isNotBlank() && config.telegramChatId.isNotBlank()) {
                            telegram.sendMessage(
                                config.telegramBotToken,
                                config.telegramChatId,
                                "[${task.title}]\n$reply"
                            )
                        }
                    }
                    val nextRunAt = nextRunAtFor(task)
                    store.markRun(
                        id = task.id,
                        at = System.currentTimeMillis(),
                        nextRunAt = nextRunAt,
                        active = if (task.type == CronTaskStore.ONE_SHOT) false else task.isActive
                    )
                    Result.success()
                }
            }
        }.getOrElse { error ->
            UltronLog.w(TAG, error) { "cron ${task.id} crashed" }
            Result.retry()
        }
    }

    private suspend fun openConversation(): String {
        val modelId = settings.current().selectedModelId
        return when (val created = conversations.create(modelId)) {
            is UltronResult.Ok -> created.value
            is UltronResult.Err -> error("Cannot create cron conversation: ${created.error.message}")
        }
    }

    private suspend fun awaitReply(messageId: String): String {
        repeat(240) {
            val message = messages.get(messageId)
            when (message?.state) {
                MessageState.COMPLETE, MessageState.PARTIAL ->
                    return message.content.ifBlank { "(empty reply)" }
                MessageState.FAILED ->
                    return "Ultron failed to answer. Open the app for details."
                else -> Unit
            }
            delay(500)
        }
        return "Ultron is still thinking. Open the app to see the result."
    }

    private fun nextRunAtFor(task: CronTask): Long {
        val now = System.currentTimeMillis()
        if (task.type == CronTaskStore.ONE_SHOT) return now
        return now + CronSchedule.intervalMillis(task.schedule)
    }

    companion object {
        private const val TAG = "CronTaskWorker"
        const val KEY_TASK_ID = "task_id"
    }
}
