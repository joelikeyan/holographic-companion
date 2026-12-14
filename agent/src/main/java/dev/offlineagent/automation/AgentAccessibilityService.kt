package dev.offlineagent.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import android.view.accessibility.AccessibilityWindowInfo
import dev.offlineagent.AgentApp
import dev.offlineagent.core.actions.Action
import dev.offlineagent.core.perception.Box
import dev.offlineagent.core.perception.Control
import dev.offlineagent.core.perception.Snapshot
import java.util.ArrayDeque
import java.util.UUID
import dev.offlineagent.fixture.FixtureActivity
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine

class AgentAccessibilityService : AccessibilityService() {
    val revision = MutableStateFlow(0L)
    private var activityClass = ""
    private var activityPackage = ""
    private val controller get() = (application as AgentApp).controller

    override fun onServiceConnected() { controller.attach(this) }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.className != null) {
            activityClass = event.className.toString()
            activityPackage = event.packageName?.toString().orEmpty()
        }
        revision.value++
    }

    override fun onInterrupt() { controller.interrupt("Accessibility interrupted") }

    override fun onUnbind(intent: Intent?): Boolean {
        controller.detach(this)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        controller.detach(this)
        super.onDestroy()
    }

    fun locked() = getSystemService(KeyguardManager::class.java).isDeviceLocked ||
        !getSystemService(android.os.PowerManager::class.java).isInteractive

    fun capture(scope: String): Frame {
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        val active = windows.firstOrNull { it.id == root?.windowId }
        val keyboard = windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val metric = getSystemService(WindowManager::class.java).currentWindowMetrics
        val displayBounds = metric.bounds
        val windowBounds = Rect(displayBounds)
        active?.getBoundsInScreen(windowBounds)
        if (!windowBounds.intersect(displayBounds)) windowBounds.setEmpty()
        val covered = active != null && windows.any {
            it.layer > active.layer && it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
                Rect.intersects(windowBounds, Rect().also(it::getBoundsInScreen))
        }
        val nodes = linkedMapOf<Int, Node>()
        val controls = mutableListOf<Control>()
        var sensitive = false
        var hasLabMarker = false
        val labMarker = if (pkg == packageName) FixtureActivity.focusedMarker() else null
        var truncated = false
        if (pkg == scope && root != null) {
            val queue = ArrayDeque<Node>().apply { add(root) }
            var visited = 0
            while (queue.isNotEmpty()) {
                if (++visited > 600) {
                    truncated = true
                    break
                }
                val node = queue.removeFirst()
                if (labMarker != null && node.isVisibleToUser && node.viewIdResourceName == labMarker) {
                    hasLabMarker = true
                }
                if (node.isVisibleToUser) {
                    val label = (node.contentDescription ?: node.text ?: node.hintText)?.toString().orEmpty()
                        .ifBlank {
                            if (node.isClickable && node.childCount == 1) {
                                val child = node.getChild(0)
                                if (child != null && child.isVisibleToUser && !child.isPassword &&
                                    (Build.VERSION.SDK_INT < 34 || !child.isAccessibilityDataSensitive)) {
                                    (child.contentDescription ?: child.text)?.toString().orEmpty()
                                } else ""
                            } else ""
                        }
                    val identity = listOfNotNull(node.viewIdResourceName, node.hintText?.toString(), label.take(80)).joinToString(" ")
                    val privateField = node.isPassword || (Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive) ||
                        PRIVATE_FIELD.containsMatchIn(identity)
                    sensitive = sensitive || privateField
                    val rect = Rect().also(node::getBoundsInScreen)
                    if (!privateField && !rect.isEmpty && (label.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable) &&
                        rect.intersect(windowBounds) && controls.size < 100
                    ) {
                        val id = controls.size + 1
                        controls += Control(id, redact(label), node.className?.toString()?.substringAfterLast('.').orEmpty(),
                            rect.box(), node.isEnabled, node.isClickable, node.isEditable, node.isScrollable, node.isSelected, node.isChecked)
                        nodes[id] = node
                    }
                }
                repeat(node.childCount.coerceAtMost(100)) { node.getChild(it)?.let(queue::add) }
                if (node.childCount > 100) truncated = true
            }
        }
        val blocked = sensitive || truncated || locked()
        return Frame(
            Snapshot(UUID.randomUUID().toString(), pkg, root?.windowId ?: -1, windowBounds.box(),
                display?.rotation ?: 0, resources.displayMetrics.density, keyboard,
                covered || root == null || active?.type != AccessibilityWindowInfo.TYPE_APPLICATION,
                blocked, if (blocked) emptyList() else controls, revision.value,
                if (activityPackage == pkg) activityClass else "",
                active?.isInPictureInPictureMode == true, hasLabMarker && !blocked && !covered),
            if (blocked) emptyMap() else nodes
        )
    }

    @Suppress("DEPRECATION")
    suspend fun execute(action: Action, frame: Frame): Boolean = when (action) {
        is Action.SelectControl -> frame.nodes[action.control]?.performAction(Node.ACTION_CLICK) == true
        is Action.FocusWindow -> frame.nodes[action.control]?.performAction(Node.ACTION_ACCESSIBILITY_FOCUS) == true
        is Action.Scroll -> frame.nodes[action.control]?.performAction(
            if (action.forward) Node.ACTION_SCROLL_FORWARD else Node.ACTION_SCROLL_BACKWARD
        ) == true
        is Action.TypeText -> frame.nodes[action.control]?.performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.text)
        }) == true
        is Action.Tap -> gesture(action.x, action.y)
        is Action.DoubleTap -> gesture(action.x, action.y, double = true)
        is Action.LongPress -> gesture(action.x, action.y, duration = 650)
        is Action.Swipe -> gesture(action.x, action.y, action.endX, action.endY, 300)
        is Action.Drag -> gesture(action.x, action.y, action.endX, action.endY, 850)
        Action.Back -> performGlobalAction(GLOBAL_ACTION_BACK)
        Action.Home -> performGlobalAction(GLOBAL_ACTION_HOME)
        Action.Recents -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        else -> false
    }

    suspend fun clickFallback(frame: Frame, id: Int): Boolean {
        val bounds = frame.snapshot.controls.firstOrNull { it.id == id }?.bounds ?: return false
        return gesture((bounds.left + bounds.right) / 2, (bounds.top + bounds.bottom) / 2)
    }

    private suspend fun gesture(x: Int, y: Int, endX: Int = x, endY: Int = y,
        duration: Long = 60, double: Boolean = false
    ) = suspendCancellableCoroutine { continuation ->
        if (!continuation.isActive) return@suspendCancellableCoroutine
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()); lineTo(endX.toFloat(), endY.toFloat()) }
        val sequence = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration))
        if (double) sequence.addStroke(GestureDescription.StrokeDescription(path, duration + 70, duration))
        val dispatched = dispatchGesture(sequence.build(), object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription) {
                if (continuation.isActive) continuation.resume(true)
            }
            override fun onCancelled(gestureDescription: GestureDescription) {
                if (continuation.isActive) continuation.resume(false)
            }
        }, null)
        if (!dispatched && continuation.isActive) continuation.resume(false)
    }

    data class Frame(val snapshot: Snapshot, val nodes: Map<Int, Node>)

    private fun Rect.box() = Box(left, top, right, bottom)

    companion object {
        private val PRIVATE_FIELD = Regex("password|passcode|verification code|credit card|security code|\\botp\\b|\\bmfa\\b", RegexOption.IGNORE_CASE)
        private val EMAIL = Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
        private val LONG_DIGITS = Regex("(?<!\\d)\\d(?:[ -]?\\d){5,}(?!\\d)")
        internal fun redact(value: String) = LONG_DIGITS.replace(EMAIL.replace(value.take(160), "[redacted]"), "[redacted]")
    }
}
