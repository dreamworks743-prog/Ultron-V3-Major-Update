package com.ultron.assistant.domain.health

import android.content.Context
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.network.ConnectivityMonitor
import com.ultron.assistant.core.settings.DarkModePreference
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.core.settings.UltronSettings
import com.ultron.assistant.domain.model.GenerationSettings
import com.ultron.assistant.domain.model.ModelCapabilities
import com.ultron.assistant.domain.model.ModelRef
import com.ultron.assistant.domain.repository.ModelRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerProbeTest {

    private fun settings(url: String): SettingsRepository =
        com.ultron.assistant.testing.FakeSettingsRepository(UltronSettings(ollamaBaseUrl = url))

    private fun models(
        health: UltronResult<String>,
        list: List<ModelRef> = emptyList()
    ) = object : ModelRepository {
        override fun observeAll(): Flow<List<ModelRef>> = flowOf(list)
        override suspend fun get(modelId: String): ModelRef? = null
        override suspend fun refresh() = UltronResult.Ok(list)
        override suspend fun verifyCapabilities(modelId: String) =
            UltronResult.Err(UltronError.Validation("no"))
        override suspend fun health() = health
        override suspend fun resolveModelId(conversationModelId: String?) = null
    }

    private fun connectivity(online: Boolean): ConnectivityMonitor {
        val monitor = mockk<ConnectivityMonitor>(relaxed = true)
        every { monitor.isOnline() } returns online
        return monitor
    }

    private val sampleModel = ModelRef(
        "llama3.2", "llama3.2", null, null, null, 0, null, ModelCapabilities.UNKNOWN
    )

    @Test
    fun `device offline is reported before any request`() = runTest {
        val probe = ServerProbe(
            models(UltronResult.Ok("0.5.0")),
            settings("http://192.168.1.10:11434"),
            connectivity(false)
        )
        assertEquals(ServerStatus.DeviceOffline, probe.probe())
    }

    @Test
    fun `loopback address is probed even with no network`() = runTest {
        val probe = ServerProbe(
            models(UltronResult.Ok("0.5.0"), listOf(sampleModel)),
            settings("http://127.0.0.1:11434"),
            connectivity(false)
        )
        assertTrue(probe.probe() is ServerStatus.Ready)
    }

    @Test
    fun `unreachable server names the url and hints local antigem check`() = runTest {
        val probe = ServerProbe(
            models(UltronResult.Err(UltronError.Unreachable("Connection refused"))),
            settings("http://192.168.1.10:11434"),
            connectivity(true)
        )
        val status = probe.probe() as ServerStatus.Unreachable
        assertEquals("http://192.168.1.10:11434", status.url)
        assertTrue(status.action!!.contains("192.168.1.10:11434"))
    }

    @Test
    fun `an http service that is not ollama is distinguished`() = runTest {
        val probe = ServerProbe(
            models(UltronResult.Err(UltronError.ProviderContract("HTTP 200: <html>"))),
            settings("http://192.168.1.1:80"),
            connectivity(true)
        )
        assertTrue(probe.probe() is ServerStatus.WrongService)
    }

    @Test
    fun `healthy server with no models states no local model is available`() = runTest {
        val probe = ServerProbe(
            models(UltronResult.Ok("0.5.0"), emptyList()),
            settings("http://host:11434"),
            connectivity(true)
        )
        val status = probe.probe() as ServerStatus.NoModels
        assertTrue(status.action!!.contains("no locally installed model"))
    }

    @Test
    fun `ready reports version and count and is usable`() = runTest {
        val probe = ServerProbe(
            models(UltronResult.Ok("0.5.0"), listOf(sampleModel, sampleModel.copy(id = "b"))),
            settings("http://host:11434"),
            connectivity(true)
        )
        val status = probe.probe() as ServerStatus.Ready
        assertEquals("0.5.0", status.version)
        assertEquals(2, status.modelCount)
        assertTrue(status.isUsable)
    }

    @Test
    fun `every non ready status offers an action`() {
        val statuses = listOf(
            ServerStatus.DeviceOffline,
            ServerStatus.Unreachable("u", "d"),
            ServerStatus.WrongService("u", "d"),
            ServerStatus.NoModels("0.5.0")
        )
        statuses.forEach { assertTrue(it.headline.isNotBlank() && it.action!!.isNotBlank()) }
        assertEquals(null, ServerStatus.Ready("0.5.0", 1).action)
    }
}
