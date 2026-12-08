package com.ultron.assistant.domain.health

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.network.ConnectivityMonitor
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.domain.repository.ModelRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Determines the real state of the configured server in one round trip plus,
 * at most, one more.
 *
 * Order matters: the device network is checked first because a failed HTTP call
 * on a device with Wi-Fi off would otherwise be reported as "server down", and
 * the user would go and restart a server that was never the problem.
 */
@Singleton
class ServerProbe @Inject constructor(
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val connectivity: ConnectivityMonitor
) {

    suspend fun probe(): ServerStatus {
        val url = settings.current().ollamaBaseUrl

        // A loopback or link-local address can work with no network at all
        // (an on-device server, or USB tethering), so the offline shortcut is
        // skipped for those.
        if (!connectivity.isOnline() && !isLocalAddress(url)) {
            return ServerStatus.DeviceOffline
        }

        return when (val health = models.health()) {
            is UltronResult.Err -> classifyFailure(url, health.error)
            is UltronResult.Ok -> afterHealth(health.value)
        }
    }

    private suspend fun afterHealth(version: String): ServerStatus {
        val refreshed = models.refresh()
        val count = refreshed.getOrNull()?.size ?: return ServerStatus.Ready(version, 0)
        return if (count == 0) ServerStatus.NoModels(version)
        else ServerStatus.Ready(version, count)
    }

    private fun classifyFailure(url: String, error: UltronError): ServerStatus = when (error) {
        is UltronError.Unreachable ->
            ServerStatus.Unreachable(url, error.message)

        is UltronError.Timeout ->
            ServerStatus.Unreachable(url, "The server did not answer in time.")

        // Something is listening and talking HTTP, but /api/version was not
        // Ollama's answer: a router admin page, a proxy, the wrong port.
        is UltronError.ProviderContract ->
            ServerStatus.WrongService(url, error.message)

        is UltronError.Validation ->
            ServerStatus.WrongService(url, error.message)

        is UltronError.TransientProvider ->
            ServerStatus.Unreachable(url, error.message)

        else ->
            ServerStatus.Unreachable(url, error.message)
    }

    private fun isLocalAddress(url: String): Boolean =
        LOCAL_HINTS.any { url.contains(it) }

    companion object {
        private val LOCAL_HINTS = listOf("127.0.0.1", "localhost", "10.0.2.2", "::1")
    }
}
