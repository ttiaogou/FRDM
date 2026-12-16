package com.freedom.business.privatemessages

import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.RoundOrigin
import com.freedom.observation.event.ObservationCyclePhase

import android.os.Looper
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.os.SystemClock
import com.freedom.conversation.api.ConversationVisits
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.conversation.api.Unread
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationOutcome
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageMode
import com.freedom.transactions.message.MessageRequest
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.conversation.ConversationResult
import java.util.concurrent.atomic.AtomicBoolean
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Selected row and its durable visit intent have one owner: this traversal. */
internal class SessionSelection(
    val hint: RowHint,
    val unread: Unread,
    var visit: VisitCheckpoint?,
    val historical: Boolean
) {
    val taskId = visit?.taskId ?: UUID.randomUUID().toString()
    val newVisit = visit == null
}

internal enum class FactNature { NORMAL, FAULT }

internal sealed interface Decision {
    data class Wait(
        val reason: String
    ) : Decision

    data class Scroll(
        val direction: VerticalSwipeDirection,
        val bounds: Rect
    ) : Decision

    data class Select(
        val row: InboxRow,
        val visit: VisitCheckpoint? = null,
        val historical: Boolean = false
    ) : Decision

    data class HistoryExhausted(
        val absent: List<VisitCheckpoint>
    ) : Decision

    data class Deferred(val reason: String, val nature: FactNature = FactNature.NORMAL) : Decision

    data object Done : Decision
}

private fun scope(inbox: Inbox): Int = inbox.page.windowId

private fun scrollDecision(
    inbox: Inbox,
    direction: VerticalSwipeDirection
): Decision {
    val available = if (direction == VerticalSwipeDirection.UP) inbox.forward
    else inbox.backward
    val b = inbox.scrollRegion ?: return Decision.Deferred("SCROLL_REGION_UNAVAILABLE")
    return if (available != false) Decision.Scroll(direction, b)
    else Decision.Deferred("SCROLL_CAPABILITY_UNCONFIRMED")
}

internal class Traversal {
    private enum class Phase { SEEK_READ_BOUNDARY, SCAN_UP, HISTORY_DOWN, DONE }

    private var phase = Phase.SEEK_READ_BOUNDARY

    // One bounded coverage record for the current pass, not parallel observed/unresolved sets.
    private val coverage = HashMap<RowHint, Boolean>()
    private val attempted = HashSet<RowHint>()
    private val attemptedHistory = HashSet<String>()
    private var coverageLost = false
    var deferred = false
        private set
    var selection: SessionSelection? = null
        private set

    fun defer() { deferred = true }

    fun coverageInterrupted() {
        coverageLost = true
        defer()
    }

    private fun resetCoverage() {
        coverage.clear()
        coverageLost = false
    }

    private fun observe(inbox: Inbox) {
        if (inbox.anonymous || !inbox.hasFullRow) coverageLost = true
        for (row in inbox.rows) {
            val hint = row.hint
            if (hint !in coverage && coverage.size >= 4096) {
                coverageLost = true
                continue // keep working; incomplete coverage must never retire a visit
            }
            when {
                hint in inbox.duplicates -> coverage[hint] = false
                row.full -> coverage[hint] = row.badge.status != Unread.UNKNOWN
                hint !in coverage -> coverage[hint] = false
            }
        }
    }

    private fun completeCoverage() = !coverageLost && coverage.values.all { it }

    private fun select(row: InboxRow, visit: VisitCheckpoint?, historical: Boolean = false): Decision.Select {
        selection = SessionSelection(row.hint, row.badge.status, visit, historical)
        return Decision.Select(row, visit, historical)
    }

    fun reposition() {
        phase = Phase.SEEK_READ_BOUNDARY
        resetCoverage()
    }

    fun returned(hint: RowHint): Boolean {
        val current = selection ?: return false
        if (current.hint != hint) return false
        attempted += hint
        // A durable visit already attempted in the unread scan is also attempted history.
        current.visit?.let { attemptedHistory += it.taskId }
        selection = null
        return true
    }

    fun next(
        inbox: Inbox,
        history: List<VisitCheckpoint> = emptyList()
    ): Decision {
        if (selection != null) return Decision.Wait("CHILD_RETURN_PENDING")
        if (phase == Phase.DONE) return Decision.Done
        if (attempted.size + attemptedHistory.size >= 4096)
            return Decision.Deferred("ROUND_ATTEMPT_LIMIT")
        if (phase == Phase.HISTORY_DOWN) return historical(inbox, history)
        if (phase == Phase.SEEK_READ_BOUNDARY) {
            if (!inbox.readBoundary && !inbox.bottom)
                return scrollDecision(inbox, VerticalSwipeDirection.UP)
            phase = Phase.SCAN_UP
        }

        observe(inbox)
        val candidate = inbox.rows.asReversed().firstOrNull {
            it.full && it.target != null && it.badge.status == Unread.UNREAD &&
                it.hint !in inbox.duplicates && it.hint !in attempted
        }
        if (candidate != null) {
            val old = history.filter {
                it.rowKey == candidate.hint.rowKey &&
                    it.nameKey == candidate.hint.nameKey
            }
            if (old.size > 1) {
                attempted += candidate.hint
                defer()
                return Decision.Wait("VISIT_HINT_AMBIGUOUS")
            }
            return select(candidate, old.singleOrNull())
        }
        // A local unread/identity/target problem defers only that row, not the rest of the list.
        if (inbox.rows.any { it.full && it.badge.status == Unread.UNREAD && it.hint !in attempted }) defer()
        if (inbox.top) {
            if (!completeCoverage()) defer()
            if (history.isNotEmpty()) {
                phase = Phase.HISTORY_DOWN
                resetCoverage()
                return historical(inbox, history)
            }
            phase = Phase.DONE
            return Decision.Done
        }
        return scrollDecision(inbox, VerticalSwipeDirection.DOWN)
    }

    /** Runs only after ordinary unread traversal has independently reached the top.
     * No nickname or row digest is ever promoted to a platform ID. */
    private fun historical(
        inbox: Inbox,
        history: List<VisitCheckpoint>
    ): Decision {
        val remaining = history.filter { it.taskId !in attemptedHistory }
        if (remaining.isEmpty()) {
            phase = Phase.DONE;
            return Decision.Done
        }
        observe(inbox)
        val duplicates = inbox.duplicates
        for (row in inbox.rows) {
            if (!row.full || row.target == null || row.badge.status == Unread.UNKNOWN || row.hint in duplicates) continue
            val matches = remaining.filter { v ->
                v.nameKey == row.hint.nameKey &&
                    (v.rowKey == row.hint.rowKey || v.contactId != null)
            }
            val v = matches.singleOrNull() ?: continue
            // Same-name fallback is allowed only for an already verified contact. The
            // detail transaction captures and compares that contact ID from the list avatar before entry.
            val candidates = inbox.rows.filter { r ->
                r.hint.nameKey == v.nameKey &&
                    (r.hint.rowKey == v.rowKey || v.contactId != null)
            }
            if (candidates.size != 1) continue
            return select(row, v, true)
        }
        if (inbox.bottom) {
            phase = Phase.DONE
            // A complete uninterrupted scan can retire an absent remembered locator.
            // This never deletes the contact, reply task, or send receipt; if a renamed
            // contact reappears as a new unread row the shared data owner still protects it.
            val absent = if (completeCoverage()) {
                val seenNames = coverage.keys.mapTo(HashSet()) { it.nameKey }
                remaining.filter { it.nameKey !in seenNames }
            } else {
                defer()
                emptyList()
            }
            return Decision.HistoryExhausted(absent)
        }
        return scrollDecision(inbox, VerticalSwipeDirection.UP)
    }


}

/** Read-only evidence of a completed round. Changed visible rows or a new platform scope
 * wake immediately; a bounded periodic check covers unread rows outside the viewport. */
internal class CompletedInbox(inbox: Inbox) {
    private val scope = scope(inbox)
    private val signature = inbox.signature
    private val completedAt = SystemClock.elapsedRealtime()

    fun shouldRescan(inbox: Inbox): Boolean =
        scope != scope(inbox) ||
            signature != inbox.signature || SystemClock.elapsedRealtime() - completedAt >= 30_000L
}

/** One private inbox worker step, driven by this business's real facts and user lifetime. */
fun createPrivateMessagesBusiness(
    service: AccessibilityService,
    registerEvent: (() -> Unit) -> AutoCloseable,
    gesture: GestureApi,
    data: ConversationVisits,
    createConversation: (String, ConversationEntry, MessageRequest) -> ConversationTransaction,
    live: () -> Boolean,
    generation: Long,
    observation: Observation?,
    uiSink: ((String, String, String?) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
): AutoCloseable = PrivateMessagesBusiness(service, gesture, data, createConversation, generation, observation, uiSink, observeAction).start(live, registerEvent)

internal class PrivateMessagesBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val data: ConversationVisits,
    private val createConversation: (String, ConversationEntry, MessageRequest) -> ConversationTransaction,
    private val generation: Long,
    private val observation: Observation?,
    private val uiSink: ((String, String, String?) -> Unit)? = null,
    private val observeAction: ((TransactionAction.Fact) -> Unit)? = null
) {
    private val id = "private-messages"
    private val actionConsumer = TransactionAction(service, gesture, origin = { roundIdentity }, observeAction = observeAction,
        observation = observation, observationOrigin = RoundOrigin("private-messages", generation, null, null))
    private val busy = AtomicBoolean(false)
    @Volatile private var roundIdentity: String? = null
    @Volatile private var completed: CompletedInbox? = null

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true) return true
        var reason = ""
        Inbox.matches(page) { reason = it }
        return reason == "INBOX_OTHER_TAB_CONFIRMED"
    }

    /** A minimal event notification wakes this business. No nodes are delivered or retained. */
    fun start(live: () -> Boolean, registerEvent: (() -> Unit) -> AutoCloseable): AutoCloseable {
        val enabled = AtomicBoolean(true)
        val lock = Any()
        val wake = ArrayBlockingQueue<Unit>(1)
        var worker: Thread? = null
        fun current() = enabled.get() && live()

        fun launchLocked() {
            if (!current() || worker != null || wake.poll() == null) return
            val next = Thread({
                try {
                    while (current()) {
                        // A retired request still owns its physical slot until actual drain.
                        // Do not acquire a new root just to wait for that receipt.
                        if (roundIdentity == null && !actionConsumer.isDrained()) {
                            wake.poll(500L, TimeUnit.MILLISECONDS)
                            continue
                        }
                        val delay = execute { current() }
                        if (!current()) break
                        // Consume the existing completed-inbox check interval, not a global
                        // polling rule. A real event may trigger the next local decision sooner.
                        if (roundIdentity == null) {
                            if (delay == null) break
                            wake.poll(delay, TimeUnit.MILLISECONDS)
                            continue
                        }
                        if (delay == null) wake.take()
                        else {
                            val due = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delay.coerceAtLeast(1L))
                            while (current()) {
                                val left = due - System.nanoTime()
                                if (left <= 0L || wake.poll(left, TimeUnit.NANOSECONDS) == null) break
                                if (departureNow()) { stopRound("ROUND_DEFERRED"); completed = null; break }
                            }
                        }
                        if (roundIdentity == null) break
                    }
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                } catch (_: RuntimeException) {
                    if (roundIdentity != null) stopRound("BUSINESS_WORKER_EXCEPTION", FactNature.FAULT)
                    else report("BUSINESS_WORKER_EXCEPTION", FactNature.FAULT)
                } finally {
                    try { if (roundIdentity != null) stopRound() }
                    finally { synchronized(lock) { worker = null; launchLocked() } }
                }
            }, "private-messages-worker").apply { isDaemon = true }
            worker = next
            next.start()
        }
        val notify: () -> Unit = {
            synchronized(lock) {
                if (current()) { wake.offer(Unit); launchLocked() }
            }
        }
        val subscription = registerEvent(notify)
        notify()
        return AutoCloseable {
            enabled.set(false)
            subscription.close()
            synchronized(lock) { wake.clear(); worker?.interrupt() }
        }
    }

    @Suppress("DEPRECATION")
    private fun departureNow(): Boolean {
        val root = service.rootInActiveWindow ?: return false
        return try { root.packageName?.toString() != "com.immomo.momo" || departureConfirmed(root) }
        finally { root.recycle() }
    }

    @Suppress("DEPRECATION")
    private fun nativeActive(page: AccessibilityNodeInfo): Boolean {
        if (page.packageName?.toString() != "com.immomo.momo") return false
        val window = page.window ?: return false
        return try { window.isActive && window.id == page.windowId } finally { window.recycle() }
    }

    /** Read only at the actual local decision, after the business's physical action drains. */
    @Suppress("DEPRECATION")
    fun execute(live: () -> Boolean): Long? {
        if (Looper.myLooper() == Looper.getMainLooper() || !busy.compareAndSet(false, true)) return null
        var page: AccessibilityNodeInfo? = null
        try {
            if (!live() || Thread.currentThread().isInterrupted) {
                stopRound()
                completed = null
                return null
            }
            if (!actionConsumer.isDrained()) return 500L
            val root = service.rootInActiveWindow ?: return null
            page = root
            if (root.packageName?.toString() != "com.immomo.momo" ||
                (roundIdentity != null || completed != null) && departureConfirmed(root)) {
                if (roundIdentity != null) stopRound("ROUND_DEFERRED")
                completed = null
                return null
            }
            if (!nativeActive(root)) return null
            if (roundIdentity == null) {
                pending = null
                val rejection = admissionRejection(root)
                if (rejection != null) return if (rejection == "ADMISSION_IDLE") 30_000L else null
                roundIdentity = UUID.randomUUID().toString()
                report("ROUND_STARTED", phase = ObservationCyclePhase.START)
                traversal = Traversal()
            }
            val again = drive(live, root)
            if (!active(live) && roundIdentity != null) stopRound()
            return if (again || roundIdentity != null) 500L else if (completed != null) 30_000L else null
        } finally {
            page?.recycle()
            busy.set(false)
        }
    }

    private fun active(live: () -> Boolean) =
        !Thread.currentThread().isInterrupted && live() && roundIdentity != null

    private fun current(live: () -> Boolean, page: AccessibilityNodeInfo) =
        active(live) && nativeActive(page)

    private fun report(reason: String, nature: FactNature = FactNature.NORMAL,
                       phase: ObservationCyclePhase = ObservationCyclePhase.STEP) {
        val round = roundIdentity
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromBusiness("private-messages", generation, round,
                reason, phase, nature == FactNature.FAULT), occurredAtNanos = System.nanoTime())
        } }
        uiSink?.let { sink -> runCatching { sink(reason, nature.name, round) } }
    }

    fun admissionRejection(page: AccessibilityNodeInfo): String? {
        var reason = "INBOX_ANCHOR_STRUCTURE"
        val previous = completed
        fun unmatched(): String = reason
        if (previous == null) return if (Inbox.matches(page) { reason = it }) null else unmatched()
        val inbox = Inbox.read(page) { reason = it }
        if (inbox == null) {
            // Known ownership with temporarily unavailable row evidence is not
            // a positive rescan decision and not exclusion of this business.
            return if (Inbox.matches(page) { reason = it }) "ADMISSION_IDLE" else unmatched()
        }
        return if (previous.shouldRescan(inbox)) null else "ADMISSION_IDLE"
    }


    private var traversal = Traversal()

    private class Flight(
        val selection: SessionSelection,
        val visit: VisitCheckpoint,
        val child: ConversationTransaction
    ) {
        var receipt: ConversationResult? = null
    }

    private var flight: Flight? = null

    private fun list(page: AccessibilityNodeInfo) = Inbox.read(page)

    private fun visits() = data.pendingVisits(id, "com.immomo.momo")

    /** Existing scroll checkpoint: physical receipt and fresh viewport evidence are separate. */
    internal class Pending(
        val actionId: String,
        val position: List<Pair<RowHint, Rect>>,
        val direction: VerticalSwipeDirection
    ) {
        val action = ActionStep()
        val status: GestureStatus? get() = action.status
        /** Called after the exact physical request drains and a fresh page is read. */
        fun check(inbox: Inbox): Decision? {
            val edge = if (direction == VerticalSwipeDirection.UP) inbox.bottom else inbox.top
            if (status == GestureStatus.NOT_DISPATCHED || position != inbox.position || edge) return null
            // The drained action and actual post-action viewport show no progress.
            // End this round without calling the action successful or replaying it.
            return Decision.Deferred("SCROLL_NO_PROGRESS",
                nature = if (status == GestureStatus.CANCELLED) FactNature.NORMAL else FactNature.FAULT)
        }
    }

    @Volatile private var pending: Pending? = null

    private fun stopRound(reason: String = "ROUND_ABORTED", nature: FactNature = FactNature.NORMAL) {
        if (roundIdentity != null) report(reason, nature, phase = when (reason) {
            "ROUND_COMPLETE" -> ObservationCyclePhase.COMPLETE
            "ROUND_DEFERRED" -> ObservationCyclePhase.DEFERRED
            else -> ObservationCyclePhase.ABORT
        })
        roundIdentity = null
        flight?.child?.execute(null) { false }
        flight = null
        pending?.let { actionConsumer.retire(it.action) }
        if (actionConsumer.isDrained()) pending = null
        traversal = Traversal()
    }

    @Synchronized private fun settleScroll(inbox: Inbox): Decision? {
        val p = pending ?: return null
        if (!actionConsumer.isDrained() || p.status == null) return Decision.Wait("SCROLL_RECEIPT_PENDING")
        val result = p.check(inbox)
        if (result is Decision.Wait) return result
        pending = null
        if (p.status != GestureStatus.NOT_DISPATCHED && p.position != inbox.position &&
            p.position.none { old -> inbox.position.any { it.first == old.first } }
        ) traversal.coverageInterrupted()
        return result
    }

    private fun submitScroll(live: () -> Boolean, inbox: Inbox, next: Decision.Scroll): Boolean {
        val page = inbox.page
        if (!current(live, page) || pending != null) return false
        val coordinates = gesture.coordinates() ?: return false
        val b = next.bounds
        val action = UUID.randomUUID().toString()
        val p = Pending(action, inbox.position, next.direction)
        pending = p
        val request = GestureIntentRequest(action,
            GestureIntent.VerticalSwipe(ScreenRect(b.left, b.top, b.right, b.bottom), next.direction, 520L),
            GestureExecutionContext(coordinates), "private-list-scroll")
        val status = actionConsumer.submit({ active(live) }, page, request, p.action,
            awaitReceipt = false) { fresh ->
            list(fresh)?.let { scrollDecision(it, next.direction) as? Decision.Scroll }?.bounds
        }
        return status != GestureStatus.NOT_DISPATCHED
    }

    /** Do not retain old nodes/coordinates. Reuse the already parsed current snapshot. */
    private fun locateSelectedRow(current: SessionSelection, inbox: Inbox): InboxRow? {
        // The selected immutable row identity is bound to this direct child invocation.
        // Do not read the mutable traversal from the gesture dispatch thread.
        return inbox.rows.singleOrNull { it.hint == current.hint }
            ?.takeIf {
                it.full && it.target != null && it.badge.status == current.unread &&
                    (current.historical || it.badge.status == Unread.UNREAD)
            }
    }

    private fun finishRound(live: () -> Boolean, inbox: Inbox, reason: String? = null,
                            nature: FactNature = FactNature.NORMAL): Boolean {
        if (reason != null) traversal.defer()
        if (!current(live, inbox.page) || !actionConsumer.isDrained()) return false
        if (reason != null) report(reason, nature)
        val complete = !traversal.deferred && runCatching { visits().isEmpty() }.getOrDefault(false)
        completed = CompletedInbox(inbox)
        // End the round after its result is recorded below.
        report(if (complete) "ROUND_COMPLETE" else "ROUND_DEFERRED",
            phase = if (complete) ObservationCyclePhase.COMPLETE else ObservationCyclePhase.DEFERRED)
        roundIdentity = null
        return false
    }

    /** The inbox owns its traversal, the selected child, and the actual terminal result. */
    private fun drive(live: () -> Boolean, first: AccessibilityNodeInfo? = null): Boolean {
        try {
            if (!active(live)) return false
            val visiting = flight
            if (visiting != null && first?.let(::departureConfirmed) == true) {
                stopRound("ROUND_DEFERRED")
                return false
            }
            if (visiting != null) {
                if (visiting.receipt == null) {
                    val result = visiting.child.execute(null) { active(live) }
                    if (!result.finished) return false
                    visiting.receipt = result
                    // The next decision reads the actual parent after the child result.
                    return true
                }
                val receipt = checkNotNull(visiting.receipt)
                if (!active(live)) return false
                val page = first?.takeIf { current(live, it) }
                if (page == null && receipt.returnedToParent) return false
                if (page == null || !Inbox.matches(page) || !current(live, page)) {
                    if (!receipt.returnedToParent || page?.let(::departureConfirmed) == true) {
                        // No inbox proof: defer this round and retain the durable visit.
                        stopRound("ROUND_DEFERRED")
                    }
                    return false
                }
                val completedVisit = receipt.returnedToParent &&
                    receipt.outcome in setOf(ConversationOutcome.SENT, ConversationOutcome.ALREADY_COMPLETED, ConversationOutcome.NO_REPLY)
                val cleared = if (completedVisit) {
                    val cleared = runCatching {
                        val actual = visits().singleOrNull { it.taskId == visiting.visit.taskId }
                        actual == null || data.clearVisit(actual, completed = true)
                    }.getOrDefault(false)
                    if (!cleared) traversal.defer()
                    cleared
                } else {
                    traversal.defer()
                    false
                }
                if (!current(live, page) || !traversal.returned(visiting.selection.hint)) return false
                if (visiting.selection.historical) observation?.let { archive -> runCatching {
                    archive.submit(ObservationRecord.fromBusiness(id, generation, roundIdentity,
                        "HISTORICAL_VISIT_RECHECKED", ObservationCyclePhase.STEP, false).copy(
                        eventType = "RECOVERY_RESULT", cycle = null, stage = "HISTORY_VISIT",
                        correlation = ObservationCorrelation(runId = "run-$generation", generation = generation,
                            taskId = roundIdentity, traceId = visiting.visit.taskId),
                        result = if (cleared) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                        attributes = mapOf("original_stage" to "VISIT_INCOMPLETE", "recovery_target" to "HISTORICAL_VISIT",
                            "checkpoint_state" to if (cleared) "CLEARED" else "RETAINED_OR_UNCONFIRMED",
                            "recovery_outcome" to receipt.outcome.name)), occurredAtNanos = System.nanoTime())
                } }
                flight = null
                return true
            }

            val supplied = first?.takeIf { current(live, it) }
            val page = supplied ?: return false
            if (!current(live, page)) return false
            val inbox = list(page) ?: run {
                if (departureConfirmed(page)) {
                    stopRound("ROUND_DEFERRED")
                }
                return false
            }
            when (val settled = settleScroll(inbox)) {
                is Decision.Wait -> return false
                is Decision.Deferred -> return finishRound(live, inbox, settled.reason, settled.nature)
                else -> Unit
            }
            val history = try { visits() } catch (_: RuntimeException) {
                return finishRound(live, inbox, "VISITS_UNAVAILABLE")
            }
            if (traversal.selection == null) {
                when (val next = traversal.next(inbox, history)) {
                    is Decision.Wait -> return false
                    is Decision.Deferred -> return finishRound(live, inbox, next.reason, next.nature)
                    is Decision.Scroll -> return submitScroll(live, inbox, next)
                    is Decision.HistoryExhausted -> {
                        for (visit in next.absent) {
                            if (!current(live, page)) {
                                traversal.defer()
                                break
                            }
                            // A retained obligation defers this round, not the cleanup
                            // of other independently absent locators.
                            val cleared = runCatching { data.clearVisit(visit) }.getOrDefault(false)
                            if (!cleared) traversal.defer()
                            observation?.let { archive -> runCatching {
                                archive.submit(ObservationRecord.fromBusiness(id, generation, roundIdentity,
                                    "HISTORICAL_VISIT_ABSENT", ObservationCyclePhase.STEP, false).copy(
                                    eventType = "RECOVERY_RESULT", cycle = null, stage = "HISTORY_DOWN",
                                    correlation = ObservationCorrelation(runId = "run-$generation", generation = generation,
                                        taskId = roundIdentity, traceId = visit.taskId),
                                    result = if (cleared) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                                    attributes = mapOf("original_stage" to "VISIT_INCOMPLETE", "recovery_target" to "HISTORICAL_VISIT",
                                        "checkpoint_state" to if (cleared) "CLEARED" else "RETAINED_OR_UNCONFIRMED",
                                        "recovery_outcome" to "LOCATOR_ABSENT")),
                                    occurredAtNanos = System.nanoTime())
                            } }
                        }
                        return finishRound(live, inbox)
                    }
                    Decision.Done -> return finishRound(live, inbox)
                    is Decision.Select -> Unit
                }
            }
            val selected = checkNotNull(traversal.selection)
            if (locateSelectedRow(selected, inbox) == null) {
                // Retract only a never-dispatched new intent; failure keeps the record.
                if (selected.newVisit) {
                    val saved = history.singleOrNull { it.taskId == selected.taskId }
                    if (saved != null && saved.contactId == null)
                        runCatching { data.clearVisit(saved) }
                }
                traversal.returned(selected.hint)
                traversal.defer()
                traversal.reposition()
                return true
            }
            val visit = try {
                selected.visit ?: data.rememberVisit(
                    VisitCheckpoint(id, "com.immomo.momo", selected.taskId, selected.hint.nameKey, selected.hint.rowKey)
                ).also { selected.visit = it }
            } catch (_: RuntimeException) {
                traversal.returned(selected.hint)
                traversal.defer()
                return true
            }
            if (!current(live, page)) return false
            val resumeOnly = selected.historical && visit.rowKey != selected.hint.rowKey
            val child = try {
                // A changed historical row must recapture the expected ID; a local name hit
                // must not replace an already bound visit or choose between visible same-name rows.
                val matched = if (resumeOnly || !inbox.uniqueNickname(selected.hint.name)) null
                else data.lookupContactId(visit.platform, selected.hint.name)
                    ?.takeIf { visit.contactId == null || visit.contactId == it }
                if (matched != null) data.bindVisit(visit, matched)
                val request = MessageRequest(
                    visit.replyTaskId ?: visit.taskId,
                    MessageMode.Generated(includeHistory = true),
                    resumeOnly
                )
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
                createConversation(checkNotNull(roundIdentity), entry, request)
            } catch (_: RuntimeException) {
                traversal.returned(selected.hint)
                traversal.defer()
                return true
            }
            val started = Flight(selected, visit, child)
            flight = started
            val result = child.execute(null) { active(live) }
            if (result.finished) started.receipt = result
            return true
        } catch (_: RuntimeException) {
            report("PRIVATE_EXECUTION_UNCONFIRMED", FactNature.FAULT)
            return false
        }
    }

}
