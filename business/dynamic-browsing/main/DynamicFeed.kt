package com.freedom.business.dynamicbrowsing

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.dynamic.dynamicObstacles
import com.freedom.transactions.page.MOMO
import com.freedom.transactions.page.NodeUnavailable
import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.page.protectedText
import com.freedom.transactions.page.walkNodes
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.id
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.usable
import com.freedom.transactions.page.subtract
import java.util.Collections
import java.util.IdentityHashMap

private fun AccessibilityNodeInfo.protected() = protectedText() || kind("EditText")
private fun AccessibilityNodeInfo.inWindow(page: AccessibilityNodeInfo) =
    packageName?.toString() == MOMO && windowId == page.windowId

@Suppress("DEPRECATION")
internal object DynamicFeed {
    private fun tabs(page: AccessibilityNodeInfo, owned: MutableSet<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        val home = page.findAccessibilityNodeInfosByViewId("$MOMO:id/home_page_layout").also { owned.addAll(it) }
            .singleOrNull { it.inWindow(page) && it.kind("ViewGroup") } ?: return null
        return home.findAccessibilityNodeInfosByViewId("$MOMO:id/tablayout_id").also { owned.addAll(it) }
            .singleOrNull { it.inWindow(page) }
    }

    // Read the actual selected category once, without action geometry.
    private fun selectedCategory(page: AccessibilityNodeInfo, owned: MutableSet<AccessibilityNodeInfo>): String? {
        val mainTab = page.findAccessibilityNodeInfosByViewId("$MOMO:id/maintab_layout_nearby").also { owned.addAll(it) }
            .singleOrNull { it.inWindow(page) } ?: return null
        if (!mainTab.isSelected) return null
        val tabs = tabs(page, owned) ?: return null
        val active = tabs.findAccessibilityNodeInfosByViewId("$MOMO:id/tab_title").also { owned.addAll(it) }
            .singleOrNull { it.inWindow(page) && it.kind("TextView") && it.isSelected && !it.protected() } ?: return null
        active.text?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
        // Preserve the first-tab fallback; obtain both structural facts in one traversal.
        var firstTab: AccessibilityNodeInfo? = null
        var firstTitle: AccessibilityNodeInfo? = null
        for (node in walkNodes(tabs, { it }, { it.inWindow(page) && !it.protected() }, { it.childCount }) { parent, index ->
            (parent.getChild(index) ?: throw NodeUnavailable()).also { owned.add(it) }
        }) {
            if (!node.inWindow(page)) continue
            if (firstTab == null && node.kind("ActionBar\$Tab")) firstTab = node
            if (firstTitle == null && node.id("tab_title") && node.kind("TextView")) firstTitle = node
            if (firstTab != null && firstTitle != null) break
        }
        if (firstTitle != active) return null
        val first = firstTab ?: return null
        return "动态".takeIf {
            first.findAccessibilityNodeInfosByViewId("$MOMO:id/tab_title").also { owned.addAll(it) }
                .any { it.inWindow(page) && it == active }
        }
    }

    fun category(page: AccessibilityNodeInfo): String? {
        if (activeBounds(page) == null) return null
        val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        return try { selectedCategory(page, owned) }
        catch (_: NodeUnavailable) { null }
        finally { owned.forEach { if (it !== page) it.recycle() } }
    }

    fun matches(page: AccessibilityNodeInfo): Boolean = category(page) == "动态"

    /** The caller has already identified this root as the dynamic home. */
    fun nearbyControl(page: AccessibilityNodeInfo): Rect? {
        val bounds = activeBounds(page) ?: return null
        val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        return try {
            val tabs = tabs(page, owned) ?: return null
            if (!tabs.usable()) return null
            val tab = walkNodes(tabs, { it }, { it.inWindow(page) && !it.protected() }, { it.childCount }) { parent, index ->
                (parent.getChild(index) ?: throw NodeUnavailable()).also { owned.add(it) }
            }.singleOrNull { candidate ->
                candidate.inWindow(page) && candidate.kind("ActionBar\$Tab") && candidate.usable() && !candidate.isSelected &&
                    candidate.findAccessibilityNodeInfosByViewId("$MOMO:id/tab_title").also { owned.addAll(it) }.singleOrNull {
                        it.inWindow(page) && it.kind("TextView") && !it.protected() && it.text?.toString() == "附近" &&
                            it.usable() && !it.isSelected && candidate.bounds.contains(it.bounds)
                    } != null
            } ?: return null
            val box = tab.bounds
            if (!tabs.bounds.contains(box) || !bounds.contains(box)) return null
            val obstacles = dynamicObstacles(page, tab, box) ?: return null
            obstacles.fold(listOf(box)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
                .filter { it.width() > 2 && it.height() > 2 }
                .maxByOrNull { it.width().toLong() * it.height() }
        } catch (_: NodeUnavailable) { null }
        finally { owned.forEach { if (it !== page) it.recycle() } }
    }
}
