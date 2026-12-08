package com.ultron.assistant.feature.mcp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ultron.assistant.data.mcp.McpConnection
import com.ultron.assistant.data.mcp.McpMarketplacePreset
import com.ultron.assistant.data.mcp.McpServerConfig
import com.ultron.assistant.data.mcp.McpStatus
import kotlinx.coroutines.delay

@Composable
fun McpRoute(
    onBack: () -> Unit,
    viewModel: McpViewModel = hiltViewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    McpSettingsScreen(
        state = state,
        onBeginAdd = viewModel::beginAdd,
        onUsePreset = viewModel::usePreset,
        onBeginEdit = viewModel::beginEdit,
        onUpdateEditing = viewModel::updateEditing,
        onSave = viewModel::saveEditing,
        onCloseEditor = viewModel::closeEditor,
        onToggle = viewModel::toggle,
        onRemove = viewModel::remove,
        onReconnect = viewModel::reconnect,
        onRefresh = viewModel::refreshAll,
        onMessageShown = viewModel::clearMessage,
        onBack = onBack
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpSettingsScreen(
    state: McpUiState,
    onBeginAdd: () -> Unit,
    onUsePreset: (McpMarketplacePreset) -> Unit,
    onBeginEdit: (McpServerConfig) -> Unit,
    onUpdateEditing: (McpServerConfig) -> Unit,
    onSave: () -> Unit,
    onCloseEditor: () -> Unit,
    onToggle: (McpServerConfig, Boolean) -> Unit,
    onRemove: (McpServerConfig) -> Unit,
    onReconnect: (McpServerConfig) -> Unit,
    onRefresh: () -> Unit,
    onMessageShown: () -> Unit,
    onBack: () -> Unit
) {
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(2_500)
            onMessageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("MCP Servers") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Reconnect all")
                    }
                    IconButton(onClick = onBeginAdd) {
                        Icon(Icons.Outlined.Add, contentDescription = "Add server")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "Connect Model Context Protocol servers over Streamable HTTP. Every tool they expose is added to Ultron's toolset with automatic risk classification.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            state.message?.let { message ->
                item {
                    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            if (state.servers.isEmpty()) {
                item {
                    Text(
                        "No servers yet. Add one below or pick a marketplace preset.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(state.servers, key = { it.config.id }) { server ->
                ServerCard(
                    connection = server,
                    onToggle = { onToggle(server.config, it) },
                    onEdit = { onBeginEdit(server.config) },
                    onReconnect = { onReconnect(server.config) },
                    onRemove = { onRemove(server.config) }
                )
            }

            item {
                Text(
                    "Marketplace",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            items(state.presets, key = { it.name }) { preset ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${preset.name} · ${preset.category}", style = MaterialTheme.typography.titleSmall)
                            Text(
                                preset.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (preset.needsKey || preset.needsUrl) {
                                Text(
                                    "Needs " + listOfNotNull(
                                        "URL".takeIf { preset.needsUrl },
                                        "API key".takeIf { preset.needsKey }
                                    ).joinToString(" + "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                        TextButton(onClick = { onUsePreset(preset) }) { Text("Use") }
                    }
                }
            }

            item { androidx.compose.foundation.layout.Spacer(Modifier.size(24.dp)) }
        }
    }

    if (state.showEditor && state.editing != null) {
        ServerEditorDialog(
            config = state.editing,
            onChange = onUpdateEditing,
            onSave = onSave,
            onDismiss = onCloseEditor
        )
    }
}

@Composable
private fun ServerCard(
    connection: McpConnection,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onReconnect: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .size(9.dp)
                        .background(statusColor(connection.status), CircleShape)
                )
                androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(connection.config.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${connection.status.name.lowercase()} · ${connection.tools.size} tools · ${connection.config.transport}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = connection.config.enabled, onCheckedChange = onToggle)
            }
            Text(
                connection.config.url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            connection.lastError?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            if (connection.tools.isNotEmpty()) {
                Text(
                    connection.tools.joinToString(", ") { it.name }.take(180),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onReconnect) { Text("Reconnect") }
                TextButton(onClick = onEdit) { Text("Edit") }
                TextButton(onClick = onRemove) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Remove")
                }
            }
        }
    }
}

@Composable
private fun ServerEditorDialog(
    config: McpServerConfig,
    onChange: (McpServerConfig) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (config.name.isBlank()) "Add MCP server" else "Edit ${config.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = config.name,
                    onValueChange = { onChange(config.copy(name = it)) },
                    label = { Text("Name") },
                    singleLine = true
                )
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = config.url,
                    onValueChange = { onChange(config.copy(url = it)) },
                    label = { Text("URL") },
                    singleLine = true
                )
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = config.transport,
                    onValueChange = { onChange(config.copy(transport = it)) },
                    label = { Text("Transport (http or sse)") },
                    singleLine = true
                )
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = config.headers.entries.joinToString("\n") { "${it.key}: ${it.value}" },
                    onValueChange = { raw ->
                        val headers = raw.lineSequence()
                            .mapNotNull { line ->
                                val idx = line.indexOf(':')
                                if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
                            }
                            .toMap()
                        onChange(config.copy(headers = headers))
                    },
                    label = { Text("Headers (one per line, key: value)") },
                    minLines = 2
                )
            }
        },
        confirmButton = { Button(onClick = onSave) { Text("Save & Connect") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun statusColor(status: McpStatus): Color = when (status) {
    McpStatus.CONNECTED -> Color(0xFF2E7D32)
    McpStatus.CONNECTING, McpStatus.RECONNECTING -> Color(0xFFF9A825)
    McpStatus.ERROR -> Color(0xFFC62828)
    McpStatus.IDLE -> Color(0xFF757575)
}
