package com.freedom.transactions.dynamic

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.IdentityHashMap

fun Rect.valid() = left < right && top < bottom

// Non-mutating geometry: Rect.intersect would modify the original evidence.
internal fun Rect.intersection(b: Rect): Rect? =
    Rect(maxOf(left, b.left), maxOf(top, b.top), minOf(right, b.right), minOf(bottom, b.bottom))
        .takeIf { it.valid() }

internal fun Rect.subtract(b: Rect): List<Rect> {
    val i = intersection(b) ?: return listOf(this)
    return listOf(Rect(left, top, right, i.top), Rect(left, i.bottom, right, bottom),
        Rect(left, i.top, i.left, i.bottom), Rect(i.right, i.top, right, i.bottom)).filter { it.valid() }
}

private fun AccessibilityNodeInfo.kind(name: String) = className?.toString()?.substringAfterLast('.') == name
private val AccessibilityNodeInfo.bounds: Rect get() = Rect().also { getBoundsInScreen(it) }
private fun AccessibilityNodeInfo.visibleRegion() = isVisibleToUser && bounds.valid()
private fun AccessibilityNodeInfo.usable() = visibleRegion() && isEnabled
private fun AccessibilityNodeInfo.control() = isClickable || isLongClickable || isEditable || isPassword ||
    actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }

/** Invocation-local native children for the two content/obstacle rules in this file. */
@Suppress("DEPRECATION")
private fun <T> inspect(root: AccessibilityNodeInfo, parse: (Map<AccessibilityNodeInfo, List<AccessibilityNodeInfo>>) -> T): T? {
    val children = IdentityHashMap<AccessibilityNodeInfo, List<AccessibilityNodeInfo>>()
    val owned = ArrayList<AccessibilityNodeInfo>()
    val pkg = root.packageName?.toString()
    val windowId = root.windowId
    fun visit(node: AccessibilityNodeInfo, depth: Int): Boolean {
        if (depth >= 64 || children.size >= 5000 || node.packageName?.toString() != pkg ||
            node.windowId != windowId) return false
        val direct = ArrayList<AccessibilityNodeInfo>()
        children[node] = direct
        for (i in 0 until node.childCount) {
            if (owned.size >= 4999) return false
            val child = node.getChild(i) ?: return false
            owned += child
            direct += child
            if (!visit(child, depth + 1)) return false
        }
        return true
    }
    try {
        return if (visit(root, 0)) parse(children) else null
    } finally { owned.asReversed().forEach { it.recycle() } }
}

/** Positive content + interaction roles in one list holder.
 * No card text, media category, ad/chat labels, or fixed geometry is used. */
fun dynamicContentRegions(row: AccessibilityNodeInfo): List<Rect> {
    if (!row.kind("FrameLayout")) return emptyList()
    return inspect(row) { tree ->
        fun AccessibilityNodeInfo.children() = tree[this].orEmpty()
        fun AccessibilityNodeInfo.nodes(): Sequence<AccessibilityNodeInfo> = sequence {
            yield(this@nodes)
            for (child in children()) yieldAll(child.nodes())
        }
        fun interactions(n: AccessibilityNodeInfo): Boolean = n.kind("ViewGroup") && n.children().any { wrapper ->
            wrapper.kind("FrameLayout") && wrapper.children().count { action ->
                action.nodes().any { it.kind("ImageView") } && action.nodes().any { it.kind("TextView") } } >= 2 &&
                wrapper.children().any { action -> action.nodes().any { it.kind("ImageView") } &&
                    action.nodes().none { it.kind("TextView") } }
        }
        val group = row.nodes().firstOrNull { n ->
            n.kind("ViewGroup") && n.children().size >= 3 && n.children().drop(2).any(::interactions)
        } ?: return@inspect emptyList<Rect>()
        val body = group.children()[1]
        if (!body.kind("ViewGroup") || !body.usable()) return@inspect emptyList<Rect>()
        val targets = body.nodes().filter { n ->
            n !== body && n.usable() && n.isClickable && !n.isEditable && !n.isPassword &&
                ((n in body.children() && (n.kind("View") || n.kind("TextView"))) ||
                    ((n.kind("FrameLayout") || n.kind("ViewGroup")) &&
                        n.children().any { it.kind("ImageView") || it.kind("TextureView") || it.kind("SurfaceView") }))
        }.toList()
        targets.flatMap { target ->
            val region = target.bounds.intersection(body.bounds) ?: return@flatMap emptyList()
            val blocked = target.nodes().drop(1).filter { it.visibleRegion() && it.control() && it !in targets }
            blocked.fold(listOf(region)) { areas, node -> areas.flatMap { it.subtract(node.bounds) } }
        }
    }.orEmpty()
}

/** Exclude actual overlapping independent controls. Missing native child evidence is unknown. */
fun dynamicObstacles(root: AccessibilityNodeInfo, list: AccessibilityNodeInfo, viewport: Rect): List<Rect>? =
    inspect(root) { tree ->
        fun AccessibilityNodeInfo.children() = tree[this].orEmpty()
        fun AccessibilityNodeInfo.nodes(): Sequence<AccessibilityNodeInfo> = sequence {
            yield(this@nodes)
            for (child in children()) yieldAll(child.nodes())
        }
        val outside = mutableListOf<Rect>()
        fun visit(node: AccessibilityNodeInfo) {
            if (node == list) return
            if (node.visibleRegion() && node.control() && node.nodes().none { it == list }) {
                node.bounds.intersection(viewport)?.let(outside::add)
                return
            }
            node.children().forEach(::visit)
        }
        visit(root)
        outside
    }
