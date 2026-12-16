package com.freedom.business.nearbybrowse

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

private const val MOMO = "com.immomo.momo"
private fun AccessibilityNodeInfo.kind(name: String) = className?.toString()?.substringAfterLast('.') == name
private fun AccessibilityNodeInfo.id(name: String) = viewIdResourceName == "$MOMO:id/$name"
private val AccessibilityNodeInfo.bounds: Rect get() = Rect().also { getBoundsInScreen(it) }
private fun Rect.valid() = left < right && top < bottom
private fun AccessibilityNodeInfo.usable() = isVisibleToUser && isEnabled && bounds.valid()
private fun AccessibilityNodeInfo.protected() = isPassword || isEditable ||
    kind("EditText") || actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
private fun Rect.intersection(other: Rect): Rect? =
    Rect(maxOf(left, other.left), maxOf(top, other.top), minOf(right, other.right), minOf(bottom, other.bottom)).takeIf { it.valid() }
private fun Rect.subtract(other: Rect): List<Rect> {
    val i = intersection(other) ?: return listOf(this)
    return listOf(Rect(left, top, right, i.top), Rect(left, i.bottom, right, bottom),
        Rect(left, i.top, i.left, i.bottom), Rect(i.right, i.top, right, i.bottom)).filter { it.valid() }
}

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
        if (node.childCount > 5000) throw Unavailable()
        return (0 until node.childCount).map { accept(node.getChild(it) ?: throw Unavailable()) }
    }
    fun walk(scope: AccessibilityNodeInfo, descend: (AccessibilityNodeInfo) -> Boolean = { true }): Sequence<AccessibilityNodeInfo> {
        var count = 0
        fun visit(node: AccessibilityNodeInfo, depth: Int): Sequence<AccessibilityNodeInfo> = sequence {
            if (depth >= 64 || ++count > 5000) throw Unavailable()
            yield(node)
            if (!node.protected() && descend(node)) {
                if (node.childCount > 5000) throw Unavailable()
                for (i in 0 until node.childCount) {
                    val child = accept(node.getChild(i) ?: throw Unavailable())
                    yieldAll(visit(child, depth + 1))
                }
            }
        }
        return visit(scope, 0)
    }
    override fun close() { owned.forEach { it.recycle() } }
}

/** Nearby owns only its entry identity. No action condition is entry evidence. */
internal object NearbyPage {
    private fun homeCategory(page: AccessibilityNodeInfo, label: String,
                             read: NearbyRead): Pair<AccessibilityNodeInfo, AccessibilityNodeInfo>? {
        val home = read.find(page, "home_page_layout").singleOrNull { it.kind("ViewGroup") } ?: return null
        val mainTab = read.find(page, "maintab_layout_nearby").singleOrNull { it.kind("FrameLayout") } ?: return null
        if (!mainTab.isSelected) return null
        val appBar = read.find(home, "appbar_id").singleOrNull() ?: return null
        val tabs = read.find(appBar, "tablayout_id").singleOrNull() ?: return null
        val selected = read.find(tabs, "tab_title").singleOrNull { it.kind("TextView") && it.isSelected } ?: return null
        if (selected.protected() || selected.text?.toString() != label) return null
        return home to tabs
    }

    @Suppress("DEPRECATION")
    private fun activeBounds(page: AccessibilityNodeInfo): Rect? {
        if (page.packageName?.toString() != MOMO) return null
        val window = page.window ?: return null
        return try {
            if (!window.isActive || window.id != page.windowId) null
            else Rect().also { window.getBoundsInScreen(it) }.takeIf { it.valid() }
        } finally { window.recycle() }
    }

    private fun selected(page: AccessibilityNodeInfo, label: String): Boolean {
        if (activeBounds(page) == null) return false
        return try { NearbyRead(page).use { homeCategory(page, label, it) != null } }
        catch (_: NearbyRead.Unavailable) { false }
    }
    fun dynamicSelected(page: AccessibilityNodeInfo) = selected(page, "动态")
    fun otherCategorySelected(page: AccessibilityNodeInfo) = selected(page, "AI小陌")
    fun matches(page: AccessibilityNodeInfo): Boolean = listScope(page)?.use { true } == true

    fun listScope(page: AccessibilityNodeInfo): ListScope? {
        val window = activeBounds(page) ?: return null
        val read = NearbyRead(page)
        var retained = false
        try {
            val (home, tabs) = homeCategory(page, "附近", read) ?: return null
            val pager = read.find(home, "pagertabcontent").singleOrNull { it.kind("ViewPager") } ?: return null
            val listRoot = read.children(pager).singleOrNull { it.id("view_root") && it.kind("FrameLayout") } ?: return null
            val list = read.walk(listRoot) { !it.kind("RecyclerView") }
                .singleOrNull { it.kind("RecyclerView") } ?: return null
            retained = true
            return ListScope(window, tabs, listRoot, list, read)
        } catch (_: NearbyRead.Unavailable) { return null }
        finally { if (!retained) read.close() }
    }

    /** Actual navigation control; the destination independently decides whether to start. */
    fun dynamicControl(page: AccessibilityNodeInfo): Rect? = listScope(page)?.use { scope ->
        try {
            val read = scope.reader
            val tabs = scope.tabs
            val tab = read.walk(tabs).singleOrNull {
                it.kind("ActionBar\$Tab") && it.usable() &&
                    read.find(it, "tab_title").any { title ->
                        !title.protected() && title.text?.toString() == "动态" && title.isVisibleToUser
                    }
            } ?: return@use null
            tab.bounds.takeIf { tabs.bounds.contains(it) && scope.window.contains(it) &&
                unobstructed(it, scope.advertisement()) }
        } catch (_: NearbyRead.Unavailable) { null }
    }

    internal data class Advertisement(val close: Rect?, val bounds: Rect? = null)
    private fun unobstructed(region: Rect, ad: Advertisement?) =
        ad == null || ad.bounds?.let { region.intersection(it) == null } == true

    /** Current list geometry, not a retained page cache. Labels are read only for chosen targets. */
    internal class ListContent(
        val viewport: Rect,
        val people: List<Rect>,
        val advertisement: Advertisement?,
        val scrollRegion: Rect?,
        private val list: AccessibilityNodeInfo,
        private val reader: NearbyRead
    ) {
        fun targets(only: Rect? = null): List<Target> = try {
            val candidates = if (only == null) people else people.filter { it == only }
            if (candidates.isEmpty()) emptyList() else {
                val bodies = reader.children(list).mapNotNull {
                    if (candidates.none { candidate -> it.bounds.contains(candidate) }) return@mapNotNull null
                    val shell = reader.children(it).singleOrNull() ?: return@mapNotNull null
                    reader.children(shell).singleOrNull()
                }.groupBy { it.bounds }
                candidates.mapNotNull { bounds ->
                    val body = bodies[bounds]?.singleOrNull() ?: return@mapNotNull null
                    val info = reader.children(body).getOrNull(1) ?: return@mapNotNull null
                    val fields = reader.walk(info).filter {
                        it.kind("TextView") && it.isVisibleToUser && !it.protected()
                    }.toList()
                    if (fields.any { (it.text?.length ?: 0) > 4096 }) return@mapNotNull null
                    val labels = fields.mapNotNull { it.text?.toString()?.takeIf(String::isNotBlank) }
                    Target(bounds, labels).takeIf { labels.isNotEmpty() }
                }
            }
        } catch (_: NearbyRead.Unavailable) { emptyList() }
    }

    /** Borrow the page only for this actual list read. The caller closes the scope. */
    internal class ListScope(
        internal val window: Rect,
        internal val tabs: AccessibilityNodeInfo,
        private val root: AccessibilityNodeInfo,
        private val list: AccessibilityNodeInfo,
        internal val reader: NearbyRead
    ) : AutoCloseable {
        fun advertisement(): Advertisement? = try {
            NearbyPage.advertisement(root, window, list, reader)
        } catch (_: NearbyRead.Unavailable) { Advertisement(null) }

        fun read(ad: Advertisement? = advertisement(), only: Rect? = null): ListContent? =
            try { NearbyPage.read(window, list, reader, ad, only) }
            catch (_: NearbyRead.Unavailable) { null }

        fun scrollRegion(ad: Advertisement? = advertisement()): Rect? =
            NearbyPage.scrollRegion(window, list, ad)

        override fun close() = reader.close()
    }

    fun advertisement(page: AccessibilityNodeInfo): Advertisement? = listScope(page)?.use { it.advertisement() }

    /** Advertisement detection only scans branches outside the known people list. */
    private fun advertisement(root: AccessibilityNodeInfo, window: Rect, list: AccessibilityNodeInfo,
                              read: NearbyRead): Advertisement? {
        val adLabels = setOf("帮我找", "还没有找合适的？", "小陌按你的偏好找人")
        var label: AccessibilityNodeInfo? = null
        var hasLabel = false
        var structural = false
        val candidates = ArrayList<Pair<AccessibilityNodeInfo, List<AccessibilityNodeInfo>>>()
        // Keep only the relevant label and plausible three-child containers.
        // A second primary label is already sufficient to reject a close action.
        for (node in read.walk(root) { it != list }) {
            if (node == list || !node.isVisibleToUser) continue
            if (node.kind("TextView") && !node.protected()) {
                val text = node.text?.toString()
                if (text in adLabels) hasLabel = true
                if (text == "帮我找") {
                    if (label != null) return Advertisement(null)
                    label = node
                }
            }
            if (!node.kind("FrameLayout") || !node.isClickable || node.childCount != 3) continue
            val children = read.children(node)
            if (!children[0].kind("ImageView") || !children[1].kind("ViewGroup")) continue
            candidates.add(node to children)
            if (!structural && children[0].bounds == node.bounds && children[2].kind("FrameLayout") &&
                children[2].bounds.left >= children[1].bounds.right &&
                read.children(children[2]).singleOrNull()?.kind("ImageView") == true) structural = true
        }
        if (!hasLabel && !structural) return null
        val primary = label ?: return Advertisement(null)
        val (ad, children) = candidates.singleOrNull { (_, nodes) ->
            var primaryFound = false
            var secondary = false
            var detail = false
            for (field in read.walk(nodes[1])) {
                if (field.protected()) continue
                if (field == primary) primaryFound = true
                when (field.text?.toString()) {
                    "还没有找合适的？" -> secondary = true
                    "小陌按你的偏好找人" -> detail = true
                }
                if (primaryFound && secondary && detail) break
            }
            primaryFound && secondary && detail
        } ?: return Advertisement(null)
        val bounds = ad.bounds.takeIf { it.valid() && window.contains(it) && children.all { child -> it.contains(child.bounds) } }
            ?: return Advertisement(null)
        val close = children[2].takeIf {
            it.kind("FrameLayout") && it.usable() &&
                read.children(it).singleOrNull()?.let { image -> image.kind("ImageView") && image.isVisibleToUser } == true &&
                bounds.contains(it.bounds) && it.bounds.left >= children[1].bounds.right
        }
        return Advertisement(close?.bounds, bounds)
    }

    internal data class Target(val bounds: Rect, val labels: List<String>)
    fun target(page: AccessibilityNodeInfo, bounds: Rect): Target? =
        listScope(page)?.use { it.read(only = bounds)?.targets(bounds)?.singleOrNull() }

    fun scrollRegion(page: AccessibilityNodeInfo): Rect? =
        listScope(page)?.use { it.scrollRegion() }

    private fun scrollRegion(window: Rect, list: AccessibilityNodeInfo, ad: Advertisement?): Rect? {
        val viewport = list.bounds.takeIf { it.valid() && list.isVisibleToUser && window.contains(it) } ?: return null
        if (!list.usable()) return null
        return when {
            ad == null -> viewport
            ad.bounds == null -> null
            else -> viewport.subtract(ad.bounds).maxByOrNull { it.width().toLong() * it.height() }
        }
    }

    /** Positive one-body structure, without reading names or special-entry labels. */
    private fun read(window: Rect, list: AccessibilityNodeInfo, read: NearbyRead,
                     ad: Advertisement?, only: Rect? = null): ListContent? {
        val viewport = list.bounds.takeIf { it.valid() && list.isVisibleToUser && window.contains(it) } ?: return null
        val people = read.children(list).mapNotNull { row ->
            if (only != null && !row.bounds.contains(only)) return@mapNotNull null
            if (!row.kind("FrameLayout") || !row.usable() || !viewport.contains(row.bounds) ||
                row.bounds.top <= viewport.top || row.bounds.bottom >= viewport.bottom) return@mapNotNull null
            val shell = read.children(row).singleOrNull()?.takeIf { it.kind("ViewGroup") && it.usable() } ?: return@mapNotNull null
            val body = read.children(shell).singleOrNull()?.takeIf {
                it.kind("FrameLayout") && it.usable() && row.bounds.contains(it.bounds)
            } ?: return@mapNotNull null
            if (only != null && body.bounds != only) return@mapNotNull null
            val children = read.children(body)
            if (children.size != 2) return@mapNotNull null
            val avatar = children[0]
            val info = children[1]
            if (!avatar.kind("FrameLayout") || read.walk(avatar).none { it.kind("ImageView") && it.isVisibleToUser } ||
                !info.kind("ViewGroup") || read.walk(info).filter { it.kind("TextView") && it.isVisibleToUser }.take(2).count() < 2)
                return@mapNotNull null
            body.bounds.takeIf { unobstructed(it, ad) }
        }
        return ListContent(viewport, people, ad, scrollRegion(window, list, ad), list, read)
    }
}
