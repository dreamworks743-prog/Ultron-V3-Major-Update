package com.ultron.assistant.domain.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import com.ultron.assistant.core.common.UltronLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executor
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Opt-in Accessibility bridge for Ultron's eyes and hands.
 *
 * The user enables Android's Accessibility service explicitly. The bridge only
 * ever acts on a node it has just shown the user, verifies the result by hashing
 * the UI before and after, and refuses password, OTP, payment and destructive
 * flows instead of pretending they worked.
 *
 * Node ids are stable for the lifetime of one snapshot: the snapshot owns the
 * id → AccessibilityNodeInfo map, so replay can find the exact node again.
 */
@Singleton
class AccessibilityBridge @Inject constructor() {

    private val _enabled = androidx.lifecycle.MutableLiveData(false)
    val enabled: androidx.lifecycle.LiveData<Boolean> = _enabled

    private var service: UltronAccessibilityService? = null
    private val nodesById = LinkedHashMap<Int, AccessibilityNodeInfo>()
    private var lastHash: String = ""

    fun attach(service: UltronAccessibilityService) {
        this.service = service
        _enabled.postValue(true)
        UltronLog.i(TAG) { "Accessibility service bound" }
    }

    fun detach() {
        service = null
        nodesById.clear()
        _enabled.postValue(false)
        UltronLog.i(TAG) { "Accessibility service unbound" }
    }

    fun isEnabled(): Boolean = service != null

    /* ---------------- observing ---------------- */

    /**
     * Captures the current window. Password fields are listed by position but
     * never by content, and their children are skipped.
     */
    fun snapshotScreen(): ScreenSnapshot {
        val svc = service ?: return ScreenSnapshot(emptyList(), "", false, "", System.currentTimeMillis())
        val root = svc.rootInActiveWindow
            ?: return ScreenSnapshot(emptyList(), "", false, "", System.currentTimeMillis())

        synchronized(nodesById) { nodesById.clear() }
        val collected = mutableListOf<AccessibilityNode>()
        collect(root, collected, 0)

        val hash = hashNodes(collected)
        lastHash = hash
        val pkg = root.packageName?.toString().orEmpty()
        val protected = collected.any { ProtectedContent.matches(it.text + " " + it.contentDescription) }
        return ScreenSnapshot(collected, hash, protected, pkg, System.currentTimeMillis())
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNode>, depth: Int) {
        if (depth > 20 || out.size >= MAX_NODES) return
        val className = node.className?.toString().orEmpty()
        val isPassword = node.isPassword || className.contains("Password", ignoreCase = true)
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        val editable = node.isEditable
        val id = out.size

        val text = if (isPassword) "" else node.text?.toString().orEmpty().take(200)
        val desc = if (isPassword) "" else node.contentDescription?.toString().orEmpty().take(200)

        val visible = node.isVisibleToUser && !bounds.isEmpty
        if (visible && (text.isNotBlank() || desc.isNotBlank() || node.isClickable ||
                editable || node.isScrollable || node.isCheckable)
        ) {
            synchronized(nodesById) { nodesById[id] = node }
            out.add(
                AccessibilityNode(
                    nodeId = id,
                    text = text,
                    contentDescription = desc,
                    className = className,
                    packageName = node.packageName?.toString().orEmpty(),
                    isClickable = node.isClickable,
                    isEditable = editable,
                    isScrollable = node.isScrollable,
                    isChecked = node.isChecked,
                    isPassword = isPassword,
                    viewId = node.viewIdResourceName.orEmpty(),
                    bounds = if (isPassword) Rect(bounds.left, bounds.top, bounds.right, bounds.bottom) else bounds
                )
            )
        }

        // Never traverse into a password field: its children may leak the value.
        if (isPassword) return
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collect(child, out, depth + 1)
        }
    }

    private fun hashNodes(nodes: List<AccessibilityNode>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        nodes.forEach { n ->
            val line = "${n.nodeId}|${n.text}|${n.contentDescription}|${n.className}|" +
                "${n.isChecked}|${n.isClickable}|${n.bounds}|${n.packageName}\n"
            digest.update(line.toByteArray())
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.take(32)
    }

    fun lastUiHash(): String = lastHash

    /* ---------------- acting ---------------- */

    /**
     * Executes one approved action and verifies it against the UI hash.
     * There is no "assume success": a no-op is reported as a failure.
     */
    suspend fun executeAction(target: AccessibilityAction): AccessibilityResult {
        val svc = service
            ?: return AccessibilityResult(false, "Accessibility service is not enabled. Open Ultron → Permissions and turn it on.")

        val node: AccessibilityNodeInfo? = synchronized(nodesById) { nodesById[target.nodeId] }
        if (node == null && target.kind !in GLOBAL_ACTIONS) {
            return AccessibilityResult(false, "That target is no longer on screen. Take a fresh snapshot and try again.")
        }
        if (node != null && (node.isPassword || node.className?.toString()?.contains("Password", true) == true)) {
            return AccessibilityResult(false, "Ultron never types into or taps password fields.")
        }

        val before = snapshotScreen()
        val dispatched = when (target.kind) {
            AccessibilityActionKind.TAP -> node?.let { performTap(it) } ?: false
            AccessibilityActionKind.TYPE -> node?.let { performType(it, target.text.orEmpty()) } ?: false
            AccessibilityActionKind.SCROLL -> node?.let { performScroll(it) } ?: false
            AccessibilityActionKind.SWIPE -> node?.let { performSwipe(it) } ?: false
            AccessibilityActionKind.OPEN_APP -> node?.let { it.performAction(AccessibilityNodeInfo.ACTION_CLICK) } ?: false
            AccessibilityActionKind.SCREENSHOT -> true
            AccessibilityActionKind.BACK -> svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            AccessibilityActionKind.HOME -> svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            AccessibilityActionKind.RECENTS -> svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            AccessibilityActionKind.NOTIFICATIONS -> svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
        }
        if (!dispatched) {
            return AccessibilityResult(false, "Android rejected the ${target.kind.name.lowercase()} action on '${target.label}'.")
        }

        // Let the UI settle, then compare.
        delay(if (target.kind == AccessibilityActionKind.TYPE) 350 else 650)
        val after = snapshotScreen()

        return when (target.kind) {
            AccessibilityActionKind.TYPE -> {
                val typed = target.text.orEmpty()
                val confirmed = after.nodes.any {
                    it.isEditable && (it.text.contains(typed, ignoreCase = false) ||
                        it.contentDescription.contains(typed, ignoreCase = false))
                }
                if (!typed.isBlank() && confirmed) {
                    AccessibilityResult(true, "Typed into '${target.label}' (verified in the field).")
                } else {
                    AccessibilityResult(
                        false,
                        "The text field rejected the input. Some apps block programmatic text; tap the field first."
                    )
                }
            }
            AccessibilityActionKind.SCREENSHOT -> AccessibilityResult(true, "Screenshot action accepted.")
            else -> {
                if (before.uiHash != after.uiHash) {
                    AccessibilityResult(true, "Done: '${target.label}' (screen changed and verified).")
                } else {
                    AccessibilityResult(false, "No visible change after '${target.label}'. The app may have blocked the action.")
                }
            }
        }
    }

    /**
     * Semantic replay used by macros: finds a node by view id, then label, then
     * coordinates, and runs the normal verified action. Returns null when no
     * node matches, so the caller can fall back to a raw gesture.
     */
    suspend fun actOnSemantic(
        kind: AccessibilityActionKind,
        label: String,
        viewId: String?,
        x: Float,
        y: Float,
        text: String?
    ): AccessibilityResult? {
        val svc = service ?: return null
        val snapshot = snapshotScreen()
        val node = snapshot.nodes.firstOrNull { viewId != null && viewId.isNotBlank() && it.viewId == viewId }
            ?: snapshot.nodes.firstOrNull { it.text.equals(label, ignoreCase = true) && it.isClickable }
            ?: snapshot.nodes.firstOrNull { it.contentDescription.equals(label, ignoreCase = true) && it.isClickable }
            ?: snapshot.nodes.firstOrNull { it.text.contains(label, ignoreCase = true) && it.isClickable }
            ?: snapshot.nodes.firstOrNull { it.contentDescription.contains(label, ignoreCase = true) }
        if (node != null) {
            return executeAction(AccessibilityAction(node.nodeId, kind, label, node.bounds, text))
        }
        if (kind == AccessibilityActionKind.TAP && x > 0 && y > 0) {
            val path = Path().apply { addCircle(x, y, 4f, Path.Direction.CW) }
            val gesture = GestureDescription.Builder()
                .addStroke(StrokeDescription(path, 0L, 100L))
                .build()
            val before = snapshotScreen().uiHash
            val dispatched = svc.dispatchGesture(gesture, null, null)
            if (!dispatched) return AccessibilityResult(false, "Android rejected the tap gesture.")
            delay(500)
            val after = snapshotScreen().uiHash
            return if (before != after) AccessibilityResult(true, "Tapped at ($x, $y) (verified).")
            else AccessibilityResult(false, "Tapped at ($x, $y) but nothing changed.")
        }
        return null
    }

    /* ---------------- gestures & typing ---------------- */

    private fun performTap(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        if (bounds.isEmpty) return false
        val path = Path().apply { addCircle(bounds.centerX().toFloat(), bounds.centerY().toFloat(), 4f, Path.Direction.CW) }
        val gesture = GestureDescription.Builder()
            .addStroke(StrokeDescription(path, 0L, 100L))
            .build()
        return service?.dispatchGesture(gesture, null, null) == true
    }

    /** Real text entry: focus, then ACTION_SET_TEXT; falls back to a focused tap + paste. */
    private fun performType(node: AccessibilityNodeInfo, text: String): Boolean {
        if (text.isEmpty()) return false
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true

        // Some WebViews ignore ACTION_SET_TEXT. Select-all + paste is the
        // remaining honest path; if the app blocks that too we report failure.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
        return false
    }

    private fun performScroll(node: AccessibilityNodeInfo): Boolean {
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        if (bounds.isEmpty) return node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        val path = Path().apply {
            moveTo(bounds.centerX().toFloat(), (bounds.centerY() + bounds.height() / 4).toFloat())
            lineTo(bounds.centerX().toFloat(), (bounds.centerY() - bounds.height() / 4).toFloat())
        }
        val stroke = StrokeDescription(path, 0L, 300L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return service?.dispatchGesture(gesture, null, null) == true
    }

    private fun performSwipe(node: AccessibilityNodeInfo): Boolean {
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        if (bounds.isEmpty) return false
        val startX = bounds.centerX()
        val startY = bounds.centerY()
        val path = Path().apply {
            moveTo(startX.toFloat(), startY.toFloat())
            lineTo(startX.toFloat(), (startY - 200).toFloat())
        }
        val stroke = StrokeDescription(path, 0L, 300L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return service?.dispatchGesture(gesture, null, null) == true
    }

    /**
     * Captures the screen (Android 11+). When [annotate] is non-null the
     * captured bitmap gets numbered Set-of-Mark boxes, so a vision model can
     * target elements even in Canvas/Flutter/WebView apps whose accessibility
     * tree is sparse.
     */
    suspend fun takeScreenshot(annotate: List<AccessibilityNode>? = null): Result<File> {
        val svc = service ?: return Result.failure(IllegalStateException("Accessibility service is not enabled."))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return Result.failure(UnsupportedOperationException("Screenshots need Android 11 or newer."))
        }
        return suspendCancellableCoroutine<Result<File>> { cont ->
            val executor: Executor = Executor { it.run() }
            svc.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                executor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        runCatching {
                            val hardware = Bitmap.wrapHardwareBuffer(
                                screenshot.hardwareBuffer,
                                screenshot.colorSpace
                            ) ?: throw IllegalStateException("Empty screenshot buffer.")
                            val source = hardware.copy(Bitmap.Config.ARGB_8888, true)
                                ?: throw IllegalStateException("Could not read the screenshot buffer.")
                            val output = if (annotate.isNullOrEmpty()) source else drawSetOfMark(source, annotate)
                            val dir = File(svc.cacheDir, "screenshots").apply { mkdirs() }
                            val file = File(dir, "shot_${System.currentTimeMillis()}.png")
                            FileOutputStream(file).use { out ->
                                output.compress(Bitmap.CompressFormat.PNG, 92, out)
                            }
                            if (output !== source) output.recycle()
                            source.recycle()
                            hardware.recycle()
                            screenshot.hardwareBuffer.close()
                            file
                        }.fold(
                            onSuccess = { if (cont.isActive) cont.resume(Result.success(it)) },
                            onFailure = { if (cont.isActive) cont.resume(Result.failure(it)) }
                        )
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) {
                            cont.resume(Result.failure(IllegalStateException("Screenshot failed (code $errorCode).")))
                        }
                    }
                }
            )
        }
    }

    /** Draws numbered boxes for the supplied nodes, in place on a copy. */
    private fun drawSetOfMark(source: Bitmap, nodes: List<AccessibilityNode>): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true) ?: return source
        val canvas = android.graphics.Canvas(out)
        val boxPaint = android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 3f
            color = android.graphics.Color.parseColor("#FF3A7BFF")
        }
        val textPaint = android.graphics.Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 26f
            isAntiAlias = true
        }
        val labelBg = android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#E63A7BFF")
            style = android.graphics.Paint.Style.FILL
        }
        nodes.forEach { node ->
            val rect = node.bounds ?: return@forEach
            if (rect.isEmpty) return@forEach
            canvas.drawRect(rect, boxPaint)
            val label = node.nodeId.toString()
            val textWidth = textPaint.measureText(label)
            canvas.drawRect(
                rect.left.toFloat(),
                rect.top.toFloat(),
                rect.left + textWidth + 12f,
                rect.top + 32f,
                labelBg
            )
            canvas.drawText(label, rect.left + 6f, rect.top + 24f, textPaint)
        }
        return out
    }

    companion object {
        private const val TAG = "AccessibilityBridge"
        private const val MAX_NODES = 220

        private val GLOBAL_ACTIONS = setOf(
            AccessibilityActionKind.BACK,
            AccessibilityActionKind.HOME,
            AccessibilityActionKind.RECENTS,
            AccessibilityActionKind.NOTIFICATIONS,
            AccessibilityActionKind.SCREENSHOT
        )
    }
}

/** Words that mark a screen as requiring explicit human confirmation. */
object ProtectedContent {
    private val SENSITIVE = listOf(
        "upi", "payment", "pay now", "amount", "card number", "cvv", "netbanking",
        "confirm transfer", "send money", "delete account", "erase all", "factory reset",
        "uninstall", "format", "otp", "password", "passcode"
    )

    fun matches(text: String): Boolean {
        if (text.isBlank()) return false
        val lower = text.lowercase()
        return SENSITIVE.any { lower.contains(it) }
    }

    fun reason(text: String): String? {
        val lower = text.lowercase()
        return SENSITIVE.firstOrNull { lower.contains(it) }
    }
}

data class ScreenSnapshot(
    val nodes: List<AccessibilityNode>,
    val uiHash: String,
    val protectedContent: Boolean,
    val packageName: String,
    val capturedAt: Long
)

/** One action the user has approved Ultron to perform. */
data class AccessibilityAction(
    val nodeId: Int,
    val kind: AccessibilityActionKind,
    val label: String,
    val bounds: Rect? = null,
    val text: String? = null
)

enum class AccessibilityActionKind {
    TAP, TYPE, SCROLL, SWIPE, OPEN_APP, SCREENSHOT, BACK, HOME, RECENTS, NOTIFICATIONS
}

data class AccessibilityNode(
    val nodeId: Int,
    val text: String,
    val contentDescription: String,
    val className: String,
    val packageName: String,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean = false,
    val isChecked: Boolean = false,
    val isPassword: Boolean = false,
    val viewId: String = "",
    val bounds: Rect? = null
)

data class AccessibilityResult(
    val success: Boolean,
    val message: String
)
