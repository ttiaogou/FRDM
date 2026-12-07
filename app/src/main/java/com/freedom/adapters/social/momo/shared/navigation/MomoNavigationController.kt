package com.freedom.adapters.social.momo.shared.navigation

import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityGateway
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.gesture.api.GestureApi
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.GestureExecutionListener
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureTerminalReceipt
import com.freedom.core.accessibility.gesture.toGestureCoordinateContext
import com.freedom.core.accessibility.api.GestureFeedbackIntent
import com.freedom.adapters.accessibility.android.matchesLiveReturnWindow
import com.freedom.adapters.social.momo.MomoAppDescriptor
import com.freedom.adapters.social.momo.MomoChatPageContract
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
    private val config: Config,
    private val accessibilityGateway: AccessibilityGateway,
    private val gesturePolicy: GestureApi,
    private val freshSnapshot: (WindowRef) -> AccessibilityTreeSnapshot?,
    private val resolveReturnSlot: (ReturnSource, WindowRef) -> ScreenRect?,
    private val greetingReturnMatcher: ((ReturnCandidateFacts) -> Boolean)? = null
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

    enum class ReturnSource { CHAT, PROFILE, GREETINGS, IMAGE, DETAIL, VIDEO, LOCATION, INTERCEPTION }

    data class ReturnTarget(val source: ReturnSource, val window: WindowRef, val bounds: ScreenRect)

    data class ReturnCandidateFacts(
        val node: AccessibilityNodeSnapshot,
        val parent: AccessibilityNodeSnapshot,
        val grandparent: AccessibilityNodeSnapshot?,
        val leftHeader: Boolean,
        val siblings: List<AccessibilityNodeSnapshot>
    )

    fun findPageReturnTarget(source: ReturnSource, window: WindowRef): ReturnTarget? {
        val slot = resolveReturnSlot(source, window)
        val tree = freshSnapshot(window) ?: return null
        val metrics = accessibilityGateway.displayMetrics()
        val display = ScreenRect(0, 0, metrics.widthPixels, metrics.heightPixels)
        return returnTarget(tree, source, display, slot, greetingReturnMatcher)
            ?.takeIf { accessibilityGateway.isWindowCurrent(window) }
    }

    fun submitPageReturn(
        target: ReturnTarget,
        commandId: String,
        ownerCurrent: () -> Boolean,
        sourceCurrent: () -> Boolean,
        onResult: (ActionDispatchFact) -> Unit
    ): GestureSubmission {
        val receipt = GestureTerminalReceipt(commandId, ownerCurrent)
        fun reject(): GestureSubmission {
            val result = GestureSubmission.DEFERRED_NOT_READY
            if (receipt.claimSubmission(result)) onResult(result.dispatchFact)
            return result
        }
        val liveWindow = accessibilityGateway.currentGestureWindow() ?: return reject()
        if (!ownerCurrent() || !matchesLiveReturnWindow(target.window, liveWindow) ||
            !accessibilityGateway.isWindowCurrent(target.window)) return reject()
        val metrics = accessibilityGateway.displayMetrics()
        val context = gesturePolicy.captureContext(target.window, metrics.toGestureCoordinateContext()) ?: return reject()
        val request = GestureIntentRequest(commandId, GestureIntent.Tap(target.bounds, target.bounds,
            90L, feedbackIntent = GestureFeedbackIntent.NAVIGATION_ENTRY),
            "返回 ${target.source.name}", context)
        val submission = runCatching {
            gesturePolicy.execute(request, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean =
                    receipt.isPending(commandId) && sourceCurrent() &&
                        findPageReturnTarget(target.source, target.window) == target

                override fun onResult(result: GestureExecutionResult) {
                    if (receipt.claimResult(result)) onResult(result.dispatchFact)
                }
            })
        }.getOrDefault(GestureSubmission.REJECTED)
        if (receipt.claimSubmission(submission)) onResult(submission.dispatchFact)
        return submission
    }

    companion object {
        /** Caller supplies a verified source page and a fresh, complete snapshot of its window. */
        internal fun returnTarget(
            snapshot: AccessibilityTreeSnapshot,
            source: ReturnSource,
            display: ScreenRect,
            detailSlot: ScreenRect? = null,
            greetingReturnMatcher: ((ReturnCandidateFacts) -> Boolean)? = null
        ): ReturnTarget? {
            val window = snapshot.window
            if (window.packageName != MomoAppDescriptor.PACKAGE_NAME || window.windowId < 0 ||
                snapshot.windowId != window.windowId || snapshot.truncated || snapshot.walkTruncated ||
                snapshot.depthTruncated || snapshot.timeBudgetExceeded || snapshot.stopReason != null
            ) return null
            val nodes = snapshot.nodes.filter { it.packageName == window.packageName && it.windowId == window.windowId }
            val byPath = nodes.associateBy { it.path.childIndices }
            if (byPath.size != nodes.size) return null
            val root = byPath[emptyList()]?.bounds ?: return null
            fun contains(outer: ScreenRect, inner: ScreenRect) =
                !inner.isEmpty && outer.left <= inner.left && outer.top <= inner.top &&
                    outer.right >= inner.right && outer.bottom >= inner.bottom
            fun leftHeader(bounds: ScreenRect) =
                bounds.right <= root.left + root.width / 3 && bounds.bottom <= root.top + root.height / 5
            val prefix = "${window.packageName}:id/"
            val found = nodes.singleOrNull { node ->
                val path = node.path.childIndices
                val parent = byPath[path.dropLast(1)]
                val grandparent = byPath[path.dropLast(2)]
                val greatGrandparent = byPath[path.dropLast(3)]
                if (path.isEmpty() || parent == null || !node.visible || !node.enabled || !node.clickable ||
                    !parent.visible || !parent.enabled || !contains(parent.bounds, node.bounds) ||
                    !contains(root, node.bounds) || !contains(display, node.bounds)
                ) return@singleOrNull false
                val image = node.className == "android.widget.ImageView"
                val button = node.className == "android.widget.ImageButton"
                fun siblings() = nodes.filter {
                    it !== node && it.visible && it.path.childIndices.dropLast(1) == parent.path.childIndices
                }
                val greetingFacts = ReturnCandidateFacts(
                    node = node, parent = parent, grandparent = grandparent,
                    leftHeader = leftHeader(node.bounds), siblings = siblings()
                )
                when (source) {
                    ReturnSource.CHAT -> button && leftHeader(node.bounds) &&
                        parent.viewId == MomoChatPageContract.CHAT_TOOLBAR_VIEW_ID &&
                        (1 until path.size).any { byPath[path.take(it)]?.viewId == prefix + "appbar_id" }
                    ReturnSource.PROFILE -> image && node.viewId == prefix + "iv_back" &&
                        parent.viewId == prefix + "rl_toolbar" && grandparent?.viewId == prefix + "toolbar_id" &&
                        greatGrandparent?.viewId == prefix + "collapsingToolbarLayout"
                    ReturnSource.GREETINGS -> button && node.viewId.isBlank() && leftHeader(node.bounds) &&
                        parent.viewId == prefix + "toolbar_id" && grandparent?.viewId == prefix + "appbar_id" &&
                        greetingReturnMatcher?.invoke(greetingFacts) == true
                    ReturnSource.IMAGE -> image && node.viewId == prefix + "include_feed_img_close" &&
                        parent.viewId == prefix + "include_feed_top" && parent.className == "android.widget.FrameLayout" &&
                        siblings().any { it.viewId == prefix + "include_feed_tv_index" }
                    ReturnSource.DETAIL -> image && node.viewId.isBlank() && node.bounds == detailSlot &&
                        parent.className.endsWith(".ViewGroup") && grandparent?.className == "android.widget.FrameLayout"
                    ReturnSource.VIDEO -> image && node.viewId.isBlank() && leftHeader(node.bounds) &&
                        parent.className.endsWith(".ViewGroup") && siblings().let { items ->
                            val tabs = items.singleOrNull { it.className == "android.widget.FrameLayout" &&
                                it.bounds.left >= node.bounds.right && nodes.filter { tab ->
                                    tab.visible && tab.viewId == prefix + "tab_title_lua" &&
                                        tab.path.childIndices.take(it.path.childIndices.size) == it.path.childIndices
                                }.mapNotNull { tab -> tab.text }.toSet().containsAll(setOf("关注", "广场"))
                            }
                            tabs != null && items.any { it.bounds.left >= tabs.bounds.right &&
                                nodes.any { buttonNode ->
                                    buttonNode.visible && buttonNode.viewId in setOf(prefix + "root_btn", prefix + "img_publish_state") &&
                                        buttonNode.path.childIndices.take(it.path.childIndices.size) == it.path.childIndices
                                }
                            }
                        }
                    ReturnSource.LOCATION -> image && node.bounds == detailSlot
                    ReturnSource.INTERCEPTION -> button && node.viewId.isBlank() && leftHeader(node.bounds)
                }
            } ?: return null
            return ReturnTarget(source, window, found.bounds)
        }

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
