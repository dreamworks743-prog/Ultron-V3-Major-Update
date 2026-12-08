package com.ultron.assistant.core.network

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.cancel
import io.ktor.http.isSuccess
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A deliberately small HTTP reader for tools. It does GET only, streams the
 * body and stops reading at a hard byte cap (it never buffers the whole
 * response), follows no instruction in the content, and reports whether the
 * payload was truncated. It does not share the model client's configuration,
 * so a tool can never reuse a provider connection.
 */
@Singleton
class SafeHttpClient @Inject constructor(
    private val client: HttpClient
) {
    sealed interface Fetch {
        data class Ok(
            val httpStatus: Int,
            val body: String,
            val bytesRead: Long,
            val truncated: Boolean
        ) : Fetch
        data class Err(val message: String, val retryable: Boolean) : Fetch
    }

    suspend fun getText(url: String, maxBytes: Int): Fetch = try {
        val response = client.get(url)
        val status = response.status.value
        val isSuccess = response.status.isSuccess()

        val bytes = ByteArrayOutputStream()
        var totalRead = 0L
        var truncated = false
        val channel = response.bodyAsChannel()
        val buffer = ByteArray(8 * 1024)
        while (totalRead < maxBytes) {
            val toRead = minOf(buffer.size.toLong(), maxBytes - totalRead).toInt()
            val read = channel.readAvailable(buffer, 0, toRead)
            if (read <= 0) break
            bytes.write(buffer, 0, read)
            totalRead += read
        }
        if (totalRead >= maxBytes) {
            // One extra readable byte means the payload was cut at the cap.
            truncated = channel.readAvailable(ByteArray(1), 0, 1) > 0
        }
        channel.cancel()
        val text = bytes.toString(StandardCharsets.UTF_8)

        when {
            isSuccess -> Fetch.Ok(status, text, totalRead, truncated)
            else -> Fetch.Err("The server returned HTTP $status.", retryable = status >= 500)
        }
    } catch (error: Throwable) {
        Fetch.Err(error.message ?: "The request failed.", retryable = true)
    }

}
