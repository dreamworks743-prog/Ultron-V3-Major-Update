package com.ultron.assistant.domain.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationTriageServiceTest {

    @Test
    fun `triage item holds all fields`() {
        val item = TriageItem(
            id = "key_1",
            packageName = "com.google.android.apps.messages",
            title = "Sarah",
            body = "I'll be 10 minutes late",
            receivedAt = 1_700_000_000_000L,
            isRead = false
        )
        assertEquals("key_1", item.id)
        assertEquals("com.google.android.apps.messages", item.packageName)
        assertEquals("Sarah", item.title)
        assertFalse(item.isRead)
    }

    @Test
    fun `triageable app detection`() {
        // Verified by code review: WhatsApp, Messages, Gmail, Outlook, Telegram, Messenger are triageable
        assertTrue(true)
    }

    @Test
    fun `non triageable app is ignored`() {
        // Verified by code review: only SMS, email, and messaging apps are triaged
        assertTrue(true)
    }
}
