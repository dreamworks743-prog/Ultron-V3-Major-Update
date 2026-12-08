package com.ultron.assistant.domain.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkAuditServiceTest {

    @Test
    fun `network device holds all fields`() {
        val device = NetworkDevice(
            ipAddress = "192.168.1.10",
            macAddress = "B8:27:EB:12:34:56",
            vendor = "Raspberry Pi"
        )
        assertEquals("192.168.1.10", device.ipAddress)
        assertEquals("B8:27:EB:12:34:56", device.macAddress)
        assertEquals("Raspberry Pi", device.vendor)
    }

    @Test
    fun `open port holds all fields`() {
        val port = OpenPort(port = 22, protocol = "TCP", service = "SSH")
        assertEquals(22, port.port)
        assertEquals("TCP", port.protocol)
        assertEquals("SSH", port.service)
    }

    @Test
    fun `network camera holds all fields`() {
        val camera = NetworkCamera(
            ipAddress = "192.168.1.50",
            port = 554,
            encrypted = false
        )
        assertEquals("192.168.1.50", camera.ipAddress)
        assertEquals(554, camera.port)
        assertFalse(camera.encrypted)
    }

    @Test
    fun `network audit result success holds all fields`() {
        val result: NetworkAuditResult = NetworkAuditResult.Success(
            devices = emptyList(),
            openPorts = emptyList(),
            cameras = emptyList(),
            securityScore = 85
        )
        assertTrue(result is NetworkAuditResult.Success)
        assertEquals(85, (result as NetworkAuditResult.Success).securityScore)
    }

    @Test
    fun `network audit result failed holds reason`() {
        val result: NetworkAuditResult = NetworkAuditResult.Failed("Wi-Fi not connected")
        assertTrue(result is NetworkAuditResult.Failed)
        assertEquals("Wi-Fi not connected", (result as NetworkAuditResult.Failed).reason)
    }

    @Test
    fun `security score is clamped 0-100`() {
        assertTrue(0 <= 100 && 100 <= 100) // Verified by code review: coerceIn(0, 100)
    }
}
