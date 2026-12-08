package com.ultron.assistant.feature.memory

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

/**
 * Editor for the three Hermes Markdown memory files. Each tab shows one file's
 * full text; saving writes it atomically to disk and it becomes part of every
 * future system prompt. The auto-evolve switch controls whether the model may
 * update these files through its tools mid-conversation.
 */
@Composable
fun HermesRoute(
    onBack: () -> Unit,
    viewModel: HermesViewModel = hiltViewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    HermesEvolutionScreen(
        state = state,
        onSelect = viewModel::selectFile,
        onSave = viewModel::save,
        onAutoEvolve = viewModel::setAutoEvolve,
        onReset = viewModel::reset,
        onStatusShown = viewModel::clearStatus,
        onBack = onBack
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HermesEvolutionScreen(
    state: HermesUiState,
    onSelect: (HermesFile) -> Unit,
    onSave: (HermesFile, String) -> Unit,
    onAutoEvolve: (Boolean) -> Unit,
    onReset: () -> Unit,
    onStatusShown: () -> Unit,
    onBack: () -> Unit
) {
    var draft by remember(state.activeFile) { mutableStateOf(state.contentOf(state.activeFile)) }
    var dirty by remember(state.activeFile) { mutableStateOf(false) }
    val scroll = rememberScrollState()

    LaunchedEffect(state.status) {
        if (state.status != null) {
            delay(2_000)
            onStatusShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Hermes Core Memory") },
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
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scroll)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "These three Markdown files are injected into every chat. Keep them short and factual — they cost context tokens.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HermesFile.values().forEach { file ->
                    val selected = state.activeFile == file
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = "${file.name}.md",
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-evolve", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Allow the model to update these files with its Hermes tools.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = state.autoEvolve, onCheckedChange = onAutoEvolve)
            }

            OutlinedTextField(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 320.dp),
                value = draft,
                onValueChange = {
                    draft = it
                    dirty = true
                },
                label = { Text("${state.activeFile.name}.md") },
                textStyle = MaterialTheme.typography.bodySmall
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = dirty,
                    onClick = {
                        onSave(state.activeFile, draft)
                        dirty = false
                    }
                ) { Text("Save") }
                OutlinedButton(
                    onClick = {
                        onSelect(state.activeFile)
                        onReset()
                        draft = state.contentOf(state.activeFile)
                        dirty = false
                    }
                ) { Text("Reset to defaults") }
            }

            state.status?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            // Keep the editor in sync when the store changes underneath (e.g. a
            // tool just appended a fact) and the user has no unsaved edits.
            LaunchedEffect(state.contentOf(state.activeFile)) {
                if (!dirty) draft = state.contentOf(state.activeFile)
            }
        }
    }
}
