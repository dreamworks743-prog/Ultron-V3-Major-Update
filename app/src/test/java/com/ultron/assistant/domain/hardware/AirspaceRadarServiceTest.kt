package com.ultron.assistant.domain.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirspaceRadarServiceTest {

    @Test
    fun `aircraft data class holds all fields`() {
        val aircraft = Aircraft(
            callsign = "EK203",
            country = "UAE",
            altitudeFeet = 36000,
            velocityKnots = 520,
            headingDegrees = 90,
            distanceNm = 15.5
        )
        assertEquals("EK203", aircraft.callsign)
        assertEquals("UAE", aircraft.country)
        assertEquals(36000, aircraft.altitudeFeet)
        assertEquals(520, aircraft.velocityKnots)
        assertEquals(90, aircraft.headingDegrees)
        assertEquals(15.5, aircraft.distanceNm, 0.001)
    }

    @Test
    fun `radar result success holds aircraft and source`() {
        val aircraft = Aircraft("BAW117", "UK", 32000, 480, 180, 20.0)
        val result: RadarResult = RadarResult.Success(listOf(aircraft), "OpenSky Network")
        assertTrue(result is RadarResult.Success)
        val success = result as RadarResult.Success
        assertEquals(1, success.aircraft.size)
        assertEquals("OpenSky Network", success.source)
    }

    @Test
    fun `radar result failed holds reason`() {
        val result: RadarResult = RadarResult.Failed("API unreachable")
        assertTrue(result is RadarResult.Failed)
        assertEquals("API unreachable", (result as RadarResult.Failed).reason)
    }

    @Test
    fun `iss result success holds all fields`() {
        val result: IssResult = IssResult.Success(408.0, true, 90)
        assertTrue(result is IssResult.Success)
        val success = result as IssResult.Success
        assertEquals(408.0, success.distanceKm, 0.001)
        assertTrue(success.visible)
        assertEquals(90, success.nextPassMinutes)
    }

    @Test
    fun `iss result failed holds reason`() {
        val result: IssResult = IssResult.Failed("Calculation failed")
        assertTrue(result is IssResult.Failed)
        assertEquals("Calculation failed", (result as IssResult.Failed).reason)
    }
}
