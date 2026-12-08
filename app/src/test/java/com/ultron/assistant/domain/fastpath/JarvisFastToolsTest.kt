package com.ultron.assistant.domain.fastpath

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.domain.repository.UserMemory
import com.ultron.assistant.domain.repository.UserMemoryRepository
import com.ultron.assistant.domain.tools.CalculatorEngine
import com.ultron.assistant.domain.tools.DeviceActionResult
import com.ultron.assistant.domain.tools.DeviceGateway
import com.ultron.assistant.domain.tools.DeviceStatusSnapshot
import com.ultron.assistant.domain.tools.InstalledAppInfo
import com.ultron.assistant.domain.tools.ToolRegistry
import com.ultron.assistant.domain.tools.builtins.AppsLaunchTool
import com.ultron.assistant.domain.tools.builtins.AppsListTool
import com.ultron.assistant.domain.tools.builtins.CalculatorTool
import com.ultron.assistant.domain.tools.builtins.ClipboardReadTool
import com.ultron.assistant.domain.tools.builtins.ClipboardWriteTool
import com.ultron.assistant.domain.tools.builtins.ClockAlarmTool
import com.ultron.assistant.domain.tools.builtins.ClockTimerTool
import com.ultron.assistant.domain.tools.builtins.DeviceFlashlightTool
import com.ultron.assistant.domain.tools.builtins.DeviceSettingsOpenTool
import com.ultron.assistant.domain.tools.builtins.DeviceStatusTool
import com.ultron.assistant.domain.tools.builtins.MemoryForgetTool
import com.ultron.assistant.domain.tools.builtins.MemorySaveTool
import com.ultron.assistant.domain.tools.builtins.MemorySearchTool
import com.ultron.assistant.domain.tools.builtins.UrlOpenTool
import com.ultron.assistant.domain.tools.builtins.WebSearchOpenTool
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisFastToolsTest {

    private class FakeDeviceGateway : DeviceGateway {
        val actions = mutableListOf<String>()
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
            InstalledAppInfo("YouTube", "com.google.android.youtube"),
            InstalledAppInfo("WhatsApp", "com.whatsapp")
        )
        override suspend fun launchApp(nameOrPackage: String): DeviceActionResult {
            actions += "launch:$nameOrPackage"
            return DeviceActionResult(true, "Opened $nameOrPackage.", nameOrPackage)
        }
        override suspend fun openUrl(rawUrl: String): DeviceActionResult {
            actions += "url:$rawUrl"
            return DeviceActionResult(true, "Opened $rawUrl", rawUrl)
        }
        override suspend fun openWebSearch(query: String): DeviceActionResult {
            actions += "search:$query"
            return DeviceActionResult(true, "Searched $query", query)
        }
        override suspend fun setTimer(seconds: Int, label: String): DeviceActionResult {
            actions += "timer:$seconds"
            return DeviceActionResult(true, "Set timer for ${seconds}s", "${seconds}s")
        }
        override suspend fun setAlarm(hour: Int, minute: Int, label: String): DeviceActionResult {
            actions += "alarm:$hour:$minute"
            return DeviceActionResult(true, "Set alarm for %02d:%02d".format(hour, minute))
        }
        override suspend fun readClipboard() = DeviceActionResult(true, "hello clip", "10")
        override suspend fun copyClipboard(text: String) = DeviceActionResult(true, "Copied")
        override suspend fun openSettings(section: String?): DeviceActionResult {
            actions += "settings:${section ?: "main"}"
            return DeviceActionResult(true, "Opened settings")
        }
        override suspend fun setFlashlight(enabled: Boolean): DeviceActionResult {
            actions += "torch:$enabled"
            return DeviceActionResult(true, if (enabled) "Flashlight on" else "Flashlight off")
        }
    }

    private class FakeMemoryRepo : UserMemoryRepository {
        val list = mutableListOf<UserMemory>()
        override fun observeAll(): Flow<List<UserMemory>> = flowOf(list.toList())
        override suspend fun listAll(limit: Int) = list.take(limit)
        override suspend fun search(query: String, scope: String, limit: Int) =
            list.filter { it.content.contains(query, ignoreCase = true) }.take(limit)
        override suspend fun topForContext(query: String?, scope: String, limit: Int) = list.take(limit)
        override suspend fun learnedRules(limit: Int) =
            list.filter { it.category == "learned_rule" }.take(limit)
        override suspend fun remember(
            content: String,
            category: String,
            key: String?,
            importance: Int,
            provenance: String,
            confidence: Int,
            scope: String
        ): UserMemory {
            val item = UserMemory("mem_${list.size + 1}", category, key ?: "k", content, importance, 1L, 1L, provenance, confidence, scope)
            list += item
            return item
        }
        override suspend fun getById(id: String): UserMemory? = list.firstOrNull { it.id == id }
        override suspend fun forgetById(id: String) = list.removeAll { it.id == id }
        override suspend fun forgetMatching(query: String) = list.count { it.content.contains(query, true) }.also {
            list.removeAll { it.content.contains(query, true) }
        }
    }

    @Test
    fun `calculator handles order of operations parentheses percentages and errors`() {
        assertEquals("44", CalculatorEngine.evaluate("4 + 5 * 8").getOrNull())
        assertEquals("72", CalculatorEngine.evaluate("(4 + 5) * 8").getOrNull())
        assertEquals("36", CalculatorEngine.evaluate("15% of 240").getOrNull())
        assertEquals("2.5", CalculatorEngine.evaluate("10 / 4").getOrNull())
        assertTrue(CalculatorEngine.evaluate("10 / 0").isFailure)
    }

    @Test
    fun `fast router executes instant device memory timer alarm and skips open AI questions`() = runTest {
        val device = FakeDeviceGateway()
        val mem = FakeMemoryRepo()
        val clock = FixedClock(1_765_000_000_000L)
        val router = JarvisFastCommandRouter(device, mem, clock)

        val help = router.tryHandle("/help")
        assertNotNull(help)
        assertTrue(help!!.responseText.contains("/timer"))

        val dev = router.tryHandle("what is my battery?")
        assertNotNull(dev)
        assertTrue(dev!!.responseText.contains("82%"))

        val launch = router.tryHandle("open YouTube")
        assertNotNull(launch)
        assertEquals("launch:YouTube", device.actions.last())

        val timer = router.tryHandle("set a timer for 5 minutes")
        assertNotNull(timer)
        assertEquals("timer:300", device.actions.last())

        val alarm = router.tryHandle("/alarm 7:30 pm")
        assertNotNull(alarm)
        assertEquals("alarm:19:30", device.actions.last())

        val torch = router.tryHandle("turn on flashlight")
        assertNotNull(torch)
        assertEquals("torch:true", device.actions.last())

        val rem = router.tryHandle("remember that my dog is named Nova")
        assertNotNull(rem)
        assertEquals(1, mem.list.size)

        val memList = router.tryHandle("/memory")
        assertNotNull(memList)
        assertTrue(memList!!.responseText.contains("Nova"))

        // Conversational AI questions must NOT be captured by local shortcuts
        assertNull(router.tryHandle("what happens if I open a savings account?"))
        assertNull(router.tryHandle("remember when laptops had removable batteries?"))
        assertNull(router.tryHandle("explain how HTTP/2 preconnect reduces latency"))
    }

    @Test
    fun `all new Jarvis device and memory tools register cleanly with valid manifests`() {
        val device = FakeDeviceGateway()
        val mem = FakeMemoryRepo()
        val clock = FixedClock(1_000L)
        val registry = ToolRegistry(
            setOf(
                DeviceStatusTool(device, clock),
                CalculatorTool(clock),
                AppsListTool(device, clock),
                AppsLaunchTool(device, clock),
                ClockTimerTool(device, clock),
                ClockAlarmTool(device, clock),
                ClipboardReadTool(device, clock),
                ClipboardWriteTool(device, clock),
                MemorySaveTool(mem, clock),
                MemorySearchTool(mem, clock),
                MemoryForgetTool(mem, clock),
                WebSearchOpenTool(device, clock),
                UrlOpenTool(device, clock),
                DeviceFlashlightTool(device, clock),
                DeviceSettingsOpenTool(device, clock)
            )
        )
        assertEquals(15, registry.manifests().size)
        assertTrue(registry.exists("device.status"))
        assertTrue(registry.exists("apps.launch"))
        assertTrue(registry.exists("clock.timer"))
        assertTrue(registry.exists("memory.save"))
        assertTrue(registry.exists("calc.eval"))
    }
}
