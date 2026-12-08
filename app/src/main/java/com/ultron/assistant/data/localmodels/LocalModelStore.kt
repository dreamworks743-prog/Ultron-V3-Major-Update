package com.ultron.assistant.data.localmodels

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class LocalModelRecord(
    val presetId: String,
    val filePath: String,
    val installedAt: Long,
    val sizeBytes: Long
)

@Serializable
data class LocalModelSettings(
    val contextSize: Int = 2048,
    val threads: Int = 4,
    val gpuLayers: Int = 0,
    val selectedPresetId: String? = null
) {
    companion object {
        val CONTEXT_CHOICES = listOf(512, 1024, 2048, 4096)
        val THREAD_CHOICES = listOf(1, 2, 3, 4, 6, 8)
        val GPU_LAYER_CHOICES = listOf(0, 8, 16, 24, 32)
    }
}

/**
 * Durable record of downloaded GGUF files plus the engine knobs.
 *
 * A downloaded file is only "installed" when it exists on disk, so a manual
 * delete in a file manager is reflected the next time the screen opens.
 */
@Singleton
class LocalModelStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("ultron_local_models", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _records = MutableStateFlow(loadRecords())
    val records: StateFlow<List<LocalModelRecord>> = _records.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<LocalModelSettings> = _settings.asStateFlow()

    val modelsDir: File get() = File(context.filesDir, "models").apply { mkdirs() }

    fun fileFor(preset: LocalModelPreset): File = File(modelsDir, preset.file)

    /** Checks app storage first, then the public Download folder. */
    fun effectiveFile(preset: LocalModelPreset): File? {
        val local = fileFor(preset)
        if (local.isFile && local.length() > 0) return local
        val external = File(
            android.os.Environment.getExternalStoragePublicDirectory(
                android.os.Environment.DIRECTORY_DOWNLOADS
            ),
            preset.file
        )
        return external.takeIf { it.isFile && it.length() > 0 }
    }

    fun isInstalled(preset: LocalModelPreset): Boolean = effectiveFile(preset) != null

    fun recordInstalled(preset: LocalModelPreset, file: File) {
        val updated = _records.value.filterNot { it.presetId == preset.id } + LocalModelRecord(
            presetId = preset.id,
            filePath = file.absolutePath,
            installedAt = System.currentTimeMillis(),
            sizeBytes = file.length()
        )
        persistRecords(updated)
    }

    fun recordPulled(preset: LocalModelPreset, file: File) {
        recordInstalled(preset, file)
    }

    fun remove(preset: LocalModelPreset) {
        runCatching { fileFor(preset).delete() }
        persistRecords(_records.value.filterNot { it.presetId == preset.id })
    }

    fun selectedPreset(): LocalModelPreset? {
        val id = _settings.value.selectedPresetId ?: return null
        val preset = LocalModelPresetCatalog.byId(id) ?: return null
        return preset.takeIf { effectiveFile(it) != null }
    }

    fun select(presetId: String?) {
        updateSettings(_settings.value.copy(selectedPresetId = presetId))
    }

    fun updateSettings(next: LocalModelSettings) {
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(next)).apply()
        _settings.value = next
    }

    private fun persistRecords(list: List<LocalModelRecord>) {
        prefs.edit().putString(KEY_RECORDS, json.encodeToString(list)).apply()
        _records.value = list
    }

    private fun loadRecords(): List<LocalModelRecord> {
        val raw = prefs.getString(KEY_RECORDS, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<LocalModelRecord>>(raw)
                .filter { File(it.filePath).isFile }
        }.getOrDefault(emptyList())
    }

    private fun loadSettings(): LocalModelSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return LocalModelSettings()
        return runCatching { json.decodeFromString<LocalModelSettings>(raw) }
            .getOrDefault(LocalModelSettings())
    }

    companion object {
        private const val KEY_RECORDS = "records"
        private const val KEY_SETTINGS = "settings"
    }
}
