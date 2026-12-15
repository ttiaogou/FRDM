package com.freedom.transactions.page

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

private fun Entry.visibleIn(b: Rect) =
    node.isVisibleToUser && !node.protectedText() && parents.none { it.protectedText() } &&
        node.bounds.valid() && b.contains(node.bounds)

private fun Entry.normalizedLabel() = label().replace(Regex("\\s+"), " ")

/** Identify the inbox using only its list and necessary page anchors.
 * Row consumers receive the selected list's subtree during this synchronous call. */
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
    val tree = PageTree.read(root) ?: return reject("INBOX_TRUNCATED_TREE")
    tree.use {
        val w = tree.window
        val listCandidates = tree.find("recyclerview")?.filter { e ->
            !e.node.protectedText() && e.kind == "RecyclerView" &&
                e.ancestor("pagertabcontent") && !e.ancestor("active_rv")
        } ?: return reject("INBOX_TRUNCATED_TREE")
        if (listCandidates.isEmpty()) return reject("INBOX_LIST_EXCLUDED")
        val list = listCandidates.singleOrNull { it.node.isEnabled && it.visibleIn(w) }
            ?: return reject("INBOX_LIST_STRUCTURE")

        // Selected-title exclusion is necessary even when another positive route matches.
        val selectedTitles = tree.find("tab_title")?.filter { e ->
            e.visibleIn(w) && e.kind == "TextView" && e.node.isSelected && e.ancestor("tablayout_id")
        } ?: return reject("INBOX_PARTIAL_TREE")
        if (selectedTitles.any { !it.textAvailable() }) return reject("INBOX_PARTIAL_TREE")
        val labels = selectedTitles.map { it.normalizedLabel() }
        if (labels.any { it in setOf("招呼", "收到的招呼") }) return reject("INBOX_OTHER_TAB_CONFIRMED")

        // Once a positive route matches, the remaining alternatives are not needed.
        if ("消息" !in labels) {
            val bottom = tree.find("maintab_layout_chat")?.any {
                it.visibleIn(w) && it.node.isEnabled && it.node.isSelected && it.node.isClickable
            } == true
            if (!bottom) {
                val search = tree.find("session_global_search")?.any {
                    it.visibleIn(w) && it.node.isEnabled && it.node.isClickable &&
                        !Rect.intersects(it.node.bounds, list.node.bounds)
                } == true
                if (!search) return reject("INBOX_ANCHOR_STRUCTURE")
                val contacts = tree.find("action_jump_contact")?.any {
                    it.visibleIn(w) && it.node.isEnabled && it.node.isClickable &&
                        !Rect.intersects(it.node.bounds, list.node.bounds)
                } == true
                if (!contacts) return reject("INBOX_ANCHOR_STRUCTURE")
            }
        }

        val entries = if (requireRows) {
            val rows = tree.descendants(list)?.filter { !it.node.protectedText() }
                ?: return reject("INBOX_TRUNCATED_TREE")
            if (rows.any { e ->
                    e.below(list) && e.id in setOf("chatlist_item_tv_name", "chatlist_item_tv_content",
                        "chatlist_item_tv_timestamp", "chatlist_item_tv_status_new", "chatlist_item_iv_status_point") &&
                        !e.textAvailable()
                }) return reject("INBOX_PARTIAL_TREE")
            rows
        } else listOf(list)
        return consume(list.node, entries.map { it.node to it.parents })
    }
}
