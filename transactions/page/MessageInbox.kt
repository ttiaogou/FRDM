package com.freedom.transactions.page

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

private fun Entry.named(name: String) = id == name
private fun Entry.visibleIn(b: Rect) =
    node.isVisibleToUser && !node.protectedText() && parents.none { it.protectedText() } &&
        node.bounds.valid() && b.contains(node.bounds)

private fun Entry.normalizedLabel() = label().replace(Regex("\\s+"), " ")

/** Recognize the inbox from the caller's actual native root.
 * Synchronous consumer returns parsed values, not retained native nodes. */
fun <T> messageInboxWorkspace(
    root: AccessibilityNodeInfo,
    requireRows: Boolean = true,
    rejected: (String) -> Unit = {},
    consume: (AccessibilityNodeInfo, List<Pair<AccessibilityNodeInfo, List<AccessibilityNodeInfo>>>) -> T
): T? {
    fun reject(reason: String): Nothing? {
        rejected(reason)
        return null
    }
    if (root.packageName?.toString() != MOMO) return reject("INBOX_WINDOW_MISMATCH")
    val tree = PageTree.read(root, requireText = false) ?: return reject("INBOX_TRUNCATED_TREE")
    tree.use {
        val w = tree.window
        val entries = tree.entries.filter { !it.node.protectedText() }
        val visible = entries.filter { it.node.isEnabled && it.visibleIn(w) }
        val listCandidates = entries.filter { e ->
            e.named("recyclerview") && e.kind == "RecyclerView" &&
                e.ancestor("pagertabcontent") && !e.ancestor("active_rv")
        }
        if (listCandidates.isEmpty()) return reject("INBOX_LIST_EXCLUDED")
        val list = listCandidates.singleOrNull { it.node.isEnabled && it.visibleIn(w) }
            ?: return reject("INBOX_LIST_STRUCTURE")
        val selectedTitles = entries.filter { e ->
            e.visibleIn(w) && e.named("tab_title") && e.kind == "TextView" &&
                e.node.isSelected && e.ancestor("tablayout_id")
        }
        if (selectedTitles.any { !it.textAvailable() }) return reject("INBOX_PARTIAL_TREE")
        if (requireRows && entries.any { e ->
                e.below(list) && e.id in setOf("chatlist_item_tv_name", "chatlist_item_tv_content",
                    "chatlist_item_tv_timestamp", "chatlist_item_tv_status_new", "chatlist_item_iv_status_point") &&
                    !e.textAvailable()
            }) return reject("INBOX_PARTIAL_TREE")

        // Preserve three independent positive routes and explicit greetings exclusion.
        val top = selectedTitles.any { it.normalizedLabel() == "消息" }
        val bottom = visible.any { it.named("maintab_layout_chat") && it.node.isSelected && it.node.isClickable }
        val search = visible.any { it.named("session_global_search") && it.node.isClickable &&
            !Rect.intersects(it.node.bounds, list.node.bounds) }
        val contacts = visible.any { it.named("action_jump_contact") && it.node.isClickable &&
            !Rect.intersects(it.node.bounds, list.node.bounds) }
        val otherTop = selectedTitles.any { it.normalizedLabel() in setOf("招呼", "收到的招呼") }
        if (otherTop) return reject("INBOX_OTHER_TAB_CONFIRMED")
        if (!(top || bottom || (search && contacts))) return reject("INBOX_ANCHOR_STRUCTURE")
        return consume(list.node, entries.map { it.node to it.parents })
    }
}
