package com.ultron.assistant.data.diagnostics

import android.content.Context
import android.os.Build
import com.ultron.assistant.BuildConfig
import com.ultron.assistant.core.common.Ids
import com.ultron.assistant.core.network.UltronJson
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class CrashLogStore @Inject constructor(
    @ApplicationContext private val context: Context,
    @com.ultron.assistant.core.common.IoDispatcher
    private val io: CoroutineDispatcher
) {
    suspend fun list(): List<CrashRecord> = withContext(io) {
        directory().listFiles()
            .orEmpty()
            .sortedByDescending(File::lastModified)
            .mapNotNull { file ->
                runCatching {
                    UltronJson.decodeFromString<CrashRecord>(
                        file.readText()
                    )
                }.getOrNull()
            }
    }

    fun writeSynchronously(
        throwable: Throwable,
        occurredAt: Long
    ) {
        runCatching {
            val stack = throwable.stackTraceToString()
            val record = CrashRecord(
                id = Ids.prefixed("crash"),
                occurredAt = occurredAt,
                appVersion = BuildConfig.VERSION_NAME,
                androidVersion = Build.VERSION.SDK_INT,
                device = "${Build.MANUFACTURER} ${Build.MODEL}",
                exceptionType = throwable::class.java.name,
                message = throwable.message
                    ?.let(DiagnosticRedactor::redact),
                stackTrace = DiagnosticRedactor.redact(stack)
            )

            val files = directory().listFiles()
                .orEmpty()
                .sortedByDescending(File::lastModified)

            files.drop(MAX_FILES - 1).forEach(File::delete)

            File(directory(), "${record.occurredAt}-${record.id}.json")
                .writeText(
                    UltronJson.encodeToString(
                        CrashRecord.serializer(),
                        record
                    )
                )
        }
    }

    suspend fun clear() = withContext(io) {
        directory().listFiles().orEmpty().forEach(File::delete)
    }

    private fun directory(): File =
        File(context.filesDir, "crashes").apply { mkdirs() }

    companion object {
        const val MAX_FILES = 10
    }
}
