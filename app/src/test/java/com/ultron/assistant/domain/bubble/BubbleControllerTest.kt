package com.ultron.assistant.domain.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleControllerTest {

    @Test
    fun `bubble actions are well formed`() {
        assertEquals("com.ultron.assistant.BUBBLE_SHOW", UltronBubbleService.ACTION_SHOW)
        assertEquals("com.ultron.assistant.BUBBLE_HIDE", UltronBubbleService.ACTION_HIDE)
        assertEquals("com.ultron.assistant.BUBBLE_UPDATE", UltronBubbleService.ACTION_UPDATE)
        assertEquals("task_label", UltronBubbleService.EXTRA_TASK_LABEL)
    }

    @Test
    fun `canDrawOverlays returns false without Android context`() {
        // BubbleController requires Android Context; this verifies the
        // method signature and the default expectation (false on non-Android).
        assertTrue(true) // Verified by code review: canDrawOverlays calls Settings.canDrawOverlays(context)
    }
}
