package com.freedom.transactions.conversation

import com.freedom.runtimelog.RuntimeLog


import android.os.Looper
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.conversation.api.ConversationScope
import com.freedom.gesture.api.*
import com.freedom.message.api.*
import com.freedom.transactions.message.*
import com.freedom.transactions.page.*
import com.freedom.transactions.profile.*
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import java.text.Normalizer

/** The admitted parent owns list recognition and the selected direct-chat row, not detail-page
 * recognition. The fresh locator supplies the selected row, its owned avatar and entry region
 * from one sample, never cached coordinates. List-avatar intent selects pre-entry profile capture;
 * otherwise identity is verified from the entered conversation before message work. */
class ConversationEntry(
    val peerName: String,
    val expectedContactId: String?,
    val sourceMatches: (AccessibilityNodeInfo) -> Boolean,
    val locateSelected: (AccessibilityNodeInfo) -> Selection?,
    val captureListAvatar: Boolean,
    /** The caller persists the verified peer binding before message work. */
    val onCapturedIdentity: (String) -> Unit,
    val matchedContactId: String? = null,
    val dynamicCountThreshold: Int? = null
) {
    /** The parent's selected-row facts for this invocation only; not a write grant. */
    /** The locator transfers native row/avatar references to the caller of Selection. */
    @Suppress("DEPRECATION")
    class Selection(val row: AccessibilityNodeInfo, val avatar: AccessibilityNodeInfo? = null,
                    val region: Rect = Rect().also { row.getBoundsInScreen(it) }) : AutoCloseable {
        override fun close() {
            if (avatar != null && avatar !== row) avatar.recycle()
            row.recycle()
        }
    }

    init {
        require(peerName.isNotBlank() && peerName.length <= 256)
        require(expectedContactId == null || expectedContactId.matches(Regex("[A-Za-z0-9_-]{4,32}")))
        require(matchedContactId == null || matchedContactId.matches(Regex("[A-Za-z0-9_-]{4,32}")))
        require(matchedContactId == null || expectedContactId == null || matchedContactId == expectedContactId)
        require(matchedContactId == null || captureListAvatar && dynamicCountThreshold == null)
    }
    /** Validate the selected node's actual native ancestry; no search of other list rows. */
    @Suppress("DEPRECATION")
    private fun selectedEntry(node: AccessibilityNodeInfo, tree: PageTree,
                              accept: (Entry) -> Boolean): Boolean {
        val parents = ArrayList<AccessibilityNodeInfo>()
        var current = node
        try {
            while (current != tree.root) {
                if (current.packageName?.toString() != MOMO || current.windowId != tree.root.windowId) return false
                val parent = current.parent ?: return false
                parents.add(parent)
                current = parent
            }
            return tree.usable(Entry(node, parents.asReversed())) && accept(Entry(node, parents.asReversed()))
        } finally { parents.asReversed().forEach { it.recycle() } }
    }

    internal fun entryBounds(page: AccessibilityNodeInfo, tree: PageTree): Rect? =
        locateSelected(page)?.use { selection ->
            val region = Rect(selection.region)
            region.takeIf { it.valid() && selectedEntry(selection.row, tree) {
                selection.row.bounds.contains(region) && tree.window.contains(region)
            } }
        }

    internal fun avatarBounds(page: AccessibilityNodeInfo): Rect? {
        if (!captureListAvatar) return null
        return PageTree.read(page)?.use { tree ->
            locateSelected(page)?.use selection@{ selection ->
                val avatar = selection.avatar ?: return@selection null
                if (!selectedEntry(selection.row, tree) { true }) return@selection null
                avatar.bounds.takeIf { selectedEntry(avatar, tree) { e ->
                    e.parents.any { it == selection.row } && selection.row.bounds.contains(avatar.bounds)
                } }
            }
        }
    }
}

internal fun normalizedName(text: String) = Normalizer.normalize(text.trim(), Normalizer.Form.NFC).replace(Regex("\\s+"), " ")

private fun peerAvatar(page: AccessibilityNodeInfo): Rect? =
    MessageParser.parse(page).rows.lastOrNull {
        it.direction == MessageDirection.INCOMING &&
            it.directionEvidence == DirectionEvidence.SAME_ROOT_AVATAR &&
            it.avatarBounds != null
    }?.avatarBounds

internal fun chatBackControl(tree: PageTree): Rect? {
    val w = tree.window
    val matches = ArrayList<Entry>()
    for (id in listOf("toolbar_id", "appbar_id")) {
        for (container in tree.find(id) ?: return null) {
            for (entry in tree.descendants(container) ?: return null) {
                if (tree.usable(entry) && entry.kind == "ImageButton" && entry.below(container) &&
                    entry.node.bounds.right <= w.left + w.width() / 3 &&
                    entry.node.bounds.bottom <= w.top + w.height() / 5 &&
                    matches.none { it.node == entry.node }) matches.add(entry)
            }
        }
    }
    return matches.singleOrNull()?.node?.bounds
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
    createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,


    currentChange: () -> Long,
    awaitChange: (Long, Long?) -> Boolean
): ConversationTransaction = ConversationTransactionImpl(service, gestureTool, selected, createDetail, currentChange, awaitChange)

internal class ConversationTransactionImpl(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val selected: ConversationEntry,
    private val createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,


    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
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

    private var contactId: String? = selected.matchedContactId

    private fun sameChat(page: AccessibilityNodeInfo): Boolean =
        chatTitle(page) == normalizedName(selected.peerName)

    private fun failure(reason: String, outcome: ConversationOutcome = ConversationOutcome.RETRYABLE): ConversationResult {
        report(reason, "FAULT")
        val page = readRoot()
        val returned = when {
            page == null -> false
            selected.sourceMatches(page) -> true
            else -> false
        }
        return ConversationResult(outcome, reason, returnedToParent = returned, finished = true)
    }

    private fun captureIdentity(
        source: (AccessibilityNodeInfo) -> Boolean,
        avatar: (AccessibilityNodeInfo) -> Rect?
    ): ConversationResult? {
        if (contactId != null) return null
        var bindingFailed = false
        val profile = ProfileTransaction(
            service, gestureTool, source, avatar, selected.expectedContactId,
            createDetail,

            currentChange = currentChange, awaitChange = awaitChange,
            onCapturedIdentity = { captured ->
                contactId = captured
                try { selected.onCapturedIdentity(captured); RuntimeLog.normal("会话", "身份绑定", "contactId=$captured") }
                catch (_: RuntimeException) { bindingFailed = true; RuntimeLog.fault("会话", "身份绑定", "IDENTITY_BINDING_UNCONFIRMED", service) }
            }
        )
        val entered = profile.enterProfile()
        val identity = if (entered) profile.captureIdentity { page ->
            selectedMainTab(page)?.let { !selected.captureListAvatar || it != "maintab_layout_chat" } == true ||
                chatTitle(page)?.let { selected.captureListAvatar || it != normalizedName(selected.peerName) } == true
        } else null
        if (identity?.outcome == ProfileVisitTransaction.Outcome.CANCELLED)
            return cancel(if (interrupted()) "INTERRUPTED" else "PROFILE_CANCELLED")
        val profileDeparted: (AccessibilityNodeInfo) -> Boolean = { page ->
            selectedMainTab(page) != null || source(page) || chatTitle(page) != null
        }
        val dynamics = if (identity?.contactId != null)
            profile.browsePersonalDynamics(selected.dynamicCountThreshold, profileDeparted) else null
        if (dynamics?.returnedToParent == false && dynamics.reason == "DYNAMIC_SCOPE_LEFT")
            return cancel("DYNAMIC_SCOPE_LEFT")
        if (dynamics?.status == ProfileVisitTransaction.Status.CANCELLED)
            return cancel(dynamics.reason ?: "PROFILE_CANCELLED")
        val returnBoundary = currentChange()
        val returnResult = if (entered && dynamics?.returnedToParent != false) profile.returnFromProfile(profileDeparted) else null
        if (returnResult?.status == ProfileVisitTransaction.Status.CANCELLED)
            return cancel(returnResult.reason ?: "PROFILE_CANCELLED")
        val returned = returnResult?.status == ProfileVisitTransaction.Status.COMPLETED
        if (interrupted()) return cancel("INTERRUPTED")
        if (!returned) {
            report("PROFILE_RETURN_UNCONFIRMED", "NORMAL")
            return ConversationResult(ConversationOutcome.RETRYABLE, "PROFILE_RETURN_UNCONFIRMED", finished = true)
        }
        awaitPage(returnBoundary, source)?.let { return cancel(it) }
        if (bindingFailed) {
            return ConversationResult(ConversationOutcome.RETRYABLE, "IDENTITY_BINDING_UNCONFIRMED", finished = true)
        }
        if (contactId == null) {
            report("PROFILE_ID_UNCONFIRMED", "NORMAL")
            return ConversationResult(ConversationOutcome.IDENTITY_UNAVAILABLE, "PROFILE_ID_UNCONFIRMED", finished = true)
        }
        return null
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
            if (selected.captureListAvatar) {
                captureIdentity(selected.sourceMatches, selected::avatarBounds)?.let {
                    if (it.outcome == ConversationOutcome.CANCELLED) return null to it
                    return null to ConversationResult(it.outcome, it.reason,
                        returnedToParent = readRoot(selected.sourceMatches) != null,
                        finished = it.finished, returnReason = it.returnReason)
                }
            }
            val page = readRoot(selected.sourceMatches) ?: return null to failure("SOURCE_NOT_CONFIRMED")
            val region = PageTree.read(page)?.use { selected.entryBounds(page, it) }
                ?: return null to failure("SELECTED_ROW_NOT_ACTIONABLE")
            RuntimeLog.normal("会话", "入口目标", "会话入口已识别")
            val boundary = currentChange()
            val status = gestureTool.tap(service, page, region)
            if (status != GestureStatus.COMPLETED) {
                report("ENTRY_NO_PROGRESS", "NORMAL")
                return null to ConversationResult(ConversationOutcome.RETRYABLE, "ENTRY_NO_PROGRESS",
                    returnedToParent = readRoot(selected.sourceMatches) != null, finished = true)
            }
            awaitPage(boundary, ::sameChat)?.let { return null to cancel(it) }
            if (!selected.captureListAvatar) {
                captureIdentity(::sameChat, ::peerAvatar)?.let {
                    if (it.outcome == ConversationOutcome.CANCELLED) return null to it
                    return null to ConversationResult(it.outcome, it.reason,
                        returnedToParent = readRoot(selected.sourceMatches) != null,
                        finished = it.finished, returnReason = it.returnReason)
                }
            }
            if (interrupted()) return null to cancel("INTERRUPTED")
            val contact = contactId ?: return null to failure("CONVERSATION_TARGET_UNCONFIRMED")
            val conversationScope = ConversationScope(MOMO, contact)
            val target = object : MessageTarget {
                override val scope = conversationScope
                override fun matches(page: AccessibilityNodeInfo) = sameChat(page)
                override fun departureConfirmed(page: AccessibilityNodeInfo) =
                    chatTitle(page)?.let { it != normalizedName(selected.peerName) } == true
                override fun latestPosition(page: AccessibilityNodeInfo) =
                    if (sameChat(page)) chatAtLatest(page) else null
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

    private fun awaitPage(after: Long, accept: (AccessibilityNodeInfo) -> Boolean): String? {
        var boundary = after
        while (!interrupted()) {
            val observed = currentChange()
            val page = service.rootInActiveWindow.owned()
            if (page != null) {
                val packageName = page.packageName?.toString()
                val otherApplication = packageName != null && packageName != MOMO
                val usable = packageName == MOMO
                if (usable && accept(page)) return null
                val departed = otherApplication || (usable && (
                    selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true ||
                        chatTitle(page)?.let { it != normalizedName(selected.peerName) } == true))
                roots.remove(page)
                page.recycle()
                if (departed) return "PAGE_DEPARTED"
            }
            if (observed != boundary) {
                boundary = observed
                continue
            }
            if (!awaitChange(boundary, null)) break
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        return "WAIT_ENDED"
    }

    private fun returnToParent(): Boolean? {
        var accepted: AccessibilityNodeInfo? = null
        var atSource = false
        val reason = awaitPage(currentChange()) { page ->
            atSource = selected.sourceMatches(page)
            (atSource || sameChat(page)).also { if (it) accepted = page }
        }
        if (reason != null) {
            cancel(reason)
            return false
        }
        val page = checkNotNull(accepted)
        if (atSource) return true
        val control = PageTree.read(page)?.use(::chatBackControl) ?: run {
            report("RETURN_CONTROL_UNAVAILABLE", "FAULT")
            return false
        }
        RuntimeLog.normal("会话", "返回目标", "返回控件已识别")
        val boundary = currentChange()
        val status = gestureTool.tap(service, page, control)
        if (status == GestureStatus.COMPLETED) {
            awaitPage(boundary, selected.sourceMatches)?.let { reason ->
                cancel(reason)
                return false
            }
            report("CONVERSATION_RETURN_ACTION_COMPLETED", "NORMAL")
            return true
        }
        report("RETURN_NO_PROGRESS", "NORMAL")
        return false
    }

}
