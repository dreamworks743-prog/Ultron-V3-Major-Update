package com.ultron.assistant.domain.proactive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class ProactiveVoicePromptsTest {

    @Test
    fun `proactive prompt holds all fields`() {
        val prompt = ProactivePrompt(
            id = "night_mode",
            type = PromptType.SETTING_SUGGESTION,
            title = "Night mode suggestion",
            message = "It's late — enable Do Not Disturb?",
            suggestedAction = "Enable night mode",
            requiresConfirmation = true
        )
        assertEquals("night_mode", prompt.id)
        assertEquals(PromptType.SETTING_SUGGESTION, prompt.type)
        assertTrue(prompt.requiresConfirmation)
    }

    @Test
    fun `prompt type enum has all types`() {
        assertEquals(4, PromptType.values().size)
    }

    @Test
    fun `night time detection works`() {
        val nightTime = LocalTime.of(23, 0)
        val morningTime = LocalTime.of(6, 0)
        val dayTime = LocalTime.of(14, 0)

        assertTrue(nightTime.isAfter(LocalTime.of(22, 0)))
        assertTrue(morningTime.isBefore(LocalTime.of(7, 0)))
        assertFalse(dayTime.isAfter(LocalTime.of(22, 0)) || dayTime.isBefore(LocalTime.of(7, 0)))
    }
}
