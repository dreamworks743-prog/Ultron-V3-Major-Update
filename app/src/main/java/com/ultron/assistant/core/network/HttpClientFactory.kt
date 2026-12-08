package com.ultron.assistant.core.network

import com.ultron.assistant.BuildConfig
import com.ultron.assistant.core.common.UltronLog
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.serialization.kotlinx.json.json
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import java.util.concurrent.TimeUnit

/**
 * Builds the single HttpClient.
 *
 * Timeout policy, as described in the engineering manual:
 *  - connect: 4 s, a local or cloud host answers quickly or is unreachable,
 *  - socket (idle between chunks): 45 s, resets on every received byte,
 *  - request: infinite, because a long generation is not a stalled request.
 *    Time-to-first-token and total wall clock are enforced by the run executor with
 *    coroutine timeouts, where they can produce a typed error with a phase.
 */
object HttpClientFactory {

    const val CONNECT_TIMEOUT_MS = 4_000L
    const val IDLE_TIMEOUT_MS = 45_000L

    fun create(): HttpClient = HttpClient(OkHttp) {
        expectSuccess = false

        engine {
            config {
                retryOnConnectionFailure(true)
                connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                readTimeout(IDLE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                writeTimeout(IDLE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
                dispatcher(
                    Dispatcher().apply {
                        maxRequests = 32
                        maxRequestsPerHost = 12
                    }
                )
            }
        }

        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT_MS
            socketTimeoutMillis = IDLE_TIMEOUT_MS
            requestTimeoutMillis = HttpTimeout.INFINITE_TIMEOUT_MS
        }

        install(ContentNegotiation) {
            json(UltronJson)
        }

        if (BuildConfig.VERBOSE_HTTP_LOGGING) {
            install(Logging) {
                level = LogLevel.INFO // headers and status only, never bodies
                logger = object : Logger {
                    override fun log(message: String) {
                        UltronLog.d("Http") { message }
                    }
                }
            }
        }
    }
}
