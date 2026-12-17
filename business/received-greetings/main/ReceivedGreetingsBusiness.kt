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
import com.freedom.transactions.conversation.ConversationResult
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationOutcome
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageMode
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.page.messageInboxWorkspace
import java.util.UUID

/** Sole process construction entry. Configuration is read only when a new root starts. */
/** Preserve the durable closing payload values exactly. */
internal enum class GreetingRoundOutcome { COMPLETE, DEFERRED }

/** The encrypted checkpoint is the only durable round authority. The in-memory attempt set
 * is deliberately per admission: failed work becomes eligible again only on a later traversal. */
internal class GreetingRound private constructor(
    val checkpoint: VisitRoundCheckpoint,
    val settings: GreetingSettings,
    private val completed: Map<String, String>,
    val closing: GreetingRoundOutcome?
) {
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

    fun adopt(next: VisitRoundCheckpoint): GreetingRound =
        restore(next).also { restored ->
            restored.attempted.addAll(attempted)
            restored.attemptedVisits.addAll(attemptedVisits)
            restored.deferred = deferred
        }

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

        fun restore(checkpoint: VisitRoundCheckpoint): GreetingRound {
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
            return GreetingRound(checkpoint, settings, completed, closing)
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
    private val createConversation: (String, ConversationEntry, MessageRequest) -> ConversationTransaction,
    private val observation: Observation?,
) {
    private val id = "received-greetings"
    @Volatile private var roundIdentity: String? = null
    private var round: GreetingRound? = null
    private val returnStep = ActionStep()

    private fun active(live: () -> Boolean) =
        live() && roundIdentity != null

    private fun current(live: () -> Boolean, page: AccessibilityNodeInfo) =
        active(live) && nativeActive(page)

    private fun report(reason: String, nature: String = "NORMAL",
                       phase: ObservationCyclePhase = ObservationCyclePhase.STEP) {
        val round = roundIdentity
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromBusiness("received-greetings", round,
                reason, phase, nature == "FAULT"), occurredAtNanos = System.nanoTime())
        } }
    }

    private class Ending(
        val checkpoint: VisitRoundCheckpoint,
        val outcome: GreetingRoundOutcome
    )
    @Volatile private var ending: Ending? = null

    private class Flight(
        val row: GreetingRow,
        val visit: VisitCheckpoint,
        val child: ConversationTransaction,
        val binding: Binding
    ) {
        var receipt: ConversationResult? = null
    }

    private class Binding {
        var contact: String? = null
    }

    private var flight: Flight? = null

    private class Scroll(
        val id: String,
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

    private fun close(end: Ending): Boolean {
        return runCatching { visits.commitRound(end.checkpoint, null) }.getOrDefault(false)
    }

    private fun stopRound(reason: String = "ROUND_ABORTED", nature: String = "NORMAL") {
        if (roundIdentity != null) report(reason, nature, phase = when (reason) {
            "ROUND_COMPLETE" -> ObservationCyclePhase.COMPLETE
            "ROUND_DEFERRED" -> ObservationCyclePhase.DEFERRED
            else -> ObservationCyclePhase.ABORT
        })
        roundIdentity = null
        flight?.child?.execute { false }
        flight = null
        scroll?.let { gesture.retire(it.action) }
        scroll = null
        // Cancel only this navigation's local request. Durable checkpoint is retained.
        gesture.clearActionStep(returnStep)
        round = null
        ending = null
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
        roundIdentity = work.checkpoint.roundId
        report("ROUND_STARTED", phase = ObservationCyclePhase.START)
        ending = null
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
        var page: AccessibilityNodeInfo? = null
        try {
            val observation = readSide() ?: return null
            val sourcePage = observation.first
            page = sourcePage
            if (returnStep.submitted || observation.second) {
                if (observation.second) {
                    gesture.clearActionStep(returnStep)
                    val result = page
                    page = null
                    return result
                }
                if (returnStep.status == null) return null
                gesture.clearActionStep(returnStep)
            }
            val target = GreetingList.backControl(sourcePage) ?: run {
                if (active(live)) report("GREETINGS_RETURN_CONTROL_UNAVAILABLE", "FAULT")
                return null
            }
            val status = gesture.tap(service, live, sourcePage, target, returnStep) { fresh ->
                    val destination = messageInboxWorkspace(fresh, requireRows = false) { _, _ -> true } == true && GreetingList.excludes(fresh)
                    if (!destination) GreetingList.backControl(fresh) else null
                }
            if (status == GestureStatus.NOT_DISPATCHED) {
                if (active(live)) report("GREETINGS_RETURN_NOT_DISPATCHED", "FAULT")
                return null
            }
            page.recycle()
            page = null
            val arrived = readSide() ?: run {
                if (active(live) && status != GestureStatus.CANCELLED)
                    report("GREETINGS_RETURN_UNCONFIRMED", "FAULT")
                return null
            }
            page = arrived.first
            if (!arrived.second || !active(live)) {
                if (active(live) && status != GestureStatus.CANCELLED)
                    report("GREETINGS_RETURN_UNCONFIRMED", "FAULT")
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
        if (ending == null) {
            val outstanding = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull() ?: return
            val outcome = work.closing ?: if (work.deferred || outstanding.isNotEmpty())
                GreetingRoundOutcome.DEFERRED else GreetingRoundOutcome.COMPLETE
            val checkpoint = work.closingCheckpoint(outcome)
            if (work.closing == null &&
                !runCatching { visits.commitRound(work.checkpoint, checkpoint) }.getOrDefault(false)) return
            round = work.adopt(checkpoint)
            ending = Ending(checkpoint, outcome)
        }
        val arrived = returnToInbox(live)
        try {
            if (arrived != null && current(live, arrived)) {
                val end = checkNotNull(ending)
                if (close(end)) {
                    report("ROUND_" + end.outcome.name, phase =
                        if (end.outcome == GreetingRoundOutcome.COMPLETE) ObservationCyclePhase.COMPLETE else ObservationCyclePhase.DEFERRED)
                    roundIdentity = null
                    round = null
                    ending = null
                    scroll = null
                }
            }
        } finally { arrived?.recycle() }
        return
    }

    private fun settleScroll(list: GreetingList): Boolean {
        val pending = scroll ?: return true
        if (pending.status == null || list.loading) return false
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

    private fun submitScroll(live: () -> Boolean, page: AccessibilityNodeInfo, list: GreetingList) {
        fun scrollTarget(candidate: GreetingList) =
            candidate.scrollRegion?.takeIf { candidate.forward == true && !candidate.loading }
        val region = scrollTarget(list) ?: return
        if (!current(live, page) || scroll != null) return
        val coordinates = gesture.coordinates() ?: return
        val action = UUID.randomUUID().toString()
        val pending = Scroll(action, list.position)
        scroll = pending
        val request = GestureIntentRequest(action,
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L), GestureExecutionContext(coordinates), "greetings-list-scroll")
        val status = gesture.submitDirect(service, { active(live) }, page, request, pending.action) { fresh ->
            GreetingList.read(fresh)?.let(::scrollTarget)
        }
        if (status == GestureStatus.NOT_DISPATCHED) scroll = null
        return
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (GreetingList.matches(page)) return false
        val inbox = messageInboxWorkspace(page, requireRows = false) { _, _ -> true } == true
        if (inbox) return ending == null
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
                    roundIdentity != null && departureConfirmed(root)) {
                    if (roundIdentity != null) stopRound("ROUND_DEFERRED")
                    return
                }
                if (!nativeActive(root)) return
                if (roundIdentity == null && (admissionRejection(root) != null || !begin(live, root))) return
                val previousScroll = scroll
                val previousChild = flight
                val previousResult = previousChild?.receipt
                drive(live, root)
                if (roundIdentity != null && !active(live)) stopRound()
                if (roundIdentity == null) return
                val currentScroll = scroll
                if (currentScroll != null && currentScroll !== previousScroll &&
                    currentScroll.status != null && currentScroll.status != GestureStatus.NOT_DISPATCHED) continue
                val currentChild = flight
                // Continue only on a newly settled action or confirmed child transition.
                if (currentChild?.receipt != null && (currentChild !== previousChild || previousResult == null)) continue
                if (previousChild != null && previousResult != null && currentChild == null) continue
                return
            } finally {
                page?.recycle()
            }
        }
    }

    private fun drive(live: () -> Boolean, first: AccessibilityNodeInfo? = null) {
        if (!active(live)) return
        val work = checkNotNull(round)
        if ((flight != null || ending != null || work.closing != null || work.reachedLimit) &&
            first?.let(::departureConfirmed) == true) {
            stopRound("ROUND_DEFERRED")
            return
        }
        val active = flight
        if (active != null) {
            if (active.receipt == null) {
                val result = active.child.execute { active(live) }
                if (!result.finished) return
                active.receipt = result
                // The next step reads the actual parent after this direct child result.
                return
            }
            val receipt = checkNotNull(active.receipt)
            if (!active(live)) return
            if (!receipt.returnedToParent) {
                // Keep the durable visit. No return proof means no counting or sibling action.
                stopRound("ROUND_DEFERRED")
                return
            }
            val page = first?.takeIf { current(live, it) }
            if (page == null) return
            if (!current(live, page)) return
            if (!GreetingList.matches(page)) {
                if (departureConfirmed(page)) {
                    stopRound("ROUND_DEFERRED")
                }
                return
            }
            val outcome = receipt.outcome
            val successful = outcome in setOf(ConversationOutcome.SENT, ConversationOutcome.ALREADY_COMPLETED, ConversationOutcome.NO_REPLY)
            if (successful) {
                val contact = active.binding.contact ?: return
                val saved = runCatching {
                    visits.pendingVisits(id, "com.immomo.momo").singleOrNull { it.taskId == active.visit.taskId }
                }
                if (saved.isFailure) return
                val actual = saved.getOrNull()
                if (outcome == ConversationOutcome.NO_REPLY) {
                    // A normal visit without sending owns no reply task or count.
                    // Keep the original completed-send CAS gate unchanged.
                    if (actual != null && (actual.contactId != contact ||
                            !runCatching { visits.clearVisit(actual, completed = true) }.getOrDefault(false))) return
                } else if (actual == null) {
                    // A commit may have succeeded on disk even when its acknowledgement was lost.
                    val persisted = runCatching { visits.roundCheckpoint(id, "com.immomo.momo") }.getOrNull()
                        ?: return
                    if (persisted.roundId != work.checkpoint.roundId) return
                    round = work.adopt(persisted)
                } else {
                    if (actual.contactId != contact) return
                    val countable = outcome == ConversationOutcome.SENT || actual.ownsReplyTask
                    val next = work.completedCheckpoint(active.visit.taskId, contact, countable)
                    if (!runCatching { visits.commitRound(work.checkpoint, next, actual) }.getOrDefault(false))
                        return
                    round = work.adopt(next)
                }
                checkNotNull(round).attempted(active.row, active.visit)
            } else {
                work.attempted(active.row, active.visit)
                work.defer()
            }
            flight = null
            return
        }

        if (!active(live)) return
        if (ending != null || work.closing != null || work.reachedLimit) return finish(live, work)
        val supplied = first?.takeIf { current(live, it) }
        val page = supplied ?: return
        if (!current(live, page)) return
        val list = GreetingList.read(page) ?: run {
            if (departureConfirmed(page)) {
                stopRound("ROUND_DEFERRED")
            }
            return
        }
        if (!settleScroll(list) || list.loading) return
        if (work.capacityReached) {
            work.defer()
            report("GREETINGS_ROUND_CAPACITY")
            return
        }
        val pending = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull()
            ?: return
        val selected = work.select(list, pending)
        if (selected == null) {
            if (list.forward == false) {
                if (list.unresolvedRows || pending.isNotEmpty()) work.defer()
                return finish(live, work)
            }
            return submitScroll(live, page, list)
        }
        val row = selected.row
        val existing = selected.visit
        val visit = existing ?: runCatching {
            visits.rememberVisit(VisitCheckpoint(id, "com.immomo.momo", UUID.randomUUID().toString(),
                row.nameKey, row.rowKey))
        }.getOrNull() ?: return
        val binding = Binding()
        val changed = existing != null && existing.rowKey != row.rowKey
        fun locate(current: GreetingList): GreetingRow? {
            if (changed && current.rows.count { it.nameKey == row.nameKey } != 1) return null
            return current.rows.singleOrNull { it.rowKey == row.rowKey }
                ?.takeIf { it.target != null && it.targetRegion != null && it.badge.status != Unread.UNKNOWN &&
                    (existing != null || it.badge.status == row.badge.status && it.rejection(work.settings) == null) }
        }
        val entry = ConversationEntry(row.name, visit.contactId, GreetingList::matches,
            { current -> GreetingList.selection(current, ::locate) },
            false,
            { contact -> visits.bindVisit(visit, contact); binding.contact = contact },
            dynamicCountThreshold = if (visit.contactId == null) 10 else null)
        val request = MessageRequest(visit.replyTaskId ?: visit.taskId,
            MessageMode.Generated(includeHistory = false),
            resumeOnly = changed)
        val child = createConversation(checkNotNull(roundIdentity), entry, request)
        if (!current(live, page)) {
            // No child has been invoked; preserve the original never-opened intent rule.
            if (existing == null) runCatching { visits.clearVisit(visit) }
            return
        }
        val started = Flight(row, visit, child, binding)
        flight = started
        val result = child.execute { active(live) }
        if (result.finished) started.receipt = result
        return
    }
}
