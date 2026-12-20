package com.freedom.transactions.page

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

const val MOMO = "com.immomo.momo"

@Suppress("DEPRECATION")
fun nativeActive(page: AccessibilityNodeInfo): Boolean {
    if (page.packageName?.toString() != MOMO) return false
    val window = page.window ?: return false
    return try { window.isActive && window.id == page.windowId } finally { window.recycle() }
}

@Suppress("DEPRECATION")
fun activeBounds(page: AccessibilityNodeInfo): Rect? {
    if (page.packageName?.toString() != MOMO) return null
    val window = page.window ?: return null
    return try {
        if (window.id != page.windowId || !window.isActive) null
        else Rect().also { window.getBoundsInScreen(it) }.takeUnless { it.isEmpty }
    } finally { window.recycle() }
}

fun Rect.valid() = left < right && top < bottom

val AccessibilityNodeInfo.bounds: Rect
    get() = Rect().also { getBoundsInScreen(it) }

// Non-mutating geometry.
fun Rect.intersection(b: Rect): Rect? =
    Rect(maxOf(left, b.left), maxOf(top, b.top), minOf(right, b.right), minOf(bottom, b.bottom))
        .takeIf { it.valid() }

fun Rect.subtract(b: Rect): List<Rect> {
    val i = intersection(b) ?: return listOf(this)
    return listOf(Rect(left, top, right, i.top), Rect(left, i.bottom, right, bottom),
        Rect(left, i.top, i.left, i.bottom), Rect(i.right, i.top, right, i.bottom)).filter { it.valid() }
}

fun AccessibilityNodeInfo.kind(name: String) = className?.toString()?.substringAfterLast('.') == name
fun AccessibilityNodeInfo.visibleRegion() = isVisibleToUser && bounds.valid()
fun AccessibilityNodeInfo.usable() = visibleRegion() && isEnabled
fun AccessibilityNodeInfo.id(name: String) = viewIdResourceName == "$MOMO:id/$name"

fun AccessibilityNodeInfo.protectedText() =
    isPassword || isEditable || className?.toString() == "android.widget.EditText" ||
        actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }

class Entry(
    val node: AccessibilityNodeInfo,
    val parents: List<AccessibilityNodeInfo>
) {
    val id get() = node.viewIdResourceName
        ?.takeIf { it.startsWith("$MOMO:id/") }
        ?.substringAfterLast('/')
        .orEmpty()
    val kind get() = node.className?.toString()?.substringAfterLast('.').orEmpty()

    fun below(other: Entry) = parents.any { it == other.node }
    fun childOf(other: Entry) = parents.lastOrNull() == other.node
    fun ancestor(id: String) = parents.any { it.viewIdResourceName == "$MOMO:id/$id" }

    private fun allowsText() = !node.protectedText() && parents.none { it.protectedText() }
    fun text(): String? = if (allowsText()) node.text?.toString() else null
    fun label() = text()?.trim()?.takeIf { it.isNotBlank() } ?:
        (if (allowsText()) node.contentDescription?.toString()?.trim() else null).orEmpty()
}

/** Synchronous structural reads of a caller-owned root; no page-wide node collection. */
@Suppress("DEPRECATION")
class PageTree private constructor(
    val root: AccessibilityNodeInfo,
    val window: Rect
) : AutoCloseable {
    private val owned = ArrayList<AccessibilityNodeInfo>()

    private fun own(node: AccessibilityNodeInfo) {
        if (node !== root) owned += node
    }

    private fun sameWindow(node: AccessibilityNodeInfo) =
        node.packageName?.toString() == MOMO && node.windowId == root.windowId

    fun ancestry(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo>? {
        if (!sameWindow(node)) return null
        if (node == root) return emptyList()
        val parents = ArrayList<AccessibilityNodeInfo>()
        var current = node
        while (current != root) {
            val parent = current.parent ?: return null
            own(parent)
            if (!sameWindow(parent) || parents.any { it == parent }) return null
            parents += parent
            current = parent
        }
        return parents.asReversed()
    }

    /** Native ID search, with ancestry only for matching nodes. An unknown match is not absence. */
    fun find(id: String): List<Entry>? {
        val matches = root.findAccessibilityNodeInfosByViewId("$MOMO:id/$id")
        matches.forEach(::own)
        val entries = ArrayList<Entry>()
        for (node in matches) {
            val parents = ancestry(node) ?: return null
            if (node.isPassword || parents.any { it.protectedText() }) continue
            entries += Entry(node, parents)
        }
        return entries
    }

    /** Consume only the selected subtree, retaining the caller's unknown-result contract. */
    fun descendants(scope: Entry): List<Entry>? = try {
        walk(scope).filterNot { it.node.isPassword }.toList()
    } catch (_: NodeUnavailable) { null }

    fun walk(scope: Entry, descend: (Entry) -> Boolean = { true }): Sequence<Entry> = walkNodes(scope,
        identity = { it.node },
        descend = { !it.node.protectedText() && !it.node.isPassword && descend(it) },
        childCount = { it.node.childCount },
        child = { parent, index ->
            val node = parent.node.getChild(index) ?: throw NodeUnavailable()
            own(node)
            if (!sameWindow(node) || parent.parents.any { it == node }) throw NodeUnavailable()
            Entry(node, parent.parents + parent.node)
        }).map {
            if (!sameWindow(it.node) || it.parents.any { parent -> parent == it.node }) throw NodeUnavailable()
            it
        }

    fun usable(e: Entry) =
        e.node.isVisibleToUser && e.node.isEnabled &&
            e.node.bounds.let { it.valid() && window.contains(it) } &&
            e.parents.none { it.protectedText() } && !e.node.protectedText()

    override fun close() { owned.asReversed().forEach { it.recycle() } }

    companion object {
        fun read(root: AccessibilityNodeInfo): PageTree? {
            val bounds = activeBounds(root) ?: return null
            return PageTree(root, bounds)
        }
    }
}

/** Positive selected root navigation evidence only; unknown on missing/ambiguous structure. */
fun selectedMainTab(root: AccessibilityNodeInfo): String? =
    PageTree.read(root)?.use { tree ->
        val container = tree.find("maintab_bottom_container")?.singleOrNull {
            it.node.isVisibleToUser && it.node.bounds.valid()
        } ?: return@use null
        tree.descendants(container)?.singleOrNull {
            it.below(container) && it.id.startsWith("maintab_layout_") &&
                it.kind == "FrameLayout" && it.node.isSelected && it.node.isVisibleToUser &&
                it.node.bounds.let { b -> b.valid() && tree.window.contains(b) }
        }?.id
    }

/** One lazy, non-recursive depth-first traversal. Child references are acquired one at a time. */
class NodeUnavailable : RuntimeException()

fun <T : Any> walkNodes(
    scope: T,
    identity: (T) -> AccessibilityNodeInfo,
    descend: (T) -> Boolean,
    childCount: (T) -> Int,
    release: (T) -> Unit = {},
    proceed: () -> Boolean = { true },
    failure: () -> RuntimeException = { NodeUnavailable() },
    child: (T, Int) -> T?
): Sequence<T> = sequence {
    val stack = ArrayDeque<Pair<T, Iterator<Int>>>()
    var current = scope
    var retained = true
    try {
        while (proceed()) {
            if (stack.any { identity(it.first) == identity(current) }) throw failure()
            yield(current)
            if (descend(current)) {
                stack.addLast(current to (0 until childCount(current)).iterator())
                retained = false
            } else {
                retained = false
                release(current)
            }
            var next: T? = null
            while (stack.isNotEmpty() && proceed()) {
                val (parent, indices) = stack.last()
                if (!indices.hasNext()) release(stack.removeLast().first)
                else {
                    next = child(parent, indices.next())
                    if (next != null) break
                }
            }
            current = next ?: break
            retained = true
        }
    } finally {
        if (retained) release(current)
        while (stack.isNotEmpty()) release(stack.removeLast().first)
    }
}

/** Controls that can consume input independently of the intended target. */
fun AccessibilityNodeInfo.interactionControl() = isClickable || isLongClickable || isEditable || isPassword ||
    actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }

/** Actual overlapping controls outside the target subtree, in traversal order. */
@Suppress("DEPRECATION")
fun overlappingControls(root: AccessibilityNodeInfo, target: AccessibilityNodeInfo, viewport: Rect): List<Rect>? {
    val ancestors = mutableListOf(target)
    val owned = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    return try {
        var current = target
        while (current != root) {
            val parent = current.parent ?: return null
            if (parent !== root && parent !== target) owned.add(parent)
            if (parent.packageName?.toString() != root.packageName?.toString() ||
                parent.windowId != root.windowId || ancestors.any { it == parent }) return null
            ancestors.add(parent)
            current = parent
        }
        val outside = mutableListOf<Rect>()
        var remaining = listOf(viewport)
        fun release(node: AccessibilityNodeInfo) {
            if (node !== root && node !== target && !owned.contains(node)) node.recycle()
        }
        walkNodes(root, { it }, descend = { node ->
            if (remaining.isEmpty() || node == target) false
            else if (node.visibleRegion() && node.interactionControl() && ancestors.none { it == node }) {
                val cut = node.bounds.intersection(viewport)
                if (cut != null && remaining.any { it.intersection(cut) != null }) {
                    outside.add(cut)
                    remaining = remaining.flatMap { it.subtract(cut) }
                }
                false
            } else true
        }, childCount = { it.childCount }, release = ::release, proceed = { remaining.isNotEmpty() }) { parent, index ->
            val child = parent.getChild(index) ?: throw NodeUnavailable()
            if (child.packageName?.toString() != root.packageName?.toString() || child.windowId != root.windowId) {
                release(child)
                throw NodeUnavailable()
            }
            child
        }.forEach { }
        outside
    } catch (_: NodeUnavailable) { null }
    finally { owned.forEach { it.recycle() } }
}

/** Native home-list geometry shared by the actual swipe and detail-entry consumers. */
fun homeList(page: AccessibilityNodeInfo, owned: MutableSet<AccessibilityNodeInfo>): Triple<AccessibilityNodeInfo, Rect, List<Rect>>? {
    val window = activeBounds(page) ?: return null
    fun find(id: String, scope: AccessibilityNodeInfo = page): List<AccessibilityNodeInfo> =
        scope.findAccessibilityNodeInfosByViewId("$MOMO:id/$id").also { owned.addAll(it) }.filter {
            it.packageName?.toString() == MOMO && it.windowId == page.windowId
        }
    val home = find("home_page_layout").singleOrNull { it.kind("ViewGroup") } ?: return null
    val pager = find("pagertabcontent", home).singleOrNull { it.kind("ViewPager") } ?: return null
    val visible = pager.bounds.intersection(window) ?: return null
    val bar = find("appbar_id").singleOrNull { it.visibleRegion() }
    val bottom = find("maintab_bottom_container").singleOrNull { it.visibleRegion() }
    val listSpace = visible.intersection(Rect(visible.left, bar?.bounds?.bottom ?: visible.top,
        visible.right, bottom?.bounds?.top ?: visible.bottom)) ?: return null
    val list = walkNodes(pager, { it }, { !it.protectedText() && !it.kind("EditText") && !it.kind("RecyclerView") }, { it.childCount }) { parent, index ->
        (parent.getChild(index) ?: throw NodeUnavailable()).also {
            owned.add(it)
            if (it.packageName?.toString() != MOMO || it.windowId != page.windowId) throw NodeUnavailable()
        }
    }.singleOrNull { it.kind("RecyclerView") && it.visibleRegion() && it.bounds.intersection(listSpace) != null } ?: return null
    val viewport = list.bounds.intersection(listSpace) ?: return null
    val outside = overlappingControls(page, list, viewport) ?: return null
    return Triple(list, viewport, outside)
}

private fun area(b: Rect) = (b.right - b.left).toLong() * (b.bottom - b.top)
fun safeViewport(bounds: Rect?, exclusions: List<Rect>): Rect? =
    bounds?.let { initial ->
        exclusions.fold(listOf(initial)) { regions, obstacle -> regions.flatMap { it.subtract(obstacle) } }
            .filter { it.right - it.left > 2 && it.bottom - it.top > 2 }.maxByOrNull(::area)
    }
