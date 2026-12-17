package com.freedom.business.receivedgreetings

import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.RoundOrigin
import com.freedom.observation.event.ObservationCyclePhase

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
import com.freedom.gesture.api.ActionStep
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.nativeActive
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageMode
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
internal class ReceivedGreetingsBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val visits: VisitRounds,
    private val configuration: () -> GreetingSettings?,
    private val createConversation: (String, ConversationEntry) -> ConversationTransaction,
    private val createMessage: (String, MessageTarget) -> MessageTransaction,
    private val observation: Observation?,
) {
    private val id = "received-greetings"
    @Volatile private var round: GreetingRound? = null
    private val returnStep = ActionStep()

    private fun active(live: () -> Boolean) =
        live() && round != null

    private fun current(live: () -> Boolean, page: AccessibilityNodeInfo) =
        active(live) && nativeActive(page)

    private fun report(reason: String, nature: String = "NORMAL",
                       phase: ObservationCyclePhase = ObservationCyclePhase.STEP) {
        val roundId = round?.checkpoint?.roundId
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromBusiness("received-greetings", roundId,
                reason, phase, nature == "FAULT"), occurredAtNanos = System.nanoTime())
        } }
    }

    @Volatile private var ending = false

    private class Flight(
        val row: GreetingRow,
        val visit: VisitCheckpoint,
        val child: ConversationTransaction,
        val request: MessageRequest,
        val binding: Binding
    ) {
        var receipt: Boolean? = null
        var message: MessageTransaction? = null
        var outcome: MessageOutcome? = null
    }

    private class Binding {
        var contact: String? = null
    }

    private fun advanceVisit(visit: Flight, live: () -> Boolean): Boolean {
        visit.receipt = visitConversation(visit, live) ?: return false
        return true
    }

    private fun visitConversation(visit: Flight, live: () -> Boolean): Boolean? {
        val child = visit.child
        if (!active(live)) return null
        if (visit.outcome != null)
            return child.returnToList { active(live) }
        val message = visit.message ?: run {
            val (target, failure) = child.enter { active(live) }
            if (failure != null) {
                if (!failure.finished) return null
                return failure.returnedToParent
            }
            if (!active(live)) return null
            createMessage(checkNotNull(round).checkpoint.roundId, target ?: return null).also { visit.message = it }
        }
        val result = message.execute({ active(live) }, visit.request)
        if (!result.finished) return null
        visit.outcome = result.outcome
        visit.message = null
        if (!active(live)) return null
        if (!result.returnedToParent) return false
        return child.returnToList { active(live) }
    }

    private var flight: Flight? = null

    private class Scroll(
        val position: List<Pair<String, Rect>>
    ) {
        val action = ActionStep()
        val status: GestureStatus? get() = action.status
    }

    @Volatile private var scroll: Scroll? = null

    fun admissionRejection(page: AccessibilityNodeInfo): String? = when {
        GreetingList.matches(page) -> null
        else -> "GREETINGS_LIST_UNCONFIRMED"
    }

    private fun stopRound(reason: String = "ROUND_ABORTED", nature: String = "NORMAL") {
        if (round != null) report(reason, nature, phase = when (reason) {
            "ROUND_COMPLETE" -> ObservationCyclePhase.COMPLETE
            "ROUND_DEFERRED" -> ObservationCyclePhase.DEFERRED
            else -> ObservationCyclePhase.ABORT
        })
        round = null
        flight?.let { visit ->
            visit.message?.execute({ false }, visit.request)
            visit.child.cancel("STOPPED")
        }
        flight = null
        scroll?.let { gesture.retire(it.action) }
        scroll = null
        // Cancel only this navigation's local request. Durable checkpoint is retained.
        gesture.clearActionStep(returnStep)
        ending = false
    }

    private fun begin(live: () -> Boolean, first: AccessibilityNodeInfo): Boolean {
        if (!live() || !nativeActive(first)) return false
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
        report("ROUND_STARTED", phase = ObservationCyclePhase.START)
        ending = false
        flight = null
        scroll = null
        return true
    }

    /** The greeting business owns inbox evidence and decides when its round has returned. */
    @Suppress("DEPRECATION")
    private fun returnToInbox(live: () -> Boolean): AccessibilityNodeInfo? {
        if (!active(live)) return null
        fun readSide(): Pair<AccessibilityNodeInfo, Boolean>? {
            val page = service.rootInActiveWindow ?: return null
            var delivered = false
            try {
                if (!nativeActive(page) || !active(live)) return null
                val source = if (!GreetingList.matches(page)) false else {
                    var rejection: String? = null
                    messageInboxWorkspace(page, requireRows = false, rejected = { rejection = it }) { _, _ -> true }
                    rejection == "INBOX_LIST_EXCLUDED" || rejection == "INBOX_OTHER_TAB_CONFIRMED"
                }
                val destination = messageInboxWorkspace(page, requireRows = false) { _, _ -> true } == true &&
                    GreetingList.excludes(page)
                if (source == destination) return null
                delivered = true
                return page to destination
            } catch (_: RuntimeException) {
                return null
            } finally {
                if (!delivered) page.recycle()
            }
        }
        fun awaitingDrain() = returnStep.submitted &&
            (returnStep.status == null || returnStep.resultNotBeforeMillis < 0L)
        fun failed(reason: String) {
            if (!active(live)) return
            report(reason, if (returnStep.status == GestureStatus.CANCELLED) "NORMAL" else "FAULT")
            stopRound("ROUND_DEFERRED")
        }
        var page: AccessibilityNodeInfo? = null
        try {
            if (awaitingDrain()) return null
            var observed = readSide() ?: return null
            page = observed.first
            if (!observed.second && !returnStep.submitted && returnStep.status != GestureStatus.NOT_DISPATCHED) {
                val sourcePage = observed.first
                val target = GreetingList.backControl(sourcePage) ?: run {
                    failed("GREETINGS_RETURN_CONTROL_UNAVAILABLE")
                    return null
                }
                val status = gesture.tap(service, { active(live) }, sourcePage, target, returnStep) { fresh ->
                    val destination = messageInboxWorkspace(fresh, requireRows = false) { _, _ -> true } == true && GreetingList.excludes(fresh)
                    if (!destination) GreetingList.backControl(fresh) else null
                }
                if (status == GestureStatus.NOT_DISPATCHED) {
                    failed("GREETINGS_RETURN_NOT_DISPATCHED")
                    return null
                }
                if (!active(live) || awaitingDrain()) return null
                page.recycle()
                page = null
                observed = readSide() ?: return null
                page = observed.first
            }
            if (!active(live) || !nativeActive(observed.first)) return null
            if (!observed.second) {
                failed(if (returnStep.status == GestureStatus.NOT_DISPATCHED) "GREETINGS_RETURN_NOT_DISPATCHED"
                    else "GREETINGS_RETURN_UNCONFIRMED")
                return null
            }
            gesture.clearActionStep(returnStep)
            val result = page
            page = null
            return result
        } finally {
            page?.recycle()
        }
    }

    private fun finish(live: () -> Boolean, work: GreetingRound) {
        if (!active(live)) return
        if (!ending) {
            if (work.closing == null) {
                val outstanding = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull() ?: return
                val outcome = if (work.deferred || outstanding.isNotEmpty())
                    GreetingRoundOutcome.DEFERRED else GreetingRoundOutcome.COMPLETE
                val checkpoint = work.closingCheckpoint(outcome)
                if (!runCatching { visits.commitRound(work.checkpoint, checkpoint) }.getOrDefault(false)) return
                work.adopt(checkpoint)
            }
            ending = true
        }
        val arrived = returnToInbox(live)
        try {
            if (arrived != null && current(live, arrived)) {
                val closingRound = checkNotNull(round)
                val outcome = checkNotNull(closingRound.closing)
                if (runCatching { visits.commitRound(closingRound.checkpoint, null) }.getOrDefault(false)) {
                    report("ROUND_" + outcome.name, phase =
                        if (outcome == GreetingRoundOutcome.COMPLETE) ObservationCyclePhase.COMPLETE else ObservationCyclePhase.DEFERRED)
                    round = null
                    ending = false
                    scroll = null
                }
            }
        } finally { arrived?.recycle() }
        return
    }

    private fun settleScroll(list: GreetingList): Boolean {
        val pending = scroll ?: return true
        if (pending.status == null || (pending.status != GestureStatus.NOT_DISPATCHED &&
                pending.action.resultNotBeforeMillis < 0L) || list.loading) return false
        if (pending.status == GestureStatus.NOT_DISPATCHED || list.forward == false ||
            pending.position != list.position) {
            scroll = null
            return true
        }
        // Never infer bottom from a failed/unchanged swipe. Use actual post-action
        // viewport evidence after the physical channel drains, without another sample.
        scroll = null
        report("GREETINGS_SCROLL_NO_PROGRESS",
            if (pending.status == GestureStatus.CANCELLED) "NORMAL" else "FAULT")
        return false
    }

    private fun submitScroll(live: () -> Boolean, page: AccessibilityNodeInfo, list: GreetingList): Boolean {
        fun scrollTarget(candidate: GreetingList) =
            candidate.scrollRegion?.takeIf { candidate.forward == true && !candidate.loading }
        val region = scrollTarget(list) ?: return false
        if (!current(live, page) || scroll != null) return false
        val coordinates = gesture.coordinates() ?: return false
        val action = UUID.randomUUID().toString()
        val pending = Scroll(list.position)
        scroll = pending
        val request = GestureIntentRequest(action,
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L), GestureExecutionContext(coordinates), "greetings-list-scroll")
        val status = gesture.submitDirect(service, { active(live) }, page, request, pending.action) { fresh ->
            GreetingList.read(fresh)?.let(::scrollTarget)
        }
        if (status == GestureStatus.NOT_DISPATCHED) scroll = null
        return scroll === pending && pending.status != null && pending.status != GestureStatus.NOT_DISPATCHED
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (GreetingList.matches(page)) return false
        val inbox = messageInboxWorkspace(page, requireRows = false) { _, _ -> true } == true
        if (inbox) return !ending
        return selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true
    }


    @Suppress("DEPRECATION")
    private fun execute(live: () -> Boolean) {
        while (true) {
            var page: AccessibilityNodeInfo? = null
            try {
                val root = service.rootInActiveWindow ?: return
                page = root
                if (!live()) {
                    stopRound()
                    return
                }
                if (root.packageName?.toString() != "com.immomo.momo" ||
                    round != null && departureConfirmed(root)) {
                    if (round != null) stopRound("ROUND_DEFERRED")
                    return
                }
                if (!nativeActive(root)) return
                if (round == null && (admissionRejection(root) != null || !begin(live, root))) return
                val progressed = drive(live, root)
                if (round != null && !active(live)) stopRound()
                if (round == null) return
                if (progressed) continue
                return
            } finally {
                page?.recycle()
            }
        }
    }

    private fun drive(live: () -> Boolean, first: AccessibilityNodeInfo? = null): Boolean {
        if (!active(live)) return false
        val work = checkNotNull(round)
        if ((flight != null || work.closing != null || work.reachedLimit) &&
            first?.let(::departureConfirmed) == true) {
            stopRound("ROUND_DEFERRED")
            return false
        }
        val active = flight
        if (active != null) {
            if (active.receipt == null) return advanceVisit(active, live)
            val receipt = checkNotNull(active.receipt)
            if (!active(live)) return false
            if (!receipt) {
                // Keep the durable visit. No return proof means no counting or sibling action.
                stopRound("ROUND_DEFERRED")
                return false
            }
            val page = first?.takeIf { current(live, it) }
            if (page == null) return false
            if (!GreetingList.matches(page)) {
                if (departureConfirmed(page)) {
                    stopRound("ROUND_DEFERRED")
                }
                return false
            }
            val outcome = active.outcome
            val successful = outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED, MessageOutcome.NO_REPLY)
            if (successful) {
                val contact = active.binding.contact ?: return false
                val saved = runCatching {
                    visits.pendingVisits(id, "com.immomo.momo").singleOrNull { it.taskId == active.visit.taskId }
                }
                if (saved.isFailure) return false
                val actual = saved.getOrNull()
                if (outcome == MessageOutcome.NO_REPLY) {
                    // A normal visit without sending owns no reply task or count.
                    // Keep the original completed-send CAS gate unchanged.
                    if (actual != null && (actual.contactId != contact ||
                            !runCatching { visits.clearVisit(actual, completed = true) }.getOrDefault(false))) return false
                } else if (actual == null) {
                    // A commit may have succeeded on disk even when its acknowledgement was lost.
                    val persisted = runCatching { visits.roundCheckpoint(id, "com.immomo.momo") }.getOrNull()
                        ?: return false
                    if (persisted.roundId != work.checkpoint.roundId) return false
                    work.adopt(persisted)
                } else {
                    if (actual.contactId != contact) return false
                    val countable = outcome == MessageOutcome.SENT || actual.ownsReplyTask
                    val next = work.completedCheckpoint(active.visit.taskId, contact, countable)
                    if (!runCatching { visits.commitRound(work.checkpoint, next, actual) }.getOrDefault(false))
                        return false
                    work.adopt(next)
                }
            } else {
                work.defer()
            }
            checkNotNull(round).attempted(active.row, active.visit)
            flight = null
            return true
        }

        if (!active(live)) return false
        if (work.closing != null || work.reachedLimit) {
            finish(live, work)
            return false
        }
        val page = first?.takeIf { current(live, it) } ?: return false
        val list = GreetingList.read(page) ?: run {
            if (departureConfirmed(page)) {
                stopRound("ROUND_DEFERRED")
            }
            return false
        }
        if (!settleScroll(list) || list.loading) return false
        if (work.capacityReached) {
            work.defer()
            report("GREETINGS_ROUND_CAPACITY")
            return false
        }
        val pending = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull()
            ?: return false
        val selected = work.select(list, pending)
        if (selected == null) {
            if (list.forward == false) {
                if (list.unresolvedRows || pending.isNotEmpty()) work.defer()
                finish(live, work)
                return false
            }
            return submitScroll(live, page, list)
        }
        val row = selected.row
        val existing = selected.visit
        val visit = existing ?: runCatching {
            visits.rememberVisit(VisitCheckpoint(id, "com.immomo.momo", UUID.randomUUID().toString(),
                row.nameKey, row.rowKey))
        }.getOrNull() ?: return false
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
            MessageMode.Generated(includeHistory = false),
            resumeOnly = changed)
        val child = createConversation(checkNotNull(round).checkpoint.roundId, entry)
        if (!current(live, page)) {
            // No child has been invoked; preserve the original never-opened intent rule.
            if (existing == null) runCatching { visits.clearVisit(visit) }
            return false
        }
        val started = Flight(row, visit, child, request, binding)
        flight = started
        return advanceVisit(started, live)
    }
}
