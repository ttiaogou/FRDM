package com.freedom.business.privatemessages

import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.conversation.api.ConversationVisits
import com.freedom.conversation.api.ConversationScope
import com.freedom.conversation.api.ConversationDataException
import com.freedom.conversation.api.PrivateReplyFollowUps
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.conversation.api.Unread
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationResult
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.message.MessageTarget
import com.freedom.transactions.message.MessageTransaction
import com.freedom.transactions.message.MessageOutcome
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.*
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.nativeActive
import java.util.UUID

/** Selected row and its durable visit intent have one owner: this traversal. */
internal class SessionSelection(
    val hint: RowHint,
    val visit: VisitCheckpoint?,
    val historical: Boolean
) {
    val taskId = visit?.taskId ?: UUID.randomUUID().toString()
}

internal enum class FactNature { NORMAL, FAULT }

/** One private inbox worker step, driven by this business's real facts and user lifetime. */
class PrivateMessagesBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val data: ConversationVisits,
    private val createConversation: (ConversationEntry) -> ConversationTransaction,
    private val createMessage: (MessageTarget) -> MessageTransaction,
    private val followUps: PrivateReplyFollowUps,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) {
    private val configuration = PrivateReplyConfiguration(service)

    private fun reconcileFollowUps(scope: ConversationScope, settings: PrivateReplyConfiguration.Settings): PrivateReplyFollowUps.Progress {
        val saved = followUps.privateReplyProgress(scope)
        val withdrawImage = settings.image == 0 &&
            saved.image == PrivateReplyFollowUps.Status.PENDING && saved.imageAttempt == null
        val withdrawInterception = settings.interception == 0 &&
            saved.interception == PrivateReplyFollowUps.Status.PENDING
        val progress = if (withdrawImage || withdrawInterception)
            followUps.withdrawPrivateFollowUps(scope, withdrawImage, withdrawInterception)
        else saved
        val imageDue = settings.image > 0 && progress.count >= settings.image &&
            progress.image == PrivateReplyFollowUps.Status.NOT_DUE &&
            progress.interception != PrivateReplyFollowUps.Status.COMPLETED
        val interceptionDue = settings.interception > 0 &&
            progress.count >= settings.interception &&
            progress.interception == PrivateReplyFollowUps.Status.NOT_DUE &&
            progress.image != PrivateReplyFollowUps.Status.PENDING
        return if (imageDue || interceptionDue)
            followUps.armPrivateFollowUps(scope, imageDue, interceptionDue)
        else progress
    }
    private val id = "private-messages"


    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean =
        selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true


    @Suppress("DEPRECATION")
    fun execute() {
        val root = service.rootInActiveWindow ?: return
        val admitted = try {
            root.packageName?.toString() == "com.immomo.momo" &&
                nativeActive(root) && admissionRejection(root) == null
        } finally { root.recycle() }
        if (!admitted) return

        report("ROUND_STARTED")
        var complete = false
        try {
            while (withInbox { inbox ->
                if (inbox.readBoundary || inbox.bottom) false
                else if (submitScroll(inbox, VerticalSwipeDirection.UP)) true
                else null
            } ?: return) { }
            while (withInbox { inbox ->
                val row = inbox.rows.asReversed().firstOrNull {
                    it.full && it.target != null && it.badge.status == Unread.UNREAD &&
                        it.hint !in inbox.duplicates
                }
                if (row != null) {
                    val matches = visits().filter { it.rowKey == row.hint.rowKey && it.nameKey == row.hint.nameKey }
                    if (matches.size > 1) {
                        report("VISIT_HINT_AMBIGUOUS", FactNature.FAULT)
                        null
                    } else if (processVisit(inbox, SessionSelection(row.hint, matches.singleOrNull(), false))) true
                    else null
                } else if (inbox.top) {
                    if (inbox.rows.any { it.badge.status == Unread.UNREAD }) {
                        report("UNREAD_TARGET_UNAVAILABLE", FactNature.FAULT)
                        null
                    } else false
                } else if (submitScroll(inbox, VerticalSwipeDirection.DOWN)) true
                else null
            } ?: return) { }
            while (withInbox { inbox -> processHistory(inbox) } ?: return) { }
            complete = visits().isEmpty()
        } catch (_: RuntimeException) {
            report("PRIVATE_EXECUTION_UNCONFIRMED", FactNature.FAULT)
        } finally {
            report(if (complete) "ROUND_COMPLETE" else "ROUND_DEFERRED")

        }
    }

    private fun <T> withInbox(action: (Inbox) -> T?): T? {
        val page = service.rootInActiveWindow ?: return null
        return try {
            if (page.packageName?.toString() != "com.immomo.momo" || !nativeActive(page)) null
            else Inbox.read(page)?.let(action)
        } finally { page.recycle() }
    }

    private fun processHistory(inbox: Inbox): Boolean? {
        val history = visits()
        if (history.isEmpty()) return false
        if (inbox.anonymous || !inbox.hasFullRow) {
            report("HISTORY_ROWS_UNAVAILABLE", FactNature.FAULT)
            return null
        }
        for (row in inbox.rows) {
            val sameName = history.filter { it.nameKey == row.hint.nameKey }
            if (sameName.isEmpty()) continue
            val matches = sameName.filter { it.rowKey == row.hint.rowKey || it.contactId != null }
            val visit = matches.singleOrNull()
            if (visit == null || !row.full || row.target == null || row.hint in inbox.duplicates ||
                inbox.rows.count { it.hint.nameKey == visit.nameKey &&
                    (it.hint.rowKey == visit.rowKey || visit.contactId != null) } != 1) {
                report("HISTORY_IDENTITY_UNCONFIRMED", FactNature.FAULT)
                return null
            }
            return if (processVisit(inbox, SessionSelection(row.hint, visit, true))) true else null
        }
        if (!inbox.bottom) return if (submitScroll(inbox, VerticalSwipeDirection.UP)) true else null
        for (visit in history) {
            val cleared = runCatching { data.clearVisit(visit) }.getOrDefault(false)
            if (cleared) RuntimeLog.normal("私聊", "历史任务清理", "cleared=true") else RuntimeLog.fault("私聊", "历史任务清理", "cleared=false", service)
        }
        return false
    }

    private fun report(reason: String, nature: FactNature = FactNature.NORMAL) {
        if (nature == FactNature.FAULT) RuntimeLog.fault("私聊", "业务结果", reason, service)
        else RuntimeLog.normal("私聊", "业务结果", reason)
    }

    fun admissionRejection(page: AccessibilityNodeInfo): String? {
        var reason = "INBOX_ANCHOR_STRUCTURE"
        return if (Inbox.matches(page) { reason = it }) null else reason
    }

    private fun executeFollowUps(
        target: MessageTarget, settings: PrivateReplyConfiguration.Settings?,
        returnToList: (MessageOutcome) -> Pair<MessageOutcome, Boolean>
    ): Pair<MessageOutcome, Boolean>? {
        fun failure(result: PrivateFollowUpResult, image: Boolean): Pair<MessageOutcome, Boolean> {
            val outcome = when (result.status) {
                PrivateFollowUpResult.Status.UNKNOWN -> MessageOutcome.SEND_UNKNOWN
                PrivateFollowUpResult.Status.CANCELLED -> MessageOutcome.CANCELLED
                else -> MessageOutcome.FAILED
            }
            if (image || !result.returnedToParent || outcome == MessageOutcome.CANCELLED || outcome == MessageOutcome.SEND_UNKNOWN) return outcome to false
            return returnToList(outcome)
        }
        val scope = target.scope
        val store = followUps
        repeat(2) {
            val child = run {
                if (settings == null) return null
                val progress = reconcileFollowUps(scope, settings)
                val image = progress.image == PrivateReplyFollowUps.Status.PENDING
                if (image) {
                    if (settings.image == 0 && progress.imageAttempt == null) return null
                    if (progress.imageAttempt == null && settings.resources.size != 1) {
                        report("IMAGE_RESOURCE_COUNT_UNAVAILABLE", FactNature.FAULT)
                        return MessageOutcome.FAILED to false
                    }
                } else if (progress.interception != PrivateReplyFollowUps.Status.PENDING ||
                    settings.interception == 0) return null
                val next = if (image) ImageSendTransaction(service, gesture, progress.imageAttempt,
                    { store.reservePrivateImage(scope, it) }, { store.releasePrivateImage(scope, it) },
                    target::matches, target::departureConfirmed, currentChange, awaitChange)
                else InterceptionTransaction(service, gesture, target::matches, target::departureConfirmed, currentChange, awaitChange)
                next
            }
            val receipt = try { child.executeWorker() } catch (failure: ConversationDataException) {
                val status = if ((child as? ImageSendTransaction)?.checkpoint != null)
                    PrivateFollowUpResult.Status.UNKNOWN else PrivateFollowUpResult.Status.FAILED
                report("FOLLOW_UP_DATA_${failure.code}", FactNature.FAULT)
                return (if (status == PrivateFollowUpResult.Status.UNKNOWN) MessageOutcome.SEND_UNKNOWN else MessageOutcome.FAILED) to false
            }
            val image = child is ImageSendTransaction
            if (receipt.reason == "FOLLOW_UP_SOURCE_UNCONFIRMED") return failure(receipt, image)
            val checkpoint = (child as? ImageSendTransaction)?.checkpoint
            if (receipt.status != PrivateFollowUpResult.Status.COMPLETED || !receipt.returnedToParent) {
                if (image && (settings == null || settings.interception > 0) &&
                    (receipt.status == PrivateFollowUpResult.Status.UNKNOWN || checkpoint != null)) {
                    try {
                        store.withdrawPrivateFollowUps(scope, image = false, interception = true)
                    } catch (_: ConversationDataException) {
                        report("IMAGE_INTERCEPTION_CANCEL_UNCONFIRMED", FactNature.FAULT)
                    }
                }
                return failure(receipt, image)
            }
            val recorded = try {
                store.completePrivateFollowUp(scope, image, checkpoint)
            } catch (_: ConversationDataException) { false }
            if (!recorded) {
                report("FOLLOW_UP_RECORD_UNCONFIRMED", FactNature.FAULT)
                // The child completed; only the durable visit cannot advance.
                return if (image) MessageOutcome.FAILED to false
                else returnToList(MessageOutcome.FAILED)
            }
        }
        return null
    }

    private fun executeVisit(child: ConversationTransaction, initialRequest: MessageRequest, target: MessageTarget?, failure: ConversationResult?): Pair<MessageOutcome, Boolean> {
        if (failure != null) {
            return MessageOutcome.valueOf(failure.outcome.name) to failure.returnedToParent
        }
        target ?: return MessageOutcome.FAILED to false
        fun returnToList(outcome: MessageOutcome): Pair<MessageOutcome, Boolean> {
            return outcome to (child.returnToList() == true)
        }
        val settings = configuration.read()
        executeFollowUps(target, settings, ::returnToList)?.let { return it }
        val progress = followUps.privateReplyProgress(target.scope)
        val request = initialRequest
        when (progress.interception) {
            PrivateReplyFollowUps.Status.COMPLETED -> {
                return returnToList(if (request.taskId in progress.unresolvedTextTaskIds)
                    MessageOutcome.SEND_UNKNOWN else MessageOutcome.NO_REPLY)
            }
            PrivateReplyFollowUps.Status.PENDING ->
                if (settings != null && settings.interception > 0) return returnToList(MessageOutcome.RETRYABLE)
            PrivateReplyFollowUps.Status.NOT_DUE -> Unit
        }
        val result = createMessage(target).execute(request)
        if (Thread.currentThread().isInterrupted || result.outcome in setOf(MessageOutcome.CANCELLED, MessageOutcome.FAILED) ||
            result.outcome == MessageOutcome.SEND_UNKNOWN)
            return result.outcome to false
        if (result.outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED)) {
            val latest = configuration.read()
            if (latest == null) report("FOLLOW_UP_CONFIGURATION_UNAVAILABLE", FactNature.FAULT)
            executeFollowUps(target, latest, ::returnToList)?.let { return it }
            if (latest != null && latest.interception > 0 &&
                followUps.privateReplyProgress(target.scope).interception == PrivateReplyFollowUps.Status.PENDING)
                return returnToList(MessageOutcome.RETRYABLE)
        }
        return returnToList(result.outcome)
    }

    private fun list(page: AccessibilityNodeInfo) = Inbox.read(page)

    private fun visits() = data.pendingVisits(id, "com.immomo.momo")

    private fun submitScroll(inbox: Inbox, direction: VerticalSwipeDirection): Boolean {
        val coordinates = gesture.coordinates() ?: run { RuntimeLog.fault("私聊", "列表滑动目标", "坐标不可用", service); return false }
        val b = inbox.scrollRegion ?: run { RuntimeLog.fault("私聊", "列表滑动目标", "范围不可用", service); return false }
        RuntimeLog.normal("私聊", "列表滑动目标", "direction=$direction")
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(ScreenRect(b.left, b.top, b.right, b.bottom), direction, 520L),
            GestureExecutionContext(coordinates), "private-list-scroll")
        val status = gesture.submitDirect(service, inbox.page, request)
        if (status != GestureStatus.COMPLETED) {
            report("SCROLL_ACTION_${status.name}", FactNature.FAULT)
            return false
        }
        report("SCROLL_ACTION_COMPLETED")
        return true
    }

    /** Do not retain old nodes/coordinates. Reuse the already parsed current snapshot. */
    private fun locateSelectedRow(current: SessionSelection, inbox: Inbox): InboxRow? {
        // The selected immutable row identity is bound to this direct child invocation.
        // Do not read the mutable traversal from the gesture dispatch thread.
        return inbox.rows.singleOrNull { it.hint == current.hint }
            ?.takeIf {
                it.full && it.target != null &&
                    (current.historical || it.badge.status == Unread.UNREAD)
            }
    }

    private fun processVisit(inbox: Inbox, selected: SessionSelection): Boolean {
        RuntimeLog.normal("私聊", "会话目标", "historical=${selected.historical}; rowKey=${selected.hint.rowKey}")
        return try {
            val visit = try {
                selected.visit ?: data.rememberVisit(
                    VisitCheckpoint(id, "com.immomo.momo", selected.taskId, selected.hint.nameKey, selected.hint.rowKey)
                )
            } catch (failure: RuntimeException) {
                RuntimeLog.fault("私聊", "访问记录", failure.javaClass.simpleName, service)
                return false
            }
            val changedHistoricalRow = selected.historical && visit.rowKey != selected.hint.rowKey
            val request = MessageRequest(
                visit.replyTaskId ?: visit.taskId,
                true
            )
            val child = try {
                // A changed historical row must recapture the expected ID; a local name hit
                // must not replace an already bound visit or choose between visible same-name rows.
                val matched = if (changedHistoricalRow || !inbox.uniqueNickname(selected.hint.name)) null
                else data.lookupContactId(visit.platform, selected.hint.name)
                    ?.takeIf { visit.contactId == null || visit.contactId == it }
                if (matched != null) data.bindVisit(visit, matched)
                val entry = ConversationEntry(
                    selected.hint.name, visit.contactId,
                    { Inbox.matches(it) },
                    { freshPage -> Inbox.selection(freshPage) { candidate ->
                        if (matched == null || candidate.uniqueNickname(selected.hint.name))
                            locateSelectedRow(selected, candidate) else null
                    } },
                    true,
                    { contact ->
                        data.bindVisit(visit, contact)
                        data.rememberIdentity(visit.platform, selected.hint.name, contact)
                    },
                    matchedContactId = matched
                )
                createConversation(entry)
            } catch (failure: RuntimeException) {
                RuntimeLog.fault("私聊", "会话事务准备", failure.javaClass.simpleName, service)
                return false
            }
            val (target, failure) = child.enter()
            if (failure?.reason == "DYNAMIC_SCOPE_LEFT") return false
            val (outcome, returned) = executeVisit(child, request, target, failure)
            val completedVisit = outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED, MessageOutcome.NO_REPLY)
            val cleared = if (completedVisit || (selected.historical &&
                outcome != MessageOutcome.CANCELLED && outcome != MessageOutcome.SEND_UNKNOWN)) {
                runCatching {
                    val actual = visits().filter { it.taskId == visit.taskId }
                    actual.isEmpty() || (actual.size == 1 && data.clearVisit(actual.single(), completed = completedVisit))
                }.getOrDefault(false).also {
                    if (!it) report("VISIT_CLEAR_UNCONFIRMED", FactNature.FAULT)
                }
            } else false
            if (!returned && outcome == MessageOutcome.CANCELLED)
                RuntimeLog.normal("私聊", "访问结束", "outcome=$outcome; childReturnResult=false")
            else if (!returned && outcome != MessageOutcome.SEND_UNKNOWN) report("VISIT_RETURN_UNCONFIRMED", FactNature.FAULT)
            else if (!returned) RuntimeLog.normal("私聊", "访问结束", "outcome=$outcome; childReturnResult=false")
            else RuntimeLog.normal("私聊", "访问结束", "outcome=$outcome; childReturnResult=true")
            if (selected.historical && cleared) RuntimeLog.normal("私聊", "历史任务清理", "cleared=true")
            return returned
        } catch (_: RuntimeException) {
            report("PRIVATE_EXECUTION_UNCONFIRMED", FactNature.FAULT)
            return false
        }
    }

}
