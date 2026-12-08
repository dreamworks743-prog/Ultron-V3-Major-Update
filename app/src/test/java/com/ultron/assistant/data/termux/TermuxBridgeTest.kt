package com.ultron.assistant.data.termux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxBridgeTest {

    @Test
    fun bridgeTargetsAntiGemAndNeverPullsWeights() {
        assertEquals("ai.antigem", TermuxBridge.PKG)
        assertEquals("ai.antigem.TerminalActivity", TermuxBridge.ACTIVITY)
        assertEquals("ai.antigem.app.RunCommandService", TermuxBridge.RUN_COMMAND_SERVICE)
        assertEquals("ai.antigem.RUN_COMMAND", TermuxBridge.ACTION_RUN_COMMAND)
        assertEquals("ai.antigem.permission.RUN_COMMAND", TermuxBridge.PERM)
        assertFalse(TermuxBridge.ONE_TIME_COMMAND.contains("com.termux"))
        assertFalse(TermuxBridge.ONE_TIME_COMMAND.contains("ollama pull"))
        assertTrue(TermuxBridge.ONE_TIME_COMMAND.contains("allow-external-apps=true"))
        assertTrue(TermuxBridge.ONE_TIME_COMMAND.contains("127.0.0.1:11434"))
    }
}
