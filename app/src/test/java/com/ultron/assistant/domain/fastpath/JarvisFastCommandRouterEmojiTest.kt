package com.ultron.assistant.domain.fastpath

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.core.common.UltronEmoji
import com.ultron.assistant.domain.repository.UserMemoryRepository
import com.ultron.assistant.domain.tools.DeviceGateway
import com.ultron.assistant.domain.tools.DeviceActionResult
import com.ultron.assistant.domain.tools.DeviceStatusSnapshot
import com.ultron.assistant.domain.tools.InstalledAppInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisFastCommandRouterEmojiTest {

    private class FakeDeviceGateway : DeviceGateway {
        override suspend fun status() = DeviceStatusSnapshot(
            deviceModel = "Pixel 9",
            androidVersion = "15",
            sdkInt = 35,
            batteryPercent = 82,
            charging = true,
            networkTransport = "Wi-Fi",
            appUsedRamMb = 96,
            appMaxRamMb = 512
        )
        override suspend fun listApps(limit: Int) = listOf(
            InstalledAppInfo("YouTube", "com.google.android.youtube")
        )
        override suspend fun launchApp(nameOrPackage: String) =
            DeviceActionResult(true, "Opened $nameOrPackage.", nameOrPackage)
        override suspend fun openUrl(rawUrl: String) =
            DeviceActionResult(true, "Opened $rawUrl", rawUrl)
        override suspend fun openWebSearch(query: String) =
            DeviceActionResult(true, "Searched $query", query)
        override suspend fun setTimer(seconds: Int, label: String) =
            DeviceActionResult(true, "Set timer for ${seconds}s", "${seconds}s")
        override suspend fun setAlarm(hour: Int, minute: Int, label: String) =
            DeviceActionResult(true, "Set alarm for %02d:%02d".format(hour, minute))
        override suspend fun readClipboard() =
            DeviceActionResult(true, "hello clip", "10")
        override suspend fun copyClipboard(text: String) =
            DeviceActionResult(true, "Copied")
        override suspend fun openSettings(section: String?) =
            DeviceActionResult(true, "Opened settings")
        override suspend fun setFlashlight(enabled: Boolean) =
            DeviceActionResult(true, if (enabled) "Flashlight on" else "Flashlight off")
    }

    private class FakeMemoryRepo : UserMemoryRepository {
        val list = mutableListOf<com.ultron.assistant.domain.repository.UserMemory>()
        override fun observeAll(): Flow<List<com.ultron.assistant.domain.repository.UserMemory>> =
            flowOf(list.toList())
        override suspend fun listAll(limit: Int) = list.take(limit)
        override suspend fun search(query: String, scope: String, limit: Int) =
            list.filter { it.content.contains(query, ignoreCase = true) }.take(limit)
        override suspend fun topForContext(query: String?, scope: String, limit: Int) =
            list.take(limit)
        override suspend fun learnedRules(limit: Int) =
            list.filter { it.category == "learned_rule" }.take(limit)
        override suspend fun remember(
            content: String, category: String, key: String?, importance: Int,
            provenance: String, confidence: Int, scope: String
        ): com.ultron.assistant.domain.repository.UserMemory {
            val item = com.ultron.assistant.domain.repository.UserMemory(
                "mem_${list.size + 1}", category, key ?: "k", content, importance, 1L, 1L,
                provenance, confidence, scope
            )
            list += item
            return item
        }
        override suspend fun getById(id: String): com.ultron.assistant.domain.repository.UserMemory? =
            list.firstOrNull { it.id == id }
        override suspend fun forgetById(id: String) = list.removeAll { it.id == id }
        override suspend fun forgetMatching(query: String) =
            list.count { it.content.contains(query, true) }.also {
                list.removeAll { it.content.contains(query, true) }
            }
    }

    @Test
    fun `time reply includes clock emoji`() = runTest {
        val device = FakeDeviceGateway()
        val mem = FakeMemoryRepo()
        val clock = FixedClock(1_765_000_000_000L)
        val router = JarvisFastCommandRouter(device, mem, clock)

        val result = router.tryHandle("/time")
        assertNotNull(result)
        assertTrue(result!!.responseText.contains(UltronEmoji.CLOCK))
    }

    @Test
    fun `device status includes device and battery emojis`() = runTest {
        val device = FakeDeviceGateway()
        val mem = FakeMemoryRepo()
        val clock = FixedClock(1_000L)
        val router = JarvisFastCommandRouter(device, mem, clock)

        val result = router.tryHandle("what is my battery?")
        assertNotNull(result)
        assertTrue(result!!.responseText.contains(UltronEmoji.DEVICE))
        assertTrue(result!!.responseText.contains(UltronEmoji.BATTERY))
    }

    @Test
    fun `flashlight on includes flashlight emoji`() = runTest {
        val device = FakeDeviceGateway()
        val mem = FakeMemoryRepo()
        val clock = FixedClock(1_000L)
        val router = JarvisFastCommandRouter(device, mem, clock)

        val result = router.tryHandle("turn on flashlight")
        assertNotNull(result)
        assertTrue(result!!.responseText.contains(UltronEmoji.FLASHLIGHT))
    }

    @Test
    fun `memory saved includes memory emoji`() = runTest {
        val device = FakeDeviceGateway()
        val mem = FakeMemoryRepo()
        val clock = FixedClock(1_000L)
        val router = JarvisFastCommandRouter(device, mem, clock)

        val result = router.tryHandle("remember that my dog is named Nova")
        assertNotNull(result)
        assertTrue(result!!.responseText.contains(UltronEmoji.MEMORY))
    }

    @Test
    fun `unknown command includes warning emoji`() = runTest {
        val device = FakeDeviceGateway()
        val mem = FakeMemoryRepo()
        val clock = FixedClock(1_000L)
        val router = JarvisFastCommandRouter(device, mem, clock)

        val result = router.tryHandle("/xyz")
        assertNotNull(result)
        assertTrue(result!!.responseText.contains(UltronEmoji.WARNING))
    }

    @Test
    fun `help text includes multiple emojis`() = runTest {
        val device = FakeDeviceGateway()
        val mem = FakeMemoryRepo()
        val clock = FixedClock(1_000L)
        val router = JarvisFastCommandRouter(device, mem, clock)

        val result = router.tryHandle("/help")
        assertNotNull(result)
        assertTrue(result!!.responseText.contains(UltronEmoji.ULTRON))
        assertTrue(result!!.responseText.contains(UltronEmoji.CLOCK))
        assertTrue(result!!.responseText.contains(UltronEmoji.DEVICE))
        assertTrue(result!!.responseText.contains(UltronEmoji.APPS))
    }
}
