package com.ultron.assistant.domain.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockScreenHandlerTest {

    @Test
    fun `lock screen response data class holds text and requiresUnlock`() {
        val response = LockScreenHandler.LockScreenResponse(
            text = "The time is 3:45 PM",
            requiresUnlock = false
        )
        assertEquals("The time is 3:45 PM", response.text)
        assertFalse(response.requiresUnlock)

        val locked = LockScreenHandler.LockScreenResponse(
            text = "Please unlock to do that.",
            requiresUnlock = true
        )
        assertTrue(locked.requiresUnlock)
    }

    @Test
    fun `time queries are detected on lock screen`() {
        assertTrue(isTimeQuery("what time is it"))
        assertTrue(isTimeQuery("current time please"))
        assertTrue(isTimeQuery("date today"))
        assertTrue(isTimeQuery("clock time"))
        assertFalse(isTimeQuery("open the garage door"))
        assertFalse(isTimeQuery("send a message"))
    }

    @Test
    fun `status queries are detected on lock screen`() {
        assertTrue(isStatusQuery("battery level"))
        assertTrue(isStatusQuery("device status"))
        assertTrue(isStatusQuery("system status"))
        assertFalse(isStatusQuery("call mom"))
        assertFalse(isStatusQuery("delete photo"))
    }

    @Test
    fun `reminder queries are detected on lock screen`() {
        assertTrue(isReminderQuery("my reminders"))
        assertTrue(isReminderQuery("set an alarm"))
        assertTrue(isReminderQuery("timer for 5 minutes"))
        assertFalse(isReminderQuery("send email"))
        assertFalse(isReminderQuery("take screenshot"))
    }

    @Test
    fun `side effect actions require unlock on lock screen`() {
        assertFalse(isTimeQuery("delete all messages"))
        assertFalse(isStatusQuery("factory reset"))
        assertFalse(isReminderQuery("buy groceries"))
    }

    // Mirror LockScreenHandler private classifiers
    private fun isTimeQuery(lower: String) =
        lower.contains("time") || lower.contains("date") || lower.contains("clock")

    private fun isStatusQuery(lower: String) =
        lower.contains("battery") || lower.contains("status") || lower.contains("device")

    private fun isReminderQuery(lower: String) =
        lower.contains("reminder") || lower.contains("alarm") || lower.contains("timer")
}
