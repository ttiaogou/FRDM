package com.freedom.business.dynamicbrowsing

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.gesture.api.GestureApi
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
    private val awaitChange: (Long, Long?) -> Boolean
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
}
