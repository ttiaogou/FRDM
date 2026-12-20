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
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.message.MessageTarget
import com.freedom.transactions.message.MessageTransaction
import com.freedom.transactions.message.MessageOutcome
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.*
import java.util.UUID

/** Selected row and its durable visit intent have one owner: this traversal. */
internal class SessionSelection(
    val row: InboxRow,
    val visit: VisitCheckpoint?,
    val historical: Boolean
) {
    val hint get() = row.hint
    val taskId = visit?.taskId ?: UUID.randomUUID().toString()
}

internal enum class FactNature { NORMAL, FAULT }

/** One private inbox worker step, driven by this business's real facts and user lifetime. */
class PrivateMessagesBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val data: ConversationVisits,
    private val createProfile: (String?) -> ProfileVisitTransaction,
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




    @Suppress("DEPRECATION")
    fun execute() {
        var admitted = false
        var complete = false
        try {
            while (withInbox { inbox ->
                if (!admitted) {
                    admitted = true
                    report("ROUND_STARTED")
                }
                if (inbox.readBoundary || inbox.bottom) false
                else if (submitScroll(inbox, VerticalSwipeDirection.UP)) true
                else null
            } ?: return) { }
            while (withInbox { inbox ->
                val row = inbox.rows.asReversed().firstOrNull {
                    it.target != null && it.badge.status == Unread.UNREAD &&
                        it.hint !in inbox.duplicates
                }
                if (row != null) {
                    val matches = visits().filter { it.rowKey == row.hint.rowKey && it.nameKey == row.hint.nameKey }
                    if (matches.size > 1) {
                        report("VISIT_HINT_AMBIGUOUS", FactNature.FAULT)
                        null
                    } else if (processVisit(inbox, SessionSelection(row, matches.singleOrNull(), false))) true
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
            if (admitted) report(if (complete) "ROUND_COMPLETE" else "ROUND_DEFERRED")

        }
    }

    private fun <T> withInbox(action: (Inbox) -> T?): T? {
        val page = service.rootInActiveWindow ?: return null
        return try {
            Inbox.read(page)?.let(action)
        } finally { page.recycle() }
    }

    private fun processHistory(inbox: Inbox): Boolean? {
        val history = visits()
        if (history.isEmpty()) return false
        for (row in inbox.rows) {
            val sameName = history.filter { it.nameKey == row.hint.nameKey }
            if (sameName.isEmpty()) continue
            val matches = sameName.filter { it.rowKey == row.hint.rowKey || it.contactId != null }
            val visit = matches.singleOrNull()
            if (visit == null || row.target == null || row.hint in inbox.duplicates ||
                inbox.rows.count { it.hint.nameKey == visit.nameKey &&
                    (it.hint.rowKey == visit.rowKey || visit.contactId != null) } != 1) {
                report("HISTORY_IDENTITY_UNCONFIRMED", FactNature.FAULT)
                return null
            }
            return if (processVisit(inbox, SessionSelection(row, visit, true))) true else null
        }
        if (!inbox.bottom) return if (submitScroll(inbox, VerticalSwipeDirection.UP)) true else null
        if (inbox.anonymous) {
            report("HISTORY_ROWS_UNAVAILABLE", FactNature.FAULT)
            return null
        }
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

    private fun executeFollowUps(
        target: MessageTarget, settings: PrivateReplyConfiguration.Settings?,
        beforeChild: () -> Unit = {}
    ): Pair<MessageOutcome, Boolean>? {
        fun failure(result: PrivateFollowUpResult): Pair<MessageOutcome, Boolean> {
            val outcome = when (result.status) {
                PrivateFollowUpResult.Status.UNKNOWN -> MessageOutcome.SEND_UNKNOWN
                PrivateFollowUpResult.Status.CANCELLED -> MessageOutcome.CANCELLED
                else -> MessageOutcome.FAILED
            }
            return outcome to false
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
                    target::matches)
                else InterceptionTransaction(service, gesture, target::matches)
                next
            }
            beforeChild()
            val receipt = try { child.executeWorker() } catch (failure: ConversationDataException) {
                report("FOLLOW_UP_DATA_${failure.code}", FactNature.FAULT)
                return (if ((child as? ImageSendTransaction)?.checkpoint != null)
                    MessageOutcome.SEND_UNKNOWN else MessageOutcome.FAILED) to false
            }
            val image = child is ImageSendTransaction
            if (receipt.reason == "FOLLOW_UP_SOURCE_UNCONFIRMED") return failure(receipt)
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
                return failure(receipt)
            }
            val recorded = try {
                store.completePrivateFollowUp(scope, image, checkpoint)
            } catch (_: ConversationDataException) { false }
            if (!recorded) {
                report("FOLLOW_UP_RECORD_UNCONFIRMED", FactNature.FAULT)
                // The child completed; only the durable visit cannot advance.
                return MessageOutcome.FAILED to false
            }
        }
        return null
    }

    private fun executeVisit(child: ConversationTransaction, initialRequest: MessageRequest, target: MessageTarget,
                             admittedPage: AccessibilityNodeInfo): Pair<MessageOutcome, Boolean> {
        var intakePage: AccessibilityNodeInfo? = admittedPage
        try {
            fun returnToList(outcome: MessageOutcome): Pair<MessageOutcome, Boolean> {
                return outcome to (child.returnToList() == true)
            }
            val settings = configuration.read()
            executeFollowUps(target, settings) {
                intakePage?.recycle()
                intakePage = null
            }?.let { return it }
            val progress = followUps.privateReplyProgress(target.scope)
            when (progress.interception) {
                PrivateReplyFollowUps.Status.COMPLETED -> {
                    return returnToList(if (initialRequest.taskId in progress.unresolvedTextTaskIds)
                        MessageOutcome.SEND_UNKNOWN else MessageOutcome.NO_REPLY)
                }
                PrivateReplyFollowUps.Status.PENDING ->
                    if (settings != null && settings.interception > 0) return returnToList(MessageOutcome.RETRYABLE)
                PrivateReplyFollowUps.Status.NOT_DUE -> Unit
            }
            val result = createMessage(target).execute(initialRequest, intakePage)
            intakePage?.recycle()
            intakePage = null
            if (Thread.currentThread().isInterrupted || result in setOf(MessageOutcome.CANCELLED, MessageOutcome.FAILED) ||
                result == MessageOutcome.SEND_UNKNOWN)
                return result to false
            if (result in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED)) {
                val latest = configuration.read()
                if (latest == null) report("FOLLOW_UP_CONFIGURATION_UNAVAILABLE", FactNature.FAULT)
                executeFollowUps(target, latest)?.let { return it }
                if (latest != null && latest.interception > 0 &&
                    followUps.privateReplyProgress(target.scope).interception == PrivateReplyFollowUps.Status.PENDING)
                    return returnToList(MessageOutcome.RETRYABLE)
            }
            return returnToList(result)
        } finally { intakePage?.recycle() }
    }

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
            return false
        }
        report("SCROLL_ACTION_COMPLETED")
        return true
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
            val (outcome, returned) = run visitWork@{
                val matched = if (changedHistoricalRow || !inbox.uniqueNickname(selected.hint.name)) null
                else data.lookupContactId(visit.platform, selected.hint.name)
                    ?.takeIf { visit.contactId == null || visit.contactId == it }
                val contact: String
                if (matched != null) {
                    contact = matched
                    data.bindVisit(visit, contact)
                    val region = selected.row.target ?: return@visitWork MessageOutcome.RETRYABLE to false
                    if (gesture.tap(service, inbox.page, region) != GestureStatus.COMPLETED)
                        return@visitWork (if (Thread.currentThread().isInterrupted) MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
                } else {
                    val avatar = selected.row.avatarRegion ?: run {
                        report("PROFILE_AVATAR_UNAVAILABLE", FactNature.FAULT)
                        return@visitWork MessageOutcome.RETRYABLE to false
                    }
                    if (gesture.tap(service, inbox.page, avatar) != GestureStatus.COMPLETED)
                        return@visitWork (if (Thread.currentThread().isInterrupted) MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
                    val profile = createProfile(visit.contactId)
                    val identity = profile.captureIdentity { selectedMainTab(it) != null || Inbox.matches(it) }
                    if (identity.outcome == ProfileVisitTransaction.Outcome.CANCELLED)
                        return@visitWork MessageOutcome.CANCELLED to false
                    contact = identity.contactId ?: return@visitWork MessageOutcome.IDENTITY_UNAVAILABLE to false
                    try {
                        data.bindVisit(visit, contact)
                        data.rememberIdentity(visit.platform, selected.hint.name, contact)
                    } catch (_: RuntimeException) {
                        report("IDENTITY_BINDING_UNCONFIRMED", FactNature.FAULT)
                        return@visitWork MessageOutcome.RETRYABLE to false
                    }
                    val dynamics = profile.browsePersonalDynamics(10) { selectedMainTab(it) != null || Inbox.matches(it) }
                    if (dynamics.reason == "DYNAMIC_SCOPE_LEFT") return false
                    if (dynamics.status == ProfileVisitTransaction.Status.CANCELLED)
                        return@visitWork MessageOutcome.CANCELLED to false
                    if (dynamics.status != ProfileVisitTransaction.Status.COMPLETED || !dynamics.returnedToParent)
                        return@visitWork MessageOutcome.RETRYABLE to false
                    if (profile.returnFromProfile() != ProfileVisitTransaction.Status.COMPLETED)
                        return@visitWork MessageOutcome.RETRYABLE to false
                    val fresh = service.rootInActiveWindow ?: run {
                        report("SOURCE_NOT_CONFIRMED", FactNature.FAULT)
                        return@visitWork MessageOutcome.RETRYABLE to false
                    }
                    try {
                        val current = Inbox.read(fresh)
                        val region = current?.rows?.singleOrNull { it.hint == selected.hint }?.target
                        if (region == null) {
                            report("SELECTED_ROW_NOT_ACTIONABLE", FactNature.FAULT)
                            return@visitWork MessageOutcome.RETRYABLE to false
                        }
                        if (gesture.tap(service, fresh, region) != GestureStatus.COMPLETED)
                            return@visitWork (if (Thread.currentThread().isInterrupted) MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
                    } finally { fresh.recycle() }
                }
                val child = createConversation(ConversationEntry(selected.hint.name, contact))
                val admittedPage = service.rootInActiveWindow ?: run {
                    report("CONVERSATION_ROOT_UNAVAILABLE", FactNature.FAULT)
                    return@visitWork MessageOutcome.RETRYABLE to false
                }
                val (target, failure) = try { child.enter(admittedPage) }
                catch (e: Throwable) { admittedPage.recycle(); throw e }
                if (target == null) {
                    admittedPage.recycle()
                    return@visitWork (failure ?: MessageOutcome.FAILED) to false
                }
                executeVisit(child, request, target, admittedPage)
            }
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
            RuntimeLog.normal("私聊", "访问结束", "outcome=$outcome; childReturnResult=$returned")
            if (selected.historical && cleared) RuntimeLog.normal("私聊", "历史任务清理", "cleared=true")
            return returned
        } catch (_: RuntimeException) {
            report("PRIVATE_EXECUTION_UNCONFIRMED", FactNature.FAULT)
            return false
        }
    }

}
