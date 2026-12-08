package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.network.NdjsonReader
import com.ultron.assistant.core.network.UltronJson
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Singleton

/** A non-2xx answer from a cloud API, kept with its status so fallback can decide. */
class CloudHttpException(
    val provider: String,
    val status: Int,
    message: String
) : Exception(message) {

    fun toUltron(): UltronError = when (status) {
        401, 403 -> UltronError.Authorisation(
            "$provider rejected the API key (HTTP $status): $message. Check the key in Settings."
        )
        402 -> UltronError.Authorisation(
            "$provider usage credits or paid tier required (HTTP 402): $message"
        )
        400, 422 -> UltronError.Validation("$provider rejected the request (HTTP $status): $message")
        404 -> UltronError.Validation("$provider could not find that model: $message")
        410 -> UltronError.Validation("$provider model was retired (HTTP 410): $message")
        413 -> UltronError.Validation("$provider rejected the prompt because it is too large (HTTP 413): $message")
        408, 425, 429, 500, 502, 503, 504, in 520..529 ->
            UltronError.TransientProvider("$provider: $message", status)
        else -> UltronError.ProviderContract("$provider answered HTTP $status: $message")
    }
}

/** Shared transport for the cloud providers. */
@Singleton
class CloudHttp @Inject constructor(
    private val client: HttpClient
) {

    suspend fun getJson(provider: String, url: String, headers: Map<String, String>): JsonObject {
        val response = client.get(url) { headers.forEach { (k, v) -> header(k, v) } }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw CloudHttpException(provider, response.status.value, CloudParsers.apiError(text))
        }
        return UltronJson.parseToJsonElement(text) as? JsonObject
            ?: throw UltronError.ProviderContract("$provider answered with something that is not a JSON object")
    }

    /**
     * Lightweight POST status probe used to verify Bearer credentials on providers
     * whose `/models` listing is public (such as NVIDIA NIM). Rejects 401/402/403 explicitly.
     */
    suspend fun verifyPostAuth(provider: String, url: String, headers: Map<String, String>, body: String) {
        val response = client.post(url) {
            headers.forEach { (k, v) -> header(k, v) }
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        if (response.status.value in listOf(401, 402, 403)) {
            val text = runCatching { response.bodyAsText() }.getOrDefault("")
            throw CloudHttpException(provider, response.status.value, CloudParsers.apiError(text))
        }
    }

    /**
     * POSTs [body] and emits the payload of every SSE `data:` line. Cancelling
     * the collector cancels the call, which is what makes Stop immediate.
     */
    fun streamData(
        provider: String,
        url: String,
        headers: Map<String, String>,
        body: String
    ): Flow<String> = flow {
        client.preparePost(url) {
            headers.forEach { (k, v) -> header(k, v) }
            header("Accept-Encoding", "identity")
            header("Cache-Control", "no-cache")
            contentType(ContentType.Application.Json)
            setBody(body)
        }.execute { response ->
            if (response.status.value !in 200..299) {
                val text = runCatching { response.bodyAsText() }.getOrDefault("")
                throw CloudHttpException(provider, response.status.value, CloudParsers.apiError(text))
            }
            val channel = response.body<ByteReadChannel>()
            NdjsonReader.forEachLine(channel) { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith(":")) return@forEachLine true
                if (trimmed.startsWith("data:")) {
                    emit(trimmed.removePrefix("data:").trim())
                } else if (trimmed.startsWith("{")) {
                    // Some gateways return JSON errors over 200 OK instead of SSE frames.
                    val err = CloudParsers.extractEmbeddedError(trimmed)
                    if (err != null) throw CloudHttpException(provider, 502, err)
                }
                true
            }
        }
    }
}

/**
 * Tries [candidates] in order. Moving on to the next candidate is allowed only
 * when the failure is one of [fallbackStatuses] AND nothing has been emitted
 * yet: switching model halfway through an answer would splice two voices.
 */
internal fun <T> streamWithFallback(
    provider: String,
    fallbackStatuses: Set<Int>,
    candidates: suspend () -> List<String>,
    open: (String) -> Flow<T>
): Flow<T> = flow {
    val models = candidates()
    if (models.isEmpty()) {
        throw UltronError.Validation("$provider has no usable chat model for this key.")
    }
    var last: CloudHttpException? = null
    for (model in models) {
        var emitted = false
        try {
            open(model).collect {
                emitted = true
                emit(it)
            }
            return@flow
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudHttpException) {
            if (emitted || e.status !in fallbackStatuses) throw e.toUltron()
            last = e
        }
    }
    throw (last ?: CloudHttpException(provider, 503, "no model answered")).toUltron()
}
