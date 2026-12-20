package com.freedom.business.dynamicbrowsing

import com.freedom.runtimelog.RuntimeLog


import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.*
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.nativeActive
import com.freedom.transactions.page.MOMO
import com.freedom.transactions.page.NodeUnavailable
import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.id
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.protectedText
import com.freedom.transactions.page.subtract
import com.freedom.transactions.page.usable
import com.freedom.transactions.page.walkNodes
import com.freedom.transactions.page.overlappingControls
import java.util.Collections
import java.util.IdentityHashMap
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.transactions.dynamic.dynamicHomeEntryRegions
import com.freedom.transactions.dynamic.dynamicHomeScrollRegion
import java.util.UUID
import kotlin.random.Random

internal sealed interface ListStep {
    data object Reading : ListStep
    data object Scrolling : ListStep
    data object ActionUnconfirmed : ListStep
    data object Finishing : ListStep
    data object Waiting : ListStep
}

/** Each business owns the direct detail invocation and its own reading budget. */
class DynamicBrowsingBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean,
    private val createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(service, gesture, null, source, locate, currentChange = currentChange, awaitChange = awaitChange) }
) {


    private fun report(reason: String, nature: String = "NORMAL") {
        if (nature == "FAULT") RuntimeLog.fault("动态", "业务结果", reason, service)
        else RuntimeLog.normal("动态", "业务结果", reason)
    }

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

    private fun finishTask(reason: String = "ROUND_ABORTED", nature: String = "NORMAL") {
        if (roundDurationMs != null) report(reason, nature)

        roundDurationMs = null
    }

    internal fun advance(page: AccessibilityNodeInfo): ListStep {
        val category = homeCategory(page)
        if (roundDurationMs != null && departureConfirmed(page, category)) {
            finishTask("ROUND_DEFERRED")
            return ListStep.Waiting
        }
        if (category != "动态") return ListStep.Waiting
        if (roundDurationMs == null) {
            roundDurationMs = random.nextLong(120_000L, 300_001L)
            started = clock()
            report("ROUND_STARTED")
        }
        if (clock() - started >= checkNotNull(roundDurationMs)) return ListStep.Finishing
        if (random.nextInt(100) < 70) {
            val region = dynamicHomeScrollRegion(page)
            if (region != null) return scroll(page, region)
        }
        return ListStep.Reading
    }

    private fun scroll(page: AccessibilityNodeInfo, target: Rect): ListStep {
        val coordinates = gesture.coordinates() ?: return ListStep.Waiting
        RuntimeLog.normal("动态首页", "列表滑动目标", "滑动区域已识别")
        val actionId = UUID.randomUUID().toString()
        val request = GestureIntentRequest(
            actionId,
            GestureIntent.VerticalSwipe(ScreenRect(target.left, target.top, target.right, target.bottom),
                VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), "dynamic-list-scroll"
        )
        val result = gesture.submitDirect(service, page, request)
        if (result == GestureStatus.NOT_DISPATCHED) return ListStep.Waiting
        if (result != GestureStatus.COMPLETED) return ListStep.ActionUnconfirmed
        return ListStep.Scrolling
    }

    /** One exit action; the destination business owns its own admission. */
    @Suppress("DEPRECATION")
    private fun finish() {
        val page = service.rootInActiveWindow ?: run {
            finishTask("ROUND_DEFERRED")
            return
        }
        try {
            val category = homeCategory(page)
            if (category == "附近") {
                finishTask("ROUND_COMPLETE")
                return
            }
            if (category != "动态" || departureConfirmed(page, category)) {
                finishTask("ROUND_DEFERRED")
                return
            }
            val target = nearbyControl(page)
            if (target == null) {
                finishTask("ROUND_DEFERRED")
                return
            }
            RuntimeLog.normal("动态首页", "切换附近目标", "附近入口已识别")
            val status = gesture.tap(service, page, target)
            if (status != GestureStatus.COMPLETED) {
                finishTask("DYNAMIC_EXIT_ACTION_UNCONFIRMED")
                return
            }
        } finally {
            page.recycle()
        }
        finishTask("ROUND_EXIT_ACTION_COMPLETED")
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean =
        departureConfirmed(page, homeCategory(page))

    private fun departureConfirmed(page: AccessibilityNodeInfo, category: String?): Boolean =
        category == "附近" || category == "AI小陌" ||
            selectedMainTab(page)?.let { it != "maintab_layout_nearby" } == true


    @Suppress("DEPRECATION")
    fun execute() {
        while (true) {
            var owned: AccessibilityNodeInfo? = null
            try {
                val entry = service.rootInActiveWindow ?: return
                owned = entry
                if (entry.packageName?.toString()?.let { it != "com.immomo.momo" } == true) {
                    if (roundDurationMs != null) finishTask("ROUND_DEFERRED")
                    return
                }
                if (!nativeActive(entry)) return
                return when (advance(entry)) {
                    ListStep.Scrolling -> continue
                    ListStep.ActionUnconfirmed -> finishTask("ROUND_DEFERRED")
                    ListStep.Finishing -> finish()
                    ListStep.Waiting -> {
                        if (roundDurationMs != null && clock() - started >= checkNotNull(roundDurationMs)) finish()
                        else Unit
                    }
                    ListStep.Reading -> {
                        val child = createDetail({ homeCategory(it) == "动态" }) { page ->
                            dynamicHomeEntryRegions(page, random)
                        }
                        entry.recycle()
                        owned = null
                        val result = child.execute(::departureConfirmed) ?: run {
                            RuntimeLog.fault("动态首页", "首页任务中断", "详情事务未交付结果", service)
                            finishTask("ROUND_DEFERRED")
                            return
                        }
                        if (!result.returnedToParent) {
                            RuntimeLog.normal("动态首页", "首页任务中断", "childReturnResult=false; status=${result.status}; reason=${result.reason}")
                            finishTask("ROUND_DEFERRED")
                            return
                        }
                        if (result.reason == "ENTRY_TARGET_UNAVAILABLE") {
                            if (roundDurationMs != null && clock() - started >= checkNotNull(roundDurationMs)) {
                                finish()
                                return
                            }
                            val fresh = service.rootInActiveWindow ?: return
                            owned = fresh
                            if (homeCategory(fresh) != "动态") return
                            val region = dynamicHomeScrollRegion(fresh) ?: return
                            when (scroll(fresh, region)) {
                                ListStep.Scrolling -> continue
                                ListStep.ActionUnconfirmed -> finishTask("ROUND_DEFERRED")
                                else -> Unit
                            }
                            return
                        }
                        continue
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                finishTask()
                return
            } finally {
                owned?.recycle()
            }
        }
    }
}
