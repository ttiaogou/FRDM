package com.freedom.adapters.social.momo

import android.graphics.Bitmap
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityNodeField
import com.freedom.core.accessibility.api.AccessibilityFieldCaptureState
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodeIdentityFingerprint
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.runtime.TaskLease
import com.freedom.features.aireply.ports.ChatDraftInputTarget

internal enum class MomoImageSendResult { SUCCESS, FAILED, SENDING, UNKNOWN }
/** Optional process-local evidence of the pre-send boundary; no original message text is retained. */
internal data class MomoImageSendBoundary(
    val senderViewId: String,
    val body: NodeIdentityFingerprint
) {
    fun matches(other: MomoImageSendBoundary): Boolean =
        senderViewId == other.senderViewId && body.matches(other.body)
}

internal data class MomoImageSendBaseline(
    val transactionId: String,
    val originalWindow: WindowRef,
    val conversationKey: String,
    val lease: TaskLease,
    val rowCount: Int,
    // Only positively identified trailing system notices can move this boundary
    // before the original row count.
    val appendStart: Int = rowCount,
    val precedingMessage: MomoImageSendBoundary? = null
) {
    fun belongsTo(target: ChatDraftInputTarget, id: String): Boolean =
        transactionId.isNotBlank() && transactionId == id &&
            originalWindow == target.nodeTarget.window && conversationKey == target.conversationIdentityKey &&
            lease == target.taskLease
}
/** Immutable dispatch provenance, retained only by the caller's media transaction. */
internal data class MomoImageSendAttempt(
    val baseline: MomoImageSendBaseline?,
    val commandId: String,
    val dispatchedAtUptimeMs: Long
)
internal data class MomoImageSendProof(
    val window: WindowRef,
    val rowCount: Int,
    val rootBounds: ScreenRect,
    val imageBounds: ScreenRect,
    val statusBounds: ScreenRect,
    val statusClickable: Boolean,
    val nodeResult: MomoImageSendResult = MomoImageSendResult.UNKNOWN,
    val rowIndex: Int = -1
)

/** Positive append evidence; a returned chat or completed tap alone cannot confirm a send. */
internal object MomoImageSendEvidenceInspector {
    private const val NOTICE_VIEW_ID = "com.immomo.momo:id/message_tv_noticemessage"
    private const val IMAGE_VIEW_ID = "com.immomo.momo:id/image_content"
    private const val OUTGOING_AVATAR_ID = "com.immomo.momo:id/message_layout_avatarcontainer"
    private const val INCOMING_AVATAR_ID = "com.immomo.momo:id/message_iv_avatar_container"

    private fun rowIndex(row: AccessibilityNodeSnapshot): Int? =
        row.collectionItem?.takeIf { it.rowIndex >= 0 && it.rowSpan == 1 && it.columnIndex == 0 && it.columnSpan == 1 }
            ?.rowIndex

    private fun directRows(nodes: List<AccessibilityNodeSnapshot>, list: AccessibilityNodeSnapshot) =
        nodes.filter { it.path.parent() == list.path && it.usable() }

    /** A notice is not a message. Do not subtract generic footers or unidentified rows. */
    private fun isTrailingNotice(row: AccessibilityNodeSnapshot, nodes: List<AccessibilityNodeSnapshot>): Boolean {
        if (row.viewId.isNotBlank() || row.className != "android.widget.LinearLayout" || row.childCount != 1) return false
        val child = nodes.singleOrNull { it.path.parent() == row.path } ?: return false
        return child.viewId == NOTICE_VIEW_ID && child.className == "android.widget.TextView" &&
            child.usable() && child.childCount == 0 && row.bounds.contains(child.bounds)
    }

    /** Use only a row-local message body and its sender, never a status, position or timestamp. */
    private fun boundaryEvidence(row: AccessibilityNodeSnapshot, nodes: List<AccessibilityNodeSnapshot>): MomoImageSendBoundary? {
        if (row.viewId != MomoChatPageContract.CHAT_MESSAGE_ROOT_VIEW_ID ||
            row.className != "android.widget.RelativeLayout") return null
        val rowNodes = nodes.filter { it.path.isDescendantOf(row.path) }
        val sender = rowNodes.singleOrNull {
            it.viewId in setOf(OUTGOING_AVATAR_ID, INCOMING_AVATAR_ID) &&
                it.className == "android.widget.RelativeLayout" && it.path.parent() == row.path && it.usable()
        } ?: return null
        val content = rowNodes.singleOrNull {
            it.viewId == "com.immomo.momo:id/message_content_layout" && it.path.parent() == row.path && it.usable()
        } ?: return null
        val body = rowNodes.singleOrNull {
            it.viewId in setOf("com.immomo.momo:id/message_tv_layouttextview", IMAGE_VIEW_ID) &&
                it.path.isDescendantOf(content.path) && it.usable()
        } ?: return null
        val parent = rowNodes.singleOrNull { it.path == body.path.parent() } ?: return null
        return MomoImageSendBoundary(sender.viewId, NodeIdentityFingerprint.create(
            body.className, body.viewId, body.text, body.contentDescription, body.childCount,
            parent.className, parent.viewId, body.windowId
        ))
    }

    fun baseline(snapshot: AccessibilityTreeSnapshot, target: ChatDraftInputTarget, transactionId: String): MomoImageSendBaseline? {
        val lease = target.taskLease ?: return null
        if (transactionId.isBlank() || snapshot.window != target.nodeTarget.window ||
            target.conversationIdentityKey.isBlank()) return null
        // Best-effort evidence only. Missing title/composer/emotes or a non-visible tail
        // must not prevent collecting the count from the already admitted parent chat.
        if (snapshot.truncated || snapshot.timeBudgetExceeded || snapshot.textCapture != NodeTextCapture.EPHEMERAL)
            return null
        val nodes = scopedNodes(snapshot)
        val list = nodes.singleOrNull {
            it.viewId == MomoChatPageContract.MESSAGE_LIST_VIEW_ID &&
                it.className == MomoChatPageContract.MESSAGE_LIST_CLASS_NAME
        } ?: return null
        val count = list.collection?.rowCount?.takeIf { it >= 0 } ?: return null
        val rows = directRows(nodes, list)
        var appendStart = count
        while (appendStart > 0) {
            val row = rows.singleOrNull { rowIndex(it) == appendStart - 1 } ?: break
            if (!isTrailingNotice(row, nodes)) break
            appendStart--
        }
        val preceding = rows.singleOrNull { rowIndex(it) == appendStart - 1 }
            ?.let { boundaryEvidence(it, nodes) }
        return MomoImageSendBaseline(transactionId, snapshot.window, target.conversationIdentityKey,
            lease, count, appendStart, preceding)
    }

    fun newImage(snapshot: AccessibilityTreeSnapshot, baseline: MomoImageSendBaseline, target: ChatDraftInputTarget,
                 onRejected: (String) -> Unit = {}): MomoImageSendProof? {
        fun reject(reason: String): MomoImageSendProof? {
            onRejected(reason)
            return null
        }
        if (!baseline.belongsTo(target, baseline.transactionId) ||
            snapshot.window.windowId != baseline.originalWindow.windowId ||
            snapshot.window.activityClass != baseline.originalWindow.activityClass ||
            snapshot.window.generation < baseline.originalWindow.generation) return reject("UNKNOWN_IMAGE_ORIGINAL_WINDOW_MISMATCH")
        val list = confirmedMessageList(snapshot, target, onRejected) ?: return null
        val count = list.collection!!.rowCount
        val start = baseline.appendStart
        if (start !in 0..baseline.rowCount || count < baseline.rowCount || count <= start) return reject("UNKNOWN_IMAGE_APPEND_BOUNDARY")
        val nodes = scopedNodes(snapshot)
        val root = nodes.singleOrNull { it.path.childIndices.isEmpty() && it.usable() } ?: return reject("UNKNOWN_IMAGE_ROOT")
        val rows = directRows(nodes, list)
        val indexedRows = rows.mapNotNull { row -> rowIndex(row)?.let { it to row } }
        if (indexedRows.any { it.first >= count } ||
            indexedRows.groupingBy { it.first }.eachCount().values.any { it > 1 }) return reject("UNKNOWN_IMAGE_ROW_INDEX_CONFLICT")
        val byIndex = indexedRows.toMap()

        // Reject a visible conflicting old boundary (e.g. history inserted before old rows).
        // An off-screen old row is not itself evidence of failure.
        val preceding = byIndex[start - 1]
        if (preceding != null && baseline.precedingMessage != null) {
            val liveBoundary = boundaryEvidence(preceding, nodes) ?: return reject("UNKNOWN_IMAGE_PRECEDING_EVIDENCE_MISSING")
            if (!baseline.precedingMessage.matches(liveBoundary)) return reject("UNKNOWN_IMAGE_PRECEDING_EVIDENCE_CONFLICT")
        }

        // Select by the pre-send index boundary and row-local direction, not the final row
        // or successful status. An additional ambiguous/unfinished outgoing image is unsafe.
        val candidates = rows.filter { row ->
            val index = rowIndex(row)
            if (index != null && index < start) return@filter false
            val descendants = nodes.filter { it.path.isDescendantOf(row.path) }
            if (descendants.none { it.viewId == IMAGE_VIEW_ID }) return@filter false
            val peerMarkers = descendants.filter { it.viewId == INCOMING_AVATAR_ID }
            val selfMarkers = descendants.filter { it.viewId == OUTGOING_AVATAR_ID }
            val confirmedPeer = row.viewId == MomoChatPageContract.CHAT_MESSAGE_ROOT_VIEW_ID &&
                row.className == "android.widget.RelativeLayout" &&
                peerMarkers.singleOrNull()?.let {
                    it.className == "android.widget.RelativeLayout" && it.path.parent() == row.path &&
                        it.usable() && row.bounds.contains(it.bounds)
                } == true && selfMarkers.isEmpty()
            !confirmedPeer
        }
        val row = candidates.singleOrNull() ?: return reject(
            if (candidates.isEmpty()) "UNKNOWN_IMAGE_NO_NEW_OUTGOING_CANDIDATE" else "UNKNOWN_IMAGE_MULTIPLE_CANDIDATES")
        val index = rowIndex(row)?.takeIf { it in start until count } ?: return reject("UNKNOWN_IMAGE_CANDIDATE_INDEX")
        // No gap before the candidate may hide another appended image. Rows after it
        // need not be visible, and the list need not be at the tail.
        if (index - start >= byIndex.size || (start until index).any { it !in byIndex }) return reject("UNKNOWN_IMAGE_APPEND_GAP")
        if (row.viewId != MomoChatPageContract.CHAT_MESSAGE_ROOT_VIEW_ID ||
            row.className != "android.widget.RelativeLayout" || !list.bounds.contains(row.bounds)) return reject("UNKNOWN_IMAGE_ROW_STRUCTURE")
        val rowNodes = nodes.filter { it.path.isDescendantOf(row.path) }
        val sender = rowNodes.singleOrNull {
            it.viewId == "${target.packageName}:id/message_layout_avatarcontainer" &&
                it.className == "android.widget.RelativeLayout" && it.path.parent() == row.path && it.usable()
        } ?: return reject("UNKNOWN_IMAGE_SENDER_UNCONFIRMED")
        if (rowNodes.any { it.viewId == "${target.packageName}:id/message_iv_avatar_container" } ||
            !row.bounds.contains(sender.bounds)) return reject("UNKNOWN_IMAGE_DIRECTION_CONFLICT")
        val content = rowNodes.singleOrNull {
            it.viewId == "${target.packageName}:id/message_content_layout" &&
                it.path.parent() == row.path && it.usable()
        } ?: return reject("UNKNOWN_IMAGE_CONTENT_CONTAINER")
        val body = rowNodes.singleOrNull {
            it.viewId == "${target.packageName}:id/image_content" &&
                it.className == "android.widget.ImageView" && it.path.isDescendantOf(content.path) &&
                it.usable() && it.clickable && content.bounds.contains(it.bounds)
        } ?: return reject("UNKNOWN_IMAGE_BODY")
        val statusContainer = rowNodes.singleOrNull {
            it.viewId == "${target.packageName}:id/message_status_view" &&
                it.path.parent() == content.path && it.usable()
        } ?: return reject("UNKNOWN_IMAGE_STATUS_CONTAINER")
        if (!list.bounds.contains(body.bounds) || !root.bounds.contains(statusContainer.bounds)) return reject("UNKNOWN_IMAGE_BODY_STATUS_BOUNDS")
        val progressNodes = rowNodes.filter { it.viewId == "${target.packageName}:id/progress_text" }
        val statusNodes = rowNodes.filter { it.viewId == "${target.packageName}:id/iv_message_status" }
        val animationNodes = rowNodes.filter { it.viewId == "${target.packageName}:id/iv_message_status_svga" }
        // A progress indicator is positive evidence of an unfinished upload, never a retry target.
        if (progressNodes.isNotEmpty()) {
            val progress = progressNodes.singleOrNull()?.takeIf {
                it.className == "android.widget.TextView" && it.usable() &&
                    it.path.parent() == body.path.parent() && body.bounds.contains(it.bounds) &&
                    it.text?.trim()?.matches(Regex("(100|[0-9]{1,2})%")) == true
            } ?: return reject("UNKNOWN_IMAGE_PROGRESS_NODE")
            if (statusNodes.isNotEmpty() || animationNodes.isNotEmpty() || statusContainer.childCount != 0 ||
                !content.bounds.contains(progress.bounds)) return reject("UNKNOWN_IMAGE_PROGRESS_CONFLICT")
            return MomoImageSendProof(snapshot.window, count, root.bounds, body.bounds,
                statusContainer.bounds, false, MomoImageSendResult.SENDING, rowIndex = index)
        }
        val status = statusNodes.singleOrNull()?.takeIf {
            it.className == "android.widget.ImageView" && it.path.parent() == statusContainer.path &&
                it.usable() && statusContainer.bounds.contains(it.bounds)
        } ?: return reject("UNKNOWN_IMAGE_STATUS_NODE")
        if (!root.bounds.contains(status.bounds) || !list.bounds.contains(status.bounds)) return reject("UNKNOWN_IMAGE_STATUS_BOUNDS")
        val animation = animationNodes.singleOrNull()?.takeIf {
            it.className == "android.widget.ImageView" && it.path.parent() == statusContainer.path &&
                it.usable() && statusContainer.bounds.contains(it.bounds) && !it.clickable
        }
        val actionsRead = status.captureState(AccessibilityNodeField.ACTIONS, snapshot.textCapture) in
            setOf(AccessibilityFieldCaptureState.VALUE_PRESENT, AccessibilityFieldCaptureState.EMPTY)
        if (!actionsRead) return reject("UNKNOWN_IMAGE_STATUS_ACTIONS_UNREAD")
        val clickAction = status.actions.any { it.id == 16 }
        // Conflicting interaction flags must not be turned into a success or resend.
        if (status.clickable != clickAction || status.focusable != status.clickable) return reject("UNKNOWN_IMAGE_STATUS_FLAGS_CONFLICT")
        val result = if (animation != null && statusContainer.childCount == 2)
            if (status.clickable) MomoImageSendResult.FAILED else MomoImageSendResult.SUCCESS
        else MomoImageSendResult.UNKNOWN
        return MomoImageSendProof(snapshot.window, count, root.bounds, body.bounds, status.bounds, status.clickable, result, rowIndex = index)
    }

    /** Exact app-provided offline banner; not a substitute for the target row's result. */
    fun networkDisconnected(snapshot: AccessibilityTreeSnapshot): Boolean =
        scopedNodes(snapshot).any {
            it.viewId == "${snapshot.window.packageName}:id/toptip_text" &&
                it.usable() && it.text?.trim() == "当前没有网络，通讯已断开"
        }

    /** The resend confirmation is a separate active window. Generic button1 alone is never proof. */
    fun retryConfirmation(snapshot: AccessibilityTreeSnapshot): ScreenRect? {
        if (snapshot.truncated || snapshot.timeBudgetExceeded || snapshot.textCapture != NodeTextCapture.EPHEMERAL ||
            snapshot.window.packageName != "com.immomo.momo" || snapshot.window.windowId < 0) return null
        val nodes = scopedNodes(snapshot)
        val root = nodes.singleOrNull { it.path.childIndices.isEmpty() && it.usable() } ?: return null
        val panel = nodes.singleOrNull {
            it.viewId == "com.immomo.momo:id/parentPanel" &&
                it.className == "androidx.appcompat.widget.LinearLayoutCompat" && it.usable() &&
                root.bounds.contains(it.bounds)
        } ?: return null
        fun exact(id: String, cls: String, text: String, button: Boolean = false): AccessibilityNodeSnapshot? =
            nodes.singleOrNull {
                it.viewId == id && it.className == cls && it.text?.trim() == text &&
                    it.usable() && it.path.isDescendantOf(panel.path) && panel.bounds.contains(it.bounds) &&
                    (!button || (it.clickable && it.actions.any { action -> action.id == 16 }))
            }
        exact("com.immomo.momo:id/alertTitle", "android.widget.TextView", "提示") ?: return null
        exact("android:id/message", "android.widget.TextView", "重发该消息？") ?: return null
        val cancel = exact("android:id/button2", "android.widget.Button", "取消", true) ?: return null
        val confirm = exact("android:id/button1", "android.widget.Button", "确认", true) ?: return null
        if (cancel.path.parent() != confirm.path.parent()) return null
        // The captured modal contains only these four visible labels and two clickable buttons.
        // Reject extra controls or text rather than accepting another overlay.
        if (nodes.any { it.visible && it.text.orEmpty().trim().let { value ->
                value.isNotEmpty() && value !in setOf("提示", "重发该消息？", "取消", "确认")
            } } || nodes.filter { it.usable() && it.clickable }.map { it.path }.toSet() != setOf(cancel.path, confirm.path))
            return null
        return confirm.bounds
    }

    private fun confirmedMessageList(snapshot: AccessibilityTreeSnapshot, target: ChatDraftInputTarget,
                                     onRejected: (String) -> Unit): AccessibilityNodeSnapshot? {
        fun reject(reason: String): AccessibilityNodeSnapshot? {
            onRejected(reason)
            return null
        }
        if (snapshot.truncated || snapshot.timeBudgetExceeded || snapshot.textCapture != NodeTextCapture.EPHEMERAL ||
            snapshot.window.packageName != target.packageName || target.packageName != "com.immomo.momo" ||
            snapshot.window.windowId < 0 || snapshot.window.activityClass.isBlank()) return reject("UNKNOWN_IMAGE_SNAPSHOT_OR_WINDOW")
        val nodes = scopedNodes(snapshot)
        val title = nodes.singleOrNull {
            it.viewId == MomoChatPageContract.CHAT_TITLE_VIEW_ID && it.usable()
        } ?: return reject("UNKNOWN_IMAGE_TITLE_MISSING")
        val expected = target.expectedChatTitle?.trim()?.takeIf { it.isNotBlank() } ?: return reject("UNKNOWN_IMAGE_EXPECTED_TITLE_MISSING")
        val observedTitle = title.text.orEmpty().ifBlank { title.contentDescription.orEmpty() }.trim()
        if (observedTitle != expected) return reject("UNKNOWN_IMAGE_TITLE_MISMATCH")
        if (nodes.none { it.viewId == MomoChatPageContract.CHAT_COMPOSER_VIEW_ID && it.usable() } ||
            nodes.none { it.viewId == MomoChatPageContract.CHAT_EMOTES_VIEW_ID && it.usable() }) return reject("UNKNOWN_IMAGE_CHAT_STRUCTURE")
        val list = nodes.singleOrNull {
            it.viewId == MomoChatPageContract.MESSAGE_LIST_VIEW_ID &&
                it.className == MomoChatPageContract.MESSAGE_LIST_CLASS_NAME && it.usable()
        } ?: return reject("UNKNOWN_IMAGE_MESSAGE_LIST")
        if (list.collection?.rowCount?.let { it >= 0 } != true) return reject("UNKNOWN_IMAGE_ROW_COUNT_MISSING")
        return list
    }

    private fun scopedNodes(snapshot: AccessibilityTreeSnapshot) = snapshot.nodes.filter {
        it.packageName == snapshot.window.packageName && it.windowId == snapshot.window.windowId
    }

    /**
     * Node flags do not expose the icon state. Require a local status crop with positive color
     * evidence; orange (unread) or green (read) plus a non-clickable icon is success.
     * A pink/red error icon plus its clickable retry control is failure; all else is unknown.
     */
    fun classifyStatus(bitmap: Bitmap, proof: MomoImageSendProof, windowCapture: Boolean): MomoImageSendResult {
        if (proof.nodeResult == MomoImageSendResult.SENDING) return MomoImageSendResult.SENDING
        val root = proof.rootBounds
        val bounds = proof.statusBounds
        val offsetX = if (windowCapture) root.left else 0
        val offsetY = if (windowCapture) root.top else 0
        if (windowCapture && (bitmap.width != root.width || bitmap.height != root.height)) return MomoImageSendResult.UNKNOWN
        val left = bounds.left - offsetX
        val top = bounds.top - offsetY
        val right = bounds.right - offsetX
        val bottom = bounds.bottom - offsetY
        if (left < 0 || top < 0 || right > bitmap.width || bottom > bitmap.height ||
            right <= left || bottom <= top || (right - left) > 160 || (bottom - top) > 160)
            return MomoImageSendResult.UNKNOWN
        val pixels = IntArray((right - left) * (bottom - top))
        bitmap.getPixels(pixels, 0, right - left, left, top, right - left, bottom - top)
        return classifyPixels(pixels, proof.statusClickable)
    }

    fun classifyPixels(pixels: IntArray, clickable: Boolean): MomoImageSendResult {
        if (pixels.isEmpty()) return MomoImageSendResult.UNKNOWN
        var success = 0
        var failure = 0
        var colored = 0
        for (pixel in pixels) {
            val r = (pixel ushr 16) and 255
            val g = (pixel ushr 8) and 255
            val b = pixel and 255
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            if (max < 100 || max - min < 55) continue
            colored++
            // Strongly saturated orange and green; avoid pale background and grey spinners.
            if ((r >= 150 && g >= 70 && r >= g + 25 && g >= b + 35) ||
                (g >= 110 && g >= r + 35 && g >= b + 20)) success++
            else if (r >= 150 && r >= g + 45 && b >= g + 20) failure++
        }
        val minimum = maxOf(8, pixels.size / 20)
        if (colored < minimum) return MomoImageSendResult.UNKNOWN
        return when {
            !clickable && success >= minimum && success * 10 >= colored * 8 && failure == 0 -> MomoImageSendResult.SUCCESS
            clickable && failure >= minimum && failure * 10 >= colored * 8 && success == 0 -> MomoImageSendResult.FAILED
            else -> MomoImageSendResult.UNKNOWN
        }
    }

    private fun AccessibilityNodeSnapshot.usable(): Boolean = visible && enabled && !bounds.isEmpty
    private fun NodePath.parent(): NodePath? = childIndices.takeIf { it.isNotEmpty() }?.dropLast(1)?.let(::NodePath)
    private fun NodePath.isDescendantOf(other: NodePath): Boolean =
        childIndices.size > other.childIndices.size && childIndices.take(other.childIndices.size) == other.childIndices
    private fun ScreenRect.contains(other: ScreenRect): Boolean =
        !isEmpty && !other.isEmpty && other.left >= left && other.right <= right &&
            other.top >= top && other.bottom <= bottom
}
