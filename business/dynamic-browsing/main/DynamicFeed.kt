package com.freedom.business.dynamicbrowsing

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.runtime.api.PageSnapshot
import com.freedom.transactions.dynamic.dynamicContentRegions
import com.freedom.transactions.dynamic.intersect
import com.freedom.transactions.dynamic.valid
import com.freedom.transactions.dynamic.dynamicObstacles
import com.freedom.transactions.dynamic.subtract

private const val MOMO = "com.immomo.momo"

private fun NodeSnapshot.kind(name: String) = className?.substringAfterLast('.') == name
private fun NodeSnapshot.id(name: String) = viewId == "$MOMO:id/$name"
private fun NodeSnapshot.usable() = visibleToUser && enabled && bounds.valid()
private fun NodeSnapshot.nodes(): Sequence<NodeSnapshot> = sequence {
    yield(this@nodes)
    for (child in children) yieldAll(child.nodes())
}

/** A position is local to the current viewport, not an author/content identity. */
internal data class DynamicCard(val slot: Int, val bounds: ScreenBounds, val safeRegions: List<ScreenBounds>)

/** Only current-viewport movement evidence, never a visited-content key. */
internal data class FeedShape(val viewport: ScreenBounds, val rows: List<ScreenBounds>, val projection: List<Int>)

internal data class DynamicFeed(
    val viewport: ScreenBounds,
    val scrollRegion: ScreenBounds?,
    val cards: List<DynamicCard>,
    val shape: FeedShape,
    val forward: Boolean?,
    val scrollable: Boolean,
    val loading: Boolean
) {
    companion object {
        /** Admission deliberately does not depend on the existence or readability of any card. */
        fun read(page: PageSnapshot): DynamicFeed? {
            if (page.partialReason != null || !page.window.isActive || page.window.packageName != MOMO ||
                !page.window.bounds.valid() || page.nodes.nodes().any { it.truncated }) return null
            val root = page.nodes
            val home = root.nodes().singleOrNull { it.id("home_page_layout") && it.usable() } ?: return null
            val bottom = root.nodes().singleOrNull { it.id("maintab_bottom_container") && it.usable() } ?: return null
            val homeTab = bottom.nodes().singleOrNull { it.id("maintab_layout_nearby") && it.selected && it.usable() }
                ?: return null
            if (homeTab.nodes().none { it.id("tab_item_tv_label") && it.usable() }) return null
            val bar = home.nodes().singleOrNull { it.id("appbar_id") && it.usable() } ?: return null
            val tabs = bar.nodes().singleOrNull { it.id("tablayout_id") && it.usable() } ?: return null
            val titles = tabs.nodes().filter { it.id("tab_title") && it.usable() }.toList()
            val active = titles.singleOrNull { it.selected } ?: return null
            if (active.text?.takeIf { it.isNotBlank() }?.let { it != "动态" } == true) return null
            // Initial runtime evidence can omit text. The observed first tab and its
            // selected ActionBar tab supply a structural anchor, not a screen coordinate.
            val tabItems = tabs.nodes().filter { it.kind("ActionBar\$Tab") && it.usable() }.toList()
            if (titles.firstOrNull() !== active || tabItems.firstOrNull()?.let {
                    it.nodes().any { node -> node === active }
                } != true) return null
            val pager = home.nodes().singleOrNull { it.id("pagertabcontent") && it.kind("ViewPager") && it.usable() }
                ?: return null
            val visible = page.window.bounds.intersect(home.bounds)?.intersect(pager.bounds) ?: return null
            val listSpace = visible.intersect(ScreenBounds(visible.left, bar.bounds.bottom, visible.right, bottom.bounds.top))
                ?: return null
            // Descendant media may itself use a RecyclerView. Only the outer feed
            // list belongs to the page; nested content must not alter admission.
            fun outerLists(node: NodeSnapshot): Sequence<NodeSnapshot> = sequence {
                if (node.kind("RecyclerView")) yield(node)
                else for (child in node.children) yieldAll(outerLists(child))
            }
            val list = outerLists(pager).filter { it.usable() && it.bounds.intersect(listSpace) != null }
                .singleOrNull() ?: return null
            val viewport = list.bounds.intersect(listSpace) ?: return null
            val outside = dynamicObstacles(root, list, viewport)
            fun uncovered(rect: ScreenBounds): List<ScreenBounds> = outside.fold(listOf(rect)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
            val rows = list.children.filter { it.usable() && it.bounds.intersect(viewport) != null }
                .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            val cards = rows.mapIndexedNotNull { index, row ->
                val bounds = row.bounds.intersect(viewport) ?: return@mapIndexedNotNull null
                val areas = dynamicContentRegions(row).mapNotNull { it.intersect(bounds) }.flatMap(::uncovered)
                    .filter { it.right - it.left > 2 && it.bottom - it.top > 2 }
                if (areas.isEmpty()) null else DynamicCard(index, bounds, areas.distinct())
            }
            val scroll = uncovered(viewport).maxByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top) }
            return DynamicFeed(viewport, scroll, cards, FeedShape(viewport, rows.map { it.bounds }, rows.map { row ->
                    row.nodes().fold(1) { hash, node ->
                        31 * hash + listOf(node.className, node.bounds,
                            node.text.takeIf { node.clickable && node.kind("TextView") }).hashCode()
                    }
                }),
                list.canScrollForward, list.scrollable,
                list.nodes().any { it.kind("ProgressBar") && it.usable() })
        }

        fun confirmedDeparture(page: PageSnapshot): Boolean {
            if (page.partialReason != null || !page.window.isActive || page.nodes.nodes().any { it.truncated }) return false
            if (page.window.packageName != MOMO) return true
            val bottom = page.nodes.nodes().singleOrNull { it.id("maintab_bottom_container") && it.usable() }
            val homeTab = bottom?.nodes()?.singleOrNull { it.id("maintab_layout_nearby") && it.usable() }
            if (homeTab != null && !homeTab.selected && bottom.nodes().any { it.selected && it.usable() && it.id("tab_item_tv_label") }) return true
            val tabs = page.nodes.nodes().singleOrNull { it.id("tablayout_id") && it.usable() } ?: return false
            val titles = tabs.nodes().filter { it.id("tab_title") && it.usable() }.toList()
            return titles.singleOrNull { it.selected }?.let { it !== titles.firstOrNull() } == true
        }

    }
}
