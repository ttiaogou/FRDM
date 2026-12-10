package com.freedom.business.nearbybrowse

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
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
    fun matches(page: PageSnapshot): Boolean = listRoot(page) != null

    private fun listRoot(page: PageSnapshot): NodeSnapshot? {
        if (page.partialReason != null || !page.window.isActive || page.window.packageName != MOMO ||
            page.nodes.nodes().any { it.truncated }) return null

        val nodes = page.nodes.nodes().toList()
        val home = nodes.singleOrNull { it.id("home_page_layout") && it.kind("ViewGroup") } ?: return null
        val mainTab = nodes.singleOrNull { it.id("maintab_layout_nearby") && it.kind("FrameLayout") }
            ?: return null
        if (!mainTab.selected) return null

        val appBar = home.nodes().singleOrNull { it.id("appbar_id") } ?: return null
        val tabs = appBar.nodes().singleOrNull { it.id("tablayout_id") } ?: return null
        val selected = tabs.nodes().singleOrNull {
            it.id("tab_title") && it.kind("TextView") && it.selected
        } ?: return null
        if (selected.text != "附近") return null

        val pager = home.nodes().singleOrNull { it.id("pagertabcontent") && it.kind("ViewPager") }
            ?: return null
        val listRoot = pager.children.singleOrNull { it.id("view_root") && it.kind("FrameLayout") }
            ?: return null

        return listRoot.takeIf { outerLists(it).singleOrNull() != null }
    }

    private fun outerLists(node: NodeSnapshot): Sequence<NodeSnapshot> = sequence {
        if (node.kind("RecyclerView")) yield(node)
        else for (child in node.children) yieldAll(outerLists(child))
    }

    private fun ScreenBounds.valid() = left < right && top < bottom

    private fun ScreenBounds.contains(other: ScreenBounds) =
        valid() && other.valid() && left <= other.left && top <= other.top &&
            right >= other.right && bottom >= other.bottom

    private fun NodeSnapshot.usable() = visibleToUser && enabled && bounds.valid()

    /** Only navigation controls; destination business keeps its own admission authority. */
    fun dynamicControl(page: PageSnapshot): ScreenBounds? {
        if (!matches(page)) return null
        val home = page.nodes.nodes().singleOrNull { it.id("home_page_layout") } ?: return null
        val tabs = home.nodes().singleOrNull { it.id("tablayout_id") } ?: return null
        val tab = tabs.nodes().singleOrNull { it.kind("ActionBar\$Tab") && it.clickable && it.usable() &&
            it.nodes().any { title -> title.id("tab_title") && title.text == "动态" && title.visibleToUser }
        } ?: return null
        return tab.bounds.takeIf {
            tabs.bounds.contains(it) && page.window.bounds.contains(it) && unobstructed(it, advertisement(page))
        }
    }

    fun homeControl(page: PageSnapshot): ScreenBounds? {
        if (page.partialReason != null || !page.window.isActive || page.window.packageName != MOMO ||
            page.nodes.nodes().any { it.truncated }) return null
        val home = page.nodes.nodes().singleOrNull { it.id("home_page_layout") && it.kind("ViewGroup") } ?: return null
        val tabs = home.nodes().singleOrNull { it.id("tablayout_id") } ?: return null
        val selected = tabs.nodes().singleOrNull { it.id("tab_title") && it.kind("TextView") && it.selected }
            ?: return null
        if (selected.text != "动态") return null
        val bottom = page.nodes.nodes().singleOrNull { it.id("maintab_bottom_container") } ?: return null
        val control = bottom.nodes().singleOrNull { it.id("maintab_layout_nearby") && it.kind("FrameLayout") &&
            it.selected && it.clickable && it.usable() &&
            it.nodes().any { label -> label.id("tab_item_tv_label") && label.text == "首页" && label.visibleToUser }
        } ?: return null
        return control.bounds.takeIf {
            bottom.bounds.contains(it) && page.window.bounds.contains(it) &&
                unobstructed(it, advertisement(home, page.window.bounds))
        }
    }

    internal data class Advertisement(val close: ScreenBounds?, val bounds: ScreenBounds? = null)

    private fun unobstructed(region: ScreenBounds, ad: Advertisement?): Boolean =
        ad == null || ad.bounds?.let { region.intersect(it) == null } == true

    internal data class ListContent(
        val viewport: ScreenBounds,
        val people: List<ScreenBounds>,
        val advertisement: Advertisement?,
        val scrollRegion: ScreenBounds?
    )

    /** Recognize the actual ad independently of whether its close control is usable. */
    fun advertisement(page: PageSnapshot): Advertisement? {
        val root = listRoot(page) ?: return null
        return advertisement(root, page.window.bounds)
    }

    private fun advertisement(root: NodeSnapshot, window: ScreenBounds): Advertisement? {
        val listNodes = outerLists(root).flatMap { it.nodes() }.toSet()
        val outside = root.nodes().filter { it !in listNodes && it.visibleToUser }.toList()
        val labels = outside.filter { it.kind("TextView") &&
            it.text in setOf("帮我找", "还没有找合适的？", "小陌按你的偏好找人") }
        val candidates = outside.filter { candidate ->
            candidate.kind("FrameLayout") && candidate.clickable &&
                candidate.children.size == 3 &&
                candidate.children[0].kind("ImageView") &&
                candidate.children[1].kind("ViewGroup")
        }
        // Missing text alone does not prove that the previously visible component disappeared.
        if (labels.isEmpty() && candidates.none { candidate ->
                candidate.children[0].bounds == candidate.bounds &&
                    candidate.children[2].kind("FrameLayout") &&
                    candidate.children[2].children.singleOrNull()?.kind("ImageView") == true &&
                    candidate.children[2].bounds.left >= candidate.children[1].bounds.right
            }) return null
        val label = labels.singleOrNull { it.text == "帮我找" } ?: return Advertisement(null)
        val ad = candidates.singleOrNull { candidate ->
            candidate.children[1].nodes().any { it === label } &&
                candidate.children[1].nodes().any { it.text == "还没有找合适的？" } &&
                candidate.children[1].nodes().any { it.text == "小陌按你的偏好找人" }
        } ?: return Advertisement(null)
        val bounds = ad.bounds.takeIf { region ->
            window.contains(region) && ad.children.all { region.contains(it.bounds) }
        } ?: return Advertisement(null)
        val close = ad.children[2].takeIf { candidate ->
            candidate.kind("FrameLayout") && candidate.clickable && candidate.usable() &&
                candidate.children.singleOrNull()?.let { it.kind("ImageView") && it.visibleToUser } == true &&
                bounds.contains(candidate.bounds) &&
                candidate.bounds.left >= ad.children[1].bounds.right
        }
        return Advertisement(close?.bounds, bounds)
    }

    /** Ephemeral current target evidence, never a person ID, visit history or deduplication key. */
    internal data class Target(val bounds: ScreenBounds, val labels: List<String>)

    fun target(page: PageSnapshot, bounds: ScreenBounds): Target? {
        val content = read(page) ?: return null
        if (bounds !in content.people) return null
        val root = listRoot(page) ?: return null
        val body = outerLists(root).single().children.mapNotNull {
            it.children.singleOrNull()?.children?.singleOrNull()
        }.singleOrNull { it.bounds == bounds } ?: return null
        val labels = body.children[1].nodes().filter { it.kind("TextView") && it.visibleToUser }
            .mapNotNull { it.text?.takeIf(String::isNotBlank) }.toList()
        return Target(bounds, labels).takeIf { labels.isNotEmpty() }
    }

    /** Positive one-body person structure. Never read names or special-entry labels. */
    fun read(page: PageSnapshot): ListContent? {
        val root = listRoot(page) ?: return null
        val list = outerLists(root).single()
        val viewport = list.bounds.takeIf { list.visibleToUser && page.window.bounds.contains(it) }
            ?: return null
        val ad = advertisement(page)
        val people = list.children.mapNotNull { row ->
            if (!row.kind("FrameLayout") || !row.clickable || !row.usable() ||
                !viewport.contains(row.bounds) || row.bounds.top <= viewport.top ||
                row.bounds.bottom >= viewport.bottom) return@mapNotNull null
            val shell = row.children.singleOrNull()?.takeIf {
                it.kind("ViewGroup") && it.clickable && it.usable()
            } ?: return@mapNotNull null
            val body = shell.children.singleOrNull()?.takeIf {
                it.kind("FrameLayout") && it.usable() && row.bounds.contains(it.bounds)
            } ?: return@mapNotNull null
            val avatar = body.children.getOrNull(0)
            val info = body.children.getOrNull(1)
            if (body.children.size != 2 || avatar?.kind("FrameLayout") != true ||
                avatar.nodes().none { it.kind("ImageView") && it.visibleToUser } ||
                info?.kind("ViewGroup") != true ||
                info.nodes().count { it.kind("TextView") && it.visibleToUser } < 2) return@mapNotNull null
            // Preserve the original positive target identity. A partly covered body is
            // unavailable until its remaining clickable semantics are established.
            body.bounds.takeIf { unobstructed(it, ad) }
        }
        val scroll = if (list.usable() && list.scrollable && list.canScrollForward != false) {
            when {
                ad == null -> viewport
                ad.bounds == null -> null
                else -> viewport.subtract(ad.bounds).maxByOrNull {
                    (it.right - it.left).toLong() * (it.bottom - it.top)
                }
            }
        } else null
        return ListContent(viewport, people, ad, scroll)
    }
}
