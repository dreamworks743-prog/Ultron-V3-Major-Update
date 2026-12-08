package com.ultron.assistant.domain.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityBridgeTest {

    @Test
    fun `accessibility action data class holds all fields`() {
        val action = AccessibilityAction(
            nodeId = 42,
            kind = AccessibilityActionKind.TAP,
            label = "Send button",
            bounds = android.graphics.Rect(100, 200, 300, 400)
        )
        assertEquals(42, action.nodeId)
        assertEquals(AccessibilityActionKind.TAP, action.kind)
        assertEquals("Send button", action.label)
        assertNotNull(action.bounds)
        assertEquals(100, action.bounds!!.left)
    }

    @Test
    fun `accessibility action kind has all expected values`() {
        val kinds = listOf(
            AccessibilityActionKind.TAP,
            AccessibilityActionKind.TYPE,
            AccessibilityActionKind.SCROLL,
            AccessibilityActionKind.SWIPE,
            AccessibilityActionKind.OPEN_APP,
            AccessibilityActionKind.SCREENSHOT,
            AccessibilityActionKind.BACK,
            AccessibilityActionKind.HOME
        )
        assertEquals(8, kinds.size)
        assertEquals(8, kinds.toSet().size) // all unique
    }

    @Test
    fun `accessibility node holds all fields`() {
        val node = AccessibilityNode(
            nodeId = 7,
            text = "Submit",
            contentDescription = "Submit form",
            className = "android.widget.Button",
            packageName = "com.example.app",
            isClickable = true,
            isEditable = false,
            bounds = android.graphics.Rect(0, 0, 100, 50)
        )
        assertEquals(7, node.nodeId)
        assertEquals("Submit", node.text)
        assertEquals("Submit form", node.contentDescription)
        assertTrue(node.isClickable)
        assertFalse(node.isEditable)
    }

    @Test
    fun `accessibility result holds success and message`() {
        val success = AccessibilityResult(success = true, message = "Tapped Send (verified)")
        assertTrue(success.success)
        assertEquals("Tapped Send (verified)", success.message)

        val failure = AccessibilityResult(success = false, message = "Target not found on screen")
        assertFalse(failure.success)
        assertEquals("Target not found on screen", failure.message)
    }
}
