package com.ultron.assistant.domain.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemDiagnosticsServiceTest {

    @Test
    fun `ram info holds all fields`() {
        val ram = RamInfo(totalMb = 8192, availableMb = 3072, freeMb = 3072, lowMemory = false)
        assertEquals(8192, ram.totalMb)
        assertEquals(3072, ram.availableMb)
        assertFalse(ram.lowMemory)
    }

    @Test
    fun `storage info holds all fields`() {
        val storage = StorageInfo(totalGb = 128, availableGb = 45, usedGb = 83)
        assertEquals(128, storage.totalGb)
        assertEquals(45, storage.availableGb)
        assertEquals(83, storage.usedGb)
    }

    @Test
    fun `battery info holds all fields`() {
        val battery = BatteryInfo(levelPercent = 74, isCharging = true, temperatureCelsius = 31.4f, voltageMillivolts = 4350)
        assertEquals(74, battery.levelPercent)
        assertTrue(battery.isCharging)
        assertEquals(31.4f, battery.temperatureCelsius, 0.001f)
        assertEquals(4350, battery.voltageMillivolts)
    }

    @Test
    fun `thermal info holds all fields`() {
        val thermal = ThermalInfo(batteryCelsius = 31.4f, throttling = false)
        assertEquals(31.4f, thermal.batteryCelsius, 0.001f)
        assertFalse(thermal.throttling)
    }

    @Test
    fun `device info holds all fields`() {
        val device = DeviceInfo(
            manufacturer = "Google",
            model = "Pixel 7",
            androidVersion = "14",
            sdkInt = 34,
            hardware = "google",
            board = "bluejay"
        )
        assertEquals("Google", device.manufacturer)
        assertEquals("Pixel 7", device.model)
        assertEquals("14", device.androidVersion)
        assertEquals(34, device.sdkInt)
    }

    @Test
    fun `system diagnostics holds all sections`() {
        val diagnostics = SystemDiagnostics(
            memory = RamInfo(8192, 3072, 3072, false),
            storage = StorageInfo(128, 45, 83),
            battery = BatteryInfo(74, false, 31.4f, 4350),
            thermals = ThermalInfo(31.4f, false),
            device = DeviceInfo("Google", "Pixel 7", "14", 34, "google", "bluejay")
        )
        assertNotNull(diagnostics.memory)
        assertNotNull(diagnostics.storage)
        assertNotNull(diagnostics.battery)
        assertNotNull(diagnostics.thermals)
        assertNotNull(diagnostics.device)
    }
}
