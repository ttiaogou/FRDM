package com.freedom.transactions.message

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

    private fun list(tree: PageTree) = tree.entries.singleOrNull {
        it.id == "message_chat_recycler_view" && it.kind == "RecyclerView" &&
            tree.usable(it) && it.node.collectionInfo?.rowCount?.let { n -> n >= 0 } == true
    }

    private fun index(node: AccessibilityNodeInfo): Int? = node.collectionItemInfo?.let { item ->
        item.rowIndex.takeIf { it >= 0 && item.rowSpan == 1 && item.columnIndex == 0 && item.columnSpan == 1 }
    }

    private fun notice(tree: PageTree, row: Entry): Boolean {
        if (!row.node.viewIdResourceName.isNullOrBlank() || row.kind != "LinearLayout" || row.node.childCount != 1) return false
        val child = tree.entries.singleOrNull { it.childOf(row) } ?: return false
        return child.id == "message_tv_noticemessage" && child.node.className?.toString() == "android.widget.TextView" &&
            child.node.childCount == 0 && tree.usable(child) && row.node.bounds.contains(child.node.bounds)
    }

    private fun boundary(observation: MessageObservation, row: Entry): Boundary? =
        observation.rows.singleOrNull { it.rowBounds == row.node.bounds &&
            it.direction != MessageDirection.UNKNOWN && it.structureConfirmed }?.let {
            Boundary(it.direction, it.kind, it.contentRevision)
        }

    fun baseline(root: AccessibilityNodeInfo): Baseline? {
        val tree = PageTree.read(root, requireText = false) ?: return null
        tree.use {
            val list = list(tree) ?: return null
            val count = list.node.collectionInfo?.rowCount ?: return null
            val rows = tree.entries.filter { it.childOf(list) && tree.usable(it) }
            var start = count
            while (start > 0 && rows.singleOrNull { index(it.node) == start - 1 }?.let { notice(tree, it) } == true) start--
            val preceding = rows.singleOrNull { index(it.node) == start - 1 }?.let { boundary(MessageParser.parse(root), it) }
            return Baseline(count, start, preceding)
        }
    }

    fun appended(root: AccessibilityNodeInfo, baseline: Baseline): Proof? {
        val tree = PageTree.read(root, requireText = false) ?: return null
        tree.use {
            val list = list(tree) ?: return null
            val count = list.node.collectionInfo?.rowCount ?: return null
            if (baseline.start !in 0..baseline.count || count < baseline.count || count <= baseline.start) return null
            val rows = tree.entries.filter { it.childOf(list) && tree.usable(it) }
            val indexed = rows.mapNotNull { row -> index(row.node)?.let { it to row } }
            if (indexed.any { it.first >= count } || indexed.map { it.first }.distinct().size != indexed.size) return null
            val byIndex = indexed.toMap()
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
            val candidates = rows.filter { row ->
                val i = index(row.node)
                if (i != null && i < baseline.start) return@filter false
                if (tree.entries.none { it.below(row) && it.id == "image_content" }) return@filter false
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
            val sender = tree.entries.singleOrNull { it.childOf(row) && it.id == "message_layout_avatarcontainer" &&
                it.kind == "RelativeLayout" && tree.usable(it) } ?: return null
            if (!row.node.bounds.contains(sender.node.bounds)) return null
            val content = tree.entries.singleOrNull { it.childOf(row) && it.id == "message_content_layout" && tree.usable(it) }
                ?: return null
            val body = tree.entries.singleOrNull { it.below(content) && it.id == "image_content" &&
                it.kind == "ImageView" && it.node.isClickable && tree.usable(it) && content.node.bounds.contains(it.node.bounds) }
                ?: return null
            val statusBox = tree.entries.singleOrNull { it.childOf(content) && it.id == "message_status_view" &&
                tree.usable(it) } ?: return null
            val descendants = tree.entries.filter { it.below(row) }
            val progress = descendants.filter { it.id == "progress_text" }
            val icons = descendants.filter { it.id == "iv_message_status" }
            val animations = descendants.filter { it.id == "iv_message_status_svga" }
            if (progress.isNotEmpty()) {
                val p = progress.singleOrNull() ?: return null
                if (p.kind != "TextView" || !tree.usable(p) || p.parents.lastOrNull() !== body.parents.lastOrNull() ||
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
            return Proof(i, icon.node.bounds, click, status)
        }
    }

    fun offline(root: AccessibilityNodeInfo): Boolean = PageTree.read(root)?.use { tree ->
        tree.entries.any { it.id == "toptip_text" && it.node.isVisibleToUser && it.label() == "当前没有网络，通讯已断开" }
    } == true

    fun retryConfirm(root: AccessibilityNodeInfo): Rect? {
        val tree = PageTree.read(root) ?: return null
        tree.use {
            val panel = tree.entries.singleOrNull { it.id == "parentPanel" &&
                it.node.className?.toString() == "androidx.appcompat.widget.LinearLayoutCompat" && tree.usable(it) } ?: return null
            fun exact(id: String, kind: String, label: String, button: Boolean = false) =
                tree.entries.singleOrNull { it.node.viewIdResourceName == id && it.kind == kind && it.label() == label &&
                    it.below(panel) && tree.usable(it) && panel.node.bounds.contains(it.node.bounds) &&
                    (!button || it.node.isClickable && it.node.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_CLICK } == true) }
            exact("$MOMO:id/alertTitle", "TextView", "提示") ?: return null
            exact("android:id/message", "TextView", "重发该消息？") ?: return null
            val cancel = exact("android:id/button2", "Button", "取消", true) ?: return null
            val confirm = exact("android:id/button1", "Button", "确认", true) ?: return null
            if (cancel.parents.lastOrNull() !== confirm.parents.lastOrNull()) return null
            if (tree.visible.any { it.text().orEmpty().trim().let { s -> s.isNotEmpty() &&
                    s !in setOf("提示", "重发该消息？", "取消", "确认") } } ||
                tree.visible.filter { tree.usable(it) && it.node.isClickable }.toSet() != setOf(cancel, confirm)) return null
            return confirm.node.bounds
        }
    }
}
