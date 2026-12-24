package com.freedom.business.nearbybrowse

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.page.walkNodes
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.id
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.valid
import com.freedom.transactions.page.usable
import com.freedom.transactions.page.subtract
import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.page.overlappingControls

private const val MOMO = "com.immomo.momo"
private fun AccessibilityNodeInfo.protected() = isPassword || isEditable ||
    kind("EditText") || actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }

/** Only the native references acquired for one nearby-page read. */
@Suppress("DEPRECATION")
internal class NearbyRead(private val root: AccessibilityNodeInfo) : AutoCloseable {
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
        return walkNodes(scope, identity = { it },
            descend = { !it.protected() && descend(it) },
            childCount = { it.childCount },
            child = { parent, index -> accept(parent.getChild(index) ?: throw Unavailable()) },
            failure = { Unavailable() })
    }
    override fun close() { owned.forEach { it.recycle() } }
}

/** Nearby owns only its entry identity. No action condition is entry evidence. */
internal object NearbyPage {
    fun selectedCategory(page: AccessibilityNodeInfo): String? {
        if (activeBounds(page) == null) return null
        return try {
            NearbyRead(page).use { read ->
                val mainTab = read.find(page, "maintab_layout_nearby").singleOrNull { it.kind("FrameLayout") } ?: return null
                if (!mainTab.isSelected) return null
                val tabs = read.find(page, "tablayout_id").singleOrNull() ?: return null
                val selected = read.find(tabs, "tab_title").singleOrNull { it.kind("TextView") && it.isSelected } ?: return null
                if (selected.protected()) null else selected.text?.toString()
            }
        } catch (_: NearbyRead.Unavailable) { null }
    }

    fun refreshControl(page: AccessibilityNodeInfo): Rect? {
        val window = activeBounds(page) ?: return null
        return try {
            NearbyRead(page).use { reader ->
                val tab = reader.find(page, "maintab_layout_nearby").singleOrNull { it.usable() } ?: return null
                val box = tab.bounds
                if (!window.contains(box)) return null
                overlappingControls(page, tab, box)?.fold(listOf(box)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
                    ?.filter { it.width() > 2 && it.height() > 2 }
                    ?.maxByOrNull { it.width().toLong() * it.height() }
            }
        } catch (_: NearbyRead.Unavailable) { null }
    }

    fun listScope(page: AccessibilityNodeInfo): ListScope? {
        val window = activeBounds(page) ?: return null
        val read = NearbyRead(page)
        var retained = false
        try {
            val pager = read.find(page, "pagertabcontent").singleOrNull { it.kind("ViewPager") } ?: return null
            val listRoot = read.children(pager).singleOrNull { it.id("view_root") && it.kind("FrameLayout") } ?: return null
            val list = read.walk(listRoot) { !it.kind("RecyclerView") }
                .singleOrNull { it.kind("RecyclerView") } ?: return null
            retained = true
            return ListScope(window, list, read)
        } catch (_: NearbyRead.Unavailable) { return null }
        finally { if (!retained) read.close() }
    }

    /** Borrow the page only for this actual list read. The caller closes the scope. */
    internal class ListScope(
        private val window: Rect,
        private val list: AccessibilityNodeInfo,
        private val reader: NearbyRead
    ) : AutoCloseable {
        fun read(): List<Rect>? =
            try { NearbyPage.read(window, list, reader) }
            catch (_: NearbyRead.Unavailable) { null }

        fun scrollRegion(): Rect? = NearbyPage.scrollRegion(window, list)

        override fun close() = reader.close()
    }

    fun dynamicControl(page: AccessibilityNodeInfo): Rect? {
        val window = activeBounds(page) ?: return null
        return try {
            NearbyRead(page).use { reader ->
                val tabs = reader.find(page, "tablayout_id").singleOrNull() ?: return null
                val tab = reader.walk(tabs).singleOrNull {
                    it.kind("ActionBar\$Tab") && it.usable() &&
                        reader.find(it, "tab_title").any { title ->
                            !title.protected() && title.text?.toString() == "动态" && title.isVisibleToUser
                        }
                } ?: return null
                tab.bounds.takeIf { tabs.bounds.contains(it) && window.contains(it) }
            }
        } catch (_: NearbyRead.Unavailable) { null }
    }

    private fun scrollRegion(window: Rect, list: AccessibilityNodeInfo): Rect? {
        val viewport = list.bounds.takeIf { it.valid() && list.isVisibleToUser && window.contains(it) } ?: return null
        if (!list.usable()) return null
        return viewport
    }

    /** Positive one-body structure, without reading names or special-entry labels. */
    private fun read(window: Rect, list: AccessibilityNodeInfo, read: NearbyRead): List<Rect>? {
        val viewport = list.bounds.takeIf { it.valid() && list.isVisibleToUser && window.contains(it) } ?: return null
        val people = read.children(list).mapNotNull { row ->
            if (!row.kind("FrameLayout") || !row.usable() || !viewport.contains(row.bounds) ||
                row.bounds.top <= viewport.top || row.bounds.bottom >= viewport.bottom) return@mapNotNull null
            val shell = read.children(row).singleOrNull()?.takeIf { it.kind("ViewGroup") && it.usable() } ?: return@mapNotNull null
            val body = read.children(shell).singleOrNull()?.takeIf {
                it.kind("FrameLayout") && it.usable() && row.bounds.contains(it.bounds)
            } ?: return@mapNotNull null
            val children = read.children(body)
            if (children.size != 2) return@mapNotNull null
            val avatar = children[0]
            val info = children[1]
            if (!avatar.kind("FrameLayout") || read.walk(avatar).none { it.kind("ImageView") && it.isVisibleToUser } ||
                !info.kind("ViewGroup") || read.walk(info).filter { it.kind("TextView") && it.isVisibleToUser }.take(2).count() < 2)
                return@mapNotNull null
            body.bounds
        }
        return people
    }
}
