package com.freedom.business.receivedgreetings

import com.freedom.runtimelog.RuntimeLog


import com.freedom.conversation.api.ConversationVisits
import com.freedom.conversation.api.Unread
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.*
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.message.MessageTarget
import com.freedom.transactions.message.MessageTransaction
import com.freedom.transactions.message.MessageOutcome
import com.freedom.transactions.page.messageInboxWorkspace
import java.util.UUID

/** Local traversal facts for one business execution. */
internal class GreetingRound(val settings: GreetingSettings) {
    private val repliedUsers = mutableSetOf<String>()
    private val attempted = HashSet<String>()
    private val attemptedVisits = HashSet<String>()
    var deferred = false
        private set

    val count get() = repliedUsers.size
    val reachedLimit get() = settings.roundLimit > 0 && count >= settings.roundLimit
    val capacityReached get() = attempted.size >= 4096
    fun defer() { deferred = true }
    fun replied(contact: String) { repliedUsers.add(contact) }

    fun attempted(row: GreetingRow, visit: VisitCheckpoint) {
        attempted += row.rowKey
        attemptedVisits += visit.taskId
    }

    /** A verified previously bound ID must still be re-proven by the public profile child.
     * A changed preview cannot create a new reply from the old unread range. */
    internal data class Selection(val row: GreetingRow, val visit: VisitCheckpoint?)

    fun select(list: GreetingList, pending: List<VisitCheckpoint>): Selection? {
        if (reachedLimit || capacityReached) return null
        val multiplicity = list.rows.groupingBy { it.nameKey }.eachCount()
        for (row in list.rows) {
            if (row.rowKey in attempted || row.target == null || row.targetRegion == null ||
                row.name.isBlank() || row.name.length > 256 || row.badge.status == Unread.UNKNOWN) continue
            val exact = pending.filter { it.nameKey == row.nameKey && it.rowKey == row.rowKey }
            val related = pending.filter { it.nameKey == row.nameKey }
            if (multiplicity[row.nameKey] != 1 || exact.size > 1) {
                if (exact.isNotEmpty() || row.rejection(settings) == null) defer()
                continue
            }
            if (exact.size == 1) {
                val visit = exact.single()
                if (visit.taskId !in attemptedVisits) return Selection(row, visit)
                continue
            }
            if (related.isNotEmpty()) {
                // A unique same-name row is only a candidate for profile verification, never identity.
                if (related.size == 1 && related.single().contactId != null &&
                    related.single().taskId !in attemptedVisits)
                    return Selection(row, related.single())
                defer()
                continue
            }
            if (row.rejection(settings) == null) return Selection(row, null)
        }
        return null
    }

}

/** Owns traversal, local round progress and the direct conversation result.
 * Encrypted storage remains passive; the shared message transaction owns reply recovery. */
class ReceivedGreetingsBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val visits: ConversationVisits,
    private val configuration: () -> GreetingSettings?,
    private val createProfile: (String?) -> ProfileVisitTransaction,
    private val createConversation: (ConversationEntry) -> ConversationTransaction,
    private val createMessage: (MessageTarget) -> MessageTransaction,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean,
) {
    private val id = "received-greetings"

    private fun report(reason: String, nature: String = "NORMAL") {
        if (nature == "FAULT") RuntimeLog.fault("招呼", "业务结果", reason)
        else RuntimeLog.normal("招呼", "业务结果", reason)
    }

    /** The greeting business owns inbox evidence and decides when its round has returned. */
    @Suppress("DEPRECATION")
    private fun returnToInbox(): AccessibilityNodeInfo? {
        var departed = false
        fun readSide(): Pair<AccessibilityNodeInfo, android.graphics.Rect?>? {
            val page = service.rootInActiveWindow ?: return null
            var delivered = false
            try {
                if (page.packageName?.toString()?.let { it != "com.immomo.momo" } == true) {
                    departed = true
                    return null
                }
                var excluded = false
                val back = GreetingList.backControl(page) { excluded = true }
                var rejection: String? = null
                val inbox = if (back != null || excluded)
                    messageInboxWorkspace(page, requireRows = false, rejected = { rejection = it }) { _, _ -> true } == true
                else false
                if (back != null) {
                    if (rejection != "INBOX_LIST_EXCLUDED" && rejection != "INBOX_OTHER_TAB_CONFIRMED") return null
                    delivered = true
                    return page to back
                }
                if (excluded && inbox) {
                    delivered = true
                    return page to null
                }
                if (selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true)
                    departed = true
                return null
            } catch (_: RuntimeException) {
                return null
            } finally {
                if (!delivered) page.recycle()
            }
        }
        val initial = readSide() ?: return null
        val target = initial.second ?: return initial.first
        val source = initial.first
        val boundary = currentChange()
        val status = try {
            gesture.tap(service, source, target)
        } finally {
            source.recycle()
        }
        if (status != GestureStatus.COMPLETED) {
            report("ROUND_DEFERRED")
            return null
        }
        var after = boundary
        while (!Thread.currentThread().isInterrupted) {
            val observed = currentChange()
            val side = readSide()
            if (departed) return null
            if (side != null) {
                if (side.second == null) return side.first
                side.first.recycle()
            }
            if (observed != after) {
                after = observed
                continue
            }
            if (!awaitChange(after, null)) break
        }
        report("ROUND_DEFERRED")
        return null
    }

    private fun finish(work: GreetingRound) {
        val arrived = returnToInbox() ?: return
        try {
            report(if (work.reachedLimit || !work.deferred) "ROUND_COMPLETE; repliedUsers=${work.count}"
                else "ROUND_DEFERRED; repliedUsers=${work.count}")
        } finally { arrived.recycle() }
    }

    private fun submitScroll(page: AccessibilityNodeInfo, list: GreetingList): Boolean {
        fun scrollTarget(candidate: GreetingList) =
            candidate.scrollRegion?.takeIf { candidate.forward == true && !candidate.loading }
        val region = scrollTarget(list) ?: return false
        val coordinates = gesture.coordinates() ?: return false
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L), GestureExecutionContext(coordinates), "greetings-list-scroll")
        return gesture.submitDirect(service, page, request) == GestureStatus.COMPLETED
    }

    @Suppress("DEPRECATION")
    fun execute() {
        val settings = configuration() ?: return
        val work = GreetingRound(settings)
        var admitted = false
        while (!Thread.currentThread().isInterrupted) {
            val root = service.rootInActiveWindow ?: return
            try {
                if (root.packageName?.toString() != "com.immomo.momo") return
                val list = GreetingList.read(root) ?: return
                if (!admitted) {
                    admitted = true
                    report("ROUND_STARTED")
                }
                if (work.reachedLimit) {
                    finish(work)
                    return
                }
                if (!drive(root, list, work)) return
            } finally { root.recycle() }
        }
    }

    private fun drive(page: AccessibilityNodeInfo, list: GreetingList, work: GreetingRound): Boolean {
        if (list.loading) return false
        if (work.capacityReached) {
            work.defer()
            report("GREETINGS_ROUND_CAPACITY")
            return false
        }
        val pending = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull()
            ?: run { RuntimeLog.fault("招呼", "访问记录读取", "待处理访问读取失败"); return false }
        val selected = work.select(list, pending)
        if (selected == null) {
            if (list.forward == false) {
                if (list.unresolvedRows || pending.isNotEmpty()) work.defer()
                finish(work)
                return false
            }
            return submitScroll(page, list)
        }
        val row = selected.row
        val existing = selected.visit
        RuntimeLog.normal("招呼", "目标已选中", "rowKey=${row.rowKey}; historical=${existing != null}")
        val visit = existing ?: runCatching {
            visits.rememberVisit(VisitCheckpoint(id, "com.immomo.momo", UUID.randomUUID().toString(),
                row.nameKey, row.rowKey))
        }.getOrNull() ?: run { RuntimeLog.fault("招呼", "访问记录", "目标访问记录未取得"); return false }
        var contact: String? = null
        val (outcome, returned) = run visitWork@{
            val avatar = row.avatarRegion ?: run {
                report("PROFILE_AVATAR_UNAVAILABLE", "FAULT")
                return@visitWork MessageOutcome.RETRYABLE to false
            }
            val entryStatus = gesture.tap(service, page, avatar)
            if (entryStatus != GestureStatus.COMPLETED)
                RuntimeLog.normal("招呼", "资料入口动作结果", entryStatus.name)
            if (Thread.currentThread().isInterrupted)
                return@visitWork MessageOutcome.CANCELLED to false
            val profile = createProfile(visit.contactId)
            val profileOutcome = try {
                run profileWork@{
                    val identity = profile.captureIdentity()
                    if (identity.outcome == ProfileVisitTransaction.Outcome.CANCELLED)
                        return@profileWork MessageOutcome.CANCELLED
                    val captured = identity.contactId ?: return@profileWork MessageOutcome.IDENTITY_UNAVAILABLE
                    try {
                        visits.bindVisit(visit, captured)
                    } catch (_: RuntimeException) {
                        report("IDENTITY_BINDING_UNCONFIRMED", "FAULT")
                        return@profileWork MessageOutcome.RETRYABLE
                    }
                    contact = captured
                    if (configuration()?.readPersonalDynamics == true) {
                        val dynamics = profile.browsePersonalDynamics()
                        if (dynamics.status == ProfileVisitTransaction.Status.CANCELLED)
                            return@profileWork MessageOutcome.CANCELLED
                        if (dynamics.status != ProfileVisitTransaction.Status.COMPLETED)
                            return@profileWork MessageOutcome.RETRYABLE
                    }
                    null
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                MessageOutcome.CANCELLED
            }
            if (Thread.currentThread().isInterrupted)
                return@visitWork (profileOutcome ?: MessageOutcome.CANCELLED) to false
            val before = service.rootInActiveWindow ?: run {
                report("SOURCE_NOT_CONFIRMED", "FAULT")
                return@visitWork (profileOutcome ?: MessageOutcome.RETRYABLE) to false
            }
            val source = try {
                if (before.packageName?.toString() == "com.immomo.momo") GreetingList.read(before) else null
            } catch (failure: Throwable) {
                before.recycle()
                throw failure
            }
            val fresh = if (source != null) before else {
                if (profileOutcome == MessageOutcome.CANCELLED) {
                    before.recycle()
                    return@visitWork MessageOutcome.CANCELLED to false
                }
                val action = try { profile.returnFromProfile(before) } finally { before.recycle() }
                if (Thread.currentThread().isInterrupted || action == ProfileVisitTransaction.Status.CANCELLED)
                    return@visitWork (profileOutcome ?: MessageOutcome.CANCELLED) to false
                service.rootInActiveWindow ?: run {
                    report("SOURCE_NOT_CONFIRMED", "FAULT")
                    return@visitWork (profileOutcome ?: MessageOutcome.RETRYABLE) to false
                }
            }
            if (fresh.packageName?.toString() != "com.immomo.momo" || Thread.currentThread().isInterrupted) {
                fresh.recycle()
                return@visitWork (profileOutcome ?: MessageOutcome.CANCELLED) to false
            }
            try {
                val current = source ?: GreetingList.read(fresh) ?: run {
                    report("SOURCE_NOT_CONFIRMED", "FAULT")
                    return@visitWork (profileOutcome ?: MessageOutcome.RETRYABLE) to false
                }
                if (profileOutcome != null) return@visitWork profileOutcome to true
                val selectedRow = current.rows.singleOrNull { it.name == row.name }
                if (selectedRow == null) {
                    if (Thread.currentThread().isInterrupted)
                        return@visitWork MessageOutcome.CANCELLED to false
                    RuntimeLog.normal("招呼", "会话目标", "SELECTED_ROW_NO_LONGER_AVAILABLE")
                    if (existing != null) return@visitWork MessageOutcome.RETRYABLE to true
                    work.defer()
                    work.attempted(row, visit)
                    if (current.forward == false) {
                        finish(work)
                        return false
                    }
                    return submitScroll(fresh, current)
                }
                val region = selectedRow.targetRegion
                if (region == null) {
                    report("SELECTED_ROW_NOT_ACTIONABLE", "FAULT")
                    return@visitWork MessageOutcome.RETRYABLE to false
                }
                if (gesture.tap(service, fresh, region) != GestureStatus.COMPLETED)
                    return@visitWork (if (Thread.currentThread().isInterrupted) MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
            } finally { fresh.recycle() }
            val captured = checkNotNull(contact)
            val child = createConversation(ConversationEntry(row.name, captured))
            val admittedPage = service.rootInActiveWindow ?: run {
                RuntimeLog.fault("招呼", "会话目标", "CONVERSATION_ROOT_UNAVAILABLE")
                return@visitWork MessageOutcome.RETRYABLE to false
            }
            val result = try {
                val (target, failure) = child.enter(admittedPage)
                if (target == null) return@visitWork (failure ?: MessageOutcome.FAILED) to false
                val message = createMessage(target)
                var request = MessageRequest(visit.taskId, false)
                var receipt = message.execute(request, admittedPage)
                var sent = false
                while (receipt.outcome in setOf(MessageOutcome.SENT, MessageOutcome.NO_REPLY)) {
                    if (receipt.outcome == MessageOutcome.SENT) {
                        sent = true
                        work.replied(captured)
                    }
                    if (!sent) break
                    receipt = message.collectBeforeReturn(receipt)
                    if (receipt.outcome in setOf(MessageOutcome.CANCELLED, MessageOutcome.FAILED) ||
                        receipt.appended.none {
                            it.direction == com.freedom.conversation.api.Direction.INCOMING && !it.nonReplyMedia
                        }) break
                    if (Thread.currentThread().isInterrupted) return@visitWork MessageOutcome.CANCELLED to false
                    request = MessageRequest(UUID.randomUUID().toString(), false, visit.taskId, receipt)
                    receipt = message.execute(request)
                }
                if (sent && receipt.outcome == MessageOutcome.NO_REPLY) MessageOutcome.SENT else receipt.outcome
            } finally { admittedPage.recycle() }
            val returned = result !in setOf(MessageOutcome.CANCELLED, MessageOutcome.FAILED, MessageOutcome.SEND_UNKNOWN) &&
                !Thread.currentThread().isInterrupted && child.returnToList() == true
            result to returned
        }
        val recorded = run {
            val successful = outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED, MessageOutcome.NO_REPLY)
            if (successful) {
                val contact = contact ?: return@run false
                val cleared = runCatching {
                    val actual = visits.pendingVisits(id, "com.immomo.momo").filter { it.taskId == visit.taskId }
                    actual.isEmpty() || (actual.size == 1 && actual.single().contactId == contact &&
                        visits.clearVisit(actual.single()))
                }.getOrDefault(false)
                if (!cleared) return@run false
                RuntimeLog.normal("招呼", "访问结果提交", "outcome=$outcome; repliedUsers=${work.count}")
            } else if (existing != null && outcome != MessageOutcome.CANCELLED &&
                !Thread.currentThread().isInterrupted) {
                val cleared = runCatching {
                    val actual = visits.pendingVisits(id, "com.immomo.momo").filter { it.taskId == visit.taskId }
                    actual.isEmpty() || (actual.size == 1 && visits.clearVisit(actual.single()))
                }.getOrDefault(false)
                if (!cleared) return@run false
            } else {
                work.defer()
            }
            true
        }
        if (!recorded) {
            work.defer()
            report("GREETINGS_VISIT_RECORD_UNCONFIRMED", "FAULT")
            report("ROUND_DEFERRED")
            return false
        }
        if (!returned) {
            RuntimeLog.normal("招呼", "访问结束", "outcome=$outcome; childReturnResult=false")
            report("ROUND_DEFERRED")
            return false
        }
        work.attempted(row, visit)
        return true
    }
}
