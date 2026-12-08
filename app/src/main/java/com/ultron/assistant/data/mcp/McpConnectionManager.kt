package com.ultron.assistant.data.mcp

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.domain.tools.ToolRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the live MCP connections. Enabled servers are connected on app start and
 * whenever the user changes them; each discovered tool is wrapped in an
 * [McpToolBridge] and registered with [ToolRegistry] under the `mcp.<server>.`
 * prefix so it appears in the model's tool list alongside built-ins.
 *
 * A failed server never prevents another from connecting, and disabling or
 * deleting a server removes its tools immediately.
 */
@Singleton
class McpConnectionManager @Inject constructor(
    private val store: McpServerStore,
    private val transport: McpTransportClient,
    private val registry: ToolRegistry,
    private val clock: UltronClock
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val sessions = mutableMapOf<String, String?>()

    private val _connections = MutableStateFlow<Map<String, McpConnection>>(emptyMap())
    val connections: StateFlow<Map<String, McpConnection>> = _connections.asStateFlow()

    init {
        scope.launch {
            store.servers.collect { servers -> reconcile(servers) }
        }
    }

    /** Reconnects every enabled server; safe to call from the UI. */
    fun refresh() {
        scope.launch {
            store.servers.value.forEach { server ->
                if (server.enabled) connect(server) else disconnect(server)
            }
        }
    }

    fun connectNow(server: McpServerConfig) {
        scope.launch { connect(server) }
    }

    fun disconnectNow(server: McpServerConfig) {
        disconnect(server)
    }

    private suspend fun reconcile(servers: List<McpServerConfig>) {
        servers.forEach { server ->
            val existing = _connections.value[server.id]
            when {
                !server.enabled -> if (existing != null) disconnect(server)
                existing == null || existing.status == McpStatus.IDLE || existing.status == McpStatus.ERROR ->
                    connect(server)
                existing.config != server -> connect(server)
            }
        }
        _connections.value.keys
            .filterNot { id -> servers.any { it.id == id } }
            .forEach { id ->
                registry.clearDynamic(McpToolBridge.prefix(id))
                _connections.value = _connections.value - id
                sessions.remove(id)
            }
    }

    private suspend fun connect(server: McpServerConfig) = mutex.withLock {
        withContext(Dispatchers.IO) {
            registry.clearDynamic(McpToolBridge.prefix(server.id))
            update(server, McpStatus.CONNECTING)
            runCatching {
                val init = transport.initialize(server)
                val sessionId = init.sessionId
                sessions[server.id] = sessionId
                val tools = transport.listTools(server, sessionId)
                val bridges = tools.map { def ->
                    McpToolBridge(server, def, clock) { args ->
                        transport.callTool(server, sessions[server.id], def.name, args)
                    }
                }
                registry.replaceDynamic(McpToolBridge.prefix(server.id), bridges)
                update(server, McpStatus.CONNECTED, tools)
                UltronLog.i(TAG) { "MCP ${server.name} connected with ${tools.size} tools" }
            }.onFailure { error ->
                UltronLog.w(TAG) { "MCP ${server.name} failed: ${error.message}" }
                update(server, McpStatus.ERROR, lastError = error.message ?: "Connection failed")
            }
        }
    }

    private fun disconnect(server: McpServerConfig) {
        registry.clearDynamic(McpToolBridge.prefix(server.id))
        sessions.remove(server.id)
        update(server, McpStatus.IDLE)
    }

    private fun update(
        server: McpServerConfig,
        status: McpStatus,
        tools: List<McpToolDef> = emptyList(),
        lastError: String? = null
    ) {
        _connections.value = _connections.value + (
            server.id to McpConnection(server, status, tools, lastError)
            )
    }

    /** True when at least one MCP tool is currently callable. */
    fun hasTools(): Boolean = registry.dynamicManifests().any { it.id.startsWith("mcp.") }

    fun parseArguments(input: JsonObject): JsonObject = input

    companion object {
        const val TAG = "McpConnectionManager"
    }
}
