package com.ultron.assistant.data.export

import android.content.Context
import com.ultron.assistant.core.security.EncryptedStorage
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.core.database.UltronDatabase
import com.ultron.assistant.data.diagnostics.CrashLogStore
import com.ultron.assistant.core.common.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class LocalDataDeleter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: UltronDatabase,
    private val settings: SettingsRepository,
    private val crashLogs: CrashLogStore,
    private val encryptedVault: EncryptedStorage,
    @IoDispatcher private val io: CoroutineDispatcher
) {
    suspend fun deleteAll() = withContext(io) {
        database.clearAllTables()

        deleteDirectoryContents(
            File(context.filesDir, "attachments")
        )

        crashLogs.clear()
        settings.reset()
        encryptedVault.clearAll()
    }

    private fun deleteDirectoryContents(directory: File) {
        directory.listFiles().orEmpty().forEach { file ->
            if (file.isDirectory) file.deleteRecursively()
            else file.delete()
        }
    }
}
