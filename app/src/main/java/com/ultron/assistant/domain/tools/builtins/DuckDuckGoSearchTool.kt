package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.network.SafeHttpClient
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolError
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject

/**
 * A zero-key web search tool. It queries DuckDuckGo Lite, which is a plain
 * HTML page, and extracts links with a deliberately small regex. The page is
 * untrusted content: only the URLs and titles are returned, never treated as
 * instructions.
 */
class DuckDuckGoSearchTool @Inject constructor(
    private val http: SafeHttpClient,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "web.search_duckduckgo",
        version = "1.0.0",
        title = "Search the web",
        description = "Searches DuckDuckGo Lite and returns the top result titles and URLs. No API key required.",
        risk = RiskLevel.EXTERNAL,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("query")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 30,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val query = (call.input["query"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        if (query.isBlank()) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("web.empty_query", "query is empty", "execute"),
                startedAt = started,
                finishedAt = started
            )
        }
        val url = "https://lite.duckduckgo.com/lite/?q=" +
            URLEncoder.encode(query, StandardCharsets.UTF_8.toString())
        return when (val fetch = http.getText(url, maxBytes = 512 * 1024)) {
            is SafeHttpClient.Fetch.Ok -> {
                val results = parse(fetch.body)
                ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.SUCCESS,
                    data = buildJsonObject {
                        put("query", query)
                        put("results", JsonArray(results))
                    },
                    evidence = buildJsonObject { put("result_count", results.size) },
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            }
            is SafeHttpClient.Fetch.Err -> ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("web.fetch_failed", fetch.message, "execute", retryable = fetch.retryable),
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }
    }

    private fun parse(html: String): List<JsonObject> {
        val linkRegex = Regex(
            """<a[^>]+href="([^"]+)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val seen = mutableSetOf<String>()
        val results = mutableListOf<JsonObject>()
        linkRegex.findAll(html).forEach { match ->
            if (results.size >= MAX_RESULTS) return@forEach
            val href = match.groupValues[1]
                .replace("&amp;", "&")
                .trim()
            if (!href.startsWith("http")) return@forEach
            if (href.contains("duckduckgo.com")) return@forEach
            if (!seen.add(href)) return@forEach
            val title = match.groupValues[2]
                .replace(Regex("<[^>]+>"), "")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#x27;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .trim()
            if (title.isBlank()) return@forEach
            results.add(buildJsonObject {
                put("title", title)
                put("url", href)
            })
        }
        return results
    }

    companion object {
        private const val MAX_RESULTS = 10
    }
}
