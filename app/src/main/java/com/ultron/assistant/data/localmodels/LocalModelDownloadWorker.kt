package com.ultron.assistant.data.localmodels

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ultron.assistant.R
import com.ultron.assistant.core.common.UltronLog
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.cancel
import java.io.File
import java.io.FileOutputStream

/**
 * Downloads one GGUF preset with resume support.
 *
 * The partial file is `<name>.part`; a second start sends a `Range` header and
 * appends when the server answers 206, otherwise it restarts cleanly. Progress
 * is written to WorkManager and to a foreground notification.
 */
@HiltWorker
class LocalModelDownloadWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val client: HttpClient,
    private val store: LocalModelStore
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val presetId = inputData.getString(KEY_PRESET_ID) ?: return Result.failure()
        val preset = LocalModelPresetCatalog.byId(presetId) ?: return Result.failure()
        val target = store.fileFor(preset)
        val partial = File(target.parentFile, target.name + ".part")
        target.parentFile?.mkdirs()

        runCatching { setForeground(foreground(0, preset)) }

        return try {
            download(preset, partial, target)
            if (target.isFile && target.length() > 0) {
                store.recordInstalled(preset, target)
                setProgress(workDataOf(KEY_PROGRESS to 100))
                notify(100, preset, done = true)
                Result.success()
            } else {
                Result.failure()
            }
        } catch (t: Throwable) {
            if (isStopped) return Result.failure()
            UltronLog.w(TAG, t) { "download failed for ${preset.id}" }
            notify(0, preset, failed = true)
            Result.retry()
        }
    }

    private suspend fun download(
        preset: LocalModelPreset,
        partial: File,
        target: File
    ) {
        val offset = if (partial.isFile) partial.length() else 0L
        val expected = preset.sizeMb.toLong() * 1024L * 1024L
        val response = client.get(preset.url) {
            if (offset > 0) header(HttpHeaders.Range, "bytes=$offset-")
        }
        val append = offset > 0 && response.status == HttpStatusCode.PartialContent
        if (!append) {
            partial.delete()
        }
        if (response.status.value >= 400) {
            error("HTTP ${response.status.value}")
        }
        val declared = response.contentLength()
        val total = if (append) declared?.let { offset + it } else declared
        val channel = response.bodyAsChannel()
        var written = if (append) offset else 0L
        FileOutputStream(partial, append).use { out ->
            val buffer = ByteArray(64 * 1024)
            var lastReported = -1
            try {
                while (true) {
                    val read = channel.readAvailable(buffer, 0, buffer.size)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    written += read
                    val percent = when {
                        total != null && total > 0 -> ((written * 100) / total).toInt()
                        expected > 0 -> ((written * 100) / expected).toInt().coerceIn(0, 99)
                        else -> 0
                    }
                    if (percent != lastReported && percent % 2 == 0) {
                        lastReported = percent
                        setProgress(workDataOf(KEY_PROGRESS to percent))
                        notify(percent, preset)
                    }
                }
            } finally {
                channel.cancel()
            }
        }
        if (expected > 0 && written < expected * 9 / 10) {
            error("Download stopped at $written bytes")
        }
        if (target.exists()) target.delete()
        if (!partial.renameTo(target)) {
            partial.copyTo(target, overwrite = true)
            partial.delete()
        }
    }

    private fun foreground(percent: Int, preset: LocalModelPreset): ForegroundInfo {
        ensureChannel()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ultron)
            .setContentTitle("Downloading ${preset.name}")
            .setContentText("$percent%")
            .setProgress(100, percent, percent <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun notify(percent: Int, preset: LocalModelPreset, done: Boolean = false, failed: Boolean = false) {
        ensureChannel()
        if (failed) {
            runCatching {
                NotificationManagerCompat.from(context).notify(
                    NOTIFICATION_ID,
                    NotificationCompat.Builder(context, CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_stat_ultron)
                        .setContentTitle("Download failed: ${preset.name}")
                        .setAutoCancel(true)
                        .build()
                )
            }
            return
        }
        if (!done) return
        runCatching {
            NotificationManagerCompat.from(context).notify(
                NOTIFICATION_ID,
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_ultron)
                    .setContentTitle("${preset.name} downloaded")
                    .setAutoCancel(true)
                    .build()
            )
        }
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Local model downloads",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    companion object {
        private const val TAG = "LocalModelDownload"
        private const val CHANNEL_ID = "ultron_local_models"
        private const val NOTIFICATION_ID = 4303
        const val KEY_PRESET_ID = "preset_id"
        const val KEY_PROGRESS = "progress"
    }
}
