package com.ultron.assistant.domain.hardware

import com.ultron.assistant.domain.accessibility.MacroEvent
import com.ultron.assistant.domain.accessibility.MacroEventType
import com.ultron.assistant.domain.accessibility.MacroExecutionResult
import com.ultron.assistant.domain.accessibility.MacroSkill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AirGestureServiceTest {

    @Test
    fun `air gesture enum has all expected values`() {
        val gestures = listOf(
            AirGesture.SWIPE_LEFT,
            AirGesture.SWIPE_RIGHT,
            AirGesture.PALM_HOVER,
            AirGesture.DOUBLE_WAVE
        )
        assertEquals(4, gestures.size)
        assertEquals(4, gestures.toSet().size)
    }

    @Test
    fun `macro event data class holds all fields`() {
        val event = MacroEvent(
            type = MacroEventType.CLICK,
            label = "Send button",
            x = 150f,
            y = 300f,
            text = null,
            delayMillis = 100,
            packageName = "com.example.app",
            viewId = "send_btn",
            timestamp = 1_700_000_000_000L
        )
        assertEquals(MacroEventType.CLICK, event.type)
        assertEquals("Send button", event.label)
        assertEquals(150f, event.x, 0.001f)
        assertEquals(300f, event.y, 0.001f)
        assertEquals(100, event.delayMillis)
        assertEquals("com.example.app", event.packageName)
        assertEquals("send_btn", event.viewId)
        assertEquals(1_700_000_000_000L, event.timestamp)
    }

    @Test
    fun `macro skill holds all fields`() {
        val events = listOf(
            MacroEvent(MacroEventType.CLICK, "Btn", 100f, 200f, null, 50, "pkg", "id", 1L)
        )
        val skill = MacroSkill(
            id = "macro_1",
            name = "Coffee order",
            description = "Order coffee via app",
            events = events,
            createdAt = 1_700_000_000_000L,
            versionCode = 1
        )
        assertEquals("macro_1", skill.id)
        assertEquals("Coffee order", skill.name)
        assertEquals(1, skill.events.size)
        assertEquals(1_700_000_000_000L, skill.createdAt)
    }

    @Test
    fun `macro execution result holds all fields`() {
        val result = MacroExecutionResult(
            skillId = "macro_1",
            skillName = "Coffee order",
            succeeded = 4,
            failed = 0,
            totalEvents = 4
        )
        assertEquals(4, result.succeeded)
        assertEquals(0, result.failed)
        assertEquals(4, result.totalEvents)
    }
}
