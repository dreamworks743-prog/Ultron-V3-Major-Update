package com.ultron.assistant.data.mcp

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists MCP server definitions as JSON in SharedPreferences. A separate
 * table would need a Room migration and an exported schema; this list is small
 * and rewritten only when the user adds/removes a server.
 */
@Singleton
class McpServerStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences("ultron_mcp", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _servers = MutableStateFlow(load())
    val servers: StateFlow<List<McpServerConfig>> = _servers.asStateFlow()

    fun upsert(config: McpServerConfig) {
        val current = _servers.value.toMutableList()
        val index = current.indexOfFirst { it.id == config.id }
        if (index >= 0) current[index] = config else current.add(config)
        persist(current)
    }

    fun remove(id: String) {
        persist(_servers.value.filterNot { it.id == id })
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val current = _servers.value.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        persist(current)
    }

    private fun persist(list: List<McpServerConfig>) {
        prefs.edit().putString(KEY, json.encodeToString(list)).apply()
        _servers.value = list
    }

    private fun load(): List<McpServerConfig> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<McpServerConfig>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        private const val KEY = "servers"
    }
}
