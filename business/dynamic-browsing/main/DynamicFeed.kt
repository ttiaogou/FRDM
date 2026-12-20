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
    // The selected main tab and selected category prove the page, independently of action geometry.
    private fun selectedTabs(page: AccessibilityNodeInfo, owned: MutableSet<AccessibilityNodeInfo>,
                             requiredLabel: String): AccessibilityNodeInfo? {
        val home = page.findAccessibilityNodeInfosByViewId("$MOMO:id/home_page_layout").also { owned.addAll(it) }
            .singleOrNull { it.inWindow(page) && it.kind("ViewGroup") } ?: return null
        val mainTab = page.findAccessibilityNodeInfosByViewId("$MOMO:id/maintab_layout_nearby").also { owned.addAll(it) }
            .singleOrNull { it.inWindow(page) } ?: return null
        if (!mainTab.isSelected) return null
        val tabs = home.findAccessibilityNodeInfosByViewId("$MOMO:id/tablayout_id").also { owned.addAll(it) }
            .singleOrNull { it.inWindow(page) } ?: return null
        val active = tabs.findAccessibilityNodeInfosByViewId("$MOMO:id/tab_title").also { owned.addAll(it) }
            .singleOrNull { it.inWindow(page) && it.kind("TextView") && it.isSelected && !it.protected() } ?: return null
        val label = active.text?.toString()?.takeIf { it.isNotBlank() }
        if (label != null) return tabs.takeIf { label == requiredLabel }
        if (requiredLabel != "动态") return null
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
        return tabs.takeIf {
            first.findAccessibilityNodeInfosByViewId("$MOMO:id/tab_title").also { owned.addAll(it) }
                .any { it.inWindow(page) && it == active }
        }
    }

    private fun selected(page: AccessibilityNodeInfo, label: String): Boolean {
        if (activeBounds(page) == null) return false
        val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        return try { selectedTabs(page, owned, label) != null }
        catch (_: NodeUnavailable) { false }
        finally { owned.forEach { if (it !== page) it.recycle() } }
    }

    fun matches(page: AccessibilityNodeInfo): Boolean = selected(page, "动态")
    fun nearbySelected(page: AccessibilityNodeInfo): Boolean = selected(page, "附近")
    fun otherCategorySelected(page: AccessibilityNodeInfo): Boolean = selected(page, "AI小陌")

    fun nearbyControl(page: AccessibilityNodeInfo): Rect? {
        val bounds = activeBounds(page) ?: return null
        val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        return try {
            val tabs = selectedTabs(page, owned, "动态") ?: return null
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
