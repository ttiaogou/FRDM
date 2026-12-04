package com.freedom.adapters.social.momo

import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.core.accessibility.api.ScreenRect
import java.util.ArrayDeque

/**
 * Owns Momo navigation target inspection and clickable-region evidence.
 *
 * It locates visible/clickable nodes and returns their screen bounds for the caller to tap through
 * the shared coordinate Gesture Policy Pipeline. It never executes node-level click actions.
 * Navigation attempt counts, result verification, deadlines, retries, logging, and account-browse
 * phase transitions remain owned by the AccountBrowse workflow.
 */
internal class MomoNavigationController(
    private val context: Context,
    private val dp: (Int) -> Int,
    private val config: Config
) {
    internal data class Config(
        val maxScanNodes: Int,
        val tabTargetMatchToleranceDp: Int,
        val maxClickTargetHeightRatio: Float,
        val maxAncestorDepth: Int,
        val homeTabContainerViewIdSuffixes: Set<String>
    )

    fun findClickableNodeForLabel(
        root: AccessibilityNodeInfo,
        label: String,
        expectedBounds: Rect,
        minCenterY: Int,
        maxCenterY: Int
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(root))
        var visited = 0
        try {
            while (queue.isNotEmpty() && visited < config.maxScanNodes) {
                val node = queue.removeFirst()
                visited++
                try {
                    val bounds = Rect()
                    runCatching { node.getBoundsInScreen(bounds) }
                    val text = runCatching { node.text?.toString()?.trim().orEmpty() }.getOrDefault("")
                    val description = runCatching { node.contentDescription?.toString()?.trim().orEmpty() }
                        .getOrDefault("")
                    val nodeLabel = text.ifBlank { description }
                    val sameTarget = nodeLabel == label && node.isVisibleToUser &&
                        bounds.width() > 0 && bounds.height() > 0 &&
                        bounds.centerY() in minCenterY..maxCenterY &&
                        kotlin.math.abs(bounds.centerX() - expectedBounds.centerX()) <= dp(config.tabTargetMatchToleranceDp) &&
                        kotlin.math.abs(bounds.centerY() - expectedBounds.centerY()) <= dp(config.tabTargetMatchToleranceDp)
                    if (sameTarget) {
                        val clickable = findClickableAncestor(node, bounds)
                        if (clickable != null) return clickable
                    }
                    val childCount = runCatching { node.childCount }.getOrDefault(0)
                    for (index in 0 until childCount) {
                        if (visited + queue.size >= config.maxScanNodes) break
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        queue.add(child)
                    }
                } finally {
                    runCatching { node.recycle() }
                }
            }
        } finally {
            while (queue.isNotEmpty()) runCatching { queue.removeFirst().recycle() }
        }
        return null
    }

    /**
     * The installed Momo build can expose the bottom Home label but omit a useful
     * clickable text ancestor. Its actual click event identifies the tab container
     * by resource ID, so use that observed ID only when it geometrically contains
     * the already-verified Home label bounds and is itself visibly clickable.
     */
    fun findClickableHomeTabContainer(
        root: AccessibilityNodeInfo,
        expectedLabelBounds: Rect,
        minCenterY: Int,
        maxCenterY: Int
    ): AccessibilityNodeInfo? {
        if (config.homeTabContainerViewIdSuffixes.isEmpty()) return null
        val pkg = runCatching { root.packageName?.toString().orEmpty() }.getOrDefault("")
        if (pkg != MomoAppDescriptor.PACKAGE_NAME) return null
        val metrics = context.resources.displayMetrics
        val matches = ArrayList<AccessibilityNodeInfo>()
        try {
            // Query the observed resource ID directly: an expanding feed payload must
            // not consume the node budget before we reach the independent bottom bar.
            for (suffix in config.homeTabContainerViewIdSuffixes) {
                val exactId = "$pkg:id/$suffix"
                val found = runCatching { root.findAccessibilityNodeInfosByViewId(exactId) }
                    .getOrNull() ?: return null
                matches.addAll(found)
                if (matches.size > config.maxScanNodes) return null
            }
            val node = matches.singleOrNull() ?: return null
            val parent = runCatching { node.parent }.getOrNull() ?: return null
            return try {
                val bounds = Rect()
                val parentBounds = Rect()
                node.getBoundsInScreen(bounds)
                parent.getBoundsInScreen(parentBounds)
                val valid = isVerifiedHomeTarget(
                    exactHomeId = config.homeTabContainerViewIdSuffixes.any {
                        node.viewIdResourceName == "$pkg:id/$it"
                    },
                    sameWindow = node.windowId == root.windowId && parent.windowId == root.windowId &&
                        node.packageName?.toString() == pkg && parent.packageName?.toString() == pkg,
                    homeFrame = node.className?.toString() == "android.widget.FrameLayout",
                    verifiedBottomBar = parent.viewIdResourceName == "$pkg:id/tabwidget" &&
                        parent.className?.toString() == "android.widget.LinearLayout" &&
                        parent.isVisibleToUser && parent.isEnabled && parent.childCount > 1,
                    visibleEnabledClickable = node.isVisibleToUser && node.isEnabled && node.isClickable,
                    target = ScreenRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
                    label = ScreenRect(expectedLabelBounds.left, expectedLabelBounds.top,
                        expectedLabelBounds.right, expectedLabelBounds.bottom),
                    bar = ScreenRect(parentBounds.left, parentBounds.top, parentBounds.right, parentBounds.bottom),
                    display = ScreenRect(0, 0, metrics.widthPixels, metrics.heightPixels),
                    minCenterY = minCenterY, maxCenterY = maxCenterY
                )
                if (valid) AccessibilityNodeInfo.obtain(node) else null
            } catch (_: Exception) {
                null
            } finally {
                runCatching { parent.recycle() }
            }
        } finally {
            matches.forEach { runCatching { it.recycle() } }
        }
    }

    companion object {
        /** Pure geometry and structure gate for the observed bottom-navigation target. */
        internal fun isVerifiedHomeTarget(
            exactHomeId: Boolean, sameWindow: Boolean, homeFrame: Boolean,
            verifiedBottomBar: Boolean, visibleEnabledClickable: Boolean,
            target: ScreenRect, label: ScreenRect, bar: ScreenRect, display: ScreenRect,
            minCenterY: Int, maxCenterY: Int
        ): Boolean {
            fun contains(outer: ScreenRect, inner: ScreenRect): Boolean =
                !outer.isEmpty && !inner.isEmpty && outer.left <= inner.left &&
                    outer.top <= inner.top && outer.right >= inner.right && outer.bottom >= inner.bottom
            val centerY = target.top + target.height / 2
            return exactHomeId && sameWindow && homeFrame && verifiedBottomBar &&
                visibleEnabledClickable && contains(display, bar) && contains(bar, target) &&
                contains(target, label) && centerY in minCenterY..maxCenterY &&
                target.width <= (display.width * .40f).toInt() &&
                target.height <= (display.height * .18f).toInt()
        }
    }

    fun findClickableAncestor(
        node: AccessibilityNodeInfo,
        labelBounds: Rect
    ): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
        val metrics = context.resources.displayMetrics
        val maxWidth = (metrics.widthPixels * 0.98f).toInt()
        val maxHeight = (metrics.heightPixels * config.maxClickTargetHeightRatio).toInt()
        repeat(config.maxAncestorDepth) {
            val candidate = current ?: return null
            val bounds = Rect()
            runCatching { candidate.getBoundsInScreen(bounds) }
            val usable = candidate.isVisibleToUser && candidate.isEnabled && candidate.isClickable &&
                bounds.width() > 0 && bounds.width() <= maxWidth &&
                bounds.height() > 0 && bounds.height() <= maxHeight &&
                bounds.contains(labelBounds)
            if (usable) return candidate
            val parent = runCatching { candidate.parent }.getOrNull()
            runCatching { candidate.recycle() }
            current = parent
        }
        runCatching { current?.recycle() }
        return null
    }

}
