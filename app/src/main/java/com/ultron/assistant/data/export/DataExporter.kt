package com.ultron.assistant.data.export

import android.content.Context
import android.net.Uri
import com.ultron.assistant.BuildConfig
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.core.database.UltronDatabase
import com.ultron.assistant.core.common.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class DataExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: UltronDatabase,
    private val settings: SettingsRepository,
    private val clock: UltronClock,
    @IoDispatcher private val io: CoroutineDispatcher
) {
    sealed interface Result {
        data object Success : Result
        data class Failure(val message: String) : Result
    }

    suspend fun export(uri: Uri): Result = withContext(io) {
        runCatching {
            val snapshot = database.exportSnapshot()
            val currentSettings = settings.current()

            val export = snapshot.toExport(
                exportedAt = clock.nowMillis(),
                appVersion = BuildConfig.VERSION_NAME,
                settings = currentSettings
            )

            val output = context.contentResolver.openOutputStream(
                uri,
                "w"
            ) ?: error("The selected destination could not be opened.")

            output.bufferedWriter().use { writer ->
                writer.write(
                    UltronJson.encodeToString(
                        UltronExport.serializer(),
                        export
                    )
                )
            }
        }.fold(
            onSuccess = { Result.Success },
            onFailure = {
                Result.Failure(
                    it.message ?: "Ultron data could not be exported."
                )
            }
        )
    }
}
