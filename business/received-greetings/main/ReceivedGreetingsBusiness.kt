package com.freedom.business.receivedgreetings

import com.freedom.runtimelog.RuntimeLog


import com.freedom.conversation.api.VisitRounds
import com.freedom.conversation.api.VisitRoundCheckpoint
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

/** Sole process construction entry. Configuration is read only when a new root starts. */
/** Preserve the durable closing payload values exactly. */
internal enum class GreetingRoundOutcome { COMPLETE, DEFERRED }

/** The encrypted checkpoint is the only durable round authority. The in-memory attempt set
 * is deliberately per admission: failed work becomes eligible again only on a later traversal. */
internal class GreetingRound private constructor(
    checkpoint: VisitRoundCheckpoint,
    settings: GreetingSettings,
    private var completed: Map<String, String>,
    closing: GreetingRoundOutcome?
) {
    var checkpoint = checkpoint
        private set
    var settings = settings
        private set
    var closing = closing
        private set
    private val attempted = HashSet<String>()
    private val attemptedVisits = HashSet<String>()
    var deferred = false
        private set

    val count get() = completed.values.toSet().size
    val reachedLimit get() = settings.roundLimit > 0 && count >= settings.roundLimit
    val capacityReached get() = attempted.size >= 4096 || completed.size >= 4096
    fun defer() { deferred = true }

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

    fun completedCheckpoint(taskId: String, contact: String): VisitRoundCheckpoint {
        val next = completed + (taskId to contact)
        return checkpoint.copy(payload = encode(settings, next, closing))
    }

    fun closingCheckpoint(outcome: GreetingRoundOutcome) =
        checkpoint.copy(payload = encode(settings, completed, outcome))

    fun adopt(next: VisitRoundCheckpoint) { restore(next, this) }

    companion object {
        private fun encode(settings: GreetingSettings, completed: Map<String, String>, closing: GreetingRoundOutcome?): String =
            buildString {
                append(GreetingSetting.entries.joinToString(",") { settings[it].toString() })
                append('\n')
                append(closing?.name ?: "-")
                completed.toSortedMap().forEach { (task, contact) ->
                    append('\n').append(task).append(',').append(contact)
                }
            }

        fun start(owner: String, platform: String, settings: GreetingSettings): GreetingRound =
            restore(VisitRoundCheckpoint(owner, platform, UUID.randomUUID().toString(), encode(settings, emptyMap(), null)))

        fun restore(checkpoint: VisitRoundCheckpoint): GreetingRound = restore(checkpoint, null)

        private fun restore(checkpoint: VisitRoundCheckpoint, current: GreetingRound?): GreetingRound {
            val lines = checkpoint.payload.split('\n')
            require(lines.size in 2..4098)
            val values = lines.first().split(',').map(String::toInt)
            require(values.size == GreetingSetting.entries.size)
            val settings = GreetingSettings(values[0], values[1], values[2], values[3], values[4])
            val closing = lines[1].takeUnless { it == "-" }?.let(GreetingRoundOutcome::valueOf)
            val completed = linkedMapOf<String, String>()
            for (line in lines.drop(2)) {
                val parts = line.split(',')
                require(parts.size == 2 && parts[0].matches(Regex("[A-Za-z0-9_-]{1,256}")) &&
                    parts[1].matches(Regex("[A-Za-z0-9_-]{4,32}")))
                require(completed.put(parts[0], parts[1]) == null)
            }
            return current?.apply {
                this.checkpoint = checkpoint
                this.settings = settings
                this.completed = completed
                this.closing = closing
            } ?: GreetingRound(checkpoint, settings, completed, closing)
        }
    }
}

/** Owns traversal, local round progress and the direct conversation result.
 * Encrypted storage remains passive; the shared message transaction owns reply recovery. */
class ReceivedGreetingsBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val visits: VisitRounds,
    private val configuration: () -> GreetingSettings?,
    private val createProfile: (String?) -> ProfileVisitTransaction,
    private val createConversation: (ConversationEntry) -> ConversationTransaction,
    private val createMessage: (MessageTarget) -> MessageTransaction,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean,
) {
    private val id = "received-greetings"
    private var round: GreetingRound? = null

    private fun report(reason: String, nature: String = "NORMAL") {
        if (nature == "FAULT") RuntimeLog.fault("招呼", "业务结果", reason)
        else RuntimeLog.normal("招呼", "业务结果", reason)
    }

    private fun stopRound(reason: String = "ROUND_ABORTED", nature: String = "NORMAL") {
        if (round != null) report(reason, nature)
        round = null
    }

    private fun begin(): Boolean {
        val work = runCatching {
            val saved = visits.roundCheckpoint(id, "com.immomo.momo")
            if (saved != null) GreetingRound.restore(saved)
            else {
                val settings = configuration() ?: return false
                val initial = GreetingRound.start(id, "com.immomo.momo", settings)
                if (!visits.commitRound(null, initial.checkpoint)) return false
                initial
            }
        }.getOrNull() ?: return false
        round = work
        report("ROUND_STARTED")
        return true
    }

    /** The greeting business owns inbox evidence and decides when its round has returned. */
    @Suppress("DEPRECATION")
    private fun returnToInbox(): AccessibilityNodeInfo? {
        fun readSide(): Pair<AccessibilityNodeInfo, android.graphics.Rect?>? {
            val page = service.rootInActiveWindow ?: return null
            var delivered = false
            try {
                if (page.packageName?.toString()?.let { it != "com.immomo.momo" } == true) {
                    stopRound("ROUND_DEFERRED")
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
                    stopRound("ROUND_DEFERRED")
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
            stopRound("ROUND_DEFERRED")
            return null
        }
        var after = boundary
        while (!Thread.currentThread().isInterrupted) {
            val observed = currentChange()
            val side = readSide()
            if (round == null) {
                side?.first?.recycle()
                return null
            }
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
        stopRound("ROUND_DEFERRED")
        return null
    }

    private fun finish(work: GreetingRound) {
        run {
            if (work.closing == null) {
                val outstanding = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull() ?: return
                val outcome = if (work.deferred || outstanding.isNotEmpty())
                    GreetingRoundOutcome.DEFERRED else GreetingRoundOutcome.COMPLETE
                val checkpoint = work.closingCheckpoint(outcome)
                if (!runCatching { visits.commitRound(work.checkpoint, checkpoint) }.getOrDefault(false)) return
                work.adopt(checkpoint)
            }
        }
        val arrived = returnToInbox()
        try {
            if (arrived != null) {
                val closingRound = checkNotNull(round)
                val outcome = checkNotNull(closingRound.closing)
                if (runCatching { visits.commitRound(closingRound.checkpoint, null) }.getOrDefault(false)) {
                    report("ROUND_" + outcome.name)
                    round = null
                                        }
            }
        } finally { arrived?.recycle() }
        return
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

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    private fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        val inbox = messageInboxWorkspace(page, requireRows = false) { _, _ -> true } == true
        if (inbox) return round?.closing == null
        return selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true
    }


    @Suppress("DEPRECATION")
    fun execute() {
        while (!Thread.currentThread().isInterrupted) {
            var page: AccessibilityNodeInfo? = null
            try {
                val root = service.rootInActiveWindow ?: return
                page = root
                if (root.packageName?.toString()?.let { it != "com.immomo.momo" } == true) {
                    if (round != null) stopRound("ROUND_DEFERRED")
                    return
                }
                val work = round
                val progressed = if (work?.closing != null) {
                    finish(work)
                    false
                } else {
                    val list = GreetingList.read(root) ?: run {
                        if (work != null && departureConfirmed(root)) stopRound("ROUND_DEFERRED")
                        return
                    }
                    if (work == null && !begin()) return
                    if (work?.reachedLimit == true) {
                        finish(work)
                        false
                    } else drive(root, list)
                }
                if (round == null) return
                if (progressed) continue
                return
            } finally {
                page?.recycle()
            }
        }
    }

    private fun drive(page: AccessibilityNodeInfo, list: GreetingList): Boolean {
        val work = checkNotNull(round)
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
            if (gesture.tap(service, page, avatar) != GestureStatus.COMPLETED)
                return@visitWork (if (Thread.currentThread().isInterrupted) MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
            val profile = createProfile(visit.contactId)
            val identity = profile.captureIdentity()
            if (identity.outcome == ProfileVisitTransaction.Outcome.CANCELLED)
                return@visitWork MessageOutcome.CANCELLED to false
            val captured = identity.contactId ?: return@visitWork MessageOutcome.IDENTITY_UNAVAILABLE to false
            try {
                visits.bindVisit(visit, captured)
            } catch (_: RuntimeException) {
                report("IDENTITY_BINDING_UNCONFIRMED", "FAULT")
                return@visitWork MessageOutcome.RETRYABLE to false
            }
            contact = captured
            val dynamics = profile.browsePersonalDynamics(10)
            if (dynamics.status == ProfileVisitTransaction.Status.CANCELLED)
                return@visitWork MessageOutcome.CANCELLED to false
            if (dynamics.status != ProfileVisitTransaction.Status.COMPLETED)
                return@visitWork MessageOutcome.RETRYABLE to false
            if (profile.returnFromProfile() != ProfileVisitTransaction.Status.COMPLETED)
                return@visitWork MessageOutcome.RETRYABLE to false
            val fresh = service.rootInActiveWindow ?: run {
                report("SOURCE_NOT_CONFIRMED", "FAULT")
                return@visitWork MessageOutcome.RETRYABLE to false
            }
            try {
                val current = GreetingList.read(fresh) ?: return@visitWork MessageOutcome.RETRYABLE to false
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
                while (receipt.outcome == MessageOutcome.SENT) {
                    sent = true
                    if (receipt.appended.none {
                            it.direction == com.freedom.conversation.api.Direction.INCOMING && !it.nonReplyMedia
                        }) break
                    if (Thread.currentThread().isInterrupted) return@visitWork MessageOutcome.CANCELLED to false
                    request = MessageRequest(UUID.randomUUID().toString(), false, visit.taskId, receipt.appended)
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
                val saved = runCatching {
                    visits.pendingVisits(id, "com.immomo.momo").singleOrNull { it.taskId == visit.taskId }
                }
                if (saved.isFailure) return@run false
                val actual = saved.getOrNull()
                if (outcome == MessageOutcome.NO_REPLY) {
                    // A normal visit without sending owns no reply task or count.
                    // Keep the original completed-send CAS gate unchanged.
                    if (actual != null && (actual.contactId != contact ||
                            !runCatching { visits.clearVisit(actual) }.getOrDefault(false))) return@run false
                    RuntimeLog.normal("招呼", "访问结果提交", "NO_REPLY; 无回复计数")
                } else if (actual == null) {
                    // A commit may have succeeded on disk even when its acknowledgement was lost.
                    val persisted = runCatching { visits.roundCheckpoint(id, "com.immomo.momo") }.getOrNull()
                        ?: return@run false
                    if (persisted.roundId != work.checkpoint.roundId) return@run false
                    work.adopt(persisted)
                    RuntimeLog.normal("招呼", "访问结果恢复", "outcome=$outcome")
                } else {
                    if (actual.contactId != contact) return@run false
                    val next = work.completedCheckpoint(visit.taskId, contact)
                    if (!runCatching { visits.commitRound(work.checkpoint, next, actual) }.getOrDefault(false))
                        return@run false
                    work.adopt(next)
                    RuntimeLog.normal("招呼", "访问结果提交", "outcome=$outcome")
                }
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
            stopRound("ROUND_DEFERRED")
            return false
        }
        if (!returned) {
            RuntimeLog.normal("招呼", "访问结束", "outcome=$outcome; childReturnResult=false")
            stopRound("ROUND_DEFERRED")
            return false
        }
        work.attempted(row, visit)
        return true
    }
}
