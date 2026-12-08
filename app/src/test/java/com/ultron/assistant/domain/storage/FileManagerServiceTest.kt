package com.ultron.assistant.domain.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileManagerServiceTest {

    @Test
    fun `file info holds all fields`() {
        val file = FileInfo(
            name = "notes.txt",
            path = "/storage/emulated/0/Download/notes.txt",
            sizeBytes = 1024,
            isDirectory = false,
            lastModified = 1_700_000_000_000L
        )
        assertEquals("notes.txt", file.name)
        assertEquals("/storage/emulated/0/Download/notes.txt", file.path)
        assertEquals(1024, file.sizeBytes)
        assertFalse(file.isDirectory)
        assertEquals(1_700_000_000_000L, file.lastModified)
    }

    @Test
    fun `file info directory flag`() {
        val dir = FileInfo("Documents", "/storage/emulated/0/Documents", 0, true, 1L)
        assertTrue(dir.isDirectory)
    }
}
