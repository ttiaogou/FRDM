package com.freedom.business.nearbybrowse

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.runtime.api.PageSnapshot

private const val MOMO = "com.immomo.momo"

private fun NodeSnapshot.kind(name: String) = className?.substringAfterLast('.') == name
private fun NodeSnapshot.id(name: String) = viewId == "$MOMO:id/$name"

private fun NodeSnapshot.nodes(): Sequence<NodeSnapshot> = sequence {
    yield(this@nodes)
    for (child in children) yieldAll(child.nodes())
}

/** Nearby owns only its entry identity. No candidate, gesture or child-page condition is admission. */
internal object NearbyPage {
    fun matches(page: PageSnapshot): Boolean {
        if (page.partialReason != null || !page.window.isActive || page.window.packageName != MOMO ||
            page.nodes.nodes().any { it.truncated }) return false

        val nodes = page.nodes.nodes().toList()
        val home = nodes.singleOrNull { it.id("home_page_layout") && it.kind("ViewGroup") } ?: return false
        val mainTab = nodes.singleOrNull { it.id("maintab_layout_nearby") && it.kind("FrameLayout") }
            ?: return false
        if (!mainTab.selected) return false

        val appBar = home.nodes().singleOrNull { it.id("appbar_id") } ?: return false
        val tabs = appBar.nodes().singleOrNull { it.id("tablayout_id") } ?: return false
        val selected = tabs.nodes().singleOrNull {
            it.id("tab_title") && it.kind("TextView") && it.selected
        } ?: return false
        if (selected.text != "附近") return false

        val pager = home.nodes().singleOrNull { it.id("pagertabcontent") && it.kind("ViewPager") }
            ?: return false
        val listRoot = pager.children.singleOrNull { it.id("view_root") && it.kind("FrameLayout") }
            ?: return false

        // The outer nearby list is under this page's root, not a neighboring or nested media list.
        fun outerLists(node: NodeSnapshot): Sequence<NodeSnapshot> = sequence {
            if (node.kind("RecyclerView")) yield(node)
            else for (child in node.children) yieldAll(outerLists(child))
        }
        return outerLists(listRoot).singleOrNull() != null
    }
}
