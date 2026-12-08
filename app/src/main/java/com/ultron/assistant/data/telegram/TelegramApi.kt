package com.ultron.assistant.data.telegram

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

data class TelegramUpdate(
    val updateId: Long,
    val chatId: String,
    val text: String
)

/**
 * Small Telegram Bot API client: validation, long polling and chunked replies.
 * No third-party SDK, so it behaves exactly like the PocketStrike relay.
 */
@Singleton
class TelegramApi @Inject constructor(
    private val client: HttpClient
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun getMe(token: String): Result<String> = runCatching {
        val text = client.get("https://api.telegram.org/bot$token/getMe").bodyAsText()
        val root = json.parseToJsonElement(text).jsonObject
        if ((root["ok"] as? JsonPrimitive)?.contentOrNull != "true") {
            error((root["description"] as? JsonPrimitive)?.contentOrNull ?: "getMe failed")
        }
        val username = root["result"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull
        username ?: "bot"
    }

    /** Skips messages queued before the service started. */
    suspend fun skipStale(token: String): Long? = runCatching {
        val text = client.get("https://api.telegram.org/bot$token/getUpdates") {
            parameter("offset", -1)
            parameter("timeout", 0)
        }.bodyAsText()
        val root = json.parseToJsonElement(text).jsonObject
        val result = root["result"]?.jsonArray ?: return@runCatching null
        (result.firstOrNull()?.jsonObject?.get("update_id") as? JsonPrimitive)
            ?.contentOrNull?.toLongOrNull()
    }.getOrNull()

    suspend fun getUpdates(token: String, offset: Long?, timeoutSeconds: Int = 25): List<TelegramUpdate> {
        val text = client.get("https://api.telegram.org/bot$token/getUpdates") {
            if (offset != null) parameter("offset", offset)
            parameter("timeout", timeoutSeconds)
        }.bodyAsText()
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val result = root["result"] as? JsonArray ?: return emptyList()
        return result.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val updateId = (obj["update_id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
            val message = obj["message"] as? JsonObject ?: return@mapNotNull null
            val chatId = (message["chat"] as? JsonObject)
                ?.get("id")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val body = (message["text"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            TelegramUpdate(updateId, chatId, body)
        }
    }

    suspend fun sendMessage(token: String, chatId: String, text: String): Result<Unit> = runCatching {
        text.chunked(MAX_MESSAGE).forEach { chunk ->
            val response = client.post("https://api.telegram.org/bot$token/sendMessage") {
                contentType(ContentType.Application.Json)
                setBody(
                    """{"chat_id":"$chatId","text":${JsonPrimitive(chunk)}}"""
                )
            }.bodyAsText()
            val root = runCatching { json.parseToJsonElement(response).jsonObject }.getOrNull()
            if (root != null && (root["ok"] as? JsonPrimitive)?.contentOrNull != "true") {
                error((root["description"] as? JsonPrimitive)?.contentOrNull ?: "sendMessage failed")
            }
        }
    }

    companion object {
        private const val MAX_MESSAGE = 4_000
    }
}
