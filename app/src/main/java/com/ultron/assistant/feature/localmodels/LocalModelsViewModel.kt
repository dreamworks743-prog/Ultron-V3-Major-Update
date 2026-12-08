package com.ultron.assistant.feature.localmodels

import android.app.ActivityManager
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.ultron.assistant.data.localmodels.LocalGgufEngine
import com.ultron.assistant.data.localmodels.LocalModelDownloadWorker
import com.ultron.assistant.data.localmodels.LocalModelPreset
import com.ultron.assistant.data.localmodels.LocalModelPresetCatalog
import com.ultron.assistant.data.localmodels.LocalModelSettings
import com.ultron.assistant.data.localmodels.LocalModelStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LocalPresetRow(
    val preset: LocalModelPreset,
    val installed: Boolean,
    val selected: Boolean,
    val progress: Int?,
    val downloading: Boolean
)

data class LocalModelsUiState(
    val rows: List<LocalPresetRow> = emptyList(),
    val totalRamMb: Int = 0,
    val availableRamMb: Int = 0,
    val engineAvailable: Boolean = false,
    val engineReason: String = "",
    val loadedPresetId: String? = null,
    val settings: LocalModelSettings = LocalModelSettings(),
    val message: String? = null
)

@HiltViewModel
class LocalModelsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: LocalModelStore,
    private val engine: LocalGgufEngine
) : ViewModel() {

    private val workManager = WorkManager.getInstance(context)
    private val tick = MutableStateFlow(0)
    private val message = MutableStateFlow<String?>(null)
    private val progress = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val watchers = mutableMapOf<String, Job>()

    val state: StateFlow<LocalModelsUiState> = combine(
        store.records,
        store.settings,
        tick,
        message,
        progress
    ) { records, settings, _, msg, downloading ->
        val memory = memory()
        val engineState = engine.state()
        LocalModelsUiState(
            rows = LocalModelPresetCatalog.presets.map { preset ->
                val installed = store.effectiveFile(preset) != null
                LocalPresetRow(
                    preset = preset,
                    installed = installed,
                    selected = settings.selectedPresetId == preset.id,
                    progress = downloading[preset.id],
                    downloading = downloading.containsKey(preset.id)
                )
            },
            totalRamMb = memory.first,
            availableRamMb = memory.second,
            engineAvailable = engine.isAvailable,
            engineReason = engine.unavailableReason,
            loadedPresetId = (engineState as? LocalGgufEngine.State.Loaded)?.presetId,
            settings = settings,
            message = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LocalModelsUiState())

    fun download(preset: LocalModelPreset) {
        val request = OneTimeWorkRequestBuilder<LocalModelDownloadWorker>()
            .setInputData(Data.Builder().putString(LocalModelDownloadWorker.KEY_PRESET_ID, preset.id).build())
            .build()
        workManager.enqueueUniqueWork(uniqueName(preset), ExistingWorkPolicy.REPLACE, request)
        message.value = "Downloading ${preset.name}…"
        watch(preset)
        tick.value++
    }

    fun cancelDownload(preset: LocalModelPreset) {
        workManager.cancelUniqueWork(uniqueName(preset))
        progress.value = progress.value - preset.id
        tick.value++
    }

    fun delete(preset: LocalModelPreset) {
        engine.unload()
        store.remove(preset)
        if (store.settings.value.selectedPresetId == preset.id) store.select(null)
        message.value = "${preset.name} deleted"
        tick.value++
    }

    fun select(preset: LocalModelPreset) {
        store.select(preset.id)
        message.value = "${preset.name} selected for offline chat"
        tick.value++
    }

    fun load(preset: LocalModelPreset) {
        viewModelScope.launch {
            val result = engine.load(preset)
            message.value = result.fold(
                onSuccess = { "${preset.name} loaded into RAM" },
                onFailure = { it.message ?: "Could not load model" }
            )
            tick.value++
        }
    }

    fun unload() {
        engine.unload()
        message.value = "Model unloaded"
        tick.value++
    }

    fun updateSettings(next: LocalModelSettings) {
        store.updateSettings(next)
        tick.value++
    }

    fun clearMessage() {
        message.value = null
    }

    private fun watch(preset: LocalModelPreset) {
        watchers[preset.id]?.cancel()
        watchers[preset.id] = viewModelScope.launch {
            workManager.getWorkInfosForUniqueWorkFlow(uniqueName(preset)).collect { infos ->
                val info = infos.firstOrNull() ?: return@collect
                when (info.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED -> {
                        progress.value = progress.value + (preset.id to info.progress.getInt(LocalModelDownloadWorker.KEY_PROGRESS, 0))
                    }
                    WorkInfo.State.SUCCEEDED -> {
                        progress.value = progress.value - preset.id
                        if (store.effectiveFile(preset) != null) {
                            store.recordInstalled(preset, store.effectiveFile(preset)!!)
                        }
                        message.value = "${preset.name} downloaded"
                        tick.value++
                    }
                    WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                        progress.value = progress.value - preset.id
                        message.value = "Download failed: ${preset.name}"
                        tick.value++
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun memory(): Pair<Int, Int> {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return 0 to 0
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return (info.totalMem / (1024 * 1024)).toInt() to (info.availMem / (1024 * 1024)).toInt()
    }

    private fun uniqueName(preset: LocalModelPreset) = "ultron_local_model_${preset.id}"
}
