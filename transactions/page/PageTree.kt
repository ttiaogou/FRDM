package com.freedom.transactions.page

import com.freedom.accessibility.api.*
import com.freedom.accessibility.api.PageSnapshot

/** Detached current-page tree, never a live platform node. */
internal const val MOMO = "com.immomo.momo"

internal fun ScreenBounds.valid() = left < right && top < bottom

internal fun ScreenBounds.contains(other: ScreenBounds) =
    valid() &&
        other.valid() &&
        left <= other.left &&
        top <= other.top &&
        right >= other.right &&
        bottom >= other.bottom

internal class Entry(
    val node: NodeSnapshot,
    val parents: List<NodeSnapshot>
) {
    val id get() = node.viewId
        ?.takeIf { it.startsWith("$MOMO:id/") }
        ?.substringAfterLast('/')
        .orEmpty()
    val kind get() = node.className?.substringAfterLast('.').orEmpty()

    fun below(other: Entry) = other.node in parents

    fun childOf(other: Entry) = parents.lastOrNull() === other.node

    fun ancestor(id: String) = parents.any { it.viewId == "$MOMO:id/$id" }

    fun label() = node.text?.trim()?.takeIf { it.isNotBlank() } ?: node.contentDescription?.trim().orEmpty()
}

internal class PageTree private constructor(
    val page: PageSnapshot,
    val entries: List<Entry>
) {
    val window get() = page.window.bounds
    val visible by lazy { entries.filter { it.node.visibleToUser && it.node.bounds.valid() } }

    fun usable(e: Entry) =
        e.node.visibleToUser &&
            e.node.enabled &&
            window.contains(e.node.bounds) &&
            e.parents.none { it.password || it.editable } &&
            !e.node.password &&
            !e.node.editable

    companion object {
        // Geometry-only callers already confirm their source/identity separately.
        // Other consumers retain the full text evidence used by their parsers.
        fun read(page: PageSnapshot, requireText: Boolean = true): PageTree? {
            if (page.window.packageName != MOMO ||
                !page.window.isActive ||
                !page.window.bounds.valid()
            ) return null
            val partial = page.partialReason != null
            if (partial && (page.sampledRevisionsUnchanged != true ||
                    page.partialReason?.isLocalTreeLimitation() != true)
            ) return null
            val entries = ArrayList<Entry>()
            var localOmission = false

            fun visit(n: NodeSnapshot, parents: List<NodeSnapshot>): Boolean {
                if (!partial && n.truncated) return false
                if (partial) {
                    // Profile identity also inspects raw siblings. The excluded
                    // root's class and ID must therefore still be known.
                    if (n.classNameRead != NodeSnapshot.FieldRead.COMPLETE ||
                        n.viewIdRead != NodeSnapshot.FieldRead.COMPLETE
                    ) return false
                    if (n.password || n.editable) {
                        // Only the descendants already excluded by this parser
                        // may be missing. Do not infer exclusion for an unknown slot.
                        if (n.text != null || n.contentDescription != null ||
                            n.textRead !in setOf(NodeSnapshot.FieldRead.COMPLETE, NodeSnapshot.FieldRead.SUPPRESSED) ||
                            n.contentDescriptionRead !in setOf(NodeSnapshot.FieldRead.COMPLETE, NodeSnapshot.FieldRead.SUPPRESSED)
                        ) return false
                        if (n.truncated) {
                            if (n.directChildrenComplete != false || n.childGaps.isEmpty() ||
                                n.childGaps.any { !it.reason.isLocalTreeLimitation() }
                            ) return false
                            localOmission = true
                        } else if (n.directChildrenComplete != true || n.childGaps.isNotEmpty()) return false
                        if (!n.password) entries += Entry(n, parents)
                        return true
                    }
                    if (n.directChildrenComplete != true || n.childGaps.isNotEmpty()) return false
                    if (n.textRead != NodeSnapshot.FieldRead.COMPLETE ||
                        n.contentDescriptionRead != NodeSnapshot.FieldRead.COMPLETE
                    ) {
                        if (requireText || n.textRead !in setOf(NodeSnapshot.FieldRead.COMPLETE, NodeSnapshot.FieldRead.TRUNCATED) ||
                            n.contentDescriptionRead !in setOf(NodeSnapshot.FieldRead.COMPLETE, NodeSnapshot.FieldRead.TRUNCATED)
                        ) return false
                        localOmission = true
                    }
                }
                if (n.password || parents.any { it.password || it.editable }) return true
                entries += Entry(n, parents)
                return n.children.all { visit(it, parents + n) }
            }
            if (!visit(page.nodes, emptyList()) || partial && !localOmission) return null
            // A detached structural proof is not a current page or write grant.
            return PageTree(page, entries)
        }
    }
}

/** Positive selected root navigation evidence only; no business matching or task ownership.
 * Missing/ambiguous root navigation, including an ordinary child page, is unknown. */
fun selectedMainTab(page: PageSnapshot): String? {
    val tree = PageTree.read(page, requireText = false) ?: return null
    val container = tree.visible.singleOrNull { it.id == "maintab_bottom_container" } ?: return null
    return tree.visible.singleOrNull {
        it.below(container) && it.id.startsWith("maintab_layout_") &&
            it.kind == "FrameLayout" && it.node.selected && tree.window.contains(it.node.bounds)
    }?.id
}
