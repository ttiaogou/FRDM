package com.freedom.transactions.page

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

internal const val MOMO = "com.immomo.momo"

internal fun Rect.valid() = left < right && top < bottom

internal val AccessibilityNodeInfo.bounds: Rect
    get() = Rect().also { getBoundsInScreen(it) }

internal fun AccessibilityNodeInfo.protectedText() =
    isPassword || isEditable || className?.toString() == "android.widget.EditText" ||
        actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }

internal class Entry(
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
    fun textAvailable() = !allowsText() ||
        (node.text?.length ?: 0) <= 4096 && (node.contentDescription?.length ?: 0) <= 4096
    fun text(): String? = if (allowsText()) node.text?.toString()?.takeIf { it.length <= 4096 } else null
    fun label() = text()?.trim()?.takeIf { it.isNotBlank() } ?:
        (if (allowsText()) node.contentDescription?.toString()?.takeIf { it.length <= 4096 }?.trim() else null).orEmpty()
}

/** Synchronous structural reads of a caller-owned root; no page-wide node collection. */
@Suppress("DEPRECATION")
internal class PageTree private constructor(
    val root: AccessibilityNodeInfo,
    val window: Rect
) : AutoCloseable {
    private val owned = ArrayList<AccessibilityNodeInfo>()

    private fun own(node: AccessibilityNodeInfo) {
        if (node !== root) owned += node
    }

    private fun sameWindow(node: AccessibilityNodeInfo) =
        node.packageName?.toString() == MOMO && node.windowId == root.windowId

    private fun ancestry(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo>? {
        if (!sameWindow(node)) return null
        if (node == root) return emptyList()
        val parents = ArrayList<AccessibilityNodeInfo>()
        var current = node
        while (current != root) {
            if (parents.size >= 64) return null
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

    /** Only the explicitly selected container is traversed. A missing required child is unknown. */
    fun descendants(scope: Entry): List<Entry>? {
        val entries = ArrayList<Entry>()
        val stack = ArrayDeque<Pair<Entry, Iterator<Int>>>()
        fun enter(entry: Entry): Boolean {
            val node = entry.node
            if (!sameWindow(node)) return false
            if (node.isPassword) return true
            entries += entry
            if (!node.protectedText())
                stack.addLast(entry to (0 until node.childCount).iterator())
            return true
        }
        if (!enter(scope)) return null
        while (stack.isNotEmpty()) {
            val (parent, children) = stack.last()
            if (!children.hasNext()) {
                stack.removeLast()
                continue
            }
            val child = parent.node.getChild(children.next()) ?: return null
            own(child)
            if (!enter(Entry(child, parent.parents + parent.node))) return null
        }
        return entries
    }

    fun usable(e: Entry) =
        e.node.isVisibleToUser && e.node.isEnabled && e.node.bounds.valid() &&
            window.contains(e.node.bounds) &&
            e.parents.none { it.protectedText() } && !e.node.protectedText()

    override fun close() { owned.asReversed().forEach { it.recycle() } }

    companion object {
        fun read(root: AccessibilityNodeInfo): PageTree? {
            if (root.packageName?.toString() != MOMO) return null
            val window = root.window ?: return null
            val bounds = try {
                if (!window.isActive || window.id != root.windowId) return null
                Rect().also { window.getBoundsInScreen(it) }.takeIf { it.valid() } ?: return null
            } finally { window.recycle() }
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
                it.node.bounds.valid() && tree.window.contains(it.node.bounds)
        }?.id
    }
