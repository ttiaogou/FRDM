package com.freedom.transactions.page

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.PageSnapshot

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
        !password &&
        !editable &&
        b.contains(bounds)

fun messageInboxWorkspace(
    page: PageSnapshot,
    requireRows: Boolean = true,
    rejected: (String) -> Unit = {}
): Pair<NodeSnapshot, List<Pair<NodeSnapshot, List<NodeSnapshot>>>>? {
    fun reject(reason: String): Nothing? {
        rejected(reason)
        return null
    }
    val w = page.window
    if (w.packageName != MOMO || !w.isActive || !w.bounds.valid()) return reject("INBOX_WINDOW_MISMATCH")
    // A partial sample may prove this workspace only when the missing evidence
    // is outside the actual structural and text consumers below. Arbitrary
    // off-screen or other-layout gaps cannot establish uniqueness or exclude greetings.
    val partial = page.partialReason != null
    if (partial && (page.sampledRevisionsUnchanged != true ||
            page.partialReason?.isLocalTreeLimitation() != true)
    ) return reject("INBOX_PARTIAL_TREE")
    val entries = ArrayList<Pair<NodeSnapshot, List<NodeSnapshot>>>()
    var localOmission = false

    fun walk(n: NodeSnapshot, parents: List<NodeSnapshot>): Boolean {
        if (!partial && n.truncated) return false
        if (n.password || n.editable) {
            if (partial && n.truncated) {
                // Rows use the original list children as well as these entries.
                // Do not exempt missing descendants inside any candidate list.
                if (parents.any { it.id("recyclerview") && it.kind("RecyclerView") }) return false
                if (n.subtreeStructureComplete == false ||
                    n.classNameRead == FieldRead.TRUNCATED || n.viewIdRead == FieldRead.TRUNCATED
                ) localOmission = true
            }
            return true
        }
        if (partial && (n.directChildrenComplete != true || n.childGaps.isNotEmpty() ||
                n.viewIdRead != FieldRead.COMPLETE)
        ) return false
        if (partial && n.classNameRead != FieldRead.COMPLETE) {
            // Identity uses type only for the list and selected-title candidates.
            // Raw row consumers also inspect arbitrary classes inside the list.
            if (n.id("recyclerview") || n.id("tab_title") && n.selected ||
                requireRows && parents.any { it.id("recyclerview") }
            ) return false
            if (n.classNameRead == FieldRead.TRUNCATED) localOmission = true
        }
        if (partial && (n.textRead != FieldRead.COMPLETE || n.contentDescriptionRead != FieldRead.COMPLETE)) {
            // The raw list supplies row text only to row consumers. Identity
            // and return use selected tab labels and structural anchors.
            val rowLabel = n.id("chatlist_item_tv_name") || n.id("chatlist_item_tv_content") ||
                n.id("chatlist_item_tv_timestamp") || n.id("chatlist_item_tv_status_new") ||
                n.id("chatlist_item_iv_status_point")
            if (requireRows && rowLabel && parents.any { it.id("recyclerview") } ||
                n.id("tab_title") && n.selected
            ) return false
            if (n.textRead !in setOf(FieldRead.COMPLETE, FieldRead.TRUNCATED) ||
                n.contentDescriptionRead !in setOf(FieldRead.COMPLETE, FieldRead.TRUNCATED)
            ) return false
            localOmission = true
        }
        entries += n to parents
        return n.children.all { walk(it, parents + n) }
    }
    if (!walk(page.nodes, emptyList()) || partial && !localOmission)
        return reject(if (partial) "INBOX_PARTIAL_TREE" else "INBOX_TRUNCATED_TREE")

    val visible = entries.filter { it.first.enabled && it.first.visibleIn(w.bounds) }
    fun under(p: Pair<NodeSnapshot, List<NodeSnapshot>>, id: String) =
        p.second.any { it.id(id) }

    // Covered structural absence is exclusion; unavailable candidates are not.
    val listCandidates = entries.filter { p ->
        p.first.id("recyclerview") && p.first.kind("RecyclerView") &&
            under(p, "pagertabcontent") && !under(p, "active_rv")
    }
    if (listCandidates.isEmpty()) return reject("INBOX_LIST_EXCLUDED")
    val list = listCandidates.singleOrNull { p ->
        p.first.enabled && p.first.visibleIn(w.bounds)
    }?.first ?: return reject("INBOX_LIST_STRUCTURE")
    // This function also returns the original list for row consumers. Its raw
    // subtree must be complete, not only the filtered workspace entries.
    if (partial && list.subtreeStructureComplete != true)
        return reject("INBOX_PARTIAL_TREE")

    // PP-DEV's three independent routes, using the actual Main snapshot hierarchy.
    // Rows and their actionability are deliberately not page-identity evidence.
    // Selection is a page fact even when that title cannot be operated.
    // Keep the original window/ancestry, uniqueness and sampled-field gates.
    // An unavailable or unread title is not evidence that another tab is selected.
    val selectedTitles = entries.filter { p ->
        p.first.visibleIn(w.bounds) &&
            p.first.id("tab_title") && p.first.kind("TextView") &&
            p.first.selected && under(p, "tablayout_id")
    }
    val top = selectedTitles.any { it.first.label() == "消息" }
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
    val otherTop = selectedTitles.any { it.first.label() in setOf("招呼", "收到的招呼") }
    if (otherTop) return reject("INBOX_OTHER_TAB_CONFIRMED")
    if (!(top || bottom || (search && contacts))) return reject("INBOX_ANCHOR_STRUCTURE")
    return list to entries
}

