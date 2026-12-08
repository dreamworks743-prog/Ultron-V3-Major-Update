package com.ultron.assistant.data.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticRedactorTest {

    @Test
    fun `bearer token is removed`() {
        val output = DiagnosticRedactor.redact(
            "Authorization: Bearer abc.def.ghi"
        )
        assertFalse(output.contains("abc.def.ghi"))
        assertTrue(output.contains("[REDACTED]"))
    }

    @Test
    fun `large base64 payload is removed`() {
        val blob = "A".repeat(500)
        val output = DiagnosticRedactor.redact(blob)
        assertFalse(output.contains(blob))
    }

    @Test
    fun `private app path is removed`() {
        val output = DiagnosticRedactor.redact(
            "/data/user/0/com.ultron.assistant/files/attachments/a.jpg"
        )
        assertFalse(output.contains("attachments/a.jpg"))
    }
}
