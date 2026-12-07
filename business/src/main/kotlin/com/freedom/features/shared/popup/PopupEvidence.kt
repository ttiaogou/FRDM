package com.freedom.features.shared.popup

import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef

data class PopupEvidence(
    val signature: String,
    val critical: Boolean,
    /** Read-only component identity; no semantic action is authorized by this evidence. */
    val containerTarget: NodeTarget?,
    val closeTarget: NodeTarget?,
    /** Bounds of the visible close label/icon; preferred tap location. */
    val closeBounds: ScreenRect?,
    /** Bounds of its verified clickable ancestor; geometry evidence only. */
    val closeTargetBounds: ScreenRect?,
    val description: String,
    val targetWindow: WindowRef? = null
) {
    fun hasSafePhysicalClose(): Boolean {
        val window = targetWindow ?: return false
        val container = containerTarget ?: return false
        val close = closeTarget ?: return false
        val labelBounds = closeBounds ?: return false
        val targetBounds = closeTargetBounds ?: return false
        val parentPath = container.path.childIndices
        val closePath = close.path.childIndices
        return !critical && signature.isNotBlank() && window.packageName.isNotBlank() &&
            window.windowId >= 0 && window.generation >= 0L &&
            container.window == window && close.window == window &&
            closePath.size > parentPath.size && closePath.take(parentPath.size) == parentPath &&
            !labelBounds.isEmpty && !targetBounds.isEmpty &&
            maxOf(labelBounds.left, targetBounds.left) < minOf(labelBounds.right, targetBounds.right) &&
            maxOf(labelBounds.top, targetBounds.top) < minOf(labelBounds.bottom, targetBounds.bottom)
    }

    fun matchesSafePhysicalClose(fresh: PopupEvidence): Boolean =
        hasSafePhysicalClose() && fresh.hasSafePhysicalClose() &&
            signature == fresh.signature && targetWindow == fresh.targetWindow &&
            containerTarget == fresh.containerTarget && closeTarget == fresh.closeTarget &&
            closeBounds == fresh.closeBounds && closeTargetBounds == fresh.closeTargetBounds
}
