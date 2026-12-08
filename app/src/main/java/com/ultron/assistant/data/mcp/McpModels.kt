package com.ultron.assistant.data.mcp

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Persisted definition of one MCP server. */
@Serializable
data class McpServerConfig(
    val id: String,
    val name: String,
    val url: String,
    /** "http" for Streamable HTTP, "sse" for the legacy event-stream transport. */
    val transport: String = "http",
    val enabled: Boolean = true,
    val headers: Map<String, String> = emptyMap()
)

/** One tool advertised by a connected server. */
data class McpToolDef(
    val name: String,
    val description: String,
    val inputSchema: JsonObject
)

enum class McpStatus { IDLE, CONNECTING, CONNECTED, RECONNECTING, ERROR }

data class McpConnection(
    val config: McpServerConfig,
    val status: McpStatus = McpStatus.IDLE,
    val tools: List<McpToolDef> = emptyList(),
    val lastError: String? = null
)

/**
 * The 11-server marketplace from PocketStrike, translated to public endpoint
 * descriptions. Entries that need a personal URL/key are marked so the UI can
 * ask for it instead of pretending a one-tap install will work.
 */
data class McpMarketplacePreset(
    val name: String,
    val description: String,
    val urlTemplate: String,
    val transport: String = "http",
    val needsUrl: Boolean = false,
    val needsKey: Boolean = false,
    val category: String
)

object McpMarketplace {
    val presets: List<McpMarketplacePreset> = listOf(
        McpMarketplacePreset("Brave Search", "Web search via Brave", "https://api.search.brave.com/mcp", needsKey = true, category = "Search"),
        McpMarketplacePreset("Fetch", "Fetch and scrape web pages", "https://mcp.fetch.example/sse", transport = "sse", needsUrl = true, category = "Web"),
        McpMarketplacePreset("Global Weather", "Current weather and forecasts", "https://weather.mcp.example/mcp", needsUrl = true, category = "Data"),
        McpMarketplacePreset("HackerNews", "Top stories and comments", "https://hackernews.mcp.example/mcp", needsUrl = true, category = "News"),
        McpMarketplacePreset("GitHub Explorer", "Search repositories and code", "https://api.githubcopilot.com/mcp/", needsKey = true, category = "Developer"),
        McpMarketplacePreset("Puppeteer", "Headless browser automation", "http://127.0.0.1:8931/sse", transport = "sse", needsUrl = true, category = "Automation"),
        McpMarketplacePreset("Memory Graph", "Persistent graph memory", "http://127.0.0.1:8000/mcp", needsUrl = true, category = "Memory"),
        McpMarketplacePreset("PostgreSQL", "Read-only SQL queries", "http://127.0.0.1:5432/mcp", needsUrl = true, category = "Database"),
        McpMarketplacePreset("World Clock", "Time zones and conversions", "https://worldclock.mcp.example/mcp", needsUrl = true, category = "Utility"),
        McpMarketplacePreset("Local PC Suite", "Files, shell and screen on your own PC", "http://127.0.0.1:3000/mcp", needsUrl = true, category = "Automation"),
        McpMarketplacePreset("FastMCP Calculator", "Arithmetic and unit conversion", "http://127.0.0.1:8001/mcp", needsUrl = true, category = "Utility")
    )
}
