package com.freedom.business.dynamicbrowsing

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.edgeBack
import com.freedom.gesture.api.swipeUp
import com.freedom.gesture.api.tap
import com.freedom.ocr.OcrRecognition
import com.freedom.runtimelog.RuntimeLog
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.dynamicContentRegions
import com.freedom.transactions.page.PageTree
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.visibleRegion
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.transactions.page.homeList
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
import com.freedom.transactions.page.selectedMainTab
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
    private val ocr: OcrRecognition? = null
) {
    private var roundDurationMs: Long? = null
    private var started = 0L

    private fun AccessibilityNodeInfo.inHomeWindow(page: AccessibilityNodeInfo) =
        packageName?.toString() == MOMO && windowId == page.windowId

    private fun homeTabs(page: AccessibilityNodeInfo, owned: MutableSet<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        return page.findAccessibilityNodeInfosByViewId("$MOMO:id/tablayout_id").also { owned.addAll(it) }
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
            safeControlRegion(page, tab, box)
        } finally { owned.forEach { if (it !== page) it.recycle() } }
    }

    @Suppress("DEPRECATION")
    private fun dynamicHomeScrollRegion(page: AccessibilityNodeInfo): Rect? {
        val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        return try {
            val (list, viewport, outside) = homeList(page, owned) ?: return null
            if (!list.isEnabled) return null
            outside.fold(listOf(viewport)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
                .maxByOrNull { it.width().toLong() * it.height() }
        } catch (_: NodeUnavailable) { null }
        finally { owned.forEach { if (it !== page) it.recycle() } }
    }

    /** Select and calculate one actual card's entry regions, without a cross-visit card credential. */
    @Suppress("DEPRECATION")
    private fun dynamicEntryRegions(page: AccessibilityNodeInfo, random: Random): List<Rect>? {
        val tree = PageTree.read(page) ?: return emptyList()
        var selected: List<Rect>? = null
        var count = 0
        return try {
            val pager = (tree.find("pagertabcontent") ?: return emptyList()).singleOrNull {
                it.kind == "ViewPager" && it.node.visibleRegion()
            } ?: return null
            val list = tree.walk(pager) { it.node.isVisibleToUser && !it.node.kind("RecyclerView") }.singleOrNull {
                it.kind == "RecyclerView" && it.node.visibleRegion() && it.node.bounds.intersection(pager.node.bounds) != null
            } ?: return null
            for (entry in tree.walk(list) { it === list }.drop(1)) {
                val node = entry.node
                if (!node.kind("FrameLayout") || !node.usable() || node.protectedText()) continue
                val viewport = entry.parents.fold(node.bounds.intersection(tree.window)) { region, parent ->
                    region?.intersection(parent.bounds)
                } ?: continue
                val regions = dynamicContentRegions(node).mapNotNull { it.intersection(viewport) }
                if (regions.isEmpty()) continue
                val outside = overlappingControls(page, node, viewport) ?: return emptyList()
                val safe = regions.flatMap { region ->
                    outside.fold(listOf(region)) { areas, cut -> areas.flatMap { it.subtract(cut) } }
                }.filter { it.width() > 2 && it.height() > 2 }.distinct()
                if (safe.isNotEmpty() && random.nextInt(++count) == 0) selected = safe
            }
            selected
        } catch (_: NodeUnavailable) { emptyList() }
        finally { tree.close() }
    }

    @Suppress("DEPRECATION")
    fun execute() {
        // 同一次阻断只尝试一次；正常动作推进后才允许新的恢复。
        var recoveryAttempted = false
        try {
            while (!Thread.currentThread().isInterrupted) {
                val page = service.rootInActiveWindow ?: run {
                    if (recoveryAttempted) {
                        roundDurationMs = null
                        RuntimeLog.fault("动态首页", "恢复结果", "ROOT_UNAVAILABLE")
                    }
                    return
                }
                var owned: AccessibilityNodeInfo? = page
                try {
                    val category = homeCategory(page)
                    if (category != "动态") {
                        if (category != null || page.packageName?.toString() != MOMO ||
                            selectedMainTab(page)?.let { it != "maintab_layout_nearby" } == true) {
                            roundDurationMs = null
                            return
                        }
                        if (roundDurationMs != null && !recoveryAttempted && nativeActive(page)) {
                            recoveryAttempted = true
                            gesture.edgeBack(service, page, description = "dynamic-home-unexpected-recovery")
                            continue
                        }
                        if (recoveryAttempted) {
                            RuntimeLog.fault("动态首页", "恢复结果", "HOME_RECOVERY_UNCONFIRMED")
                            roundDurationMs = null
                        }
                        return
                    }
                    if (roundDurationMs == null) {
                        val target = refreshControl(page) ?: return
                        if (gesture.tap(service, page, target, description = "dynamic-entry-refresh") != GestureStatus.COMPLETED) return
                        roundDurationMs = random.nextLong(120_000L, 300_001L)
                        started = clock()
                        RuntimeLog.normal("动态首页", "阅读开始", "ROUND_STARTED")
                        continue
                    }
                    if (clock() - started >= checkNotNull(roundDurationMs)) {
                        owned = null
                        finish(page)
                        return
                    }
                    val scrollFirst = random.nextInt(100) < 70
                    var region = if (scrollFirst) dynamicHomeScrollRegion(page) else null
                    if (region == null) {
                        val targets = dynamicEntryRegions(page, random)
                        if (!targets.isNullOrEmpty()) {
                            RuntimeLog.normal("动态首页", "入口目标", "内容区域已识别")
                            val status = gesture.tap(service, page, targets.random(random))
                            if (status != GestureStatus.COMPLETED)
                                RuntimeLog.normal("动态首页", "入口动作结果", status.name)
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            owned = null
                            page.recycle()
                            val result = createDynamicDetailTransaction(service, gesture, ocr).execute { current -> homeCategory(current) == "动态" }
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            if (!result.returnedToParent) {
                                roundDurationMs = null
                                return
                            }
                            if (result.status == DynamicDetailTransaction.Result.Status.COMPLETED)
                                recoveryAttempted = false
                            continue
                        }
                        if (clock() - started >= checkNotNull(roundDurationMs)) {
                            owned = null
                            finish(page)
                            return
                        }
                        if (!scrollFirst) region = dynamicHomeScrollRegion(page)
                        if (region == null) {
                            if (!recoveryAttempted && nativeActive(page)) {
                                recoveryAttempted = true
                                gesture.edgeBack(service, page, description = "dynamic-home-unexpected-recovery")
                                continue
                            }
                            RuntimeLog.fault("动态首页", "入口目标", "HOME_ACTION_REGION_UNAVAILABLE")
                            roundDurationMs = null
                            return
                        }
                    }
                    if (gesture.swipeUp(service, page, region, "dynamic-list-scroll") != GestureStatus.COMPLETED) {
                        roundDurationMs = null
                        return
                    }
                    recoveryAttempted = false
                } finally { owned?.recycle() }
            }
        } catch (_: InterruptedException) {
            roundDurationMs = null
            Thread.currentThread().interrupt()
        } finally {
            if (recoveryAttempted || Thread.currentThread().isInterrupted) roundDurationMs = null
        }
    }

    /** Own the supplied root until the nearby click is complete. No other business is called. */
    @Suppress("DEPRECATION")
    private fun finish(page: AccessibilityNodeInfo) {
        try {
            roundDurationMs = null
            val target = nearbyControl(page) ?: return
            if (gesture.tap(service, page, target, description = "dynamic-exit-nearby") != GestureStatus.COMPLETED) return
        } finally { page.recycle() }
    }

    @Suppress("DEPRECATION")
    private fun refreshControl(page: AccessibilityNodeInfo): Rect? {
        val window = activeBounds(page) ?: return null
        val nodes = page.findAccessibilityNodeInfosByViewId("$MOMO:id/maintab_layout_nearby")
        return try {
            val tab = nodes.singleOrNull { it.inHomeWindow(page) && it.usable() } ?: return null
            val box = tab.bounds
            if (!window.contains(box)) return null
            safeControlRegion(page, tab, box)
        } finally {
            Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>()).apply { addAll(nodes) }
                .forEach { if (it !== page) it.recycle() }
        }
    }

    private fun safeControlRegion(page: AccessibilityNodeInfo, target: AccessibilityNodeInfo, box: Rect): Rect? =
        overlappingControls(page, target, box)?.fold(listOf(box)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
            ?.filter { it.width() > 2 && it.height() > 2 }
            ?.maxByOrNull { it.width().toLong() * it.height() }
}
