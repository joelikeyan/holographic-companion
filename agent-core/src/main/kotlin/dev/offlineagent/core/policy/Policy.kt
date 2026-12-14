package dev.offlineagent.core.policy

import dev.offlineagent.core.actions.Action
import dev.offlineagent.core.actions.FileOperation
import dev.offlineagent.core.actions.Plan
import dev.offlineagent.core.perception.Snapshot

sealed interface Decision {
    data object Allow : Decision
    data object ConfirmArchive : Decision
    data class Block(val reason: String) : Decision
}

data class Scope(val packageName: String, val fixture: Boolean, val label: String = packageName)

object Policy {
    private val filename = Regex("[A-Za-z0-9][A-Za-z0-9 _.-]{0,63}")
    private val packageId = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
    private val consequentialLabel = Regex(
        """\b(send|share|publish|delete|erase|wipe|remove|reset|disable|grant|allow|pay|purchase|buy|checkout|transfer|install|uninstall|subscribe|authorize|sign in|log in|sign out|log out|submit|confirm|accept|agree|post|export)\b""",
        RegexOption.IGNORE_CASE
    )
    fun protectedPackage(value: String) =
        value == "com.android.settings" || value == "com.android.systemui" ||
            value.contains("permissioncontroller") || value.contains("packageinstaller")

    fun validName(value: String) = filename.matches(value) && !value.endsWith('.') && value == value.trim()
    fun validPackage(value: String) = value.length <= 200 && packageId.matches(value)

    fun authorize(plan: Plan, issued: Snapshot, current: Snapshot, scope: Scope): Decision {
        if (plan.actions.size != 1 || plan.snapshotId != issued.id ||
            issued.screenRevision != current.screenRevision || !issued.sameSurface(current)
        ) return Decision.Block("Snapshot is stale")
        if (scope.fixture && (!issued.isLabWindow || !current.isLabWindow)) {
            return Decision.Block("The internal lab window is not active")
        }
        val action = plan.actions.single()
        if (action is Action.Stop || action is Action.AskUser || action is Action.Finish) return Decision.Allow
        if (current.obscured || current.sensitive || protectedPackage(scope.packageName)) {
            return Decision.Block("Window is unavailable, sensitive or protected")
        }
        if (action is Action.OpenApplication) {
            return allowIf(validPackage(action.packageName) && action.packageName == scope.packageName)
        }
        if (current.packageName != scope.packageName) return Decision.Block("Active package is outside the session")
        fun point(x: Int, y: Int) = !current.keyboardVisible && current.bounds.contains(x, y)
        fun control(id: Int) = current.controls.firstOrNull { it.id == id && it.enabled }
        if (!scope.fixture) {
            when (action) {
                is Action.SelectControl -> {
                    val label = control(action.control)?.label.orEmpty()
                    if (label.isBlank() || consequentialLabel.containsMatchIn(label)) {
                        return Decision.Block("This control needs manual handling")
                    }
                }
                is Action.TypeText -> {
                    val label = control(action.control)?.label.orEmpty()
                    if (consequentialLabel.containsMatchIn(label)) return Decision.Block("This field needs manual handling")
                }
                is Action.Scroll, is Action.FocusWindow, is Action.Wait, Action.Back -> Unit
                else -> return Decision.Block("Use a current accessible control in this app")
            }
        }
        return when (action) {
            is Action.Tap -> allowIf(point(action.x, action.y))
            is Action.DoubleTap -> allowIf(point(action.x, action.y))
            is Action.LongPress -> allowIf(point(action.x, action.y))
            is Action.Swipe -> allowIf(point(action.x, action.y) && point(action.endX, action.endY))
            is Action.Drag -> allowIf(point(action.x, action.y) && point(action.endX, action.endY))
            is Action.TypeText -> allowIf(control(action.control)?.editable == true && action.text.length in 1..512 &&
                action.text.none { it.isISOControl() && it != '\n' })
            is Action.SelectControl -> allowIf(control(action.control)?.clickable == true)
            is Action.Scroll -> allowIf(control(action.control)?.scrollable == true)
            is Action.FocusWindow -> allowIf(control(action.control) != null)
            is Action.Wait -> allowIf(action.milliseconds in 100..3_000)
            is Action.Operation -> when {
                !validName(action.name) -> Decision.Block("Invalid project filename")
                action.operation == FileOperation.ARCHIVE -> Decision.ConfirmArchive
                else -> Decision.Allow
            }
            else -> Decision.Allow
        }
    }

    private fun allowIf(condition: Boolean) =
        if (condition) Decision.Allow else Decision.Block("Action arguments are outside the authorized bounds")
}
