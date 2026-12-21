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
            // Keep only the active traversal branch and actual reading facts.
            class Branch(val node: AccessibilityNodeInfo, val allowed: Boolean,
                val inContent: Boolean = false, val likeDepth: Int = -1,
                val body: Boolean = false, val comment: Boolean = false) {
                val slots by lazy { node.childSlots() }
                var content: Branch? = null
                var interaction: AccessibilityNodeInfo? = null
                var commentContainer: Branch? = null
                var commentNode: AccessibilityNodeInfo? = null
            }
            val bodyNodes = mutableListOf<AccessibilityNodeInfo>()
            val commentBodies = mutableListOf<AccessibilityNodeInfo>()
            var terminal: AccessibilityNodeInfo? = null
            var observedCommentCount: Int? = null
            var noComments = false
            var postFound = false
            var images = 0
            var imageComplete = true
            var likeFound = false
            var likeComplete = true
            val likeDigits = StringBuilder()
            val listTextAllowed = try { path(list).none { it.protectedText() } } catch (_: NodeUnavailable) { false }
            fun label(branch: Branch): String =
                if (branch.allowed) branch.node.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
                    ?: branch.node.contentDescription?.toString()?.trim().orEmpty() else ""
            try {
                for (branch in walkNodes(Branch(list, listTextAllowed), { it.node }, { true },
                    { it.node.childCount }, child = { parent, index ->
                        val child = if (facts) parent.slots.getOrNull(index) else childOrNull(parent.node, index)
                        if (child == null) {
                            if (parent.inContent) imageComplete = false
                            if (parent.likeDepth >= 0) likeComplete = false
                            null
                        } else if (parent.content?.node == child) parent.content
                        else if (parent.commentContainer?.node == child) parent.commentContainer
                        else Branch(child, parent.allowed && !child.protectedText(),
                            inContent = parent.inContent,
                            likeDepth = when {
                                parent.interaction == child -> 0
                                parent.likeDepth in 0..1 && index == 0 -> parent.likeDepth + 1
                                parent.likeDepth == 2 -> 2
                                else -> -1
                            },
                            body = false,
                            comment = parent.commentNode == child)
                    })) {
                    val node = branch.node
                    val visible = node.visibleRegion()
                    if (visible && (facts || terminal == null)) {
                        val value = label(branch)
                        if (facts) {
                            if (observedCommentCount == null) observedCommentCount = commentCount(value)
                            if (value == "暂无评论") noComments = true
                        }
                        if (terminal == null && value in setOf("没有更多评论了", "暂无评论", "相似动态")) {
                            terminal = node
                            if (!facts) break
                        }
                    }
                    if (!facts) continue
                    if (!postFound && node != list && node.kind("ViewGroup") && node.childCount >= 3) {
                        val parts = branch.slots
                        val content = parts[0]
                        val interaction = parts[2]
                        if (content?.kind("ViewGroup") == true && parts[1]?.kind("View") == true &&
                            interaction?.kind("ViewGroup") == true) {
                            val candidate = Branch(content, branch.allowed && !content.protectedText(), inContent = true, body = true)
                            if (candidate.slots.any { it?.kind("View") == true || it?.kind("ViewGroup") == true }) {
                                postFound = true
                                branch.content = candidate
                                branch.interaction = interaction
                            }
                        }
                    }
                    if (branch.inContent) {
                        if (branch.slots.any { it == null }) imageComplete = false
                        if (node.kind("FrameLayout") && node.isClickable &&
                            branch.slots.any { it?.kind("ImageView") == true }) images++
                    }
                    if (branch.likeDepth == 2) {
                        likeFound = true
                        if (node.kind("TextView")) label(branch).takeIf { digits.matches(it) }?.let { likeDigits.append(it) }
                    }
                    if (branch.body && branch.inContent && node.kind("ViewGroup") && branch.slots.isNotEmpty()) {
                        // Only the immediate children of the matched content are body samples.
                        if (branch.allowed) {
                            branch.slots.filterNotNull().filter {
                                (it.kind("View") || it.kind("TextView")) && it.visibleRegion() && !it.protectedText()
                            }.forEach { bodyNodes.add(it) }
                        }
                    }
                    if (visible && node.kind("FrameLayout") && node.childCount >= 3) {
                        val parts = branch.slots
                        val container = parts[1]
                        if (parts[0]?.kind("FrameLayout") == true && container?.kind("ViewGroup") == true &&
                            parts[2]?.kind("ViewGroup") == true) {
                            val candidate = Branch(container, branch.allowed && !container.protectedText(),
                                inContent = branch.inContent, likeDepth = if (branch.likeDepth == 2) 2 else -1)
                            val rows = candidate.slots
                            if (rows.size >= 3 && rows.first()?.kind("ViewGroup") == true && rows.last()?.kind("ViewGroup") == true) {
                                candidate.commentNode = rows[1]?.takeIf { it.kind("View") || it.kind("TextView") }
                                branch.commentContainer = candidate
                            }
                        }
                    }
                    if (branch.comment && branch.allowed) commentBodies.add(node)
                }
            } catch (_: NodeUnavailable) {
                imageComplete = false
                likeComplete = false
            }
            val limit = terminal?.bounds?.top ?: list.bounds.bottom
            val readingArea = list.takeIf { it.visibleRegion() }?.bounds?.intersection(w)?.let {
                Rect(it.left, maxOf(it.top, holder.takeIf { h -> h.visibleRegion() }?.bounds?.bottom ?: it.top),
                    it.right, minOf(it.bottom, limit)).takeIf(Rect::valid)
            }
            val viewport = outside?.let { safeViewport(readingArea.takeIf { list.isEnabled }, it) }
            if (!facts) return ReadingSurface(ReadingKind.ORDINARY, close, viewport, terminal != null)
            val commentCount = observedCommentCount ?: 0.takeIf { noComments }
            val body = if (outside == null) emptyList() else textSamples(bodyNodes, readingArea, outside)
            val imageCount = images.takeIf { postFound && imageComplete }
            val likes = likeDigits.toString().toIntOrNull().takeIf { likeFound && likeComplete }
            ReadingSurface(ReadingKind.ORDINARY, close, viewport,
                terminal != null,
                body = body,
                comments = commentBodies.flatMap { node ->
                    try { if (outside == null) emptyList() else textSamples(listOf(node), readingArea, outside) }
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
