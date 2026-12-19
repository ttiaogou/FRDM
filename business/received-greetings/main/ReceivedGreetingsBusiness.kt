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
import com.freedom.transactions.page.nativeActive
import com.freedom.transactions.conversation.ConversationEntry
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
        val multiplicity = list.rows.groupingBy { it.rowKey }.eachCount()
        for (row in list.rows) {
            if (row.rowKey in attempted || row.target == null || row.targetRegion == null ||
                row.name.isBlank() || row.name.length > 256 || row.badge.status == Unread.UNKNOWN) continue
            val exact = pending.filter { it.nameKey == row.nameKey && it.rowKey == row.rowKey }
            val related = pending.filter { it.nameKey == row.nameKey }
            if (multiplicity[row.rowKey] != 1 || exact.size > 1) {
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
                    related.single().taskId !in attemptedVisits &&
                    list.rows.count { it.nameKey == row.nameKey } == 1)
                    return Selection(row, related.single())
                defer()
                continue
            }
            if (row.rejection(settings) == null) return Selection(row, null)
        }
        return null
    }

    fun completedCheckpoint(taskId: String, contact: String, countable: Boolean): VisitRoundCheckpoint {
        val next = if (countable) completed + (taskId to contact) else completed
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
    private val createConversation: (ConversationEntry) -> ConversationTransaction,
    private val createMessage: (MessageTarget) -> MessageTransaction,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean,
) {
    private val id = "received-greetings"
    private var round: GreetingRound? = null

    private fun current(page: AccessibilityNodeInfo) =
        nativeActive(page)

    private fun report(reason: String, nature: String = "NORMAL") {
        if (nature == "FAULT") RuntimeLog.fault("招呼", "业务结果", reason, service)
        else RuntimeLog.normal("招呼", "业务结果", reason)
    }

    private class Binding {
        var contact: String? = null
    }

    fun admissionRejection(page: AccessibilityNodeInfo): String? = when {
        GreetingList.matches(page) -> null
        else -> "GREETINGS_LIST_UNCONFIRMED"
    }

    private fun stopRound(reason: String = "ROUND_ABORTED", nature: String = "NORMAL") {
        if (round != null) report(reason, nature)
        round = null
    }

    private fun begin(first: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(first)) return false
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
        fun readSide(): Pair<AccessibilityNodeInfo, Boolean>? {
            val page = service.rootInActiveWindow ?: return null
            var delivered = false
            try {
                if (page.packageName?.toString()?.let { it != "com.immomo.momo" } == true) {
                    stopRound("ROUND_DEFERRED")
                    return null
                }
                if (!nativeActive(page)) return null
                val source = if (!GreetingList.matches(page)) false else {
                    var rejection: String? = null
                    messageInboxWorkspace(page, requireRows = false, rejected = { rejection = it }) { _, _ -> true }
                    rejection == "INBOX_LIST_EXCLUDED" || rejection == "INBOX_OTHER_TAB_CONFIRMED"
                }
                val destination = messageInboxWorkspace(page, requireRows = false) { _, _ -> true } == true &&
                    GreetingList.excludes(page)
                if (source == destination) {
                    if (!source && departureConfirmed(page)) stopRound("ROUND_DEFERRED")
                    return null
                }
                delivered = true
                return page to destination
            } catch (_: RuntimeException) {
                return null
            } finally {
                if (!delivered) page.recycle()
            }
        }
        val initial = readSide() ?: return null
        if (initial.second) return initial.first
        val source = initial.first
        val boundary = currentChange()
        val status = try {
            val target = GreetingList.backControl(source) ?: return null
            gesture.tap(service, source, target)
        } finally {
            source.recycle()
        }
        if (status != GestureStatus.COMPLETED) {
            report("GREETINGS_RETURN_NO_PROGRESS", "FAULT")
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
                if (side.second) return side.first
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
            if (arrived != null && current(arrived)) {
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
        if (!current(page)) return false
        val coordinates = gesture.coordinates() ?: return false
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L), GestureExecutionContext(coordinates), "greetings-list-scroll")
        return gesture.submitDirect(service, page, request) == GestureStatus.COMPLETED
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (GreetingList.matches(page)) return false
        val inbox = messageInboxWorkspace(page, requireRows = false) { _, _ -> true } == true
        if (inbox) return round?.closing == null
        return selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true
    }


    @Suppress("DEPRECATION")
    fun execute() {
        while (true) {
            var page: AccessibilityNodeInfo? = null
            try {
                val root = service.rootInActiveWindow ?: return
                page = root
                if (root.packageName?.toString()?.let { it != "com.immomo.momo" } == true ||
                    round != null && departureConfirmed(root)) {
                    if (round != null) stopRound("ROUND_DEFERRED")
                    return
                }
                if (!nativeActive(root)) return
                if (round == null && (admissionRejection(root) != null || !begin(root))) return
                val progressed = drive(root)
                if (round == null) return
                if (progressed) continue
                return
            } finally {
                page?.recycle()
            }
        }
    }

    private fun drive(first: AccessibilityNodeInfo? = null): Boolean {
        val work = checkNotNull(round)
        if ((work.closing != null || work.reachedLimit) &&
            first?.let(::departureConfirmed) == true) {
            stopRound("ROUND_DEFERRED")
            return false
        }
        if (work.closing != null || work.reachedLimit) {
            finish(work)
            return false
        }
        val page = first?.takeIf { current(it) } ?: return false
        val list = GreetingList.read(page) ?: run {
            if (departureConfirmed(page)) {
                stopRound("ROUND_DEFERRED")
            }
            return false
        }
        if (list.loading) return false
        if (work.capacityReached) {
            work.defer()
            report("GREETINGS_ROUND_CAPACITY")
            return false
        }
        val pending = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull()
            ?: run { RuntimeLog.fault("招呼", "访问记录读取", "待处理访问读取失败", service); return false }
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
        }.getOrNull() ?: run { RuntimeLog.fault("招呼", "访问记录", "目标访问记录未取得", service); return false }
        val binding = Binding()
        val changed = existing != null && existing.rowKey != row.rowKey
        val settings = work.settings
        fun locate(current: GreetingList): GreetingRow? {
            if (changed && current.rows.count { it.nameKey == row.nameKey } != 1) return null
            return current.rows.singleOrNull { it.rowKey == row.rowKey }
                ?.takeIf { it.target != null && it.targetRegion != null && it.badge.status != Unread.UNKNOWN &&
                    (existing != null || it.badge.status == row.badge.status && it.rejection(settings) == null) }
        }
        val entry = ConversationEntry(row.name, visit.contactId, GreetingList::matches,
            { current -> GreetingList.selection(current, ::locate) },
            false,
            { contact -> visits.bindVisit(visit, contact); binding.contact = contact },
            dynamicCountThreshold = if (visit.contactId == null) 10 else null)
        val request = MessageRequest(visit.replyTaskId ?: visit.taskId,
            false)
        val child = createConversation(entry)
        val (target, failure) = child.enter()
        if (failure?.reason == "DYNAMIC_SCOPE_LEFT") {
            work.defer()
            stopRound("ROUND_DEFERRED")
            return false
        }
        if (failure?.reason == "SOURCE_NOT_CONFIRMED") {
            // The child did not enter; preserve the never-opened intent rule.
            if (existing == null) runCatching { visits.clearVisit(visit) }
            return false
        }
        val outcome: MessageOutcome
        val returned: Boolean
        if (failure != null) {
            outcome = MessageOutcome.valueOf(failure.outcome.name)
            returned = failure.returnedToParent
        } else if (target != null) {
            val result = createMessage(target).execute(request)
            outcome = result.outcome
            returned = result.outcome !in setOf(MessageOutcome.CANCELLED, MessageOutcome.FAILED) &&
                result.outcome != MessageOutcome.SEND_UNKNOWN &&
                !Thread.currentThread().isInterrupted && child.returnToList() == true
        } else {
            outcome = MessageOutcome.FAILED
            returned = false
        }
        val recorded = run {
            val successful = outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED, MessageOutcome.NO_REPLY)
            if (successful) {
                val contact = binding.contact ?: return@run false
                val saved = runCatching {
                    visits.pendingVisits(id, "com.immomo.momo").singleOrNull { it.taskId == visit.taskId }
                }
                if (saved.isFailure) return@run false
                val actual = saved.getOrNull()
                if (outcome == MessageOutcome.NO_REPLY) {
                    // A normal visit without sending owns no reply task or count.
                    // Keep the original completed-send CAS gate unchanged.
                    if (actual != null && (actual.contactId != contact ||
                            !runCatching { visits.clearVisit(actual, completed = true) }.getOrDefault(false))) return@run false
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
                    val countable = outcome == MessageOutcome.SENT || actual.ownsReplyTask
                    val next = work.completedCheckpoint(visit.taskId, contact, countable)
                    if (!runCatching { visits.commitRound(work.checkpoint, next, actual) }.getOrDefault(false))
                        return@run false
                    work.adopt(next)
                    RuntimeLog.normal("招呼", "访问结果提交", "outcome=$outcome; countable=$countable")
                }
            } else {
                work.defer()
            }
            true
        }
        if (!recorded) {
            work.defer()
            report("GREETINGS_VISIT_RECORD_UNCONFIRMED", "FAULT")
        }
        if (!returned) {
            if (outcome == MessageOutcome.CANCELLED || outcome == MessageOutcome.SEND_UNKNOWN)
                RuntimeLog.normal("招呼", "访问结束", "outcome=$outcome; childReturnResult=false")
            else report("GREETINGS_CONVERSATION_RETURN_UNCONFIRMED", "FAULT")
            stopRound("ROUND_DEFERRED")
            return false
        }
        work.attempted(row, visit)
        return true
    }
}
