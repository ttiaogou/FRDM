package com.freedom.transactions.conversation

import com.freedom.runtimelog.RuntimeLog


import android.os.Looper
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.conversation.api.ConversationScope
import com.freedom.gesture.api.*
import com.freedom.transactions.message.*
import com.freedom.transactions.page.*
import java.text.Normalizer

class ConversationEntry(val peerName: String, val contactId: String)

internal fun normalizedName(text: String) = Normalizer.normalize(text.trim(), Normalizer.Form.NFC).replace(Regex("\\s+"), " ")

@Suppress("DEPRECATION")
internal fun chatBackControl(root: AccessibilityNodeInfo): Rect? {
    val toolbars = root.findAccessibilityNodeInfosByViewId("$MOMO:id/toolbar_id")
    return try {
        for (toolbar in toolbars) {
            for (index in 0 until toolbar.childCount) {
                val node = toolbar.getChild(index) ?: continue
                try {
                    if (node.className?.toString()?.substringAfterLast('.') == "ImageButton" &&
                        node.isVisibleToUser && node.isEnabled && node.isClickable && node.bounds.valid())
                        return node.bounds
                } finally { node.recycle() }
            }
        }
        null
    } finally { toolbars.forEach { it.recycle() } }
}

@Suppress("DEPRECATION")
private fun chatTitle(page: AccessibilityNodeInfo): String? {
    val nodes = page.findAccessibilityNodeInfosByViewId("$MOMO:id/chat_user_name")
    return try {
        val node = nodes.singleOrNull { it.isVisibleToUser } ?: return null
        val label = node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }
            ?: node.contentDescription?.toString()?.trim().orEmpty()
        normalizedName(label).let {
            if (it.startsWith("与") && it.endsWith("对话"))
                it.removePrefix("与").removeSuffix("对话").trim() else it
        }.takeIf { it.isNotBlank() }
    } finally { nodes.forEach { it.recycle() } }
}

@Suppress("DEPRECATION")
private fun chatAtLatest(page: AccessibilityNodeInfo): Boolean {
    val nodes = page.findAccessibilityNodeInfosByViewId("$MOMO:id/message_chat_recycler_view")
    return try {
        val list = nodes.singleOrNull { it.isVisibleToUser } ?: return false
        val actions = list.actionList
        !actions.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD } &&
            (actions.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD } || !list.isScrollable)
    } finally { nodes.forEach { it.recycle() } }
}

enum class ConversationOutcome { SENT, ALREADY_COMPLETED, NO_REPLY, RETRYABLE, IDENTITY_UNAVAILABLE, SEND_UNKNOWN, FAILED, CANCELLED }

class ConversationResult(
    val outcome: ConversationOutcome,
    val reason: String,
    val returnedToParent: Boolean = false,
    val finished: Boolean = returnedToParent,
    // The business result remains distinct from the navigation result.
    val returnReason: String? = null
)

/** Public conversation-detail child, created once per selected row. The caller owns the worker
 * and retries this same instance on fresh page evidence; no main-business admission here. */
interface ConversationTransaction {
    /** Target on successful entry, existing result on incomplete/failed entry; both null on stop between steps. */
    fun enter(): Pair<MessageTarget?, ConversationResult?>
    /** null: awaiting physical drain or valid page facts; false: return could not complete; true: confirmed list. */
    fun returnToList(): Boolean?
    fun cancel(reason: String): ConversationResult
}

fun createConversationTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    selected: ConversationEntry,
): ConversationTransaction = ConversationTransactionImpl(service, gestureTool, selected)

internal class ConversationTransactionImpl(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val selected: ConversationEntry
) : ConversationTransaction {

    private fun interrupted() = Thread.currentThread().isInterrupted

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    @Suppress("DEPRECATION")
    private fun readRoot(accept: (AccessibilityNodeInfo) -> Boolean = { true }): AccessibilityNodeInfo? {
        if (interrupted()) return null
        val root = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            if (root.packageName?.toString() != MOMO || interrupted() || !accept(root)) return null
            retained = true
            return root.owned()
        } finally { if (!retained) root.recycle() }
    }

    private fun report(reason: String, nature: String) {
        if (nature == "FAULT") RuntimeLog.fault("会话", "事务结果", reason, service)
        else RuntimeLog.normal("会话", "事务结果", reason)
    }

    private fun sameChat(page: AccessibilityNodeInfo): Boolean =
        chatTitle(page) == normalizedName(selected.peerName)

    private fun failure(reason: String, outcome: ConversationOutcome = ConversationOutcome.RETRYABLE): ConversationResult {
        report(reason, "FAULT")
        return ConversationResult(outcome, reason, returnedToParent = false, finished = true)
    }

    override fun cancel(reason: String): ConversationResult {
        RuntimeLog.normal("会话", "事务结果", reason)
        return ConversationResult(ConversationOutcome.CANCELLED, reason, finished = true, returnReason = reason)
    }

    override fun enter(): Pair<MessageTarget?, ConversationResult?> {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            report("WORKER_REQUIRED", "FAULT")
            return null to ConversationResult(ConversationOutcome.RETRYABLE, "WORKER_REQUIRED", finished = true)
        }
        try {
            if (interrupted()) return null to cancel("INTERRUPTED")
            val entered = readRoot()
            if (entered == null || !sameChat(entered))
                return null to failure("CONVERSATION_TARGET_UNCONFIRMED")
            if (interrupted()) return null to cancel("INTERRUPTED")
            val contact = selected.contactId
            val conversationScope = ConversationScope(MOMO, contact)
            val target = object : MessageTarget {
                override val scope = conversationScope
                override fun matches(page: AccessibilityNodeInfo) =
                    page.packageName?.toString() == MOMO && sameChat(page)
                override fun latestPosition(page: AccessibilityNodeInfo) = chatAtLatest(page)
            }
            RuntimeLog.normal("会话", "会话目标", "当前会话已识别")
            return target to null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return null to cancel("INTERRUPTED")
        } catch (_: RuntimeException) {
            return null to failure("TRANSACTION_EXECUTION_UNCONFIRMED")
        } finally {
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    override fun returnToList(): Boolean? {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            report("WORKER_REQUIRED", "FAULT")
            return false
        }
        try {
            if (interrupted()) return null
            val returned = returnToParent()
            if (interrupted()) return null
            return returned
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            cancel("INTERRUPTED")
            return false
        } catch (_: RuntimeException) {
            report("TRANSACTION_EXECUTION_UNCONFIRMED", "FAULT")
            return false
        } finally {
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    private fun returnToParent(): Boolean? {
        val page = readRoot() ?: run {
            report("RETURN_ROOT_UNAVAILABLE", "FAULT")
            return false
        }
        val control = chatBackControl(page) ?: run {
            report("RETURN_CONTROL_UNAVAILABLE", "FAULT")
            return false
        }
        RuntimeLog.normal("会话", "返回目标", "返回控件已识别")
        val status = gestureTool.tap(service, page, control)
        if (status == GestureStatus.COMPLETED) {
            report("CONVERSATION_RETURN_ACTION_COMPLETED", "NORMAL")
            return true
        }
        report("RETURN_NO_PROGRESS", "FAULT")
        return false
    }

}
