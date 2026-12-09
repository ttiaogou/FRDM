package com.freedom.transactions.navigation

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.runtime.api.PageSnapshot

private fun NodeSnapshot.id(name: String) = viewId == "$MOMO:id/$name"

private fun NodeSnapshot.kind(name: String) = className?.substringAfterLast('.') == name

private fun NodeSnapshot.label() =
    (text?.takeIf { it.isNotBlank() } ?: contentDescription)
        ?.trim()
        ?.replace(Regex("\\s+"), " ")
        .orEmpty()

private fun ScreenBounds.intersects(b: ScreenBounds) =
    valid() &&
        b.valid() &&
        left < b.right &&
        right > b.left &&
        top < b.bottom &&
        bottom > b.top

private fun NodeSnapshot.visibleIn(b: ScreenBounds) =
    visibleToUser &&
        enabled &&
        !password &&
        !editable &&
        b.contains(bounds)

fun messageInboxWorkspace(
    page: PageSnapshot,
    rejected: (String) -> Unit = {}
): Pair<NodeSnapshot, List<Pair<NodeSnapshot, List<NodeSnapshot>>>>? {
    fun reject(reason: String): Nothing? {
        rejected(reason)
        return null
    }
    val w = page.window
    if (w.packageName != MOMO || !w.isActive || !w.bounds.valid()) return reject("INBOX_WINDOW_MISMATCH")
    if (page.partialReason != null) return reject("INBOX_PARTIAL_TREE")
    val entries = ArrayList<Pair<NodeSnapshot, List<NodeSnapshot>>>()

    fun walk(n: NodeSnapshot, parents: List<NodeSnapshot>): Boolean {
        if (n.truncated) return false
        if (n.password || n.editable) return true
        entries += n to parents
        return n.children.all { walk(it, parents + n) }
    }
    if (!walk(page.nodes, emptyList())) return reject("INBOX_TRUNCATED_TREE")

    val visible = entries.filter { it.first.visibleIn(w.bounds) }
    fun under(p: Pair<NodeSnapshot, List<NodeSnapshot>>, id: String) =
        p.second.any { it.id(id) }

    val list = visible.singleOrNull { p ->
        p.first.id("recyclerview") && p.first.kind("RecyclerView") &&
            under(p, "pagertabcontent") && !under(p, "active_rv")
    }?.first ?: return reject("INBOX_LIST_STRUCTURE")

    // PP-DEV's three independent routes, using the actual Main snapshot hierarchy.
    // Rows and their actionability are deliberately not page-identity evidence.
    val top = visible.any { p ->
        p.first.id("tab_title") && p.first.kind("TextView") &&
            p.first.selected && p.first.label() == "消息" && under(p, "tablayout_id")
    }
    val bottom = visible.any { (n, _) ->
        n.id("maintab_layout_chat") && n.selected && n.clickable
    }
    val search = visible.any { (n, _) ->
        n.id("session_global_search") && n.clickable && !n.bounds.intersects(list.bounds)
    }
    val contacts = visible.any { (n, _) ->
        n.id("action_jump_contact") && n.clickable && !n.bounds.intersects(list.bounds)
    }
    // Explicit greetings selection is negative evidence, not an absent message label.
    val otherTop = visible.any { p ->
        p.first.id("tab_title") && p.first.kind("TextView") && p.first.selected &&
            p.first.label() in setOf("招呼", "收到的招呼") && under(p, "tablayout_id")
    }
    if (otherTop || !(top || bottom || (search && contacts))) return reject("INBOX_ANCHOR_STRUCTURE")
    return list to entries
}

