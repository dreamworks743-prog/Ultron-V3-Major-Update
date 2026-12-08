package com.ultron.assistant.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UltronEmojiTest {

    @Test
    fun `emoji constants are non-empty`() {
        assertTrue(UltronEmoji.ULTRON.isNotEmpty())
        assertTrue(UltronEmoji.READY.isNotEmpty())
        assertTrue(UltronEmoji.LISTENING.isNotEmpty())
        assertTrue(UltronEmoji.THINKING.isNotEmpty())
        assertTrue(UltronEmoji.ANSWERING.isNotEmpty())
        assertTrue(UltronEmoji.SPEAKING.isNotEmpty())
        assertTrue(UltronEmoji.IDLE.isNotEmpty())
        assertTrue(UltronEmoji.SUCCESS.isNotEmpty())
        assertTrue(UltronEmoji.FAILURE.isNotEmpty())
        assertTrue(UltronEmoji.WARNING.isNotEmpty())
        assertTrue(UltronEmoji.INFO.isNotEmpty())
        assertTrue(UltronEmoji.HELP.isNotEmpty())
        assertTrue(UltronEmoji.APPROVED.isNotEmpty())
        assertTrue(UltronEmoji.DENIED.isNotEmpty())
        assertTrue(UltronEmoji.CANCELLED.isNotEmpty())
        assertTrue(UltronEmoji.WAITING.isNotEmpty())
        assertTrue(UltronEmoji.DONE.isNotEmpty())
        assertTrue(UltronEmoji.DEVICE.isNotEmpty())
        assertTrue(UltronEmoji.BATTERY.isNotEmpty())
        assertTrue(UltronEmoji.FLASHLIGHT.isNotEmpty())
        assertTrue(UltronEmoji.CLOCK.isNotEmpty())
        assertTrue(UltronEmoji.TIMER.isNotEmpty())
        assertTrue(UltronEmoji.ALARM.isNotEmpty())
        assertTrue(UltronEmoji.APPS.isNotEmpty())
        assertTrue(UltronEmoji.CLIPBOARD.isNotEmpty())
        assertTrue(UltronEmoji.MEMORY.isNotEmpty())
        assertTrue(UltronEmoji.CALCULATOR.isNotEmpty())
        assertTrue(UltronEmoji.WEB.isNotEmpty())
        assertTrue(UltronEmoji.SETTINGS.isNotEmpty())
        assertTrue(UltronEmoji.MIC.isNotEmpty())
        assertTrue(UltronEmoji.VOICE.isNotEmpty())
        assertTrue(UltronEmoji.EAR.isNotEmpty())
        assertTrue(UltronEmoji.MOUTH.isNotEmpty())
        assertTrue(UltronEmoji.PAUSED.isNotEmpty())
        assertTrue(UltronEmoji.TRUST.isNotEmpty())
        assertTrue(UltronEmoji.SECRET.isNotEmpty())
        assertTrue(UltronEmoji.APPROVAL.isNotEmpty())
        assertTrue(UltronEmoji.AUDIT.isNotEmpty())
        assertTrue(UltronEmoji.SOURCE.isNotEmpty())
        assertTrue(UltronEmoji.BUG.isNotEmpty())
        assertTrue(UltronEmoji.VERIFIED.isNotEmpty())
        assertTrue(UltronEmoji.UNVERIFIED.isNotEmpty())
        assertTrue(UltronEmoji.HEART.isNotEmpty())
        assertTrue(UltronEmoji.WAVE.isNotEmpty())
        assertTrue(UltronEmoji.STAR.isNotEmpty())
        assertTrue(UltronEmoji.ROCKET.isNotEmpty())
        assertTrue(UltronEmoji.MAGIC.isNotEmpty())
        assertTrue(UltronEmoji.FIRE.isNotEmpty())
    }

    @Test
    fun `greet includes identity and heart emoji`() {
        val greet = UltronEmoji.greet()
        assertTrue(greet.contains(UltronEmoji.ULTRON))
        assertTrue(greet.contains(UltronEmoji.HEART))
    }

    @Test
    fun `phase returns correct emoji label for each state`() {
        assertEquals("✅ Ready", UltronEmoji.phase("ready"))
        assertEquals("🎙️ Listening…", UltronEmoji.phase("listening"))
        assertEquals("💭 Thinking…", UltronEmoji.phase("thinking"))
        assertEquals("✍️ Answering…", UltronEmoji.phase("answering"))
        assertEquals("🔊 Speaking…", UltronEmoji.phase("speaking"))
        assertEquals("💤 idle", UltronEmoji.phase("idle"))
        assertEquals("💤 unknown", UltronEmoji.phase("unknown"))
    }

    @Test
    fun `toolResult returns correct emoji label for each status`() {
        assertEquals("✅ Done", UltronEmoji.toolResult("SUCCESS"))
        assertEquals("❌ Failed", UltronEmoji.toolResult("FAILED"))
        assertEquals("🚫 Denied", UltronEmoji.toolResult("REJECTED"))
        assertEquals("⚠️ Timed out", UltronEmoji.toolResult("TIMED_OUT"))
        assertEquals("⏹️ Cancelled", UltronEmoji.toolResult("CANCELLED"))
        assertEquals("ℹ️ UNKNOWN", UltronEmoji.toolResult("UNKNOWN"))
    }

    @Test
    fun `each phase emoji is unique within phase map`() {
        val phases = listOf(
            UltronEmoji.phase("ready"),
            UltronEmoji.phase("listening"),
            UltronEmoji.phase("thinking"),
            UltronEmoji.phase("answering"),
            UltronEmoji.phase("speaking"),
            UltronEmoji.phase("idle")
        )
        assertEquals(6, phases.toSet().size)
    }
}
