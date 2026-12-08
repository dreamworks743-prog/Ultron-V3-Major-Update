package com.ultron.assistant.feature.localmodels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ultron.assistant.data.localmodels.LocalModelPreset
import com.ultron.assistant.data.localmodels.LocalModelSettings
import com.ultron.assistant.data.localmodels.LocalModelStore
import kotlinx.coroutines.delay

@Composable
fun LocalModelsRoute(
    onBack: () -> Unit,
    viewModel: LocalModelsViewModel = hiltViewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val snackbar = androidx.compose.material3.SnackbarHostState()
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }
    LocalModelsScreen(
        state = state,
        snackbar = snackbar,
        onDownload = viewModel::download,
        onCancel = viewModel::cancelDownload,
        onDelete = viewModel::delete,
        onSelect = viewModel::select,
        onLoad = viewModel::load,
        onUnload = viewModel::unload,
        onSettings = viewModel::updateSettings,
        onBack = onBack
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalModelsScreen(
    state: LocalModelsUiState,
    snackbar: androidx.compose.material3.SnackbarHostState,
    onDownload: (LocalModelPreset) -> Unit,
    onCancel: (LocalModelPreset) -> Unit,
    onDelete: (LocalModelPreset) -> Unit,
    onSelect: (LocalModelPreset) -> Unit,
    onLoad: (LocalModelPreset) -> Unit,
    onUnload: () -> Unit,
    onSettings: (LocalModelSettings) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Offline GGUF models") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                InfoCard(state)
            }
            item {
                EngineCard(state, onUnload)
            }
            item {
                EngineSettings(state.settings, onSettings)
            }
            items(state.rows, key = { it.preset.id }) { row ->
                PresetCard(
                    row = row,
                    onDownload = { onDownload(row.preset) },
                    onCancel = { onCancel(row.preset) },
                    onDelete = { onDelete(row.preset) },
                    onSelect = { onSelect(row.preset) },
                    onLoad = { onLoad(row.preset) },
                    loaded = state.loadedPresetId == row.preset.id
                )
            }
        }
    }
}

@Composable
private fun InfoCard(state: LocalModelsUiState) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Device memory", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "${state.availableRamMb / 1024.0} GB free of ${state.totalRamMb / 1024.0} GB",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "Pick a preset whose RAM estimate fits in the free memory. Downloads go to internal app storage; an existing file in Download/ is reused.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EngineCard(state: LocalModelsUiState, onUnload: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (state.engineAvailable) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.errorContainer
            }
        )
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (state.engineAvailable) "Native engine available" else "Native engine not bundled",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                if (state.engineAvailable) {
                    "llama.cpp is ready. Load a downloaded model to chat fully offline."
                } else {
                    state.engineReason
                },
                style = MaterialTheme.typography.bodySmall
            )
            if (state.engineAvailable && state.loadedPresetId != null) {
                OutlinedButton(onClick = onUnload) { Text("Unload model") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EngineSettings(settings: LocalModelSettings, onChange: (LocalModelSettings) -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Engine settings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text("Context size", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LocalModelSettings.CONTEXT_CHOICES.forEach { value ->
                    FilterChip(
                        selected = settings.contextSize == value,
                        onClick = { onChange(settings.copy(contextSize = value)) },
                        label = { Text(value.toString()) }
                    )
                }
            }
            Text("Threads", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LocalModelSettings.THREAD_CHOICES.forEach { value ->
                    FilterChip(
                        selected = settings.threads == value,
                        onClick = { onChange(settings.copy(threads = value)) },
                        label = { Text(value.toString()) }
                    )
                }
            }
            Text("GPU layers", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LocalModelSettings.GPU_LAYER_CHOICES.forEach { value ->
                    FilterChip(
                        selected = settings.gpuLayers == value,
                        onClick = { onChange(settings.copy(gpuLayers = value)) },
                        label = { Text(if (value == 0) "CPU" else value.toString()) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetCard(
    row: LocalPresetRow,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSelect: () -> Unit,
    onLoad: () -> Unit,
    loaded: Boolean
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        row.preset.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "${row.preset.sizeMb} MB download · ~${row.preset.ramMb} MB RAM",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (row.selected) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Text(row.preset.note, style = MaterialTheme.typography.bodySmall)
            if (row.downloading) {
                LinearProgressIndicator(
                    progress = { (row.progress ?: 0) / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${row.progress ?: 0}%", style = MaterialTheme.typography.labelMedium)
                    OutlinedButton(onClick = onCancel) { Text("Cancel") }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!row.installed) {
                        AssistChip(
                            onClick = onDownload,
                            label = { Text("Download") },
                            leadingIcon = { Icon(Icons.Outlined.Download, contentDescription = null) }
                        )
                    } else {
                        AssistChip(
                            onClick = onSelect,
                            label = { Text(if (row.selected) "Selected" else "Use for offline chat") },
                            leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) }
                        )
                        IconButton(onClick = onLoad) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Load into RAM")
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Delete")
                        }
                    }
                }
                if (loaded) {
                    Text(
                        "Loaded in RAM",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
