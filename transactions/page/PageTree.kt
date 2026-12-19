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

    fun walk(scope: Entry): Sequence<Entry> = walkNodes(scope,
        identity = { it.node },
        descend = { !it.node.protectedText() && !it.node.isPassword },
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
            return read(root, bounds)
        }

        internal fun read(root: AccessibilityNodeInfo, bounds: Rect): PageTree = PageTree(root, bounds)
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
internal class NodeUnavailable : RuntimeException()

fun <T> walkNodes(
    scope: T,
    identity: (T) -> AccessibilityNodeInfo,
    descend: (T) -> Boolean,
    childCount: (T) -> Int,
    release: (T) -> Unit = {},
    proceed: () -> Boolean = { true },
    failure: () -> RuntimeException = { NodeUnavailable() },
    child: (T, Int) -> T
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
            while (stack.isNotEmpty() && !stack.last().second.hasNext()) release(stack.removeLast().first)
            if (stack.isEmpty() || !proceed()) break
            val (parent, indices) = stack.last()
            current = child(parent, indices.next())
            retained = true
        }
    } finally {
        if (retained) release(current)
        while (stack.isNotEmpty()) release(stack.removeLast().first)
    }
}
