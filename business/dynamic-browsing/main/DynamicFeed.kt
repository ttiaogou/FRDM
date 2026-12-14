package com.freedom.business.dynamicbrowsing

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.runtime.api.PageSnapshot
import com.freedom.transactions.dynamic.dynamicContentRegions
import com.freedom.transactions.dynamic.dynamicObstacles
import com.freedom.transactions.dynamic.valid

private const val MOMO = "com.immomo.momo"

private fun NodeSnapshot.kind(name: String) = className?.substringAfterLast('.') == name
private fun NodeSnapshot.id(name: String) = viewId == "$MOMO:id/$name"
private fun NodeSnapshot.visibleRegion() = visibleToUser && bounds.valid()
private fun NodeSnapshot.usable() = visibleRegion() && enabled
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
    /** Reconfirm only the selected row in this viewport. Never match a different slot
     * or reuse old touch geometry, and never turn this evidence into content history. */
    fun regionsFor(selected: DynamicCard, selectedShape: FeedShape): List<ScreenBounds>? {
        val slot = selected.slot
        val previousRow = selectedShape.rows.getOrNull(slot) ?: return null
        val previousProjection = selectedShape.projection.getOrNull(slot) ?: return null
        if (shape.rows.getOrNull(slot) != previousRow ||
            shape.projection.getOrNull(slot) != previousProjection
        ) {
            return if (loading) emptyList() else null
        }
        return cards.singleOrNull { it.slot == slot }?.safeRegions.orEmpty()
    }

    /** Local structural projection of one sample, never a retained page cache. */
    internal class HomeScope(
        private val page: PageSnapshot,
        val nodes: List<NodeSnapshot>,
        private val pager: NodeSnapshot,
        val category: String
    ) {
        fun read(): DynamicFeed? = DynamicFeed.read(page, pager, nodes)
    }

    companion object {
        // The selected main tab and selected dynamic category establish the
        // foreground business, not the usability of their controls.
        fun homeScope(page: PageSnapshot): HomeScope? {
            if (!page.window.isActive || page.window.packageName != MOMO) return null
            val nodes = page.nodes.nodes().toList()
            if (page.partialReason != null) {
                if (page.partialReason != ReadRejection.BUDGET_FIELD || page.sampledRevisionsUnchanged != true ||
                    page.nodes.subtreeStructureComplete != true || nodes.any {
                        it.childGaps.isNotEmpty() || it.viewIdRead != FieldRead.COMPLETE
                    } || nodes.none { it.classNameRead == FieldRead.TRUNCATED ||
                        it.textRead == FieldRead.TRUNCATED || it.contentDescriptionRead == FieldRead.TRUNCATED }
                ) return null
            } else if (nodes.any { it.truncated }) return null
            if (page.partialReason != null && nodes.any {
                    it.id("home_page_layout") && it.classNameRead != FieldRead.COMPLETE
                }) return null
            val home = nodes.singleOrNull { it.id("home_page_layout") && it.kind("ViewGroup") } ?: return null
            val mainTab = nodes.singleOrNull { it.id("maintab_layout_nearby") } ?: return null
            if (!mainTab.selected) return null
            val tabs = home.nodes().singleOrNull { it.id("tablayout_id") } ?: return null
            if (page.partialReason != null && (tabs.nodes().any {
                    it.id("tab_title") && it.selected && it.classNameRead != FieldRead.COMPLETE
                } || home.nodes().any { it.id("pagertabcontent") && it.classNameRead != FieldRead.COMPLETE })
            ) return null
            val titles = tabs.nodes().filter { it.id("tab_title") && it.kind("TextView") }.toList()
            val active = titles.singleOrNull { it.selected } ?: return null
            if (page.partialReason != null && active.textRead != FieldRead.COMPLETE) return null
            val label = active.text?.takeIf { it.isNotBlank() }
            if (label != null) {
                if (label != "动态" && label != "附近") return null
            } else {
                if (page.partialReason != null) return null
                // A textless snapshot still has the observed selected first-tab structure.
                val firstTab = tabs.nodes().firstOrNull { it.kind("ActionBar\$Tab") }
                if (titles.firstOrNull() !== active || firstTab?.nodes()?.any { it === active } != true) return null
            }
            val pager = home.nodes().singleOrNull { it.id("pagertabcontent") && it.kind("ViewPager") }
                ?: return null
            return HomeScope(page, nodes, pager, label ?: "动态")
        }

        fun matches(page: PageSnapshot): Boolean = homeScope(page)?.category == "动态"

        // Navigation arrival only; nearby's future business owns its own admission.
        fun nearbySelected(page: PageSnapshot): Boolean = homeScope(page)?.category == "附近"

        fun nearbyControl(page: PageSnapshot): ScreenBounds? {
            val scope = homeScope(page)?.takeIf { it.category == "动态" } ?: return null
            val home = scope.nodes.singleOrNull { it.id("home_page_layout") } ?: return null
            val tabs = home.nodes().singleOrNull { it.id("tablayout_id") && it.usable() } ?: return null
            if (page.partialReason != null && tabs.nodes().any {
                    it.classNameRead != FieldRead.COMPLETE ||
                        it.id("tab_title") && it.kind("TextView") && it.textRead != FieldRead.COMPLETE
                }) return null
            val tab = tabs.nodes().singleOrNull { candidate ->
                candidate.kind("ActionBar\$Tab") && candidate.usable() && candidate.clickable &&
                    !candidate.selected && candidate.nodes().singleOrNull {
                        it.id("tab_title") && it.kind("TextView") && it.text == "附近" &&
                            it.usable() && !it.selected && candidate.bounds.intersect(it.bounds) == it.bounds
                    } != null
            } ?: return null
            val region = tab.bounds.intersect(tabs.bounds)?.intersect(page.window.bounds) ?: return null
            if (region != tab.bounds) return null
            val obstacles = dynamicObstacles(page.nodes, tab, region) ?: return null
            return obstacles.fold(listOf(region)) { areas, cut ->
                areas.flatMap { it.subtract(cut) }
            }.filter { it.right - it.left > 2 && it.bottom - it.top > 2 }
                .maxByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top) }
        }

        /** Operational geometry; absence never revokes the structural page identity. */
        fun read(page: PageSnapshot): DynamicFeed? = homeScope(page)?.takeIf { it.category == "动态" }?.read()

        private fun read(page: PageSnapshot, pager: NodeSnapshot, nodes: List<NodeSnapshot>): DynamicFeed? {
            // The outer-list search, card roles and viewport projection actually
            // consume types throughout the pager. They do not consume other branches' classes.
            if (page.partialReason != null && pager.nodes().any { it.classNameRead != FieldRead.COMPLETE }) return null
            val root = page.nodes
            val w = page.window.bounds.takeIf(ScreenBounds::valid) ?: return null
            val visible = pager.bounds.intersect(w) ?: return null
            val bar = nodes.singleOrNull { it.id("appbar_id") && it.visibleRegion() }
            val bottom = nodes.singleOrNull { it.id("maintab_bottom_container") && it.visibleRegion() }
            val listSpace = visible.intersect(ScreenBounds(visible.left, bar?.bounds?.bottom ?: visible.top,
                visible.right, bottom?.bounds?.top ?: visible.bottom)) ?: return null
            // Descendant media may itself use a RecyclerView. Only the outer feed
            // list belongs to the page; nested content must not alter admission.
            fun outerLists(node: NodeSnapshot): Sequence<NodeSnapshot> = sequence {
                if (node.kind("RecyclerView")) yield(node)
                else for (child in node.children) yieldAll(outerLists(child))
            }
            val list = outerLists(pager).filter { it.visibleRegion() && it.bounds.intersect(listSpace) != null }
                .singleOrNull() ?: return null
            val viewport = list.bounds.intersect(listSpace) ?: return null
            val outside = dynamicObstacles(root, list, viewport) ?: return null
            fun uncovered(rect: ScreenBounds): List<ScreenBounds> = outside.fold(listOf(rect)) { regions, cut ->
                regions.flatMap { it.subtract(cut) }
            }
            val rows = list.children.filter { it.visibleRegion() && it.bounds.intersect(viewport) != null }
                .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            // Only the original projected rows consume clickable text.
            if (page.partialReason != null && rows.any { row ->
                    row.nodes().any { it.clickable && it.kind("TextView") && it.textRead != FieldRead.COMPLETE }
                }) return null
            val cards = rows.mapIndexedNotNull { index, row ->
                val bounds = row.bounds.intersect(viewport) ?: return@mapIndexedNotNull null
                if (!row.usable()) return@mapIndexedNotNull null
                val areas = dynamicContentRegions(row).mapNotNull { it.intersect(bounds) }.flatMap(::uncovered)
                    .filter { it.right - it.left > 2 && it.bottom - it.top > 2 }
                if (areas.isEmpty()) null else DynamicCard(index, bounds, areas.distinct())
            }
            val scroll = if (list.enabled && list.scrollable)
                uncovered(viewport).maxByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top) } else null
            return DynamicFeed(viewport, scroll, cards, FeedShape(viewport, rows.map { it.bounds }, rows.map { row ->
                    row.nodes().fold(1) { hash, node ->
                        31 * hash + listOf(node.className, node.bounds,
                            node.text.takeIf { node.clickable && node.kind("TextView") }).hashCode()
                    }
                }),
                list.canScrollForward.takeIf { list.enabled }, list.scrollable && list.enabled,
                list.nodes().any { it.kind("ProgressBar") && it.visibleRegion() })
        }

    }
}
