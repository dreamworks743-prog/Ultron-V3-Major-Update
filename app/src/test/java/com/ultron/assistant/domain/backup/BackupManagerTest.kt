package com.ultron.assistant.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {

    @Test
    fun `backup info holds file name size and created at`() {
        val info = BackupInfo(
            fileName = "ultron_backup_123.ultron",
            sizeBytes = 10_240,
            createdAt = 1_700_000_000_000L
        )
        assertEquals("ultron_backup_123.ultron", info.fileName)
        assertEquals(10_240, info.sizeBytes)
        assertEquals(1_700_000_000_000L, info.createdAt)
    }

    @Test
    fun `restore result success holds items restored`() {
        val result: RestoreResult = RestoreResult.Success(42)
        assertTrue(result is RestoreResult.Success)
        assertEquals(42, (result as RestoreResult.Success).itemsRestored)
    }

    @Test
    fun `restore result failed holds reason`() {
        val result: RestoreResult = RestoreResult.Failed("bad passphrase")
        assertTrue(result is RestoreResult.Failed)
        assertEquals("bad passphrase", (result as RestoreResult.Failed).reason)
    }

    @Test
    fun `conversation snapshot holds all fields`() {
        val conv = ConversationSnapshot(
            id = "conv_1",
            title = "My chat",
            createdAt = 1_700_000_000_000L,
            pinned = true,
            messageCount = 7
        )
        assertEquals("conv_1", conv.id)
        assertEquals("My chat", conv.title)
        assertTrue(conv.pinned)
        assertEquals(7, conv.messageCount)
    }

    @Test
    fun `memory snapshot holds all fields`() {
        val mem = MemorySnapshot(
            id = "mem_1",
            content = "user likes dark mode",
            category = "preference",
            importance = 4
        )
        assertEquals("mem_1", mem.id)
        assertEquals("user likes dark mode", mem.content)
        assertEquals("preference", mem.category)
        assertEquals(4, mem.importance)
    }

    @Test
    fun `backup payload holds version and timestamp`() {
        val payload = BackupPayload(
            conversations = emptyList(),
            memories = emptyList(),
            settings = mapOf("theme" to "dark"),
            exportedAt = 1_700_000_000_000L,
            version = 1
        )
        assertEquals(1, payload.version)
        assertEquals(1_700_000_000_000L, payload.exportedAt)
        assertEquals("dark", payload.settings["theme"])
    }
}
