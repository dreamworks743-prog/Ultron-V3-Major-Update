package com.ultron.assistant.domain.tools

import com.ultron.assistant.core.common.UltronLog
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds the installed tools. Built once from the Hilt-provided set; a duplicate
 * id or an invalid manifest fails construction, so the app cannot start with a
 * misconfigured tool set rather than discovering it mid-run.
 *
 * MCP servers add tools at runtime. They live in a separate concurrent map so a
 * connect/disconnect never mutates the immutable built-in set, and so a remote
 * server can never shadow a built-in tool id.
 */
@Singleton
class ToolRegistry @Inject constructor(
    tools: Set<@JvmSuppressWildcards UltronTool>
) {
    private val byId: Map<String, UltronTool>
    private val dynamic = ConcurrentHashMap<String, UltronTool>()

    init {
        val map = LinkedHashMap<String, UltronTool>()
        tools.forEach { tool ->
            val id = tool.manifest.id
            require(!map.containsKey(id)) { "duplicate tool id: $id" }
            map[id] = tool
        }
        byId = map
        UltronLog.i(TAG) { "registered ${byId.size} tools: ${byId.keys.joinToString()}" }
    }

    fun get(toolId: String): UltronTool? = byId[toolId] ?: dynamic[toolId]

    fun exists(toolId: String): Boolean = byId.containsKey(toolId) || dynamic.containsKey(toolId)

    fun manifests(): List<ToolManifest> = byId.values.map { it.manifest }

    /** Replaces every dynamic tool whose id starts with [prefix]. */
    fun replaceDynamic(prefix: String, tools: List<UltronTool>) {
        dynamic.keys.removeIf { it.startsWith(prefix) }
        tools.forEach { tool ->
            val id = tool.manifest.id
            if (!byId.containsKey(id)) dynamic[id] = tool
        }
        UltronLog.i(TAG) { "dynamic tools for $prefix: ${tools.map { it.manifest.id }}" }
    }

    fun clearDynamic(prefix: String) {
        dynamic.keys.removeIf { it.startsWith(prefix) }
    }

    fun dynamicManifests(): List<ToolManifest> = dynamic.values.map { it.manifest }

    /** The tool schema list offered to the model, built-ins first. */
    fun offered(): List<ToolManifest> = manifests() + dynamicManifests()

    companion object {
        const val TAG = "ToolRegistry"
    }
}
