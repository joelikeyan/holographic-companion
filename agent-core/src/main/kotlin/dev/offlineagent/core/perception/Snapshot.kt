package dev.offlineagent.core.perception

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun contains(x: Int, y: Int) = x >= left && x < right && y >= top && y < bottom
}

data class Control(
    val id: Int,
    val label: String,
    val role: String,
    val bounds: Box,
    val enabled: Boolean,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val selected: Boolean = false,
    val checked: Boolean = false
)

data class Snapshot(
    val id: String,
    val packageName: String,
    val windowId: Int,
    val bounds: Box,
    val rotation: Int,
    val density: Float,
    val keyboardVisible: Boolean,
    val obscured: Boolean,
    val sensitive: Boolean,
    val controls: List<Control>,
    val screenRevision: Long,
    val windowClass: String = "",
    val hasDialog: Boolean = false,
    val isLabWindow: Boolean = false
) {
    fun sameSurface(other: Snapshot) =
        packageName == other.packageName && windowId == other.windowId && bounds == other.bounds &&
            rotation == other.rotation && density == other.density && windowClass == other.windowClass &&
            keyboardVisible == other.keyboardVisible && hasDialog == other.hasDialog && isLabWindow == other.isLabWindow && controls == other.controls

    fun hasLabel(label: String) = label.isNotBlank() && controls.any { it.label.equals(label, ignoreCase = true) }
}
