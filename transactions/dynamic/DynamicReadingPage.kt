package com.freedom.transactions.dynamic

import android.graphics.Rect
import com.freedom.transactions.page.valid
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.subtract
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.visibleRegion
import com.freedom.transactions.page.usable
import com.freedom.transactions.page.id
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.reading.ImagePosition

internal enum class ReadingKind { ORDINARY, IMAGE, IMAGE_COMMENTS, VIDEO }
internal data class VerticalMotion(val viewport: Rect?, val bottom: Boolean)
internal data class ReadingTextSample(val bounds: Rect, val text: String?)

internal data class ReadingSurface(
    val kind: ReadingKind,
    val close: Rect?,
    val viewport: Rect?,
    val bottom: Boolean = false,
    val position: ImagePosition? = null,
    val commentControl: Rect? = null,
    val body: List<ReadingTextSample> = emptyList(),
    val comments: List<ReadingTextSample> = emptyList(),
    val images: Int? = null,
    val commentCount: Int? = null,
    val likes: Int? = null,
    val progress: List<Pair<Rect, Int>> = emptyList()
)

private fun AccessibilityNodeInfo.control() = usable() && !isEditable && !isPassword
private fun AccessibilityNodeInfo.safe(w: Rect) = bounds.let { b ->
    b.takeIf { it.valid() && w.contains(it) && isVisibleToUser && isEnabled && !isEditable && !isPassword }
}
private fun area(b: Rect) = (b.right - b.left).toLong() * (b.bottom - b.top)
private fun safeViewport(bounds: Rect?, exclusions: List<Rect>): Rect? =
    bounds?.let { initial ->
        exclusions.fold(listOf(initial)) { regions, obstacle -> regions.flatMap { it.subtract(obstacle) } }
            .filter { it.right - it.left > 2 && it.bottom - it.top > 2 }.maxByOrNull(::area)
    }

internal object DynamicReadingPage {
    private val countLabel = Regex("""^全部评论[(（](\d+)[)）]$""")
    private val digits = Regex("""^\d+$""")
    private val imageIndex = Regex("""^(\d+)\s*/\s*(\d+)$""")

    private fun position(nodes: DynamicNodes): ImagePosition? {
        val node = nodes.find("include_feed_tv_index").singleOrNull() ?: return null
        if (nodes.path(node).any {
                it.isPassword || it.isEditable || it.className?.toString() == "android.widget.EditText" ||
                    it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
            }) return null
        val label = node.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
            ?: node.contentDescription?.toString()?.trim().orEmpty()
        val match = imageIndex.matchEntire(label) ?: return null
        val current = match.groupValues[1].toIntOrNull() ?: return null
        val total = match.groupValues[2].toIntOrNull() ?: return null
        return if (current in 1..total) ImagePosition(current, total) else null
    }

    fun imagePosition(root: AccessibilityNodeInfo): ImagePosition? =
        try { DynamicNodes(root).use { position(it) } } catch (_: DynamicNodes.Unavailable) { null }

    private fun imageRegion(nodes: DynamicNodes, w: Rect, id: String, kind: String): Rect? =
        nodes.find(id).singleOrNull { it.kind(kind) }?.safe(w)

    private fun imageRegion(root: AccessibilityNodeInfo, w: Rect, id: String, kind: String): Rect? =
        try { DynamicNodes(root).use { imageRegion(it, w, id, kind) } }
        catch (_: DynamicNodes.Unavailable) { null }

    fun imageClose(root: AccessibilityNodeInfo, w: Rect) =
        imageRegion(root, w, "include_feed_img_close", "ImageView")

    fun imageComment(root: AccessibilityNodeInfo, w: Rect) =
        imageRegion(root, w, "include_feed_comment_container", "LinearLayout")

    fun imageViewport(root: AccessibilityNodeInfo, w: Rect): Rect? =
        try {
            DynamicNodes(root).use { nodes ->
                val pager = nodes.find("viewpager").singleOrNull { it.kind("ViewPager") } ?: return null
                if (nodes.find("comment_layout").any { it.kind("FrameLayout") && it.visibleRegion() && it.bounds.intersection(w) != null }) return null
                imageViewport(nodes, pager, w)
            }
        } catch (_: DynamicNodes.Unavailable) { null }

    private fun imageViewport(nodes: DynamicNodes, pager: AccessibilityNodeInfo, w: Rect): Rect? {
        val exclusions = listOf("include_feed_top" to "FrameLayout", "image_info_view" to null,
            "include_feed_function_layout" to "LinearLayout").mapNotNull { (id, kind) ->
            nodes.find(id).singleOrNull { kind == null || it.kind(kind) }
                ?.takeIf { it.visibleRegion() }?.bounds
        }
        return safeViewport(pager.takeIf { it.visibleRegion() && it.isEnabled }?.bounds?.intersection(w), exclusions)
    }

    private data class OrdinaryAnchors(val header: AccessibilityNodeInfo, val holder: AccessibilityNodeInfo,
        val list: AccessibilityNodeInfo, val screen: AccessibilityNodeInfo)

    private fun ordinaryAnchors(root: AccessibilityNodeInfo, nodes: DynamicNodes): OrdinaryAnchors? {
        fun AccessibilityNodeInfo.children() = nodes.children(this)
        fun AccessibilityNodeInfo.walk() = nodes.walk(this)
        fun header(n: AccessibilityNodeInfo): Boolean =
            n.kind("ViewGroup") && n.children().size >= 3 &&
                n.children()[0].kind("ImageView") && n.children()[1].kind("FrameLayout") &&
                n.children()[1].walk().any { it.kind("ImageView") } &&
                n.children()[2].kind("ViewGroup") && n.children()[2].walk().any { it.kind("TextView") }
        var match: Triple<AccessibilityNodeInfo, AccessibilityNodeInfo, AccessibilityNodeInfo>? = null
        var matchedScreen: AccessibilityNodeInfo? = null
        for (container in nodes.walk(root) { !it.kind("RecyclerView") }) {
            if (!container.kind("FrameLayout")) continue
            val children = container.children()
            val listHolders = children.filter { it.kind("ViewGroup") }.map { holder ->
                holder to holder.children().filter { it.kind("RecyclerView") }
            }.filter { it.second.isNotEmpty() }
            if (listHolders.isEmpty()) continue
            for (holder in children) {
                val list = listHolders.filter { it.first != holder }.flatMap { it.second }.singleOrNull() ?: continue
                for (candidate in nodes.walk(holder) { !it.kind("RecyclerView") }.filter(::header)) {
                    if (match != null) return null
                    match = Triple(candidate, holder, list)
                    matchedScreen = container
                }
            }
        }
        val (header, holder, list) = match ?: return null
        return OrdinaryAnchors(header, holder, list, matchedScreen ?: return null)
    }

    private data class OrdinaryMotion(val outside: List<Rect>, val readingArea: Rect?, val viewport: Rect?, val bottom: Boolean)

    private fun ordinaryMotion(nodes: DynamicNodes, anchors: OrdinaryAnchors, w: Rect,
                               terminal: AccessibilityNodeInfo?): OrdinaryMotion {
        val (_, holder, list, screen) = anchors
        fun AccessibilityNodeInfo.children() = nodes.children(this)
        val outside = screen.children().filter { it !== holder && it.children().none { child -> child === list } }
            .filter { it.visibleRegion() && (it.isClickable || it.isLongClickable || it.isEditable || it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_CLICK }) }.map { it.bounds }
        val limit = terminal?.bounds?.top ?: list.bounds.bottom
        val readingArea = list.takeIf { it.visibleRegion() }?.bounds?.intersection(w)?.let {
            Rect(it.left, maxOf(it.top, holder.takeIf { h -> h.visibleRegion() }?.bounds?.bottom ?: it.top),
                it.right, minOf(it.bottom, limit))
                .takeIf(Rect::valid)
        }
        val viewport = safeViewport(readingArea.takeIf { list.isEnabled }, outside)
        return OrdinaryMotion(outside, readingArea, viewport, terminal != null)
    }

    private fun terminalLabel(node: AccessibilityNodeInfo, nodes: DynamicNodes): String {
        if (nodes.path(node).any { it.isPassword || it.isEditable ||
                it.className?.toString() == "android.widget.EditText" ||
                it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SET_TEXT } }) return ""
        return node.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
            ?: node.contentDescription?.toString()?.trim().orEmpty()
    }

    private fun commentRegion(list: AccessibilityNodeInfo?, overlay: AccessibilityNodeInfo,
                              input: AccessibilityNodeInfo?, w: Rect): Rect? =
        safeViewport(list?.takeIf { it.visibleRegion() }?.bounds?.intersection(w)?.intersection(overlay.bounds),
            listOfNotNull(input?.bounds))

    private fun commentBottom(list: AccessibilityNodeInfo?, nodes: Sequence<AccessibilityNodeInfo>,
                              owner: DynamicNodes): Boolean =
        nodes.any { it.visibleRegion() && terminalLabel(it, owner) in setOf("没有更多评论了", "暂无评论") } ||
            (list?.visibleRegion() == true && list.isEnabled &&
                list.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD })

    fun verticalMotion(root: AccessibilityNodeInfo, w: Rect, kind: ReadingKind): VerticalMotion? =
        try {
            DynamicNodes(root).use { nodes ->
                when (kind) {
                    ReadingKind.ORDINARY -> {
                        val anchors = ordinaryAnchors(root, nodes) ?: return null
                        val terminal = nodes.walk(anchors.list).firstOrNull {
                            it.visibleRegion() && terminalLabel(it, nodes) in setOf("没有更多评论了", "暂无评论", "相似动态")
                        }
                        val motion = ordinaryMotion(nodes, anchors, w, terminal)
                        VerticalMotion(motion.viewport, motion.bottom)
                    }
                    ReadingKind.IMAGE_COMMENTS -> {
                        val overlay = nodes.find("comment_layout").singleOrNull { it.kind("FrameLayout") }
                            ?.takeIf { it.visibleRegion() && it.bounds.intersection(w) != null } ?: return null
                        val list = nodes.find("list_view_feed_comment", overlay).singleOrNull { it.kind("RecyclerView") }
                        val input = nodes.find("feed_comment_input_layout", overlay).singleOrNull { it.visibleRegion() }
                        val region = commentRegion(list, overlay, input, w).takeIf { list?.isEnabled == true }
                        val bottom = commentBottom(list, list?.let { nodes.walk(it) } ?: emptySequence(), nodes)
                        VerticalMotion(region, bottom)
                    }
                    else -> null
                }
            }
        } catch (_: DynamicNodes.Unavailable) { null }

    private fun videoClose(nodes: DynamicNodes, w: Rect): Rect? {
        fun AccessibilityNodeInfo.children() = nodes.children(this)
        val toolbars = nodes.find("tab_title_lua").flatMap { title ->
            val path = nodes.path(title)
            path.dropLast(1).mapIndexedNotNull { index, n ->
                n.takeIf {
                    it.kind("ViewGroup") && it.children().firstOrNull()?.kind("ImageView") == true &&
                        it.children().drop(1).any { child -> child == path[index + 1] }
                }
            }
        }.distinct()
        val close = toolbars.singleOrNull()?.children()?.firstOrNull()?.takeIf { it.kind("ImageView") }?.safe(w)
        return close
    }

    fun videoClose(root: AccessibilityNodeInfo, w: Rect): Rect? =
        try { DynamicNodes(root).use { videoClose(it, w) } } catch (_: DynamicNodes.Unavailable) { null }

    fun ordinaryClose(root: AccessibilityNodeInfo, w: Rect): Rect? =
        try { DynamicNodes(root).use { nodes ->
            ordinaryAnchors(root, nodes)?.header?.let { nodes.children(it).firstOrNull()?.safe(w) }
        } } catch (_: DynamicNodes.Unavailable) { null }

    @Suppress("DEPRECATION")
    fun read(root: AccessibilityNodeInfo): ReadingSurface? {
        if (root.packageName?.toString() != "com.immomo.momo") return null
        val window = root.window ?: return null
        val w = try {
            if (!window.isActive || window.id != root.windowId) return null
            Rect().also { window.getBoundsInScreen(it) }.takeIf { it.valid() } ?: return null
        } finally { window.recycle() }
        val nodes = DynamicNodes(root)
        fun AccessibilityNodeInfo.children() = nodes.children(this)
        fun AccessibilityNodeInfo.walk() = nodes.walk(this)
        fun textAllowed(node: AccessibilityNodeInfo) = nodes.path(node).none {
            it.isPassword || it.isEditable || it.className?.toString() == "android.widget.EditText" ||
                it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
        }
        fun safeText(node: AccessibilityNodeInfo): String? =
            if (textAllowed(node)) node.text?.toString() else null
        fun AccessibilityNodeInfo.label(): String = terminalLabel(this, nodes)
        fun textSamples(nodes: List<AccessibilityNodeInfo>, viewport: Rect?, excluded: List<Rect> = emptyList()) =
        nodes.filter { it.visibleRegion() && !it.isEditable && !it.isPassword }
            .mapNotNull { n ->
                val b = viewport?.intersection(n.bounds) ?: return@mapNotNull null
                // Never OCR a crop containing floating controls or author/action metadata.
                if (excluded.any { it.intersection(b) != null }) return@mapNotNull null
                ReadingTextSample(b, safeText(n)?.takeIf { it.isNotBlank() })
            }.distinctBy { it.bounds }

    /** Transient movement evidence only, not a cross-screen content history. */
        fun projection(nodes: List<AccessibilityNodeInfo>, viewport: Rect?): List<Pair<Rect, Int>> =
        nodes.filter { it.visibleRegion() && viewport?.intersection(it.bounds) != null }
            .map { it.bounds to listOf(it.className?.toString(), it.viewIdResourceName, safeText(it), it.childCount).hashCode() }
        try {
            // A selected feed is not a detail. Find only the required page anchors.
            if (nodes.find("home_page_layout").any { it.kind("ViewGroup") }) return null
            fun named(id: String, kind: String? = null, scope: AccessibilityNodeInfo = root) =
                nodes.find(id, scope).singleOrNull { kind == null || it.kind(kind) }

            val media = named("lua_global_media_view", "RelativeLayout")
            if (media != null && media.children().any { it.kind("View") } &&
                nodes.path(media).dropLast(1).any { it.kind("ViewPager") }) {
                // Search the known title, then only its actual ancestor chain.
                val close = videoClose(nodes, w)
                return ReadingSurface(ReadingKind.VIDEO, close, null)
            }

            val pager = named("viewpager", "ViewPager")
            if (pager != null && nodes.find("imagebrowser_iv_switcher", pager).any {
                    it.kind("ViewSwitcher") && it.children().any { child -> child.kind("ImageView") }
                }) {
                val close = imageRegion(nodes, w, "include_feed_img_close", "ImageView")
                // Only these image labels supply index/count facts. Other text
                // does not decide the image identity, close control or viewport.
                val countNode = named("include_feed_tv_comment")
                val likeNode = named("include_feed_tv_like")
                val bodyNode = named("include_feed_text")
                val position = position(nodes)
                val total = position?.total
                val count = countNode?.label()?.let {
                    if (it == "评论") 0 else it.toIntOrNull()?.takeIf { n -> n >= 0 }
                }
                val like = likeNode?.label()?.toIntOrNull()?.takeIf { it >= 0 }
                // The comment container also exists while collapsed. Its displayed
                // panel state, unlike image identity, is a geometric UI-state fact.
                val overlay = named("comment_layout", "FrameLayout")?.takeIf { it.visibleRegion() && it.bounds.intersection(w) != null }
                if (overlay != null) {
                    val list = named("list_view_feed_comment", "RecyclerView", overlay)
                    val listNodes = list?.walk()?.toList().orEmpty()
                    val input = nodes.find("feed_comment_input_layout", overlay).singleOrNull { it.visibleRegion() }
                    val readingRegion = commentRegion(list, overlay, input, w)
                    val region = readingRegion.takeIf { list?.isEnabled == true }
                    // The platform can mark rendered comment TextViews isEditable. Only the
                    // confirmed comment row's body qualifies for a read-only visual sample.
                    // Actual input fields and protected native text remain excluded.
                    val bodies = listNodes.asSequence().filter { it.id("view_comment_info") && it.kind("LinearLayout") &&
                        it.visibleRegion() && it.walk().any { child -> child.id("iv_comment_photo") && child.kind("ImageView") }
                    }.flatMap { row ->
                        row.children().asSequence().filter { it.kind("LinearLayout") && !it.isEditable && !it.isPassword }
                            .filter { column -> column.walk().any { it.id("tv_comment_name") } &&
                                column.children().any { it.id("tv_comment_time") } }
                            .flatMap { it.children().asSequence() }
                            .filter { it.id("tv_comment_content") && it.kind("TextView") && it.visibleRegion() &&
                                !it.isPassword && !it.isClickable && it.isFocusable != true }
                    }.toList()
                    val commentSamples = if (input == null) emptyList() else bodies.mapNotNull { node ->
                        val bounds = readingRegion?.intersection(node.bounds) ?: return@mapNotNull null
                        if (input.bounds.intersection(bounds) != null) return@mapNotNull null
                        ReadingTextSample(bounds, safeText(node)?.takeIf { !node.isEditable && it.isNotBlank() })
                    }.distinctBy { it.bounds }
                    val end = commentBottom(list, listNodes.asSequence(), nodes)
                    val headerCount = listNodes.firstNotNullOfOrNull { commentCount(it.label()) }
                    return ReadingSurface(ReadingKind.IMAGE_COMMENTS, close, region,
                        end, position,
                        comments = commentSamples, images = total, commentCount = headerCount ?: count,
                        likes = like, progress = projection(listNodes, readingRegion))
                }
                val viewport = imageViewport(nodes, pager, w)
                val body = bodyNode?.let { textSamples(listOf(it), it.bounds.intersection(w)) }.orEmpty()
                val comment = imageRegion(nodes, w, "include_feed_comment_container", "LinearLayout")
                return ReadingSurface(ReadingKind.IMAGE, close, viewport, position = position, commentControl = comment,
                    body = body, images = total, commentCount = count, likes = like)
            }

            // Ordinary detail has no stable resource ID: locate a FrameLayout with a
            // header holder and sibling list. List contents cannot identify the outer page.
            // Stop on the second match (ambiguity); inspect list rows only after identity.
            val (header, holder, list, screen) = ordinaryAnchors(root, nodes) ?: return null
            val listNodes = list.walk().toList()
            val relevant = listNodes.filter { it.visibleRegion() }
            val terminal = relevant.firstOrNull { it.label() in setOf("没有更多评论了", "暂无评论", "相似动态") }
            val (outside, readingArea, viewport) = ordinaryMotion(nodes, OrdinaryAnchors(header, holder, list, screen), w, terminal)
            val commentCount = relevant.firstNotNullOfOrNull { commentCount(it.label()) }
                ?: 0.takeIf { relevant.any { n -> n.label() == "暂无评论" } }
            val post = listNodes.asSequence().drop(1).firstOrNull { n ->
                n.kind("ViewGroup") && n.children().size >= 3 && n.children()[0].kind("ViewGroup") &&
                    n.children()[1].kind("View") && n.children()[2].kind("ViewGroup") &&
                    n.children()[2].walk().count { it.kind("ImageView") } >= 3 &&
                    n.children()[0].children().any { it.kind("View") || it.kind("ViewGroup") }
            }
            val content = post?.children()?.firstOrNull()
            val bodyNodes = content?.children()?.filter { (it.kind("View") || it.kind("TextView")) && it.visibleRegion() }.orEmpty()
            val imageCount = content?.walk()?.count { n ->
                n.kind("FrameLayout") && n.isClickable && n.children().any { it.kind("ImageView") }
            }
            // First interaction branch is the like counter in the observed post row.
            val likes = post?.children()?.getOrNull(2)?.children()?.firstOrNull()?.children()?.firstOrNull()
                ?.walk()?.filter { it.kind("TextView") }?.map { it.label() }?.filter { digits.matches(it) }
                ?.joinToString("")?.toIntOrNull()
            val commentBodies = relevant.flatMap { row ->
                if (!row.kind("FrameLayout") || row.children().size < 3 ||
                    !row.children()[0].kind("FrameLayout") || row.children()[0].walk().none { it.kind("ImageView") } ||
                    !row.children()[1].kind("ViewGroup") || !row.children()[2].kind("ViewGroup") ||
                    row.children()[2].walk().none { it.kind("ImageView") }) emptyList()
                else row.children()[1].children().let { children ->
                    if (children.size >= 3 && children.first().kind("ViewGroup") &&
                        (children[1].kind("View") || children[1].kind("TextView")) &&
                        children.last().kind("ViewGroup")) listOf(children[1]) else emptyList()
                }
            }
            return ReadingSurface(ReadingKind.ORDINARY, header.children().first().safe(w), viewport,
                terminal != null,
                body = textSamples(bodyNodes, readingArea, outside),
                comments = textSamples(commentBodies, readingArea, outside),
                images = imageCount, commentCount = commentCount, likes = likes,
                progress = projection(listNodes, readingArea))
        } catch (_: DynamicNodes.Unavailable) {
            return null
        } finally { nodes.close() }
    }


    private fun commentCount(value: String): Int? =
        countLabel.matchEntire(value)?.groupValues?.get(1)?.toIntOrNull()

}
