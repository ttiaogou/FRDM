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
import com.freedom.transactions.page.safeViewport
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.visibleRegion
import com.freedom.transactions.page.id
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.reading.ImagePosition

internal enum class ReadingKind { ORDINARY, IMAGE, IMAGE_COMMENTS, VIDEO, LOCATION }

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
    val likes: Int? = null
)

internal fun AccessibilityNodeInfo.safe(w: Rect) = bounds.let { b ->
    b.takeIf { it.valid() && w.contains(it) && isVisibleToUser && isEnabled && !isEditable && !isPassword }
}
internal object DynamicReadingPage {
    private val digits = Regex("""^\d+$""")

    @Suppress("DEPRECATION")
    fun read(root: AccessibilityNodeInfo, entered: ReadingKind? = null, facts: Boolean = true, returnOnly: Boolean = false): ReadingSurface? {
        val w = activeBounds(root) ?: return null
        val nodes = ReadingNodes(root, w)
        return with(nodes) {
        try {
            // A selected feed is not a detail. Find only the required page anchors.
            if (find("home_page_layout").any { it.kind("ViewGroup") }) return null

            if (entered == null || entered == ReadingKind.LOCATION) {
                val toolbar = root.walk { !it.kind("RecyclerView") }.firstOrNull { node ->
                    node.kind("ViewGroup") && childOrNull(node, 1)?.let {
                        it.kind("TextView") && it.text?.toString() == "地点打卡" && it.isVisibleToUser
                    } == true
                }
                if (toolbar != null) {
                    val close = childOrNull(toolbar, 0)?.takeIf { it.kind("ImageView") && it.isClickable }?.safe(w)
                    return ReadingSurface(ReadingKind.LOCATION, close, null)
                }
                if (entered == ReadingKind.LOCATION) return null
            }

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

            if (entered == null && (try { isImageDetail(root) } catch (_: NodeUnavailable) { false })) return ReadingSurface(ReadingKind.IMAGE, null, null)

            // Ordinary detail has no stable resource ID: locate a FrameLayout with a
            // header holder and sibling list. List contents cannot identify the outer page.
            // Stop on the second match (ambiguity); inspect list rows only after identity.
            fun header(n: AccessibilityNodeInfo): Boolean {
                if (!n.kind("ViewGroup")) return false
                val children = n.childSlots()
                return ((entered == ReadingKind.ORDINARY && children.firstOrNull() == null) || children.firstOrNull()?.kind("ImageView") == true) &&
                    children.drop(1).any { it?.kind("FrameLayout") == true } &&
                    children.drop(1).any { it?.kind("ViewGroup") == true }
            }
            if (returnOnly && entered == ReadingKind.ORDINARY) {
                val toolbar = root.walk { !it.kind("RecyclerView") }.filter(::header).singleOrNull()
                    ?: return null
                val close = childOrNull(toolbar, 0)?.takeIf { it.kind("ImageView") && it.isClickable }?.safe(w)
                return ReadingSurface(ReadingKind.ORDINARY, close, null)
            }
            var match: Triple<AccessibilityNodeInfo, AccessibilityNodeInfo, AccessibilityNodeInfo>? = null
            var matchedScreen: AccessibilityNodeInfo? = null
            var matchedListHolder: AccessibilityNodeInfo? = null
            for (container in root.walk { !it.kind("RecyclerView") }) {
                if (!container.kind("FrameLayout")) continue
                val children = container.childSlots().filterNotNull()
                val listHolders = children.filter { it.kind("ViewGroup") }.map { holder ->
                    holder to holder.childSlots().filterNotNull().filter { it.kind("RecyclerView") }
                }.filter { it.second.isNotEmpty() }
                if (listHolders.isEmpty()) continue
                for (holder in children) {
                    val list = listHolders.filter { it.first != holder }.flatMap { it.second }.singleOrNull() ?: continue
                    for (candidate in holder.walk { !it.kind("RecyclerView") }.filter(::header)) {
                        if (match != null) return null
                        match = Triple(candidate, holder, list)
                        matchedScreen = container
                        matchedListHolder = listHolders.first { list in it.second }.first
                    }
                }
            }
            val (header, holder, list) = match ?: return null
            val close = try { childOrNull(header, 0)?.takeIf { it.kind("ImageView") }?.safe(w) } catch (_: NodeUnavailable) { null }
            val screen = matchedScreen ?: return null
            return readOrdinaryFacts(screen, holder, matchedListHolder ?: return null, list, close, facts)
        } catch (_: NodeUnavailable) {
            return null
        } finally { release() }
        }
    }


    // Identity is established before optional reading facts are consumed.
    private fun ReadingNodes.readOrdinaryFacts(
        screen: AccessibilityNodeInfo,
        holder: AccessibilityNodeInfo,
        listHolder: AccessibilityNodeInfo,
        list: AccessibilityNodeInfo,
        close: Rect?,
        facts: Boolean
    ): ReadingSurface {
        return try {
            // Unavailable reading geometry cannot invalidate the recognized detail.
            val outside = try {
                screen.children().filter { it != holder && it != listHolder }
                    .filter { it.visibleRegion() && (it.isClickable || it.isLongClickable || it.isEditable || it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_CLICK }) }.map { it.bounds }
            } catch (_: NodeUnavailable) { null }
            val listNodes = mutableListOf<AccessibilityNodeInfo>()
            val children = mutableMapOf<AccessibilityNodeInfo, MutableMap<Int, AccessibilityNodeInfo>>()
            val textAllowed = mutableSetOf<AccessibilityNodeInfo>()
            val listTextAllowed = try { path(list).none { it.protectedText() } } catch (_: NodeUnavailable) { false }
            if (listTextAllowed) textAllowed.add(list)
            fun slots(node: AccessibilityNodeInfo) =
                (0 until node.childCount).map { children[node]?.get(it) }
            fun label(node: AccessibilityNodeInfo) =
                if (node in textAllowed) node.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
                    ?: node.contentDescription?.toString()?.trim().orEmpty() else ""
            var terminal: AccessibilityNodeInfo? = null
            var observedCommentCount: Int? = null
            var noComments = false
            try {
                for (node in walkNodes(list, { it }, { true }, { it.childCount }, child = { parent, index ->
                    childOrNull(parent, index)?.also { child ->
                        if (facts) children.getOrPut(parent) { mutableMapOf() }[index] = child
                        if (parent in textAllowed && !child.protectedText()) textAllowed.add(child)
                    }
                })) {
                    if (facts) listNodes.add(node)
                    if (node.visibleRegion() && (facts || terminal == null)) {
                        val label = label(node)
                        if (facts) {
                            if (observedCommentCount == null) observedCommentCount = commentCount(label)
                            if (label == "暂无评论") noComments = true
                        }
                        if (terminal == null && label in setOf("没有更多评论了", "暂无评论", "相似动态")) {
                            terminal = node
                            if (!facts) break
                        }
                    }
                }
            } catch (_: NodeUnavailable) { /* Keep facts already read from this list. */ }
            val relevant = listNodes.filter { it.visibleRegion() }
            val limit = terminal?.bounds?.top ?: list.bounds.bottom
            val readingArea = list.takeIf { it.visibleRegion() }?.bounds?.intersection(w)?.let {
                Rect(it.left, maxOf(it.top, holder.takeIf { h -> h.visibleRegion() }?.bounds?.bottom ?: it.top),
                    it.right, minOf(it.bottom, limit))
                    .takeIf(Rect::valid)
            }
            val viewport = outside?.let { safeViewport(readingArea.takeIf { list.isEnabled }, it) }
            if (!facts) return ReadingSurface(ReadingKind.ORDINARY, close, viewport, terminal != null)
            val commentCount = observedCommentCount ?: 0.takeIf { noComments }
            val post = listNodes.asSequence().drop(1).firstNotNullOfOrNull { n ->
                try {
                    if (!n.kind("ViewGroup") || n.childCount < 3) null
                    else {
                        val content = children[n]?.get(0)
                        val interaction = children[n]?.get(2)
                        if (content?.kind("ViewGroup") != true ||
                            children[n]?.get(1)?.kind("View") != true ||
                            interaction?.kind("ViewGroup") != true) null
                        else {
                            val children = slots(content)
                            if (children.any { it?.kind("View") == true || it?.kind("ViewGroup") == true })
                                Triple(content, interaction, children)
                            else null
                        }
                    }
                } catch (_: NodeUnavailable) { null }
            }
            val content = post?.first
            val body = try {
                val bodyNodes = post?.third?.filterNotNull()?.filter { (it.kind("View") || it.kind("TextView")) && it.visibleRegion() }.orEmpty()
                if (outside == null) emptyList() else textSamples(bodyNodes.filter { it in textAllowed }, readingArea, outside)
            } catch (_: NodeUnavailable) { emptyList() }
            val imageCount = content?.let { scope ->
                walkNodes(scope, { it }, { true }, { it.childCount }, child = { parent, index -> children[parent]?.get(index) })
                    .count { n -> n.kind("FrameLayout") && n.isClickable && slots(n).any { it?.kind("ImageView") == true } }
            }
            // First interaction branch is the like counter in the observed post row.
            val likes = post?.second?.let { children[it]?.get(0) }?.let { children[it]?.get(0) }
                ?.let { scope -> walkNodes(scope, { it }, { true }, { it.childCount }, child = { parent, index -> children[parent]?.get(index) }) }
                ?.filter { it.kind("TextView") }?.map { label(it) }?.filter { digits.matches(it) }
                ?.joinToString("")?.toIntOrNull()
            val commentBodies = relevant.flatMap { row ->
                try {
                if (!row.kind("FrameLayout") || row.childCount < 3) emptyList()
                else slots(row).let { parts ->
                    if (parts[0]?.kind("FrameLayout") != true || parts[1]?.kind("ViewGroup") != true ||
                        parts[2]?.kind("ViewGroup") != true) emptyList()
                    else parts[1]?.let(::slots)?.let { children ->
                        if (children.size >= 3 && children.first()?.kind("ViewGroup") == true &&
                            children.last()?.kind("ViewGroup") == true)
                            listOfNotNull(children[1]).filter { it.kind("View") || it.kind("TextView") }
                        else emptyList()
                    }.orEmpty()
                }
                } catch (_: NodeUnavailable) { emptyList() }
            }
            ReadingSurface(ReadingKind.ORDINARY, close, viewport,
                terminal != null,
                body = body,
                comments = commentBodies.flatMap { node ->
                    try { if (outside == null) emptyList() else textSamples(listOf(node).filter { it in textAllowed }, readingArea, outside) }
                    catch (_: NodeUnavailable) { emptyList() }
                }.distinctBy { it.bounds },
                images = imageCount, commentCount = commentCount, likes = likes)
        } catch (_: NodeUnavailable) {
            ReadingSurface(ReadingKind.ORDINARY, close, null)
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
    fun childOrNull(parent: AccessibilityNodeInfo, index: Int) =
        if (index in 0 until parent.childCount) parent.getChild(index)?.let(::own) else null
    // Preserve native indices even when an individual child is unavailable.
    fun AccessibilityNodeInfo.childSlots() = (0 until childCount).map { childOrNull(this, it) }
    fun AccessibilityNodeInfo.children() = childSlots().map { it ?: throw NodeUnavailable() }
    fun AccessibilityNodeInfo.walk(descend: (AccessibilityNodeInfo) -> Boolean = { true }) =
        walkNodes(this, { it }, descend, { it.childCount }, child = ::childOrNull)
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
    fun textSamples(nodes: List<AccessibilityNodeInfo>, viewport: Rect?, excluded: List<Rect> = emptyList()) =
    nodes.filter { it.visibleRegion() && !it.isEditable && !it.isPassword }
        .mapNotNull { n ->
            val b = viewport?.intersection(n.bounds) ?: return@mapNotNull null
            // Never OCR a crop containing floating controls or author/action metadata.
            if (excluded.any { it.intersection(b) != null }) return@mapNotNull null
            try {
                ReadingTextSample(b, n.text?.toString()?.takeIf { it.isNotBlank() })
            } catch (_: NodeUnavailable) { null }
        }.distinctBy { it.bounds }

    fun named(id: String, kind: String? = null, scope: AccessibilityNodeInfo = root) =
        find(id, scope).singleOrNull { kind == null || it.kind(kind) }
    fun release() { owned.forEach { if (it !== root) it.recycle() } }
}
