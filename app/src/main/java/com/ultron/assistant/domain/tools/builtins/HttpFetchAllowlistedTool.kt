package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.network.SafeHttpClient
import com.ultron.assistant.data.tools.AllowlistStore
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolError
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import javax.inject.Inject

/**
 * External read: fetches a URL whose host is on the allowlist. Every byte it
 * returns is untrusted: it is wrapped by the ContextBuilder in the UNTRUSTED
 * delimiter and can never become an instruction. The host allowlist is the
 * boundary; a URL off the list is rejected, not fetched "just this once".
 */
class HttpFetchAllowlistedTool @Inject constructor(
    private val http: SafeHttpClient,
    private val allowlist: AllowlistStore,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "http.fetch_allowlisted",
        version = "1.0.0",
        title = "Fetch an allowlisted web page",
        description = "Fetches text from a URL whose host you have allowlisted. Returns untrusted content.",
        risk = RiskLevel.EXTERNAL,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("url") { put("type", "string"); put("pattern", "^https?://") }
            }
            putJsonArray("required") { add("url") }
        },
        approval = ApprovalMode.ALWAYS,
        timeoutSeconds = 20,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val url = call.input["url"]!!.jsonPrimitive.content

        val uri = runCatching { URI(url) }.getOrNull()
        val host = uri?.host
        // Reject user-info (user:pass@host) and URLs without a parsable host.
        if (uri == null || host.isNullOrBlank() || uri.userInfo != null) {
            return ToolResult(
                callId = call.callId, toolId = manifest.id, status = ToolStatus.REJECTED,
                data = JsonObject(emptyMap()),
                error = ToolError("fetch.bad_url", "The URL is not valid or embeds user credentials.", "execute"),
                startedAt = started, finishedAt = clock.nowMillis()
            )
        }
        if (!allowlist.isAllowed(host)) {
            return ToolResult(
                callId = call.callId, toolId = manifest.id, status = ToolStatus.REJECTED,
                data = JsonObject(emptyMap()),
                error = ToolError("fetch.host_not_allowed", "The host '$host' is not on your allowlist.", "execute"),
                startedAt = started, finishedAt = clock.nowMillis()
            )
        }
        // SSRF guard: the public fetch tool must not reach loopback, link-local,
        // site-local, multicast or private (RFC1918) addresses, even via a DNS
        // redirect rebinding. The user-configured local Ollama connector is a
        // separate policy and is not routed through this tool.
        if (!hostIsPubliclyRoutable(host)) {
            return ToolResult(
                callId = call.callId, toolId = manifest.id, status = ToolStatus.REJECTED,
                data = JsonObject(emptyMap()),
                error = ToolError("fetch.private_host", "The host '$host' resolves to a private or local address and is not reachable by the public fetch tool.", "execute"),
                startedAt = started, finishedAt = clock.nowMillis()
            )
        }

        return when (val fetched = http.getText(url, maxBytes = MAX_BYTES)) {
            is SafeHttpClient.Fetch.Ok -> ToolResult(
                callId = call.callId, toolId = manifest.id, status = ToolStatus.SUCCESS,
                data = buildJsonObject {
                    put("url", url)
                    put("host", host)
                    put("status", fetched.httpStatus)
                    put("bytes", fetched.body.length)
                    put("bytesRead", fetched.bytesRead)
                    put("truncated", fetched.truncated)
                    put("untrustedContent", fetched.body)
                },
                evidence = buildJsonObject {
                    put("host", host)
                    put("httpStatus", fetched.httpStatus)
                    put("bytesRead", fetched.bytesRead)
                    put("truncated", fetched.truncated)
                },
                startedAt = started, finishedAt = clock.nowMillis()
            )
            is SafeHttpClient.Fetch.Err -> ToolResult(
                callId = call.callId, toolId = manifest.id, status = ToolStatus.FAILED,
                data = JsonObject(emptyMap()),
                error = ToolError("fetch.failed", fetched.message, "execute", retryable = fetched.retryable),
                startedAt = started, finishedAt = clock.nowMillis()
            )
        }
    }

    companion object {
        const val MAX_BYTES = 200_000

        /** True only if at least one address resolves AND every resolved address is public (rebinding-safe). */
        private fun hostIsPubliclyRoutable(host: String): Boolean {
            return try {
                val addresses = InetAddress.getAllByName(host).toList()
                addresses.isNotEmpty() && addresses.all { addr ->
                    !addr.isLoopbackAddress &&
                            !addr.isAnyLocalAddress &&
                            !addr.isLinkLocalAddress &&
                            !addr.isMulticastAddress &&
                            !isPrivateIpv4(addr.hostAddress)
                }
            } catch (e: UnknownHostException) {
                false
            }
        }

        private fun isPrivateIpv4(address: String): Boolean {
            return when {
                address.startsWith("10.") -> true
                address.startsWith("172.") -> {
                    val second = address.substringAfter("172.").substringBefore(".").toIntOrNull()
                    second in 16..31
                }
                address.startsWith("192.168.") -> true
                else -> false
            }
        }
    }
}
