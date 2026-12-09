package com.ultron.assistant.domain.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Android AccessibilityService that Ultron binds to.
 *
 * Declared in AndroidManifest.xml with BIND_ACCESSIBILITY_SERVICE. The user
 * must enable it explicitly in system Settings → Accessibility → Ultron;
 * Ultron never turns it on silently. The service only forwards window events
 * to the bridge (for verification and opt-in macro recording).
 */
@AndroidEntryPoint
class UltronAccessibilityService : AccessibilityService() {

    @Inject lateinit var bridge: AccessibilityBridge
    @Inject lateinit var macroRecorder: MacroRecorder

    override fun onServiceConnected() {
        super.onServiceConnected()
        bridge.attach(this)
        UltronLog.i("Accessibility") { "Ultron accessibility service connected" }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && macroRecorder.isRecording()) {
            val source = event.source
            if (source != null) {
                val bounds = Rect().also { source.getBoundsInScreen(it) }
                macroRecorder.recordEvent(
                    MacroEvent(
                        type = MacroEventType.CLICK,
                        label = source.text?.toString()
                            ?: source.contentDescription?.toString().orEmpty(),
                        x = bounds.centerX().toFloat(),
                        y = bounds.centerY().toFloat(),
                        text = null,
                        delayMillis = 600L,
                        packageName = event.packageName?.toString(),
                        viewId = source.viewIdResourceName,
                        timestamp = System.currentTimeMillis()
                    )
                )
            }
        }
        UltronLog.v("Accessibility") {
            "Event ${event.eventType} from ${event.packageName ?: "unknown"}"
        }
    }

    override fun onInterrupt() {
        UltronLog.i("Accessibility") { "Ultron accessibility service interrupted" }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        bridge.detach()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        bridge.detach()
        super.onDestroy()
    }
}
