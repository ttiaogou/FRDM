package com.freedom.transactions.dynamic

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ReadRejection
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
    val progress: List<Pair<ScreenBounds, Int>> = emptyList(),
    // The structural identity and close control may be proven even when
    // the reading plan, progress or image position cannot be consumed.
    val readingEvidenceComplete: Boolean = true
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
        if (!page.window.isActive || page.window.packageName != "com.immomo.momo") return null
        val partial = page.partialReason != null
        if (partial && (page.partialReason != ReadRejection.BUDGET_FIELD ||
                page.sampledRevisionsUnchanged != true)
        ) return null
        val all = page.nodes.walk().toList()
        if (partial) {
            // The existing recognizers use raw hierarchy and unique controls.
            // Missing slots or unknown structural fields cannot prove them.
            if (all.any {
                    it.directChildrenComplete != true || it.childGaps.isNotEmpty() ||
                        it.classNameRead != FieldRead.COMPLETE || it.viewIdRead != FieldRead.COMPLETE
                } || all.none {
                    it.textRead == FieldRead.TRUNCATED || it.contentDescriptionRead == FieldRead.TRUNCATED
                }
            ) return null
        } else if (all.any { it.truncated }) return null
        fun textKnown(node: NodeSnapshot): Boolean =
            !partial || (node.textRead == FieldRead.COMPLETE || node.textRead == FieldRead.SUPPRESSED &&
                node.text == null && (node.editable || node.password)) &&
                (node.contentDescriptionRead == FieldRead.COMPLETE ||
                    node.contentDescriptionRead == FieldRead.SUPPRESSED &&
                    node.contentDescription == null && (node.editable || node.password))
        val w = page.window.bounds
        // A selected feed is not a detail. The remaining recognizers use detached
        // structural evidence, without visibility, enabled or geometric predicates.
        if (all.any { it.id("home_page_layout") && it.kind("ViewGroup") }) return null
        fun named(id: String, kind: String? = null) =
            all.singleOrNull { it.id(id) && (kind == null || it.kind(kind)) }

        val media = named("lua_global_media_view", "RelativeLayout")
        if (media != null && media.children.any { it.kind("View") } &&
            all.any { it.kind("ViewPager") && it.walk().any { child -> child === media } }) {
            val toolbar = all.singleOrNull { n ->
                n.kind("ViewGroup") && n.children.firstOrNull()?.kind("ImageView") == true &&
                    n.children.drop(1).any { child -> child.walk().any { it.id("tab_title_lua") } }
            }
            val close = toolbar?.children?.firstOrNull()?.takeIf { it.kind("ImageView") }?.safe(w)
            return ReadingSurface(ReadingKind.VIDEO, close, null)
        }

        val top = named("include_feed_top", "FrameLayout")
        val pager = named("viewpager", "ViewPager")
        val functions = named("include_feed_function_layout", "LinearLayout")
        if (pager != null && pager.walk().any {
                it.id("imagebrowser_iv_switcher") && it.kind("ViewSwitcher") &&
                    it.children.any { child -> child.kind("ImageView") }
            }) {
            val close = named("include_feed_img_close", "ImageView")?.safe(w)
            // Only these image labels supply index/count facts. Other text
            // does not decide the image identity, close control or viewport.
            val indexNode = named("include_feed_tv_index")
            val countNode = named("include_feed_tv_comment")
            val likeNode = named("include_feed_tv_like")
            val bodyNode = named("include_feed_text")
            val match = imageIndex.matchEntire(indexNode?.label().orEmpty())
            val current = match?.groupValues?.get(1)?.toIntOrNull()
            val total = match?.groupValues?.get(2)?.toIntOrNull()
            val position = if (current != null && total != null && current in 1..total) ImagePosition(current, total) else null
            val count = countNode?.label()?.let {
                if (it == "评论") 0 else it.toIntOrNull()?.takeIf { n -> n >= 0 }
            }
            val like = likeNode?.label()?.toIntOrNull()?.takeIf { it >= 0 }
            val info = named("image_info_view")
            // The comment container also exists while collapsed. Its displayed
            // panel state, unlike image identity, is a geometric UI-state fact.
            val overlay = named("comment_layout", "FrameLayout")?.takeIf { it.visible() && it.bounds.intersect(w) != null }
            if (listOfNotNull(indexNode, countNode, likeNode, bodyNode).any { !textKnown(it) }) {
                return ReadingSurface(
                    if (overlay == null) ReadingKind.IMAGE else ReadingKind.IMAGE_COMMENTS,
                    close, null, readingEvidenceComplete = false
                )
            }
            if (overlay != null) {
                val overlayNodes = overlay.walk().toList()
                val list = overlayNodes.singleOrNull { it.id("list_view_feed_comment") && it.kind("RecyclerView") }
                val listNodes = list?.walk()?.toList().orEmpty()
                if (listNodes.any { !textKnown(it) })
                    return ReadingSurface(ReadingKind.IMAGE_COMMENTS, close, null, readingEvidenceComplete = false)
                val input = overlayNodes.singleOrNull { it.id("feed_comment_input_layout") && it.visible() }
                val readingRegion = safeViewport(list?.takeIf { it.visible() }?.bounds?.intersect(w)?.intersect(overlay.bounds),
                    listOfNotNull(input?.bounds))
                val region = readingRegion.takeIf { list?.enabled == true && list.scrollable }
                // The platform can mark rendered comment TextViews editable. Only the
                // confirmed comment row's body qualifies for a read-only visual sample.
                // Actual input fields and protected native text remain excluded.
                val bodies = listNodes.asSequence().filter { it.id("view_comment_info") && it.kind("LinearLayout") &&
                    it.visible() && it.walk().any { child -> child.id("iv_comment_photo") && child.kind("ImageView") }
                }.flatMap { row ->
                    row.children.asSequence().filter { it.kind("LinearLayout") && !it.editable && !it.password }
                        .filter { column -> column.walk().any { it.id("tv_comment_name") } &&
                            column.children.any { it.id("tv_comment_time") } }
                        .flatMap { it.children.asSequence() }
                        .filter { it.id("tv_comment_content") && it.kind("TextView") && it.visible() &&
                            !it.password && !it.clickable && it.focusable != true }
                }.toList()
                val commentSamples = if (input == null) emptyList() else bodies.mapNotNull { node ->
                    val bounds = readingRegion?.intersect(node.bounds) ?: return@mapNotNull null
                    if (input.bounds.intersect(bounds) != null) return@mapNotNull null
                    ReadingTextSample(bounds, node.text?.takeIf { !node.editable && it.isNotBlank() })
                }.distinctBy { it.bounds }
                val end = listNodes.any { it.visible() && it.label() in setOf("没有更多评论了", "暂无评论") }
                val headerCount = listNodes.firstNotNullOfOrNull { commentCount(it.label()) }
                return ReadingSurface(ReadingKind.IMAGE_COMMENTS, close, region,
                    end || (list?.visible() == true && list.enabled && list.canScrollForward == false), position,
                    comments = commentSamples, images = total, commentCount = headerCount ?: count,
                    likes = like, progress = projection(listNodes, readingRegion))
            }
            val exclusions = listOfNotNull(top, info, functions).filter { it.visible() }.map { it.bounds }
            val viewport = safeViewport(pager.takeIf { it.visible() && it.enabled && it.scrollable }?.bounds?.intersect(w),
                exclusions)
            val body = bodyNode?.let { textSamples(listOf(it), it.bounds.intersect(w)) }.orEmpty()
            val comment = named("include_feed_comment_container", "LinearLayout")?.safe(w)
            return ReadingSurface(ReadingKind.IMAGE, close, viewport, position = position, commentControl = comment,
                body = body, images = total, commentCount = count, likes = like)
        }

        // Ordinary detail lacks unique resource IDs in the observed samples:
        // the author header and its sibling list under one frame identify the surface.
        val headers = all.filter { n ->
            n.kind("ViewGroup") && n.children.size >= 3 &&
                n.children[0].kind("ImageView") && n.children[1].kind("FrameLayout") &&
                n.children[1].walk().any { it.kind("ImageView") } &&
                n.children[2].kind("ViewGroup") && n.children[2].walk().any { it.kind("TextView") }
        }
        val matches = mutableListOf<Triple<NodeSnapshot, NodeSnapshot, NodeSnapshot>>()
        for (header in headers) {
            for (container in all) {
                if (!container.kind("FrameLayout")) continue
                val headerHolder = container.children.singleOrNull { ch -> ch.walk().any { it === header } } ?: continue
                val list = container.children.filter { it !== headerHolder && it.kind("ViewGroup") }
                    .flatMap { it.children }.singleOrNull { it.kind("RecyclerView") } ?: continue
                matches += Triple(header, headerHolder, list)
            }
        }
        val (header, holder, list) = matches.singleOrNull() ?: return null
        val screen = all.singleOrNull { n -> n.children.any { it === holder } &&
            n.children.any { child -> child.children.any { it === list } } } ?: return null
        val outside = screen.children.filter { it !== holder && it.children.none { child -> child === list } }
            .filter { it.visible() && (it.clickable || it.longClickable || it.editable || it.hasClickAction == true) }.map { it.bounds }
        // End markers, post counts, text and progress consume this list.
        // The surrounding header's unrelated text is not part of that proof.
        val listNodes = list.walk().toList()
        if (listNodes.any { !textKnown(it) })
            return ReadingSurface(ReadingKind.ORDINARY, header.children.first().safe(w), null,
                readingEvidenceComplete = false)
        val relevant = listNodes.filter { it.visible() }
        val terminal = relevant.firstOrNull { it.label() in setOf("没有更多评论了", "暂无评论", "相似动态") }
        val limit = terminal?.bounds?.top ?: list.bounds.bottom
        val readingArea = list.takeIf { it.visible() }?.bounds?.intersect(w)?.let {
            ScreenBounds(it.left, maxOf(it.top, holder.takeIf { h -> h.visible() }?.bounds?.bottom ?: it.top),
                it.right, minOf(it.bottom, limit))
                .takeIf(ScreenBounds::valid)
        }
        val viewport = safeViewport(readingArea.takeIf { list.enabled && list.scrollable }, outside)
        val commentCount = relevant.firstNotNullOfOrNull { commentCount(it.label()) }
            ?: 0.takeIf { relevant.any { n -> n.label() == "暂无评论" } }
        val post = listNodes.asSequence().drop(1).firstOrNull { n ->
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
            terminal != null || (list.visible() && list.enabled && list.canScrollForward == false),
            body = textSamples(bodyNodes, readingArea, outside),
            comments = textSamples(commentBodies, readingArea, outside),
            images = imageCount, commentCount = commentCount, likes = likes,
            progress = projection(listNodes, readingArea))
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
    private fun projection(nodes: List<NodeSnapshot>, viewport: ScreenBounds?): List<Pair<ScreenBounds, Int>> =
        nodes.filter { it.visible() && viewport?.intersect(it.bounds) != null }
            .map { it.bounds to listOf(it.className, it.viewId, it.text, it.children.size).hashCode() }
}
