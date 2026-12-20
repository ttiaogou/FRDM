package com.freedom.business.dynamicbrowsing

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.swipeUp
import com.freedom.gesture.api.tap
import com.freedom.gesture.api.doubleTap
import com.freedom.ocr.OcrRecognition
import com.freedom.runtimelog.RuntimeLog
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.transactions.dynamic.dynamicHomeScrollRegion
import com.freedom.transactions.page.MOMO
import com.freedom.transactions.page.NodeUnavailable
import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.id
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.nativeActive
import com.freedom.transactions.page.overlappingControls
import com.freedom.transactions.page.protectedText
import com.freedom.transactions.page.subtract
import com.freedom.transactions.page.usable
import com.freedom.transactions.page.walkNodes
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.random.Random

class DynamicBrowsingBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean,
    private val ocr: OcrRecognition? = null
) {
    private var roundDurationMs: Long? = null
    private var started = 0L

    private fun AccessibilityNodeInfo.inHomeWindow(page: AccessibilityNodeInfo) =
        packageName?.toString() == MOMO && windowId == page.windowId

    private fun homeTabs(page: AccessibilityNodeInfo, owned: MutableSet<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        val home = page.findAccessibilityNodeInfosByViewId("$MOMO:id/home_page_layout").also { owned.addAll(it) }
            .singleOrNull { it.inHomeWindow(page) && it.kind("ViewGroup") } ?: return null
        return home.findAccessibilityNodeInfosByViewId("$MOMO:id/tablayout_id").also { owned.addAll(it) }
            .singleOrNull { it.inHomeWindow(page) }
    }

    @Suppress("DEPRECATION")
    private fun homeCategory(page: AccessibilityNodeInfo): String? {
        if (!nativeActive(page)) return null
        val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        return try {
            page.findAccessibilityNodeInfosByViewId("$MOMO:id/maintab_layout_nearby").also { owned.addAll(it) }
                .singleOrNull { it.inHomeWindow(page) && it.isSelected } ?: return null
            val tabs = homeTabs(page, owned) ?: return null
            val selected = tabs.findAccessibilityNodeInfosByViewId("$MOMO:id/tab_title").also { owned.addAll(it) }
                .singleOrNull { it.inHomeWindow(page) && it.kind("TextView") && it.isSelected && !it.protectedText() } ?: return null
            selected.text?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
            // Empty selected title: retain the existing first-tab dynamic fingerprint.
            var firstTab: AccessibilityNodeInfo? = null
            for (node in walkNodes(tabs, { it }, { it.inHomeWindow(page) && !it.protectedText() && !it.kind("EditText") }, { it.childCount }) { parent, index ->
                (parent.getChild(index) ?: throw NodeUnavailable()).also { owned.add(it) }
            }) {
                if (!node.inHomeWindow(page)) continue
                if (firstTab == null && node.kind("ActionBar\$Tab")) firstTab = node
                if (node.id("tab_title") && node.kind("TextView")) {
                    if (node != selected) return null
                    val first = firstTab ?: return null
                    return "动态".takeIf {
                        first.findAccessibilityNodeInfosByViewId("$MOMO:id/tab_title").also { owned.addAll(it) }.any { it == selected }
                    }
                }
            }
            null
        } catch (_: NodeUnavailable) { null }
        finally { owned.forEach { if (it !== page) it.recycle() } }
    }

    @Suppress("DEPRECATION")
    private fun nearbyControl(page: AccessibilityNodeInfo): Rect? {
        val window = activeBounds(page) ?: return null
        val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        return try {
            val tabs = homeTabs(page, owned)?.takeIf { it.usable() } ?: return null
            val title = tabs.findAccessibilityNodeInfosByViewId("$MOMO:id/tab_title").also { owned.addAll(it) }
                .singleOrNull { it.inHomeWindow(page) && it.kind("TextView") && !it.protectedText() &&
                    it.text?.toString() == "附近" && it.usable() && !it.isSelected } ?: return null
            var tab = title
            while (!tab.kind("ActionBar\$Tab")) {
                val parent = tab.parent ?: return null
                val repeated = owned.any { it == parent }
                owned.add(parent)
                if (repeated || !parent.inHomeWindow(page) || parent.protectedText() || parent.kind("EditText")) return null
                tab = parent
            }
            val box = tab.bounds
            if (!tab.usable() || tab.isSelected || !box.contains(title.bounds) ||
                !tabs.bounds.contains(box) || !window.contains(box)) return null
            val obstacles = overlappingControls(page, tab, box) ?: return null
            obstacles.fold(listOf(box)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
                .filter { it.width() > 2 && it.height() > 2 }
                .maxByOrNull { it.width().toLong() * it.height() }
        } finally { owned.forEach { if (it !== page) it.recycle() } }
    }

    fun admissionRejection(page: AccessibilityNodeInfo): String? =
        if (homeCategory(page) == "动态") null else "DYNAMIC_HOME_UNCONFIRMED"

    @Suppress("DEPRECATION")
    fun execute() {
        try {
            while (!Thread.currentThread().isInterrupted) {
                val page = service.rootInActiveWindow ?: return
                var owned: AccessibilityNodeInfo? = page
                try {
                    val category = homeCategory(page)
                    if (category != "动态") {
                        if (category != null || page.packageName?.toString()?.let { it != MOMO } == true)
                            roundDurationMs = null
                        return
                    }
                    if (roundDurationMs == null) {
                        roundDurationMs = random.nextLong(120_000L, 300_001L)
                        started = clock()
                        RuntimeLog.normal("动态首页", "阅读开始", "ROUND_STARTED")
                    }
                    if (clock() - started >= checkNotNull(roundDurationMs)) {
                        owned = null
                        finish(page)
                        return
                    }
                    val region = if (random.nextInt(100) < 70) dynamicHomeScrollRegion(page) else null
                    if (region != null) {
                        if (gesture.swipeUp(service, page, region, "dynamic-list-scroll") != GestureStatus.COMPLETED) {
                            roundDurationMs = null
                            return
                        }
                        continue
                    }
                    page.recycle()
                    owned = null
                    val result = createDynamicDetailTransaction(service, gesture, ocr,
                        sourceMatches = { homeCategory(it) == "动态" },
                        currentChange = currentChange, awaitChange = awaitChange).execute()
                    if (result == null) {
                        RuntimeLog.fault("动态首页", "详情结果", "详情事务未交付结果", service)
                        roundDurationMs = null
                        return
                    }
                    if (result.status != DynamicDetailTransaction.Result.Status.COMPLETED || !result.returnedToParent) {
                        roundDurationMs = null
                        return
                    }
                    if (result.reason != "ENTRY_TARGET_UNAVAILABLE") continue

                    // No content target: the original list rule falls back to a swipe.
                    val fresh = service.rootInActiveWindow ?: return
                    owned = fresh
                    if (homeCategory(fresh) != "动态") return
                    if (clock() - started >= checkNotNull(roundDurationMs)) {
                        owned = null
                        finish(fresh)
                        return
                    }
                    val fallback = dynamicHomeScrollRegion(fresh) ?: return
                    if (gesture.swipeUp(service, fresh, fallback, "dynamic-list-scroll") != GestureStatus.COMPLETED) {
                        roundDurationMs = null
                        return
                    }
                } finally { owned?.recycle() }
            }
        } catch (_: InterruptedException) {
            roundDurationMs = null
            Thread.currentThread().interrupt()
        }
    }

    /** Own the supplied root until the nearby click is complete. No other business is called. */
    @Suppress("DEPRECATION")
    private fun finish(page: AccessibilityNodeInfo) {
        val boundary = currentChange()
        try {
            val target = nearbyControl(page) ?: return
            roundDurationMs = null
            if (gesture.tap(service, page, target, description = "dynamic-exit-nearby") != GestureStatus.COMPLETED) return
        } finally { page.recycle() }
        var observed = boundary
        while (!Thread.currentThread().isInterrupted) {
            val before = currentChange()
            val fresh = service.rootInActiveWindow
            if (fresh != null) {
                try {
                    if (fresh.packageName?.toString()?.let { it != MOMO } == true) return
                    val category = homeCategory(fresh)
                    if (category != null && category != "动态" && category != "附近") return
                    if (category == "附近") {
                        val target = refreshControl(fresh)
                        if (target != null) {
                            if (gesture.doubleTap(service, fresh, target, description = "dynamic-exit-refresh") == GestureStatus.COMPLETED)
                                RuntimeLog.normal("动态首页", "业务退出", "刷新手势完成")
                            return
                        }
                    }
                } finally { fresh.recycle() }
            }
            if (before != observed) {
                observed = before
                continue
            }
            if (!awaitChange(observed, null)) return
            observed = currentChange()
        }
    }

    @Suppress("DEPRECATION")
    private fun refreshControl(page: AccessibilityNodeInfo): Rect? {
        val window = activeBounds(page) ?: return null
        val nodes = page.findAccessibilityNodeInfosByViewId("$MOMO:id/maintab_layout_nearby")
        return try {
            val tab = nodes.singleOrNull { it.inHomeWindow(page) && it.isSelected && it.usable() } ?: return null
            val box = tab.bounds
            if (!window.contains(box)) return null
            val obstacles = overlappingControls(page, tab, box) ?: return null
            obstacles.fold(listOf(box)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
                .filter { it.width() > 2 && it.height() > 2 }
                .maxByOrNull { it.width().toLong() * it.height() }
        } finally {
            Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>()).apply { addAll(nodes) }
                .forEach { if (it !== page) it.recycle() }
        }
    }
}
