package com.freedom.business.privatemessages

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.message.api.MessageDirection
import com.freedom.message.api.MessageKind
import com.freedom.message.api.MessageObservation
import com.freedom.message.api.MessageParser
import com.freedom.message.api.RowStatus
import com.freedom.transactions.page.*

/** Evidence for one send, not a second message parser or a durable contact ledger. */
internal object ImageSendEvidence {
    enum class Status { SUCCESS, FAILED, SENDING, UNKNOWN }
    data class Baseline(val count: Int, val start: Int, val preceding: Boundary?)
    data class Boundary(val direction: MessageDirection, val kind: MessageKind, val revision: String)
    data class Proof(val index: Int, val bounds: Rect, val clickable: Boolean, val status: Status)

    /** Only immutable boundary evidence crosses restart; no coordinates, raw text or lease. */
    fun checkpoint(id: String, baseline: Baseline): String =
        listOf(id, baseline.count.toString(), baseline.start.toString(), baseline.preceding?.direction?.name.orEmpty(),
            baseline.preceding?.kind?.name.orEmpty(), baseline.preceding?.revision.orEmpty()).joinToString("|")

    fun restore(checkpoint: String): Baseline? = runCatching {
        val fields = checkpoint.split('|')
        require(fields.size == 6 && fields[0].isNotBlank())
        val count = fields[1].toInt()
        val start = fields[2].toInt()
        require(count >= 0 && start in 0..count)
        val preceding = if (fields.drop(3).all { it.isEmpty() }) null else {
            require(fields[5].matches(Regex("[a-f0-9]{64}")))
            Boundary(MessageDirection.valueOf(fields[3]), MessageKind.valueOf(fields[4]), fields[5])
        }
        Baseline(count, start, preceding)
    }.getOrNull()

    private fun list(tree: PageTree) = tree.find("message_chat_recycler_view")?.singleOrNull {
        it.kind == "RecyclerView" && tree.usable(it) &&
            it.node.collectionInfo?.rowCount?.let { n -> n >= 0 } == true
    }

    /** Collection positions need only direct list children, not their full subtrees. */
    @Suppress("DEPRECATION")
    private inline fun <T> withRows(tree: PageTree, list: Entry, consume: (List<Entry>) -> T): T? {
        val owned = ArrayList<AccessibilityNodeInfo>()
        try {
            val rows = ArrayList<Entry>()
            for (i in 0 until list.node.childCount) {
                val child = list.node.getChild(i) ?: return null
                owned += child
                if (child.packageName?.toString() != MOMO || child.windowId != list.node.windowId) return null
                val entry = Entry(child, list.parents + list.node)
                if (tree.usable(entry)) rows += entry
            }
            return consume(rows)
        } finally { owned.asReversed().forEach { it.recycle() } }
    }

    private fun index(node: AccessibilityNodeInfo): Int? = node.collectionItemInfo?.let { item ->
        item.rowIndex.takeIf { it >= 0 && item.rowSpan == 1 && item.columnIndex == 0 && item.columnSpan == 1 }
    }

    @Suppress("DEPRECATION")
    private fun notice(tree: PageTree, row: Entry): Boolean? {
        if (!row.node.viewIdResourceName.isNullOrBlank() || row.kind != "LinearLayout" || row.node.childCount != 1) return false
        val node = row.node.getChild(0) ?: return null
        try {
            if (node.packageName?.toString() != MOMO || node.windowId != row.node.windowId) return null
            val child = Entry(node, row.parents + row.node)
            return child.id == "message_tv_noticemessage" && node.className?.toString() == "android.widget.TextView" &&
                node.childCount == 0 && tree.usable(child) && row.node.bounds.contains(node.bounds)
        } finally { node.recycle() }
    }

    /** Unknown image candidates must remain candidates; only inspect eligible rows. */
    @Suppress("DEPRECATION")
    private fun containsImage(row: Entry): Boolean? {
        val matches = row.node.findAccessibilityNodeInfosByViewId("$MOMO:id/image_content")
        return try {
            if (matches.any { it.packageName?.toString() != MOMO || it.windowId != row.node.windowId }) null
            else matches.any { it != row.node }
        } finally { matches.forEach { if (it !== row.node) it.recycle() } }
    }

    private fun boundary(observation: MessageObservation, row: Entry): Boundary? =
        observation.rows.singleOrNull { it.rowBounds == row.node.bounds &&
            it.direction != MessageDirection.UNKNOWN && it.structureConfirmed }?.let {
            Boundary(it.direction, it.kind, it.contentRevision)
        }

    fun baseline(root: AccessibilityNodeInfo): Baseline? {
        val tree = PageTree.read(root) ?: return null
        return tree.use {
            val list = list(tree) ?: return null
            val count = list.node.collectionInfo?.rowCount ?: return null
            withRows(tree, list) { rows ->
                var start = count
                while (start > 0) {
                    val row = rows.singleOrNull { index(it.node) == start - 1 } ?: break
                    if (!(notice(tree, row) ?: return null)) break
                    start--
                }
                val preceding = rows.singleOrNull { index(it.node) == start - 1 }
                    ?.let { boundary(MessageParser.parse(root), it) }
                Baseline(count, start, preceding)
            }
        }
    }

    fun appended(root: AccessibilityNodeInfo, baseline: Baseline): Proof? {
        val tree = PageTree.read(root) ?: return null
        return tree.use {
            val list = list(tree) ?: return null
            val count = list.node.collectionInfo?.rowCount ?: return null
            if (baseline.start !in 0..baseline.count || count < baseline.count || count <= baseline.start) return null
            withRows(tree, list) { rows ->
                val indexed = rows.mapNotNull { row -> index(row.node)?.let { it to row } }
                if (indexed.any { it.first >= count } || indexed.map { it.first }.distinct().size != indexed.size) return null
                val byIndex = indexed.toMap()
                val possible = rows.filter { row ->
                    val i = index(row.node)
                    if (i != null && i < baseline.start) return@filter false
                    containsImage(row) ?: return null
                }
                if (possible.isEmpty()) return null
                val parsed = MessageParser.parse(root)
                val preceding = byIndex[baseline.start - 1]
                if (baseline.start > 0) {
                    val expected = baseline.preceding ?: return null
                    // Non-text media may share an empty-content revision. Matching that digest
                    // does not prove that the same predecessor survived a replacement.
                    if (expected.kind !in setOf(MessageKind.TEXT, MessageKind.EMOJI)) return null
                    if (preceding == null || boundary(parsed, preceding) != expected) return null
                }
                // Preserve unknown candidates: an unclassified possible outgoing image must not disappear.
                val candidates = possible.filter { row ->
                    val fact = parsed.rows.singleOrNull { it.rowBounds == row.node.bounds }
                    !(fact?.direction == MessageDirection.INCOMING && fact.status == RowStatus.CONFIRMED &&
                        fact.kind == MessageKind.IMAGE)
                }
                val row = candidates.singleOrNull() ?: return null
                val i = index(row.node)?.takeIf { it in baseline.start until count } ?: return null
                if (i - baseline.start >= byIndex.size || (baseline.start until i).any { it !in byIndex }) return null
                val fact = parsed.rows.singleOrNull { it.rowBounds == row.node.bounds } ?: return null
                if (fact.kind != MessageKind.IMAGE || fact.direction != MessageDirection.OUTGOING ||
                    fact.status != RowStatus.CONFIRMED || row.id != "message_root" || row.kind != "RelativeLayout" ||
                    !list.node.bounds.contains(row.node.bounds)) return null
                val entries = tree.descendants(row) ?: return null
                val sender = entries.singleOrNull { it.childOf(row) && it.id == "message_layout_avatarcontainer" &&
                    it.kind == "RelativeLayout" && tree.usable(it) } ?: return null
                if (!row.node.bounds.contains(sender.node.bounds)) return null
                val content = entries.singleOrNull { it.childOf(row) && it.id == "message_content_layout" && tree.usable(it) }
                    ?: return null
                val body = entries.singleOrNull { it.below(content) && it.id == "image_content" &&
                    it.kind == "ImageView" && it.node.isClickable && tree.usable(it) && content.node.bounds.contains(it.node.bounds) }
                    ?: return null
                val statusBox = entries.singleOrNull { it.childOf(content) && it.id == "message_status_view" &&
                    tree.usable(it) } ?: return null
                val descendants = entries.filter { it.below(row) }
                val progress = descendants.filter { it.id == "progress_text" }
                val icons = descendants.filter { it.id == "iv_message_status" }
                val animations = descendants.filter { it.id == "iv_message_status_svga" }
                if (progress.isNotEmpty()) {
                    val p = progress.singleOrNull() ?: return null
                    if (p.kind != "TextView" || !tree.usable(p) || p.parents.lastOrNull() != body.parents.lastOrNull() ||
                        !body.node.bounds.contains(p.node.bounds) ||
                        p.text()?.trim()?.matches(Regex("(100|[0-9]{1,2})%")) != true ||
                        icons.isNotEmpty() || animations.isNotEmpty() || statusBox.node.childCount != 0) return null
                    return Proof(i, statusBox.node.bounds, false, Status.SENDING)
                }
                val icon = icons.singleOrNull()?.takeIf { it.childOf(statusBox) && it.kind == "ImageView" &&
                    tree.usable(it) && statusBox.node.bounds.contains(it.node.bounds) &&
                    list.node.bounds.contains(it.node.bounds) && root.bounds.contains(it.node.bounds) } ?: return null
                val click = icon.node.isClickable
                if (icon.node.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_CLICK } != click || icon.node.isFocusable != click) return null
                val animation = animations.singleOrNull()?.takeIf { it.childOf(statusBox) &&
                    it.kind == "ImageView" && tree.usable(it) && !it.node.isClickable &&
                    statusBox.node.bounds.contains(it.node.bounds) }
                val status = if (animation != null && statusBox.node.childCount == 2)
                    if (click) Status.FAILED else Status.SUCCESS else Status.UNKNOWN
                Proof(i, icon.node.bounds, click, status)
            }
        }
    }

    fun offline(root: AccessibilityNodeInfo): Boolean = PageTree.read(root)?.use { tree ->
        tree.find("toptip_text")?.any {
            it.node.isVisibleToUser && it.label() == "当前没有网络，通讯已断开"
        }
    } == true

    private fun competingText(entry: Entry, labels: Set<String>): Boolean {
        if (entry.node.protectedText() || entry.parents.any { it.protectedText() }) return false
        return listOfNotNull(entry.node.text, entry.node.contentDescription).any {
            val value = it.toString().trim()
            value.isNotEmpty() && value !in labels
        }
    }

    /** The existing re-send rule requires no competing visible text or controls.
     * Check that negative evidence only for this dangerous action, stopping on the first conflict. */
    @Suppress("DEPRECATION")
    private class EvidenceUnavailable : RuntimeException()

    private fun noCompetingDialogEvidence(tree: PageTree, panel: Entry): Boolean {
        val labels = setOf("提示", "重发该消息？", "取消", "确认")
        val owned = ArrayList<AccessibilityNodeInfo>()
        try {
            for (entry in walkNodes(Entry(tree.root, emptyList()), identity = { it.node },
                descend = { it.node != panel.node && !it.node.isPassword && !it.node.protectedText() },
                childCount = { it.node.childCount },
                child = { parent, index ->
                    val node = parent.node.getChild(index) ?: throw EvidenceUnavailable()
                    owned += node
                    if (node.packageName?.toString() != MOMO || node.windowId != tree.root.windowId)
                        throw EvidenceUnavailable()
                    Entry(node, parent.parents + parent.node)
                }, failure = { EvidenceUnavailable() })) {
                if (entry.node == panel.node) continue
                if (entry.node.packageName?.toString() != MOMO || entry.node.windowId != tree.root.windowId)
                    return false
                if (entry.node.isPassword) continue
                if (entry.node.isVisibleToUser && entry.node.bounds.valid() &&
                    (competingText(entry, labels) || tree.usable(entry) && entry.node.isClickable))
                    return false
            }
            return true
        } catch (_: EvidenceUnavailable) { return false }
        finally { owned.asReversed().forEach { it.recycle() } }
    }

    fun retryConfirm(root: AccessibilityNodeInfo): Rect? = retryControl(root, false)

    fun retryCancel(root: AccessibilityNodeInfo): Rect? = retryControl(root, true)

    private fun retryControl(root: AccessibilityNodeInfo, cancelRequested: Boolean): Rect? {
        val tree = PageTree.read(root) ?: return null
        tree.use {
            val panel = tree.find("parentPanel")?.singleOrNull {
                it.node.className?.toString() == "androidx.appcompat.widget.LinearLayoutCompat" && tree.usable(it)
            } ?: return null
            val entries = tree.descendants(panel) ?: return null
            fun exact(id: String, kind: String, label: String, button: Boolean = false) =
                entries.singleOrNull { it.node.viewIdResourceName == id && it.kind == kind && it.label() == label &&
                    it.below(panel) && tree.usable(it) && panel.node.bounds.contains(it.node.bounds) &&
                    (!button || it.node.isClickable && it.node.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_CLICK }) }
            exact("$MOMO:id/alertTitle", "TextView", "提示") ?: return null
            exact("android:id/message", "TextView", "重发该消息？") ?: return null
            val cancel = exact("android:id/button2", "Button", "取消", true) ?: return null
            val confirm = exact("android:id/button1", "Button", "确认", true) ?: return null
            if (cancel.parents.lastOrNull() != confirm.parents.lastOrNull()) return null
            val visible = entries.filter { it.node.isVisibleToUser && it.node.bounds.valid() }
            val labels = setOf("提示", "重发该消息？", "取消", "确认")
            if (visible.any { competingText(it, labels) } ||
                visible.filter { tree.usable(it) && it.node.isClickable }.toSet() != setOf(cancel, confirm)) return null
            if (!noCompetingDialogEvidence(tree, panel)) return null
            return if (cancelRequested) cancel.node.bounds else confirm.node.bounds
        }
    }
}
