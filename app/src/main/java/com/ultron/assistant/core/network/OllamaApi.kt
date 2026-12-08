package com.ultron.assistant.core.network

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.network.dto.ChatRequestDto
import com.ultron.assistant.core.network.dto.EmbedRequestDto
import com.ultron.assistant.core.network.dto.EmbedResponseDto
import com.ultron.assistant.core.network.dto.OllamaErrorDto
import com.ultron.assistant.core.network.dto.PsResponse
import com.ultron.assistant.core.network.dto.PullRequestDto
import com.ultron.assistant.core.network.dto.ShowRequest
import com.ultron.assistant.core.network.dto.ShowResponse
import com.ultron.assistant.core.network.dto.TagsResponse
import com.ultron.assistant.core.network.dto.VersionResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.utils.io.ByteReadChannel
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin transport over the Ollama HTTP API. It knows URLs and status codes and
 * nothing else: no domain types, no retries, no policy. Policy lives in the
 * adapter above it.
 *
 * The base URL is read through [baseUrlProvider] on every call rather than
 * captured once, so changing the server address in Settings takes effect
 * immediately without rebuilding the client.
 */
@Singleton
class OllamaApi @Inject constructor(
    private val client: HttpClient,
    private val baseUrlProvider: BaseUrlProvider
) {

    fun interface BaseUrlProvider {
        suspend fun baseUrl(): String
    }

    private suspend fun url(path: String): String =
        baseUrlProvider.baseUrl().trimEnd('/') + path

    suspend fun version(): VersionResponse =
        client.get(url("/api/version")).requireOk().body()

    suspend fun tags(): TagsResponse =
        client.get(url("/api/tags")).requireOk().body()

    suspend fun ps(): PsResponse =
        client.get(url("/api/ps")).requireOk().body()

    suspend fun show(model: String): ShowResponse =
        client.post(url("/api/show")) {
            contentType(ContentType.Application.Json)
            setBody(ShowRequest(model = model, verbose = false))
        }.requireOk().body()

    suspend fun embed(request: EmbedRequestDto): EmbedResponseDto =
        client.post(url("/api/embed")) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }.requireOk().body()

    /**
     * Streams /api/chat. The response body is consumed inside [block]; when
     * [block] returns, the connection is released. Cancelling the calling
     * coroutine cancels the HTTP call, which is what makes Stop instant.
     */
    suspend fun <T> chatStream(
        request: ChatRequestDto,
        block: suspend (ByteReadChannel) -> T
    ): T = client.preparePost(url("/api/chat")) {
        header("Accept-Encoding", "identity")
        header("Cache-Control", "no-cache")
        contentType(ContentType.Application.Json)
        setBody(request.copy(stream = true))
    }.execute { response ->
        response.requireOk()
        block(response.body())
    }

    /**
     * Streams POST /api/pull as NDJSON. Works for both zero-GB `:cloud` models
     * (downloads the manifest only) and local models. Cancelling the calling
     * coroutine aborts the HTTP pull immediately.
     */
    suspend fun <T> pullStream(
        model: String,
        block: suspend (ByteReadChannel) -> T
    ): T = client.preparePost(url("/api/pull")) {
        header("Accept-Encoding", "identity")
        header("Cache-Control", "no-cache")
        contentType(ContentType.Application.Json)
        setBody(PullRequestDto(model = model, stream = true))
    }.execute { response ->
        response.requireOk()
        block(response.body())
    }

    /**
     * Preloads [model] into memory using the documented empty-messages request on
     * POST /api/chat (never triggers weight downloads).
     */
    suspend fun warmModel(model: String, keepAlive: String) {
        client.post(url("/api/chat")) {
            contentType(ContentType.Application.Json)
            setBody(
                ChatRequestDto(
                    model = model,
                    messages = emptyList(),
                    stream = false,
                    keepAlive = keepAlive
                )
            )
        }.requireOk()
    }

    /**
     * Maps HTTP status to the error taxonomy. 404 on /api/chat means the model
     * is not pulled, which is a user-fixable condition and must not look like a
     * generic failure.
     */
    private suspend fun HttpResponse.requireOk(): HttpResponse {
        if (status.isSuccess()) return this
        val raw = runCatching { bodyAsText() }.getOrDefault("")
        val parsed = runCatching { UltronJson.decodeFromString<OllamaErrorDto>(raw) }
            .getOrNull()?.error
        val detail = parsed ?: raw.take(300).ifBlank { status.description }

        throw when (status) {
            HttpStatusCode.Unauthorized ->
                UltronError.Validation(
                    "Ollama Cloud sign-in required. Run 'ollama signin' once in AntiGem Terminal."
                )
            HttpStatusCode.NotFound ->
                UltronError.Validation("Not found: $detail")
            HttpStatusCode.BadRequest ->
                UltronError.Validation("Server rejected the request: $detail")
            HttpStatusCode.RequestTimeout,
            HttpStatusCode.TooManyRequests,
            HttpStatusCode.InternalServerError,
            HttpStatusCode.BadGateway,
            HttpStatusCode.ServiceUnavailable,
            HttpStatusCode.GatewayTimeout ->
                UltronError.TransientProvider(detail, status.value)
            else ->
                UltronError.ProviderContract("HTTP ${status.value}: $detail")
        }
    }

    private fun HttpStatusCode.isSuccess(): Boolean = value in 200..299
}
