package com.ultron.assistant.feature.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WalkthroughViewModelTest {

    @Test
    fun `walkthrough starts at step 0`() {
        val state = WalkthroughUiState()
        assertEquals(0, state.currentStep)
        assertEquals("Welcome to Ultron", state.current.title)
        assertFalse(state.isLastStep)
    }

    @Test
    fun `walkthrough has 7 steps`() {
        val state = WalkthroughUiState()
        assertEquals(7, state.totalSteps)
    }

    @Test
    fun `step states show all steps pending at start`() {
        val state = WalkthroughUiState()
        assertEquals(7, state.stepStates.size)
        assertTrue(state.stepStates.all { !it.done })
    }

    @Test
    fun `step states show completed steps as done`() {
        val state = WalkthroughUiState(
            currentStep = 3,
            micEnabled = true,
            wakeWordEnabled = true,
            voiceIdEnabled = true,
            defaultAssistantEnabled = false,
            backgroundEnabled = false
        )
        assertTrue(state.stepStates[0].done)   // Welcome — passed
        assertTrue(state.stepStates[1].done)   // Mic — passed step > 1
        assertTrue(state.stepStates[2].done)   // Wake word — passed step > 2
        assertTrue(state.stepStates[3].done)   // Voice ID — current step counts as done
        assertFalse(state.stepStates[4].done)  // Default assistant — not enabled, not past
        assertFalse(state.stepStates[5].done)  // Background — not enabled, not past
    }

    @Test
    fun `last step is step 6`() {
        val state = WalkthroughUiState(currentStep = 6)
        assertTrue(state.isLastStep)
    }

    @Test
    fun `step labels are unique`() {
        val labels = WalkthroughUiState().stepStates.map { it.label }
        assertEquals(labels.size, labels.toSet().size)
    }
}
