package com.freedom.transactions.dynamic

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds

fun ScreenBounds.valid() = left < right && top < bottom
fun ScreenBounds.intersect(b: ScreenBounds): ScreenBounds? =
    ScreenBounds(maxOf(left, b.left), maxOf(top, b.top), minOf(right, b.right), minOf(bottom, b.bottom))
        .takeIf { it.valid() }

fun ScreenBounds.subtract(b: ScreenBounds): List<ScreenBounds> {
    val i = intersect(b) ?: return listOf(this)
    return listOf(
        ScreenBounds(left, top, right, i.top),
        ScreenBounds(left, i.bottom, right, bottom),
        ScreenBounds(left, i.top, i.left, i.bottom),
        ScreenBounds(i.right, i.top, right, i.bottom)
    ).filter { it.valid() }
}

private fun NodeSnapshot.kind(name: String) = className?.substringAfterLast('.') == name
private fun NodeSnapshot.visibleRegion() = visibleToUser && bounds.valid()
private fun NodeSnapshot.usable() = visibleRegion() && enabled
private fun NodeSnapshot.nodes(): Sequence<NodeSnapshot> = sequence {
    yield(this@nodes)
    for (child in children) yieldAll(child.nodes())
}
private fun NodeSnapshot.control() = clickable || longClickable || editable || password || hasClickAction == true

/** Positive publisher + content + interaction roles in one clickable list holder.
 * No card text, media category, ad/chat labels, or fixed geometry is used. */
fun dynamicContentRegions(row: NodeSnapshot): List<ScreenBounds> {
    if (!row.kind("FrameLayout") || !row.clickable) return emptyList()
    val group = row.nodes().firstOrNull { n ->
        n.kind("ViewGroup") && n.children.size >= 3 && publisher(n.children.first()) &&
            n.children.drop(2).any(::interactions)
    } ?: return emptyList()
    val body = group.children[1]
    if (!body.kind("ViewGroup") || !body.usable()) return emptyList()
    val targets = body.nodes().filter { n ->
        n !== body && n.usable() && n.clickable && !n.editable && !n.password &&
            ((n in body.children && (n.kind("View") || n.kind("TextView"))) ||
                ((n.kind("FrameLayout") || n.kind("ViewGroup")) &&
                    n.children.any { it.kind("ImageView") || it.kind("TextureView") || it.kind("SurfaceView") }))
    }.toList()
    return targets.flatMap { target ->
        val region = target.bounds.intersect(body.bounds) ?: return@flatMap emptyList()
        // An independent child control has not been proved to be a reading target.
        val blocked = target.nodes().drop(1).filter { it.visibleRegion() && it.control() && it !in targets }
        blocked.fold(listOf(region)) { areas, node -> areas.flatMap { it.subtract(node.bounds) } }
    }
}

private fun publisher(n: NodeSnapshot): Boolean = n.kind("ViewGroup") &&
    n.children.any { it.kind("FrameLayout") && it.clickable && it.nodes().any { child -> child.kind("ImageView") } } &&
    n.children.any { it.kind("ViewGroup") && it.nodes().any { child -> child.kind("TextView") && child.clickable } }

private fun interactions(n: NodeSnapshot): Boolean = n.kind("ViewGroup") && n.children.any { wrapper ->
    wrapper.kind("FrameLayout") && wrapper.children.count { action -> action.clickable &&
        action.nodes().any { it.kind("ImageView") } && action.nodes().any { it.kind("TextView") } } >= 2 &&
        wrapper.children.any { action -> action.clickable && action.nodes().any { it.kind("ImageView") } &&
            action.nodes().none { it.kind("TextView") } }
}

/** Exclude only actual overlapping independent controls, not a list of button names. */
fun dynamicObstacles(root: NodeSnapshot, list: NodeSnapshot, viewport: ScreenBounds): List<ScreenBounds> {
    val outside = mutableListOf<ScreenBounds>()
    fun visit(node: NodeSnapshot) {
        if (node === list) return
        if (node.visibleRegion() && node.control() && node.nodes().none { it === list }) {
            node.bounds.intersect(viewport)?.let(outside::add)
            return
        }
        node.children.forEach(::visit)
    }
    visit(root)
    return outside
}
