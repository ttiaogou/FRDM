package com.freedom.transactions.dynamic

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.IdentityHashMap

fun Rect.valid() = left < right && top < bottom

// Non-mutating geometry: Rect.intersect would modify the original evidence.
fun Rect.intersection(b: Rect): Rect? =
    Rect(maxOf(left, b.left), maxOf(top, b.top), minOf(right, b.right), minOf(bottom, b.bottom))
        .takeIf { it.valid() }

fun Rect.subtract(b: Rect): List<Rect> {
    val i = intersection(b) ?: return listOf(this)
    return listOf(Rect(left, top, right, i.top), Rect(left, i.bottom, right, bottom),
        Rect(left, i.top, i.left, i.bottom), Rect(i.right, i.top, right, i.bottom)).filter { it.valid() }
}

fun AccessibilityNodeInfo.kind(name: String) = className?.toString()?.substringAfterLast('.') == name
val AccessibilityNodeInfo.bounds: Rect get() = Rect().also { getBoundsInScreen(it) }
fun AccessibilityNodeInfo.visibleRegion() = isVisibleToUser && bounds.valid()
fun AccessibilityNodeInfo.usable() = visibleRegion() && isEnabled
fun AccessibilityNodeInfo.id(name: String) = viewIdResourceName == "com.immomo.momo:id/$name"
private fun AccessibilityNodeInfo.control() = isClickable || isLongClickable || isEditable || isPassword ||
    actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }

/** Only requested native children/ancestors are read. References live for this call only. */
@Suppress("DEPRECATION")
internal class DynamicNodes(private val root: AccessibilityNodeInfo) : AutoCloseable {
    class Unavailable : RuntimeException()

    private val owned = java.util.Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private val direct = IdentityHashMap<AccessibilityNodeInfo, List<AccessibilityNodeInfo>>()
    private val parents = IdentityHashMap<AccessibilityNodeInfo, AccessibilityNodeInfo>()

    private fun accept(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        if (node !== root) owned.add(node)
        if (node.packageName?.toString() != root.packageName?.toString() || node.windowId != root.windowId)
            throw Unavailable()
        return node
    }

    fun children(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = direct[node] ?: run {
        val result = ArrayList<AccessibilityNodeInfo>()
        for (i in 0 until node.childCount) {
            val child = accept(node.getChild(i) ?: throw Unavailable())
            parents[child] = node
            result += child
        }
        direct[node] = result
        result
    }

    /** Lazy traversal: a positive consumer can stop without reading the remaining branches. */
    fun walk(scope: AccessibilityNodeInfo, descend: (AccessibilityNodeInfo) -> Boolean = { true }): Sequence<AccessibilityNodeInfo> {
        return sequence {
            val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Iterator<AccessibilityNodeInfo>>>()
            var node = scope
            while (true) {
                if (stack.any { it.first == node }) throw Unavailable()
                yield(node)
                if (descend(node)) stack.addLast(node to children(node).iterator())
                while (stack.isNotEmpty() && !stack.last().second.hasNext()) stack.removeLast()
                if (stack.isEmpty()) break
                node = stack.last().second.next()
            }
        }
    }

    fun find(id: String, scope: AccessibilityNodeInfo = root): List<AccessibilityNodeInfo> {
        val fullId = "com.immomo.momo:id/$id"
        val matches = scope.findAccessibilityNodeInfosByViewId(fullId)
        matches.forEach { if (it !== root) owned.add(it) }
        matches.forEach { accept(it) }
        return if (scope.viewIdResourceName == fullId && matches.none { it == scope }) listOf(scope) + matches else matches
    }

    /** Actual ancestor path; never searches a sibling subtree. */
    fun path(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val result = ArrayList<AccessibilityNodeInfo>()
        var current = node
        while (current != root) {
            if (result.any { it == current }) throw Unavailable()
            result += current
            val parent = parents[current] ?: accept(current.parent ?: throw Unavailable()).also { parents[current] = it }
            current = parent
        }
        result += root
        return result.asReversed()
    }

    override fun close() { owned.forEach { it.recycle() } }
}

/** Positive content + interaction roles in one list holder.
 * No card text, media category, ad/chat labels, or fixed geometry is used. */
fun dynamicContentRegions(row: AccessibilityNodeInfo): List<Rect> {
    if (!row.kind("FrameLayout")) return emptyList()
    return try {
        DynamicNodes(row).use { nodes ->
            fun AccessibilityNodeInfo.children() = nodes.children(this)
            fun AccessibilityNodeInfo.nodes() = nodes.walk(this)
            fun interactions(n: AccessibilityNodeInfo): Boolean = n.kind("ViewGroup") && n.children().any { wrapper ->
                if (!wrapper.kind("FrameLayout")) false else {
                    var labeled = 0
                    var imageOnly = false
                    for (action in wrapper.children()) {
                        var image = false
                        var text = false
                        for (node in action.nodes()) {
                            image = image || node.kind("ImageView")
                            text = text || node.kind("TextView")
                            if (image && text) break
                        }
                        if (image && text) labeled++
                        if (image && !text) imageOnly = true
                    }
                    labeled >= 2 && imageOnly
                }
            }
            val group = row.nodes().firstOrNull { n ->
                n.kind("ViewGroup") && n.children().size >= 3 && n.children().drop(2).any(::interactions)
            } ?: return@use emptyList<Rect>()
            val body = group.children()[1]
            if (!body.kind("ViewGroup") || !body.usable()) return@use emptyList<Rect>()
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
        }
    } catch (_: DynamicNodes.Unavailable) { emptyList() }
}

/** Exclude actual overlapping independent controls. The known list subtree is never read. */
fun dynamicObstacles(root: AccessibilityNodeInfo, list: AccessibilityNodeInfo, viewport: Rect): List<Rect>? =
    try {
        DynamicNodes(root).use { nodes ->
            val listPath = nodes.path(list)
            val outside = mutableListOf<Rect>()
            var remaining = listOf(viewport)
            val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Iterator<Int>>>()
            fun release(node: AccessibilityNodeInfo) {
                if (node !== root && listPath.none { it === node }) node.recycle()
            }
            fun enter(node: AccessibilityNodeInfo): Boolean {
                if (remaining.isEmpty() || node == list) return false
                if (stack.any { it.first == node }) throw DynamicNodes.Unavailable()
                if (node.visibleRegion() && node.control() && listPath.none { it == node }) {
                    val cut = node.bounds.intersection(viewport)
                    if (cut != null && remaining.any { it.intersection(cut) != null }) {
                        outside.add(cut)
                        remaining = remaining.flatMap { it.subtract(cut) }
                    }
                    return false
                }
                stack.addLast(node to (0 until node.childCount).iterator())
                return true
            }
            try {
                enter(root)
                while (stack.isNotEmpty() && remaining.isNotEmpty()) {
                    val (parent, indices) = stack.last()
                    if (!indices.hasNext()) {
                        release(stack.removeLast().first)
                        continue
                    }
                    val child = parent.getChild(indices.next()) ?: throw DynamicNodes.Unavailable()
                    var retained = false
                    try {
                        if (child.packageName?.toString() != root.packageName?.toString() ||
                            child.windowId != root.windowId) throw DynamicNodes.Unavailable()
                        retained = enter(child)
                    } finally { if (!retained) release(child) }
                }
            } finally {
                while (stack.isNotEmpty()) release(stack.removeLast().first)
            }
            outside
        }
    } catch (_: DynamicNodes.Unavailable) { null }
