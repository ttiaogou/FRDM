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

    fun below(other: Entry) = parents.any { it === other.node }
    fun childOf(other: Entry) = parents.lastOrNull() === other.node
    fun ancestor(id: String) = parents.any { it.viewIdResourceName == "$MOMO:id/$id" }

    private fun allowsText() = !node.protectedText() && parents.none { it.protectedText() }
    fun textAvailable() = !allowsText() ||
        (node.text?.length ?: 0) <= 4096 && (node.contentDescription?.length ?: 0) <= 4096
    fun text(): String? = if (allowsText()) node.text?.toString()?.takeIf { it.length <= 4096 } else null
    fun label() = text()?.trim()?.takeIf { it.isNotBlank() } ?:
        (if (allowsText()) node.contentDescription?.toString()?.takeIf { it.length <= 4096 }?.trim() else null).orEmpty()
}

/** Existing page-structure parser scoped to one caller-owned native root.
 * Owns only acquired children. Close before leaving synchronous parsing. */
@Suppress("DEPRECATION")
internal class PageTree private constructor(
    val root: AccessibilityNodeInfo,
    val window: Rect,
    val entries: List<Entry>,
    private val owned: List<AccessibilityNodeInfo>
) : AutoCloseable {
    val visible get() = entries.filter { it.node.isVisibleToUser && it.node.bounds.valid() }

    fun usable(e: Entry) =
        e.node.isVisibleToUser && e.node.isEnabled && e.node.bounds.valid() &&
            window.contains(e.node.bounds) &&
            e.parents.none { it.protectedText() } && !e.node.protectedText()

    override fun close() { owned.asReversed().forEach { it.recycle() } }

    companion object {
        fun read(root: AccessibilityNodeInfo, requireText: Boolean = true): PageTree? {
            if (root.packageName?.toString() != MOMO) return null
            val window = root.window ?: return null
            val bounds = try {
                if (!window.isActive || window.id != root.windowId) return null
                Rect().also { window.getBoundsInScreen(it) }.takeIf { it.valid() } ?: return null
            } finally { window.recycle() }
            val entries = ArrayList<Entry>()
            val owned = ArrayList<AccessibilityNodeInfo>()
            var transferred = false
            fun visit(node: AccessibilityNodeInfo, parents: List<AccessibilityNodeInfo>): Boolean {
                if (parents.size >= 64 || owned.size >= 5000 ||
                    node.packageName?.toString() != MOMO || node.windowId != root.windowId) return false
                if (node.isPassword) return true
                val entry = Entry(node, parents)
                if (requireText && !entry.textAvailable()) return false
                entries += entry
                if (node.protectedText()) return true
                for (i in 0 until node.childCount) {
                    if (owned.size >= 4999) return false
                    val child = node.getChild(i) ?: return false
                    owned += child
                    if (!visit(child, parents + node)) return false
                }
                return true
            }
            try {
                if (!visit(root, emptyList())) return null
                val result = PageTree(root, bounds, entries, owned)
                transferred = true
                return result
            } finally {
                if (!transferred) owned.asReversed().forEach { it.recycle() }
            }
        }
    }
}

/** Positive selected root navigation evidence only; unknown on missing/ambiguous structure. */
fun selectedMainTab(root: AccessibilityNodeInfo): String? =
    PageTree.read(root, requireText = false)?.use { tree ->
        val container = tree.visible.singleOrNull { it.id == "maintab_bottom_container" } ?: return@use null
        tree.visible.singleOrNull {
            it.below(container) && it.id.startsWith("maintab_layout_") &&
                it.kind == "FrameLayout" && it.node.isSelected && tree.window.contains(it.node.bounds)
        }?.id
    }
