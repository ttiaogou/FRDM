package com.freedom.business.dynamicbrowsing

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.runtime.api.PageSnapshot

private const val MOMO = "com.immomo.momo"

internal fun ScreenBounds.valid() = left < right && top < bottom
internal fun ScreenBounds.intersect(b: ScreenBounds): ScreenBounds? =
    ScreenBounds(maxOf(left, b.left), maxOf(top, b.top), minOf(right, b.right), minOf(bottom, b.bottom))
        .takeIf { it.valid() }

internal fun ScreenBounds.subtract(b: ScreenBounds): List<ScreenBounds> {
    val i = intersect(b) ?: return listOf(this)
    return listOf(
        ScreenBounds(left, top, right, i.top),
        ScreenBounds(left, i.bottom, right, bottom),
        ScreenBounds(left, i.top, i.left, i.bottom),
        ScreenBounds(i.right, i.top, right, i.bottom)
    ).filter { it.valid() }
}

private fun NodeSnapshot.kind(name: String) = className?.substringAfterLast('.') == name
private fun NodeSnapshot.id(name: String) = viewId == "$MOMO:id/$name"
private fun NodeSnapshot.visibleRegion() = visibleToUser && bounds.valid()
private fun NodeSnapshot.usable() = visibleRegion() && enabled
private fun NodeSnapshot.nodes(): Sequence<NodeSnapshot> = sequence {
    yield(this@nodes)
    for (child in children) yieldAll(child.nodes())
}
private fun NodeSnapshot.control() = clickable || longClickable || editable || password || hasClickAction == true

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
        // The selected main tab and selected dynamic category establish the
        // foreground business, not the usability of their controls.
        private fun homePager(page: PageSnapshot): NodeSnapshot? {
            if (page.partialReason != null || !page.window.isActive || page.window.packageName != MOMO ||
                page.nodes.nodes().any { it.truncated }) return null
            val nodes = page.nodes.nodes().toList()
            val home = nodes.singleOrNull { it.id("home_page_layout") && it.kind("ViewGroup") } ?: return null
            val mainTab = nodes.singleOrNull { it.id("maintab_layout_nearby") } ?: return null
            if (!mainTab.selected) return null
            val tabs = home.nodes().singleOrNull { it.id("tablayout_id") } ?: return null
            val titles = tabs.nodes().filter { it.id("tab_title") && it.kind("TextView") }.toList()
            val active = titles.singleOrNull { it.selected } ?: return null
            val label = active.text?.takeIf { it.isNotBlank() }
            if (label != null) {
                if (label != "动态") return null
            } else {
                // A textless snapshot still has the observed selected first-tab structure.
                val firstTab = tabs.nodes().firstOrNull { it.kind("ActionBar\$Tab") }
                if (titles.firstOrNull() !== active || firstTab?.nodes()?.any { it === active } != true) return null
            }
            return home.nodes().singleOrNull { it.id("pagertabcontent") && it.kind("ViewPager") }
        }

        fun matches(page: PageSnapshot): Boolean = homePager(page) != null

        /** Operational geometry; absence never revokes the structural page identity. */
        fun read(page: PageSnapshot): DynamicFeed? {
            val pager = homePager(page) ?: return null
            val root = page.nodes
            val w = page.window.bounds.takeIf(ScreenBounds::valid) ?: return null
            val visible = pager.bounds.intersect(w) ?: return null
            val bar = root.nodes().singleOrNull { it.id("appbar_id") && it.visibleRegion() }
            val bottom = root.nodes().singleOrNull { it.id("maintab_bottom_container") && it.visibleRegion() }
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
            // Known controls outside the list can cover its visible area. Ancestors of the
            // list are not overlays; window-level occlusion is checked again by runtime.
            val outside = mutableListOf<ScreenBounds>()
            fun outsideList(n: NodeSnapshot) {
                if (n === list) return
                if (n.visibleRegion() && n.control() && n.nodes().none { it === list }) {
                    n.bounds.intersect(viewport)?.let(outside::add)
                    return
                }
                n.children.forEach(::outsideList)
            }
            outsideList(root)
            fun uncovered(rect: ScreenBounds): List<ScreenBounds> = outside.fold(listOf(rect)) { regions, cut ->
                regions.flatMap { it.subtract(cut) }
            }
            val rows = list.children.filter { it.visibleRegion() && it.bounds.intersect(viewport) != null }
                .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            val cards = rows.mapIndexedNotNull { index, row ->
                val bounds = row.bounds.intersect(viewport) ?: return@mapIndexedNotNull null
                if (!row.usable()) return@mapIndexedNotNull null
                val areas = contentRegions(row).mapNotNull { it.intersect(bounds) }.flatMap(::uncovered)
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

        fun confirmedDeparture(page: PageSnapshot): Boolean {
            if (page.partialReason != null || !page.window.isActive || page.nodes.nodes().any { it.truncated }) return false
            if (page.window.packageName != MOMO) return true
            val bottom = page.nodes.nodes().singleOrNull { it.id("maintab_bottom_container") }
            val homeTab = bottom?.nodes()?.singleOrNull { it.id("maintab_layout_nearby") }
            if (homeTab != null && !homeTab.selected && bottom.nodes().any {
                    it.selected && it.id("tab_item_tv_label")
                }) return true
            val home = page.nodes.nodes().singleOrNull { it.id("home_page_layout") && it.kind("ViewGroup") } ?: return false
            val tabs = home.nodes().singleOrNull { it.id("tablayout_id") } ?: return false
            val titles = tabs.nodes().filter { it.id("tab_title") && it.kind("TextView") }.toList()
            val selected = titles.singleOrNull { it.selected } ?: return false
            return selected.text?.takeIf { it.isNotBlank() }?.let { it != "动态" } ?: (selected !== titles.firstOrNull())
        }

        /** Positive publisher + content + interaction roles in one clickable list holder.
         * No card text, media category, ad/chat labels, or fixed geometry is used. */
        private fun contentRegions(row: NodeSnapshot): List<ScreenBounds> {
            if (!row.kind("FrameLayout") || !row.clickable) return emptyList()
            val group = row.nodes().firstOrNull { n ->
                n.kind("ViewGroup") && n.children.size >= 3 && publisher(n.children.first()) &&
                    n.children.drop(2).any(::interactions)
            } ?: return emptyList()
            val body = group.children[1]
            if (!body.kind("ViewGroup") || !body.usable()) return emptyList()
            val targets = body.nodes().filter { n ->
                n !== body && n.usable() && n.clickable && !n.editable && !n.password &&
                    ((n in body.children && (n.kind("View") || n.kind("TextView"))) ||
                        ((n.kind("FrameLayout") || n.kind("ViewGroup")) &&
                            n.children.any { it.kind("ImageView") || it.kind("TextureView") || it.kind("SurfaceView") }))
            }.toList()
            return targets.flatMap { target ->
                val region = target.bounds.intersect(body.bounds) ?: return@flatMap emptyList()
                // An independent child control has not been proved to be a reading target.
                val blocked = target.nodes().drop(1).filter { it.visibleRegion() && it.control() && it !in targets }
                blocked.fold(listOf(region)) { areas, node -> areas.flatMap { it.subtract(node.bounds) } }
            }
        }

        private fun publisher(n: NodeSnapshot): Boolean = n.kind("ViewGroup") &&
            n.children.any { it.kind("FrameLayout") && it.clickable && it.nodes().any { child -> child.kind("ImageView") } } &&
            n.children.any { it.kind("ViewGroup") && it.nodes().any { child -> child.kind("TextView") && child.clickable } }

        private fun interactions(n: NodeSnapshot): Boolean = n.kind("ViewGroup") && n.children.any { wrapper ->
            wrapper.kind("FrameLayout") && wrapper.children.count { action -> action.clickable &&
                action.nodes().any { it.kind("ImageView") } && action.nodes().any { it.kind("TextView") } } >= 2 &&
                wrapper.children.any { action -> action.clickable && action.nodes().any { it.kind("ImageView") } &&
                    action.nodes().none { it.kind("TextView") } }
        }
    }
}
