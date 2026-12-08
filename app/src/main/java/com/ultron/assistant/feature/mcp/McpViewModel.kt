package com.ultron.assistant.feature.mcp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.data.mcp.McpConnection
import com.ultron.assistant.data.mcp.McpConnectionManager
import com.ultron.assistant.data.mcp.McpMarketplace
import com.ultron.assistant.data.mcp.McpMarketplacePreset
import com.ultron.assistant.data.mcp.McpServerConfig
import com.ultron.assistant.data.mcp.McpServerStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class McpUiState(
    val servers: List<McpConnection> = emptyList(),
    val presets: List<McpMarketplacePreset> = McpMarketplace.presets,
    val editing: McpServerConfig? = null,
    val message: String? = null,
    val showEditor: Boolean = false
)

@HiltViewModel
class McpViewModel @Inject constructor(
    private val store: McpServerStore,
    private val manager: McpConnectionManager
) : ViewModel() {

    private val ui = MutableStateFlow(McpUiState())

    val state: StateFlow<McpUiState> = combine(store.servers, manager.connections, ui) { servers, connections, local ->
        local.copy(
            servers = servers.map { config ->
                connections[config.id] ?: McpConnection(config)
            }
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        McpUiState()
    )

    fun beginAdd() {
        ui.value = ui.value.copy(
            showEditor = true,
            editing = McpServerConfig(id = UUID.randomUUID().toString(), name = "", url = "", transport = "http")
        )
    }

    fun usePreset(preset: McpMarketplacePreset) {
        ui.value = ui.value.copy(
            showEditor = true,
            editing = McpServerConfig(
                id = UUID.randomUUID().toString(),
                name = preset.name,
                url = preset.urlTemplate,
                transport = preset.transport
            )
        )
    }

    fun beginEdit(server: McpServerConfig) {
        ui.value = ui.value.copy(showEditor = true, editing = server)
    }

    fun updateEditing(config: McpServerConfig) {
        ui.value = ui.value.copy(editing = config)
    }

    fun closeEditor() {
        ui.value = ui.value.copy(showEditor = false, editing = null)
    }

    fun saveEditing() {
        val config = ui.value.editing ?: return
        if (config.name.isBlank() || config.url.isBlank()) {
            ui.value = ui.value.copy(message = "Name and URL are required")
            return
        }
        store.upsert(config)
        ui.value = ui.value.copy(showEditor = false, editing = null, message = "Saved ${config.name}")
        if (config.enabled) manager.connectNow(config)
    }

    fun toggle(server: McpServerConfig, enabled: Boolean) {
        store.setEnabled(server.id, enabled)
        if (enabled) manager.connectNow(server.copy(enabled = true)) else manager.disconnectNow(server)
    }

    fun remove(server: McpServerConfig) {
        manager.disconnectNow(server)
        store.remove(server.id)
    }

    fun reconnect(server: McpServerConfig) {
        manager.connectNow(server)
    }

    fun refreshAll() {
        manager.refresh()
        ui.value = ui.value.copy(message = "Refreshing connections…")
    }

    fun clearMessage() {
        ui.value = ui.value.copy(message = null)
    }
}
