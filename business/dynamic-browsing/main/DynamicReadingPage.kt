package com.freedom.business.dynamicbrowsing

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.reading.ImagePosition
import com.freedom.runtime.api.PageSnapshot

internal enum class ReadingKind { ORDINARY, IMAGE, IMAGE_COMMENTS, VIDEO }
internal data class ReadingTextSample(val bounds: ScreenBounds, val text: String?)

internal data class ReadingSurface(
    val kind: ReadingKind,
    val close: ScreenBounds?,
    val viewport: ScreenBounds?,
    val bottom: Boolean = false,
    val position: ImagePosition? = null,
    val commentControl: ScreenBounds? = null,
    val body: List<ReadingTextSample> = emptyList(),
    val comments: List<ReadingTextSample> = emptyList(),
    val images: Int? = null,
    val commentCount: Int? = null,
    val likes: Int? = null,
    val progress: List<Pair<ScreenBounds, Int>> = emptyList()
)

private fun NodeSnapshot.walk(): Sequence<NodeSnapshot> = sequence {
    yield(this@walk)
    for (child in children) yieldAll(child.walk())
}

private fun NodeSnapshot.kind(value: String) = className?.substringAfterLast('.') == value
private fun NodeSnapshot.id(value: String) = viewId == "com.immomo.momo:id/$value"
private fun NodeSnapshot.visible() = visibleToUser && bounds.valid()
private fun NodeSnapshot.label() = text?.trim()?.takeIf(String::isNotEmpty) ?: contentDescription?.trim().orEmpty()
private fun NodeSnapshot.control() = clickable && enabled && !editable && !password && visible()
private fun NodeSnapshot.safe(w: ScreenBounds) = bounds.intersect(w)?.takeIf { it == bounds && control() }
private fun area(b: ScreenBounds) = (b.right - b.left).toLong() * (b.bottom - b.top)
private fun safeViewport(bounds: ScreenBounds?, exclusions: List<ScreenBounds>): ScreenBounds? =
    bounds?.let { initial ->
        exclusions.fold(listOf(initial)) { regions, obstacle -> regions.flatMap { it.subtract(obstacle) } }
            .filter { it.right - it.left > 2 && it.bottom - it.top > 2 }.maxByOrNull(::area)
    }

internal object DynamicReadingPage {
    private val countLabel = Regex("""^全部评论[(（](\d+)[)）]$""")
    private val digits = Regex("""^\d+$""")
    private val imageIndex = Regex("""^(\d+)\s*/\s*(\d+)$""")

    fun read(page: PageSnapshot): ReadingSurface? {
        if (page.partialReason != null || !page.window.isActive ||
            page.window.packageName != "com.immomo.momo" || !page.window.bounds.valid()) return null
        val all = page.nodes.walk().toList()
        if (all.any { it.truncated }) return null
        val visible = all.filter { it.visible() }
        val w = page.window.bounds
        // Detail identity is independent of a currently executable close or scroll control.
        if (visible.any { it.id("home_page_layout") && it.kind("ViewGroup") } ||
            DynamicFeed.read(page) != null) return null
        fun named(id: String, kind: String? = null) =
            visible.singleOrNull { it.id(id) && (kind == null || it.kind(kind)) }

        val media = named("lua_global_media_view", "RelativeLayout")
        val videoTabs = visible.filter { it.id("tab_title_lua") && it.kind("TextView") }
        if (media != null && videoTabs.size >= 2 &&
            videoTabs.any { it.selected && it.label() == "广场" } &&
            visible.any { it.kind("ViewPager") && it.bounds.intersect(media.bounds) == media.bounds }) {
            val toolbar = visible.singleOrNull { n ->
                n.kind("ViewGroup") && n.children.any { it.kind("ImageView") } &&
                    n.walk().any { it.id("tab_title_lua") } &&
                    n.walk().any { it.id("root_btn") }
            }
            val close = toolbar?.children?.firstOrNull()?.takeIf { it.kind("ImageView") }?.safe(w)
            return ReadingSurface(ReadingKind.VIDEO, close, null)
        }

        val top = named("include_feed_top", "FrameLayout")
        val pager = named("viewpager", "ViewPager")
        val functions = named("include_feed_function_layout", "LinearLayout")
        if (top != null && pager != null && functions != null &&
            top.walk().any { it.id("include_feed_tv_index") } &&
            functions.walk().any { it.id("include_feed_comment_container") }) {
            val close = top.walk().singleOrNull { it.id("include_feed_img_close") && it.kind("ImageView") }?.safe(w)
            val match = imageIndex.matchEntire(named("include_feed_tv_index")?.label().orEmpty())
            val current = match?.groupValues?.get(1)?.toIntOrNull()
            val total = match?.groupValues?.get(2)?.toIntOrNull()
            val position = if (current != null && total != null && current in 1..total) ImagePosition(current, total) else null
            val count = named("include_feed_tv_comment")?.label()?.let {
                if (it == "评论") 0 else it.toIntOrNull()?.takeIf { n -> n >= 0 }
            }
            val like = named("include_feed_tv_like")?.label()?.toIntOrNull()?.takeIf { it >= 0 }
            val info = named("image_info_view")
            val overlay = named("comment_layout", "FrameLayout")
            if (overlay != null) {
                val list = overlay.walk().singleOrNull { it.id("list_view_feed_comment") && it.kind("RecyclerView") && it.visible() }
                val input = overlay.walk().singleOrNull { it.id("feed_comment_input_layout") && it.visible() }
                val region = safeViewport(list?.bounds?.intersect(w)?.intersect(overlay.bounds),
                    listOfNotNull(input?.bounds))
                // The platform can mark rendered comment TextViews editable. Only the
                // confirmed comment row's body qualifies for a read-only visual sample.
                // Actual input fields and protected native text remain excluded.
                val bodies = list?.walk()?.filter { it.id("view_comment_info") && it.kind("LinearLayout") &&
                    it.visible() && it.walk().any { child -> child.id("iv_comment_photo") && child.kind("ImageView") }
                }?.flatMap { row ->
                    row.children.asSequence().filter { it.kind("LinearLayout") && !it.editable && !it.password }
                        .filter { column -> column.walk().any { it.id("tv_comment_name") } &&
                            column.children.any { it.id("tv_comment_time") } }
                        .flatMap { it.children.asSequence() }
                        .filter { it.id("tv_comment_content") && it.kind("TextView") && it.visible() &&
                            !it.password && !it.clickable && it.focusable != true }
                }?.toList().orEmpty()
                val commentSamples = if (input == null) emptyList() else bodies.mapNotNull { node ->
                    val bounds = region?.intersect(node.bounds) ?: return@mapNotNull null
                    if (input.bounds.intersect(bounds) != null) return@mapNotNull null
                    ReadingTextSample(bounds, node.text?.takeIf { !node.editable && it.isNotBlank() })
                }.distinctBy { it.bounds }
                val end = list?.walk()?.any { it.visible() && it.label() in setOf("没有更多评论了", "暂无评论") } == true
                val headerCount = list?.walk()?.firstNotNullOfOrNull { commentCount(it.label()) }
                return ReadingSurface(ReadingKind.IMAGE_COMMENTS, close, region,
                    end || list?.canScrollForward == false, position,
                    comments = commentSamples, images = total, commentCount = headerCount ?: count,
                    likes = like, progress = projection(list, region))
            }
            val viewport = safeViewport(pager.bounds.intersect(w), listOfNotNull(top.bounds, info?.bounds, functions.bounds))
            val body = named("include_feed_text")?.let { textSamples(listOf(it), it.bounds.intersect(w)) }.orEmpty()
            val comment = functions.walk().singleOrNull { it.id("include_feed_comment_container") && it.kind("LinearLayout") }?.safe(w)
            return ReadingSurface(ReadingKind.IMAGE, close, viewport, position = position, commentControl = comment,
                body = body, images = total, commentCount = count, likes = like)
        }

        // Actual ordinary-detail toolbar: back, avatar and author group, followed by
        // follow/more controls in the enclosing header; the list shares their screen root.
        val headers = visible.filter { n ->
            n.kind("ViewGroup") && n.children.size >= 3 &&
                n.children[0].kind("ImageView") && n.children[1].kind("FrameLayout") &&
                n.children[1].walk().any { it.kind("ImageView") } &&
                n.children[2].kind("ViewGroup") && n.children[2].walk().any { it.kind("TextView") }
        }
        val matches = mutableListOf<Triple<NodeSnapshot, NodeSnapshot, NodeSnapshot>>()
        for (header in headers) {
            for (container in visible) {
                if (!container.kind("FrameLayout")) continue
                val headerHolder = container.children.singleOrNull { ch -> ch.walk().any { it === header } } ?: continue
                // The actual header contains the author group plus the follow/more siblings.
                if (headerHolder.walk().none { it.kind("TextView") && it.label() == "关注" } &&
                    headerHolder.walk().none { it.kind("TextView") && it.label() == "已关注" }) {
                    // Follow text may change. Require the stable direct sibling control structure.
                    if (headerHolder.walk().none { n ->
                            n.children.firstOrNull() === header && n.children.drop(1).any { it.kind("ImageView") }
                        }) continue
                }
                val list = container.children.filter { it !== headerHolder && it.kind("ViewGroup") }
                    .flatMap { it.children }.singleOrNull { it.kind("RecyclerView") && it.visible() } ?: continue
                if (header.bounds.bottom > list.bounds.top + (header.bounds.bottom - header.bounds.top)) continue
                matches += Triple(header, headerHolder, list)
            }
        }
        val (header, holder, list) = matches.singleOrNull() ?: return null
        val screen = visible.singleOrNull { n -> n.children.any { it === holder } &&
            n.children.any { child -> child.children.any { it === list } } } ?: return null
        val outside = screen.children.filter { it !== holder && it.children.none { child -> child === list } }
            .filter { it.visible() && it.control() }.map { it.bounds }
        val relevant = list.walk().filter { it.visible() }.toList()
        val terminal = relevant.firstOrNull { it.label() in setOf("没有更多评论了", "暂无评论", "相似动态") }
        val limit = terminal?.bounds?.top ?: list.bounds.bottom
        val readingArea = list.bounds.intersect(w)?.let {
            ScreenBounds(it.left, maxOf(it.top, holder.bounds.bottom), it.right, minOf(it.bottom, limit))
                .takeIf(ScreenBounds::valid)
        }
        val viewport = safeViewport(readingArea, outside)
        val commentCount = relevant.firstNotNullOfOrNull { commentCount(it.label()) }
            ?: 0.takeIf { relevant.any { n -> n.label() == "暂无评论" } }
        val post = list.children.asSequence().flatMap { it.walk() }.firstOrNull { n ->
            n.kind("ViewGroup") && n.children.size >= 3 && n.children[0].kind("ViewGroup") &&
                n.children[1].kind("View") && n.children[2].kind("ViewGroup") &&
                n.children[2].walk().count { it.kind("ImageView") } >= 3 &&
                n.children[0].children.any { it.kind("View") || it.kind("ViewGroup") }
        }
        val content = post?.children?.firstOrNull()
        val bodyNodes = content?.children?.filter { (it.kind("View") || it.kind("TextView")) && it.visible() }.orEmpty()
        val imageCount = content?.walk()?.count { n ->
            n.kind("FrameLayout") && n.clickable && n.children.any { it.kind("ImageView") }
        }
        // First interaction branch is the like counter in the observed post row.
        val likes = post?.children?.getOrNull(2)?.children?.firstOrNull()?.children?.firstOrNull()
            ?.walk()?.filter { it.kind("TextView") }?.map { it.label() }?.filter { digits.matches(it) }
            ?.joinToString("")?.toIntOrNull()
        val commentBodies = relevant.flatMap { row ->
            if (!row.kind("FrameLayout") || row.children.size < 3 ||
                !row.children[0].kind("FrameLayout") || row.children[0].walk().none { it.kind("ImageView") } ||
                !row.children[1].kind("ViewGroup") || !row.children[2].kind("ViewGroup") ||
                row.children[2].walk().none { it.kind("ImageView") }) emptyList()
            else row.children[1].children.let { children ->
                if (children.size >= 3 && children.first().kind("ViewGroup") &&
                    (children[1].kind("View") || children[1].kind("TextView")) &&
                    children.last().kind("ViewGroup")) listOf(children[1]) else emptyList()
            }
        }
        return ReadingSurface(ReadingKind.ORDINARY, header.children.first().safe(w), viewport,
            terminal != null || list.canScrollForward == false || !list.scrollable,
            body = textSamples(bodyNodes, readingArea, outside),
            comments = textSamples(commentBodies, readingArea, outside),
            images = imageCount, commentCount = commentCount, likes = likes,
            progress = projection(list, readingArea))
    }

    private fun commentCount(value: String): Int? =
        countLabel.matchEntire(value)?.groupValues?.get(1)?.toIntOrNull()

    private fun textSamples(nodes: List<NodeSnapshot>, viewport: ScreenBounds?, excluded: List<ScreenBounds> = emptyList()) =
        nodes.filter { it.visible() && !it.editable && !it.password }
            .mapNotNull { n ->
                val b = viewport?.intersect(n.bounds) ?: return@mapNotNull null
                // Never OCR a crop containing floating controls or author/action metadata.
                if (excluded.any { it.intersect(b) != null }) return@mapNotNull null
                ReadingTextSample(b, n.text?.takeIf { it.isNotBlank() })
            }.distinctBy { it.bounds }

    /** Transient movement evidence only, not a cross-screen content history. */
    private fun projection(list: NodeSnapshot?, viewport: ScreenBounds?): List<Pair<ScreenBounds, Int>> =
        list?.walk()?.filter { it.visible() && viewport?.intersect(it.bounds) != null }
            ?.map { it.bounds to listOf(it.className, it.viewId, it.text, it.children.size).hashCode() }
            ?.toList().orEmpty()
}
