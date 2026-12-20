package com.freedom.business.dynamicbrowsing

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.dynamic.dynamicObstacles
import com.freedom.transactions.page.MOMO
import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.page.protectedText
import com.freedom.transactions.page.walkNodes
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.id
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.usable
import com.freedom.transactions.page.subtract

private fun AccessibilityNodeInfo.protected() = protectedText() || kind("EditText")

/** Local ownership of the requested home/tab/list references. No page tree is materialized. */
@Suppress("DEPRECATION")
internal class HomeRead(private val root: AccessibilityNodeInfo) : AutoCloseable {
    class Unavailable : RuntimeException()
    private val owned = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun accept(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        if (node !== root) owned.add(node)
        if (node.packageName?.toString() != MOMO || node.windowId != root.windowId) throw Unavailable()
        return node
    }
    fun find(scope: AccessibilityNodeInfo, id: String): List<AccessibilityNodeInfo> {
        val found = scope.findAccessibilityNodeInfosByViewId("$MOMO:id/$id")
        found.forEach { if (it !== root) owned.add(it) }
        if (found.any { it.packageName?.toString() != MOMO || it.windowId != root.windowId }) throw Unavailable()
        return found
    }
    fun walk(scope: AccessibilityNodeInfo, descend: (AccessibilityNodeInfo) -> Boolean = { true }): Sequence<AccessibilityNodeInfo> {
        return walkNodes(scope, identity = { it },
            descend = { !it.protected() && descend(it) },
            childCount = { it.childCount },
            child = { parent, index -> accept(parent.getChild(index) ?: throw Unavailable()) },
            failure = { Unavailable() })
    }
    override fun close() { owned.forEach { it.recycle() } }
}

internal object DynamicFeed {
    // The selected main tab and selected category prove the page, independently of action geometry.
    private fun selectedTabs(page: AccessibilityNodeInfo, read: HomeRead, requiredLabel: String): AccessibilityNodeInfo? {
        val home = read.find(page, "home_page_layout").singleOrNull { it.kind("ViewGroup") } ?: return null
        val mainTab = read.find(page, "maintab_layout_nearby").singleOrNull() ?: return null
        if (!mainTab.isSelected) return null
        val tabs = read.find(home, "tablayout_id").singleOrNull() ?: return null
        val titles = read.find(tabs, "tab_title").filter { it.kind("TextView") }
        val active = titles.singleOrNull { it.isSelected && !it.protected() } ?: return null
        val label = active.text?.toString()?.takeIf { it.isNotBlank() }
        if (label != null) {
            if (label != requiredLabel) return null
        } else {
            if (requiredLabel != "动态") return null
            val first = read.walk(tabs).firstOrNull { it.kind("ActionBar\$Tab") } ?: return null
            if (read.walk(tabs).firstOrNull { it.id("tab_title") && it.kind("TextView") } != active ||
                read.find(first, "tab_title").none { it == active }) return null
        }
        return tabs
    }

    private fun selected(page: AccessibilityNodeInfo, label: String): Boolean {
        if (activeBounds(page) == null) return false
        return try { HomeRead(page).use { selectedTabs(page, it, label) != null } }
        catch (_: HomeRead.Unavailable) { false }
    }

    fun matches(page: AccessibilityNodeInfo): Boolean = selected(page, "动态")
    fun nearbySelected(page: AccessibilityNodeInfo): Boolean = selected(page, "附近")
    fun otherCategorySelected(page: AccessibilityNodeInfo): Boolean = selected(page, "AI小陌")

    fun nearbyControl(page: AccessibilityNodeInfo): Rect? {
        val bounds = activeBounds(page) ?: return null
        return try {
            HomeRead(page).use { read ->
                val tabs = selectedTabs(page, read, "动态") ?: return@use null
                if (!tabs.usable()) return@use null
                val tab = read.walk(tabs).singleOrNull { candidate ->
                    candidate.kind("ActionBar\$Tab") && candidate.usable() && !candidate.isSelected &&
                        read.find(candidate, "tab_title").singleOrNull {
                            it.kind("TextView") && !it.protected() && it.text?.toString() == "附近" &&
                                it.usable() && !it.isSelected && candidate.bounds.contains(it.bounds)
                        } != null
                } ?: return@use null
                val box = tab.bounds
                if (!tabs.bounds.contains(box) || !bounds.contains(box)) return@use null
                val obstacles = dynamicObstacles(page, tab, box) ?: return@use null
                obstacles.fold(listOf(box)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
                    .filter { it.width() > 2 && it.height() > 2 }
                    .maxByOrNull { it.width().toLong() * it.height() }
            }
        } catch (_: HomeRead.Unavailable) { null }
    }
}
