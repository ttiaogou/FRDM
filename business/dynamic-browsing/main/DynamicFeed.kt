package com.freedom.business.dynamicbrowsing

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.dynamic.dynamicContentRegions
import com.freedom.transactions.dynamic.dynamicObstacles
import com.freedom.transactions.dynamic.valid

private const val MOMO = "com.immomo.momo"
private fun AccessibilityNodeInfo.kind(name: String) = className?.toString()?.substringAfterLast('.') == name
private fun AccessibilityNodeInfo.id(name: String) = viewIdResourceName == "$MOMO:id/$name"
private val AccessibilityNodeInfo.bounds: Rect get() = Rect().also { getBoundsInScreen(it) }
private fun AccessibilityNodeInfo.visibleRegion() = isVisibleToUser && bounds.valid()
private fun AccessibilityNodeInfo.usable() = visibleRegion() && isEnabled
private fun AccessibilityNodeInfo.protected() = isPassword || isEditable ||
    kind("EditText") || actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
private fun Rect.intersection(other: Rect): Rect? =
    Rect(maxOf(left, other.left), maxOf(top, other.top), minOf(right, other.right), minOf(bottom, other.bottom)).takeIf { it.valid() }
private fun Rect.subtract(other: Rect): List<Rect> {
    val i = intersection(other) ?: return listOf(this)
    return listOf(Rect(left, top, right, i.top), Rect(left, i.bottom, right, bottom),
        Rect(left, i.top, i.left, i.bottom), Rect(i.right, i.top, right, i.bottom)).filter { it.valid() }
}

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
        return found.map(::accept)
    }
    fun children(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        return (0 until node.childCount).map { accept(node.getChild(it) ?: throw Unavailable()) }
    }
    fun walk(scope: AccessibilityNodeInfo, descend: (AccessibilityNodeInfo) -> Boolean = { true }): Sequence<AccessibilityNodeInfo> {
        return sequence {
            val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Iterator<Int>>>()
            var node = scope
            while (true) {
                if (stack.any { it.first == node }) throw Unavailable()
                yield(node)
                if (!node.protected() && descend(node))
                    stack.addLast(node to (0 until node.childCount).iterator())
                while (stack.isNotEmpty() && !stack.last().second.hasNext()) stack.removeLast()
                if (stack.isEmpty()) break
                val (parent, indices) = stack.last()
                node = accept(parent.getChild(indices.next()) ?: throw Unavailable())
            }
        }
    }
    override fun close() { owned.forEach { it.recycle() } }
}

/** A position is local to the current viewport, not an author/content identity. */
internal data class DynamicCard(val slot: Int, val bounds: Rect, val safeRegions: List<Rect>)

/** Only current-viewport movement evidence, never a visited-content key. */
internal data class FeedShape(val viewport: Rect, val rows: List<Rect>, val projection: List<Int>)

internal data class DynamicFeed(
    val viewport: Rect,
    val scrollRegion: Rect?,
    val cards: List<DynamicCard>,
    val shape: FeedShape,
    val loading: Boolean
) {
    /** Reconfirm only the selected row in this viewport. Never match a different slot
     * or reuse old touch geometry, and never turn this evidence into content history. */
    fun regionsFor(selected: DynamicCard, selectedShape: FeedShape): List<Rect>? {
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

    /** The already identified home retains only the controls for this invocation. */
    internal class HomeScope(
        private val page: AccessibilityNodeInfo,
        internal val bounds: Rect,
        internal val reader: HomeRead,
        internal val tabs: AccessibilityNodeInfo,
        private val pager: AccessibilityNodeInfo
    ) : AutoCloseable {
        fun read(): DynamicFeed? = try { DynamicFeed.read(page, bounds, reader, pager) }
            catch (_: HomeRead.Unavailable) { null }
        /** A swipe needs geometry, actual obstructions and loading evidence, not card text. */
        fun scrollRegion(): Rect? = try {
            withList(page, bounds, reader, pager) { list, viewport, outside ->
                if (list.isEnabled && !loading(reader, list))
                    uncovered(viewport, outside).maxByOrNull { it.width().toLong() * it.height() }
                else null
            }
        } catch (_: HomeRead.Unavailable) { null }
        override fun close() = reader.close()
    }

    companion object {
        // The selected main tab and selected category prove the page. No row or action fields are required.
        @Suppress("DEPRECATION")
        fun homeScope(page: AccessibilityNodeInfo, requiredLabel: String = "动态"): HomeScope? {
            if (page.packageName?.toString() != MOMO) return null
            val window = page.window ?: return null
            val bounds = try {
                if (!window.isActive || window.id != page.windowId) return null
                Rect().also { window.getBoundsInScreen(it) }.takeIf { it.valid() } ?: return null
            } finally { window.recycle() }
            val read = HomeRead(page)
            var retained = false
            try {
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
                    // Preserve the known first-tab structure when its selected title is genuinely empty.
                    val first = read.walk(tabs).firstOrNull { it.kind("ActionBar\$Tab") } ?: return null
                    if (read.walk(tabs).firstOrNull { it.id("tab_title") && it.kind("TextView") } != active ||
                        read.find(first, "tab_title").none { it == active }) return null
                }
                val pager = read.find(home, "pagertabcontent").singleOrNull { it.kind("ViewPager") } ?: return null
                retained = true
                return HomeScope(page, bounds, read, tabs, pager)
            } catch (_: HomeRead.Unavailable) { return null }
            finally { if (!retained) read.close() }
        }

        fun matches(page: AccessibilityNodeInfo): Boolean = homeScope(page)?.use { true } == true
        fun nearbySelected(page: AccessibilityNodeInfo): Boolean = homeScope(page, "附近")?.use { true } == true
        fun otherCategorySelected(page: AccessibilityNodeInfo): Boolean = homeScope(page, "AI小陌")?.use { true } == true

        fun nearbyControl(page: AccessibilityNodeInfo): Rect? = homeScope(page)?.use { scope ->
            try {
                val read = scope.reader
                val tabs = scope.tabs
                if (!tabs.usable()) return@use null
                val tab = read.walk(tabs).singleOrNull { candidate ->
                    candidate.kind("ActionBar\$Tab") && candidate.usable() && !candidate.isSelected &&
                        read.find(candidate, "tab_title").singleOrNull {
                            it.kind("TextView") && !it.protected() && it.text?.toString() == "附近" &&
                                it.usable() && !it.isSelected && candidate.bounds.contains(it.bounds)
                        } != null
                } ?: return@use null
                val box = tab.bounds
                if (!tabs.bounds.contains(box) || !scope.bounds.contains(box)) return@use null
                val obstacles = dynamicObstacles(page, tab, box) ?: return@use null
                obstacles.fold(listOf(box)) { areas, cut -> areas.flatMap { it.subtract(cut) } }
                    .filter { it.width() > 2 && it.height() > 2 }
                    .maxByOrNull { it.width().toLong() * it.height() }
            } catch (_: HomeRead.Unavailable) { null }
        }

        /** Action geometry is independent from the positive home identity. */
        fun read(page: AccessibilityNodeInfo): DynamicFeed? = homeScope(page)?.use { it.read() }

        fun scrollRegion(page: AccessibilityNodeInfo): Rect? = homeScope(page)?.use { it.scrollRegion() }

        private fun uncovered(rect: Rect, outside: List<Rect>): List<Rect> =
            outside.fold(listOf(rect)) { regions, cut -> regions.flatMap { it.subtract(cut) } }

        private fun loading(read: HomeRead, list: AccessibilityNodeInfo) =
            read.walk(list).any { it.kind("ProgressBar") && it.visibleRegion() }

        private fun <T> withList(page: AccessibilityNodeInfo, w: Rect, read: HomeRead,
                                 pager: AccessibilityNodeInfo,
                                 consume: (AccessibilityNodeInfo, Rect, List<Rect>) -> T): T? {
            val visible = pager.bounds.intersection(w) ?: return null
            val bar = read.find(page, "appbar_id").singleOrNull { it.visibleRegion() }
            val bottom = read.find(page, "maintab_bottom_container").singleOrNull { it.visibleRegion() }
            val listSpace = visible.intersection(Rect(visible.left, bar?.bounds?.bottom ?: visible.top,
                visible.right, bottom?.bounds?.top ?: visible.bottom)) ?: return null
            // Stop at the outer feed list. Nested media lists do not participate in admission.
            val list = read.walk(pager) { !it.kind("RecyclerView") }
                .filter { it.kind("RecyclerView") && it.visibleRegion() && it.bounds.intersection(listSpace) != null }
                .singleOrNull() ?: return null
            val viewport = list.bounds.intersection(listSpace) ?: return null
            val outside = dynamicObstacles(page, list, viewport) ?: return null
            return consume(list, viewport, outside)
        }

        private fun read(page: AccessibilityNodeInfo, w: Rect, read: HomeRead, pager: AccessibilityNodeInfo): DynamicFeed? =
            withList(page, w, read, pager) { list, viewport, outside ->
            val rows = read.children(list).filter { it.visibleRegion() && it.bounds.intersection(viewport) != null }
                .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            val projections = ArrayList<Int>()
            val cards = rows.mapIndexedNotNull { index, row ->
                val nodes = read.walk(row).toList()
                // Only the original clickable TextView contributes text to this local viewport comparison.
                projections += nodes.fold(1) { hash, node ->
                    31 * hash + listOf(node.className?.toString(), node.bounds,
                        if (node.isClickable && node.kind("TextView") && !node.protected())
                            node.text?.toString()?.takeIf { it.length <= 4096 } else null).hashCode()
                }
                val bounds = row.bounds.intersection(viewport) ?: return@mapIndexedNotNull null
                if (!row.usable() || nodes.any { it.isClickable && it.kind("TextView") && !it.protected() &&
                        (it.text?.length ?: 0) > 4096 }) return@mapIndexedNotNull null
                val areas = dynamicContentRegions(row).mapNotNull { it.intersection(bounds) }.flatMap { uncovered(it, outside) }
                    .filter { it.width() > 2 && it.height() > 2 }
                if (areas.isEmpty()) null else DynamicCard(index, bounds, areas.distinct())
            }
            val scroll = if (list.isEnabled)
                uncovered(viewport, outside).maxByOrNull { it.width().toLong() * it.height() } else null
            DynamicFeed(viewport, scroll, cards, FeedShape(viewport, rows.map { it.bounds }, projections),
                loading(read, list))
        }
    }
}
