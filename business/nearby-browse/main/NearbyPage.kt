package com.freedom.business.nearbybrowse

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ReadRejection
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

    private fun homeCategory(page: PageSnapshot, label: String): NodeSnapshot? {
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
                (it.id("home_page_layout") || it.id("maintab_layout_nearby")) && it.classNameRead != FieldRead.COMPLETE
            }) return null
        val home = nodes.singleOrNull { it.id("home_page_layout") && it.kind("ViewGroup") } ?: return null
        val mainTab = nodes.singleOrNull { it.id("maintab_layout_nearby") && it.kind("FrameLayout") }
            ?: return null
        if (!mainTab.selected) return null

        val appBar = home.nodes().singleOrNull { it.id("appbar_id") } ?: return null
        val tabs = appBar.nodes().singleOrNull { it.id("tablayout_id") } ?: return null
        if (page.partialReason != null && tabs.nodes().any {
                it.id("tab_title") && it.selected && it.classNameRead != FieldRead.COMPLETE
            }) return null
        val selected = tabs.nodes().singleOrNull {
            it.id("tab_title") && it.kind("TextView") && it.selected
        } ?: return null
        if (page.partialReason != null && selected.textRead != FieldRead.COMPLETE) return null
        if (selected.text != label) return null
        return home
    }

    fun dynamicSelected(page: PageSnapshot): Boolean = homeCategory(page, "动态") != null

    private fun listRoot(page: PageSnapshot): NodeSnapshot? {
        val home = homeCategory(page, "附近") ?: return null
        if (page.partialReason != null && home.nodes().any {
                it.id("pagertabcontent") && it.classNameRead != FieldRead.COMPLETE
            }) return null
        val pager = home.nodes().singleOrNull { it.id("pagertabcontent") && it.kind("ViewPager") }
            ?: return null
        if (page.partialReason != null && pager.children.any {
                it.id("view_root") && it.classNameRead != FieldRead.COMPLETE
            }) return null
        val listRoot = pager.children.singleOrNull { it.id("view_root") && it.kind("FrameLayout") }
            ?: return null

        // A proved outer list is the terminal branch of the original search.
        // Its internal row types are not evidence for the page's identity.
        return listRoot.takeIf { outerLists(it, page.partialReason != null)?.singleOrNull() != null }
    }

    private fun outerLists(node: NodeSnapshot, requireClass: Boolean = false): List<NodeSnapshot>? {
        val lists = ArrayList<NodeSnapshot>()
        fun visit(current: NodeSnapshot): Boolean {
            if (requireClass && current.classNameRead != FieldRead.COMPLETE) return false
            if (current.kind("RecyclerView")) lists += current
            else if (!current.children.all(::visit)) return false
            return true
        }
        return lists.takeIf { visit(node) }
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
        if (page.partialReason != null && tabs.nodes().any {
                it.classNameRead != FieldRead.COMPLETE ||
                    it.id("tab_title") && it.textRead != FieldRead.COMPLETE
            }) return null
        val tab = tabs.nodes().singleOrNull { it.kind("ActionBar\$Tab") && it.clickable && it.usable() &&
            it.nodes().any { title -> title.id("tab_title") && title.text == "动态" && title.visibleToUser }
        } ?: return null
        return tab.bounds.takeIf {
            tabs.bounds.contains(it) && page.window.bounds.contains(it) && unobstructed(it, advertisement(page))
        }
    }

    fun homeControl(page: PageSnapshot): ScreenBounds? {
        if (!page.window.isActive || page.window.packageName != MOMO) return null
        val partial = page.partialReason != null
        val home = if (partial) homeCategory(page, "动态") ?: return null else {
            if (page.nodes.nodes().any { it.truncated }) return null
            page.nodes.nodes().singleOrNull { it.id("home_page_layout") && it.kind("ViewGroup") } ?: return null
        }
        val tabs = home.nodes().singleOrNull { it.id("tablayout_id") } ?: return null
        val selected = tabs.nodes().singleOrNull { it.id("tab_title") && it.kind("TextView") && it.selected }
            ?: return null
        if (selected.text != "动态") return null
        val bottom = page.nodes.nodes().singleOrNull { it.id("maintab_bottom_container") } ?: return null
        if (partial && bottom.nodes().any {
                it.id("maintab_layout_nearby") && it.classNameRead != FieldRead.COMPLETE ||
                    it.id("tab_item_tv_label") && it.textRead != FieldRead.COMPLETE
            }) return null
        val control = bottom.nodes().singleOrNull { it.id("maintab_layout_nearby") && it.kind("FrameLayout") &&
            it.selected && it.clickable && it.usable() &&
            it.nodes().any { label -> label.id("tab_item_tv_label") && label.text == "首页" && label.visibleToUser }
        } ?: return null
        return control.bounds.takeIf {
            bottom.bounds.contains(it) && page.window.bounds.contains(it) &&
                unobstructed(it, advertisement(home, page.window.bounds, partial))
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
        return advertisement(root, page.window.bounds, page.partialReason != null)
    }

    private fun advertisement(root: NodeSnapshot, window: ScreenBounds, partial: Boolean = false): Advertisement? {
        val lists = outerLists(root, partial) ?: return Advertisement(null)
        val listNodes = lists.flatMap { it.nodes() }.toSet()
        val outsideList = root.nodes().filter { it !in listNodes }.toList()
        // Ad layout recognition also inspects raw child roles, even when a child
        // is not visible. A missing type cannot prove absence of an obstruction.
        if (partial && outsideList.any { it.classNameRead != FieldRead.COMPLETE }) return Advertisement(null)
        val outside = outsideList.filter { it.visibleToUser }
        // Unknown advertising labels must not become a proof of absence.
        if (partial && outside.any { it.textRead != FieldRead.COMPLETE })
            return Advertisement(null)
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
        if (partial && candidates.any { candidate ->
                candidate.children[1].nodes().any { it.textRead != FieldRead.COMPLETE }
            }) return Advertisement(null)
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
        val body = outerLists(root, page.partialReason != null)?.singleOrNull()?.children?.mapNotNull {
            it.children.singleOrNull()?.children?.singleOrNull()
        }?.singleOrNull { it.bounds == bounds } ?: return null
        val fields = body.children[1].nodes().filter { it.kind("TextView") && it.visibleToUser }.toList()
        if (page.partialReason != null && fields.any { it.textRead != FieldRead.COMPLETE }) return null
        val labels = fields.mapNotNull { it.text?.takeIf(String::isNotBlank) }
        return Target(bounds, labels).takeIf { labels.isNotEmpty() }
    }

    /** Positive one-body person structure. Never read names or special-entry labels. */
    fun read(page: PageSnapshot): ListContent? {
        val root = listRoot(page) ?: return null
        val list = outerLists(root, page.partialReason != null)?.singleOrNull() ?: return null
        if (page.partialReason != null && list.nodes().any { it.classNameRead != FieldRead.COMPLETE }) return null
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
