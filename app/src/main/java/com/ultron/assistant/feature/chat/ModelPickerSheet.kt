package com.ultron.assistant.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ultron.assistant.domain.health.ServerStatus
import com.ultron.assistant.domain.model.ModelRef

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerSheet(
    models: List<ModelRef>,
    selectedModelId: String?,
    connection: ServerStatus = ServerStatus.Unknown,
    loadedLocalModelIds: Set<String> = emptySet(),
    setupProgress: LocalOllamaUiProgress = LocalOllamaUiProgress(),
    onSelect: (String) -> Unit,
    onRefreshModels: () -> Unit = {},
    onSetupLocalOllama: () -> Unit = {},
    onCancelSetup: () -> Unit = {},
    onDismissSetupError: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val cloudModels = models.filter { it.id.startsWith("@") }
    val localModels = models.filterNot { it.id.startsWith("@") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Choose AI model",
                style = MaterialTheme.typography.headlineSmall
            )
            TextButton(onClick = onRefreshModels) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("  Refresh")
            }
        }

        LazyColumn(modifier = Modifier.padding(bottom = 20.dp)) {
            if (cloudModels.isNotEmpty()) {
                item {
                    GroupLabel("CLOUD MODELS — ZERO DOWNLOAD")
                }
                items(cloudModels, key = ModelRef::id) { model ->
                    ModelRow(
                        model = model,
                        selected = model.id == selectedModelId,
                        loadedInMemory = false,
                        onSelect = { onSelect(model.id) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            item {
                GroupLabel("LOCAL MODELS (OPTIONAL — ANTIGEM)")
                LocalOllamaStatusCard(
                    connection = connection,
                    localModelCount = localModels.size,
                    setupProgress = setupProgress,
                    onSetupLocalOllama = onSetupLocalOllama,
                    onCancelSetup = onCancelSetup,
                    onDismissError = onDismissSetupError
                )
            }

            if (localModels.isNotEmpty()) {
                items(localModels, key = ModelRef::id) { model ->
                    ModelRow(
                        model = model,
                        selected = model.id == selectedModelId,
                        loadedInMemory = model.id in loadedLocalModelIds,
                        onSelect = { onSelect(model.id) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            if (models.isEmpty() && !setupProgress.running) {
                item {
                    Text(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                        text = "Add a Groq, Cerebras, Ollama Cloud, Gemini, NVIDIA, or OpenRouter key in Settings, or tap Set up local Ollama above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun LocalOllamaStatusCard(
    connection: ServerStatus,
    localModelCount: Int,
    setupProgress: LocalOllamaUiProgress,
    onSetupLocalOllama: () -> Unit,
    onCancelSetup: () -> Unit,
    onDismissError: () -> Unit
) {
    val connected = connection is ServerStatus.Ready || connection is ServerStatus.NoModels
    val cardColor = if (connected) Color(0xFFEDF4EE) else MaterialTheme.colorScheme.surfaceContainerHigh
    val dotColor = if (connected) Color(0xFF2E6B47) else Color(0xFF8C7A5B)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        color = cardColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = when (connection) {
                            is ServerStatus.Ready,
                            is ServerStatus.NoModels -> "LOCAL OLLAMA CONNECTED"
                            ServerStatus.Unknown -> "Checking local Ollama…"
                            else -> "Local Ollama disconnected"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (connected && !setupProgress.running) {
                    FilledTonalButton(onClick = onSetupLocalOllama) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("  Refresh")
                    }
                }
            }

            when {
                setupProgress.running -> {
                    LinearProgressIndicator(
                        progress = { setupProgress.fraction ?: 0.1f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = listOfNotNull(setupProgress.title, setupProgress.detail).joinToString(" — "),
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = onCancelSetup) { Text("Cancel") }
                }
                setupProgress.error != null -> {
                    Text(
                        text = setupProgress.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onSetupLocalOllama) { Text("Set up local Ollama") }
                        TextButton(onClick = onDismissError) { Text("Dismiss") }
                    }
                }
                connection is ServerStatus.NoModels || (connection is ServerStatus.Ready && localModelCount == 0) -> {
                    Text(
                        text = "Ollama server connected, but no locally installed model is available.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                !connected -> {
                    Text(
                        text = "Connect local Ollama hosted in AntiGem Termux to run private on-device AI models.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onSetupLocalOllama) {
                        Icon(Icons.Outlined.Memory, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  Set up local Ollama")
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelRow(
    model: ModelRef,
    selected: Boolean,
    loadedInMemory: Boolean,
    onSelect: () -> Unit
) {
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        headlineContent = {
            Text(model.displayName)
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val details = listOfNotNull(
                    model.parameterSize,
                    model.quantization,
                    "${model.contextLabel} context"
                ).joinToString(" • ")

                Text(details, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (model.id.startsWith("@")) {
                        CapabilityChip("Cloud", Icons.Outlined.Cloud)
                    }
                    if (loadedInMemory) {
                        CapabilityChip("Loaded", Icons.Outlined.Bolt)
                    }
                    if (model.capabilities.imageInput) {
                        CapabilityChip("Vision", Icons.Outlined.Image)
                    }
                    if (model.capabilities.toolCalling) {
                        CapabilityChip("Tools", Icons.Outlined.Terminal)
                    }
                    if (!model.capabilities.verified) {
                        CapabilityChip("Unverified", Icons.Outlined.Memory)
                    }
                }
            }
        },
        trailingContent = {
            RadioButton(
                selected = selected,
                onClick = onSelect
            )
        }
    )
}

@Composable
private fun CapabilityChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    AssistChip(
        onClick = {},
        enabled = false,
        label = { Text(label) },
        leadingIcon = {
            Icon(icon, contentDescription = null)
        }
    )
}
