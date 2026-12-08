package com.ultron.assistant.domain.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import com.ultron.assistant.core.common.UltronLog

/**
 * Android AccessibilityService that Ultron binds to. Declared in
 * AndroidManifest.xml with the BIND_ACCESSIBILITY_SERVICE permission.
 * The user must enable it in system Settings → Accessibility → Ultron.
 *
 * Ultron never enables this service silently. The user grants permission
 * through a clear walkthrough that explains exactly what Ultron can and
 * cannot do (no OTPs, passwords, purchases, or deletions).
 */
class UltronAccessibilityService : AccessibilityService() {

    private var bridge: AccessibilityBridge? = null

    fun setBridge(bridge: AccessibilityBridge) {
        this.bridge = bridge
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        UltronLog.i("Accessibility") { "Ultron accessibility service connected" }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        bridge?.let { b ->
            b.unbind()
        }
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // Screen changes are reported back to the plan engine for verification.
        // The plan engine re-snapshots and verifies postconditions after each action.
        bridge?.let { b ->
            // Event type and source are available for the plan engine to correlate
            // with the action that was just executed.
            val eventType = event.eventType
            val pkg = event.packageName?.toString().orEmpty()
            UltronLog.v("Accessibility") { "Event $eventType from $pkg" }
        }
    }

    override fun onInterrupt() {
        // Service was interrupted — disable Ultron's phone control.
        // The user must re-enable in system settings.
        bridge?.unbind()
        UltronLog.i("Accessibility") { "Ultron accessibility service interrupted" }
    }
}
