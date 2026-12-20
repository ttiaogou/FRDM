package com.freedom.transactions.dynamic

import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.page.protectedText
import com.freedom.transactions.page.walkNodes
import com.freedom.transactions.page.MOMO
import java.util.Collections
import java.util.IdentityHashMap
import com.freedom.transactions.page.NodeUnavailable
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
internal fun AccessibilityNodeInfo.safe(w: Rect) = bounds.let { b ->
    b.takeIf { it.valid() && w.contains(it) && isVisibleToUser && isEnabled && !isEditable && !isPassword }
}
private fun area(b: Rect) = (b.right - b.left).toLong() * (b.bottom - b.top)
internal fun safeViewport(bounds: Rect?, exclusions: List<Rect>): Rect? =
    bounds?.let { initial ->
        exclusions.fold(listOf(initial)) { regions, obstacle -> regions.flatMap { it.subtract(obstacle) } }
            .filter { it.right - it.left > 2 && it.bottom - it.top > 2 }.maxByOrNull(::area)
    }

internal object DynamicReadingPage {
    private val digits = Regex("""^\d+$""")

    @Suppress("DEPRECATION")
    fun read(root: AccessibilityNodeInfo, entered: ReadingKind? = null, facts: Boolean = true): ReadingSurface? {
        val w = activeBounds(root) ?: return null
        val nodes = ReadingNodes(root, w)
        return with(nodes) {
        try {
            // A selected feed is not a detail. Find only the required page anchors.
            if (entered == null && find("home_page_layout").any { it.kind("ViewGroup") }) return null
            if (entered == ReadingKind.IMAGE || entered == ReadingKind.IMAGE_COMMENTS)
                return readImageDetail(entered = true, facts = facts)

            val media = if (entered == null) named("lua_global_media_view", "RelativeLayout") else null
            if (entered == ReadingKind.VIDEO || (media != null && media.children().any { it.kind("View") } &&
                path(media).dropLast(1).any { it.kind("ViewPager") })) {
                // Search the known title, then only its actual ancestor chain.
                val toolbars = find("tab_title_lua").flatMap { title ->
                    val path = path(title)
                    path.dropLast(1).mapIndexedNotNull { index, n ->
                        n.takeIf {
                            it.kind("ViewGroup") && it.children().firstOrNull()?.kind("ImageView") == true &&
                                it.children().drop(1).any { child -> child == path[index + 1] }
                        }
                    }
                }.distinct()
                val close = toolbars.singleOrNull()?.children()?.firstOrNull()?.takeIf { it.kind("ImageView") }?.safe(w)
                return if (entered == ReadingKind.VIDEO && close == null) null
                    else ReadingSurface(ReadingKind.VIDEO, close, null)
            }

            if (entered == null) readImageDetail()?.let { return it }

            // Ordinary detail has no stable resource ID: locate a FrameLayout with a
            // header holder and sibling list. List contents cannot identify the outer page.
            // Stop on the second match (ambiguity); inspect list rows only after identity.
            fun header(n: AccessibilityNodeInfo): Boolean =
                n.kind("ViewGroup") && n.children().size >= 3 &&
                    n.children()[0].kind("ImageView") && n.children()[1].kind("FrameLayout") &&
                    n.children()[2].kind("ViewGroup") &&
                    (entered != null || (n.children()[1].walk().any { it.kind("ImageView") } &&
                        n.children()[2].walk().any { it.kind("TextView") }))
            var match: Triple<AccessibilityNodeInfo, AccessibilityNodeInfo, AccessibilityNodeInfo>? = null
            var matchedScreen: AccessibilityNodeInfo? = null
            for (container in root.walk { !it.kind("RecyclerView") }) {
                if (!container.kind("FrameLayout")) continue
                val children = container.children()
                val listHolders = children.filter { it.kind("ViewGroup") }.map { holder ->
                    holder to holder.children().filter { it.kind("RecyclerView") }
                }.filter { it.second.isNotEmpty() }
                if (listHolders.isEmpty()) continue
                for (holder in children) {
                    val list = listHolders.filter { it.first != holder }.flatMap { it.second }.singleOrNull() ?: continue
                    for (candidate in holder.walk { !it.kind("RecyclerView") }.filter(::header)) {
                        if (match != null) return null
                        match = Triple(candidate, holder, list)
                        matchedScreen = container
                    }
                }
            }
            val (header, holder, list) = match ?: return null
            val screen = matchedScreen ?: return null
            val outside = screen.children().filter { it != holder && it.children().none { child -> child == list } }
                .filter { it.visibleRegion() && (it.isClickable || it.isLongClickable || it.isEditable || it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_CLICK }) }.map { it.bounds }
            // End markers, post counts, text and progress consume this list.
            // The surrounding header's unrelated text is not part of that proof.
            val listNodes = list.walk().toList()
            val relevant = listNodes.filter { it.visibleRegion() }
            val terminal = relevant.firstOrNull { it.label() in setOf("没有更多评论了", "暂无评论", "相似动态") }
            val limit = terminal?.bounds?.top ?: list.bounds.bottom
            val readingArea = list.takeIf { it.visibleRegion() }?.bounds?.intersection(w)?.let {
                Rect(it.left, maxOf(it.top, holder.takeIf { h -> h.visibleRegion() }?.bounds?.bottom ?: it.top),
                    it.right, minOf(it.bottom, limit))
                    .takeIf(Rect::valid)
            }
            val viewport = safeViewport(readingArea.takeIf { list.isEnabled }, outside)
            if (!facts) return ReadingSurface(ReadingKind.ORDINARY, header.children().first().safe(w), viewport,
                terminal != null)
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
        } catch (_: NodeUnavailable) {
            return null
        } finally { release() }
        }
    }



}

@Suppress("DEPRECATION")
internal class ReadingNodes(val root: AccessibilityNodeInfo, val w: Rect) {
    private val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    fun own(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        owned.add(node)
        if (node.packageName?.toString() != root.packageName?.toString() || node.windowId != root.windowId) throw NodeUnavailable()
        return node
    }
    fun child(parent: AccessibilityNodeInfo, index: Int) = own(parent.getChild(index) ?: throw NodeUnavailable())
    fun AccessibilityNodeInfo.children() = (0 until childCount).map { child(this, it) }
    fun AccessibilityNodeInfo.walk(descend: (AccessibilityNodeInfo) -> Boolean = { true }) =
        walkNodes(this, { it }, descend, { it.childCount }, child = ::child)
    fun find(id: String, scope: AccessibilityNodeInfo = root): List<AccessibilityNodeInfo> {
        val fullId = "$MOMO:id/$id"
        val found = scope.findAccessibilityNodeInfosByViewId(fullId)
        owned.addAll(found)
        found.forEach { own(it) }
        return if (scope.viewIdResourceName == fullId && found.none { it == scope }) listOf(scope) + found else found
    }
    fun path(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        var current = node
        while (current != root) {
            if (result.any { it == current }) throw NodeUnavailable()
            result.add(current)
            current = own(current.parent ?: throw NodeUnavailable())
        }
        result.add(root)
        return result.asReversed()
    }
    fun textAllowed(node: AccessibilityNodeInfo) = path(node).none { it.protectedText() }
    fun safeText(node: AccessibilityNodeInfo): String? =
        if (textAllowed(node)) node.text?.toString() else null
    fun AccessibilityNodeInfo.label(): String =
        safeText(this)?.trim()?.takeIf(String::isNotEmpty) ?:
            (if (textAllowed(this)) contentDescription?.toString()?.trim() else null).orEmpty()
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

    fun named(id: String, kind: String? = null, scope: AccessibilityNodeInfo = root) =
        find(id, scope).singleOrNull { kind == null || it.kind(kind) }
    fun release() { owned.forEach { if (it !== root) it.recycle() } }
}

private val countLabel = Regex("""^全部评论[(（](\d+)[)）]$""")
internal fun commentCount(value: String): Int? = countLabel.matchEntire(value)?.groupValues?.get(1)?.toIntOrNull()
