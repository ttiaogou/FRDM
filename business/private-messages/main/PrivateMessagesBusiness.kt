package com.freedom.business.privatemessages

import android.os.Looper
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.conversation.api.ConversationVisits
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.conversation.api.Unread
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationOutcome
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageMode
import com.freedom.transactions.message.MessageRequest
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.accessibility.api.*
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

internal enum class FactNature { NORMAL, ANOMALY, FAULT }

internal sealed interface Decision {
    data class Wait(
        val reason: String
    ) : Decision

    data class Scroll(
        val direction: VerticalSwipeDirection,
        val bounds: ScreenBounds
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

private fun scope(inbox: Inbox): List<Any> =
    listOf(
        inbox.page.finishedStatus.connectionGeneration, inbox.page.finishedStatus.configurationGeneration,
        inbox.page.finishedStatus.interruptCount, inbox.page.window
    )

private fun scrollDecision(
    inbox: Inbox,
    direction: VerticalSwipeDirection
): Decision {
    val available = if (direction == VerticalSwipeDirection.UP) inbox.list.canScrollForward
    else inbox.list.canScrollBackward
    val b = inbox.scrollRegion ?: return Decision.Deferred("SCROLL_REGION_UNAVAILABLE")
    return if (available != false) Decision.Scroll(direction, b)
    else Decision.Deferred("SCROLL_CAPABILITY_UNCONFIRMED")
}

internal class Traversal {
    private enum class Phase { SEEK_READ_BOUNDARY, SCAN_UP, HISTORY_DOWN, DONE }

    private var phase = Phase.SEEK_READ_BOUNDARY

    private class Mark(
        val kind: String,
        val scope: List<Any>,
        val signature: List<Any?>,
        val version: Long,
        val millis: Long
    )

    private var mark: Mark? = null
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
        mark = null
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
        mark = null
        selection = SessionSelection(row.hint, row.badge.status, visit, historical)
        return Decision.Select(row, visit, historical)
    }

    private fun stable(
        inbox: Inbox,
        kind: String
    ): Boolean {
        val old = mark
        val page = inbox.page
        if (old == null || old.kind != kind || old.scope != scope(inbox) || old.signature != inbox.signature) {
            mark = Mark(kind, scope(inbox), inbox.signature, page.version, page.capturedAtMillis)
            return false
        }
        if (page.version <= old.version || page.capturedAtMillis - old.millis < 500L) return false
        mark = null
        return true
    }

    fun needsConfirmation(page: PageSnapshot?): Boolean = mark?.let {
        page == null || page.version <= it.version || page.capturedAtMillis - it.millis < 500L
    } == true

    fun confirmationAfter(page: PageSnapshot?): Long? = mark?.takeIf {
        System.nanoTime() / 1_000_000L - it.millis >= 500L
    }?.let { maxOf(it.version, page?.version ?: -1L) }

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
        mark = null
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
            if (!inbox.readBoundary) {
                if (!inbox.bottom) {
                    mark = null
                    return scrollDecision(inbox, VerticalSwipeDirection.UP)
                }
                if (!stable(inbox, "PHYSICAL_BOTTOM")) return Decision.Wait("BOTTOM_CONFIRMATION_PENDING")
            }
            mark = null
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
            if (!stable(inbox, "PHYSICAL_TOP")) return Decision.Wait("TOP_CONFIRMATION_PENDING")
            if (!completeCoverage()) defer()
            if (history.isNotEmpty()) {
                phase = Phase.HISTORY_DOWN
                resetCoverage()
                return historical(inbox, history)
            }
            phase = Phase.DONE
            return Decision.Done
        }
        mark = null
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
            if (!stable(inbox, "HISTORY_BOTTOM")) return Decision.Wait("HISTORY_BOTTOM_CONFIRMATION_PENDING")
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
        mark = null
        return scrollDecision(inbox, VerticalSwipeDirection.UP)
    }


}

/** Read-only evidence of a completed round. Changed visible rows or a new platform scope
 * wake immediately; a bounded periodic check covers unread rows outside the viewport. */
internal class CompletedInbox(inbox: Inbox) {
    private val scope = scope(inbox)
    private val signature = inbox.signature
    private val completedAt = inbox.page.capturedAtMillis

    fun shouldRescan(inbox: Inbox): Boolean =
        scope != scope(inbox) ||
            signature != inbox.signature || inbox.page.capturedAtMillis - completedAt >= 30_000L
}

/** One private inbox worker step, driven by this business's real facts and user lifetime. */
fun createPrivateMessagesBusiness(
    accessibility: AccessibilityClient,
    gesture: GestureApi,
    data: ConversationVisits,
    createConversation: (String, ConversationEntry, MessageRequest) -> ConversationTransaction,
    live: () -> Boolean,
    observe: ((String, String, String?) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
): AutoCloseable = PrivateMessagesBusiness(accessibility, gesture, data, createConversation, observe, observeAction).start(live)

internal class PrivateMessagesBusiness(
    private val accessibility: AccessibilityClient,
    private val gesture: GestureApi,
    private val data: ConversationVisits,
    private val createConversation: (String, ConversationEntry, MessageRequest) -> ConversationTransaction,
    private val observe: ((String, String, String?) -> Unit)? = null,
    private val observeAction: ((TransactionAction.Fact) -> Unit)? = null
) {
    private val id = "private-messages"
    private val actionConsumer = TransactionAction(accessibility, gesture, origin = { roundIdentity }, observeAction = observeAction)
    private val busy = AtomicBoolean(false)
    private var requestedAfter = -1L
    private var requestedNotBefore = -1L
    private var roundIdentity: String? = null
    @Volatile private var completed: CompletedInbox? = null
    @Volatile private var round: AccessibilityStatus? = null

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: PageSnapshot): Boolean {
        if (!page.isCurrent(accessibility.status())) return false
        if (selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true) return true
        var reason = ""
        Inbox.matches(page) { reason = it }
        return reason == "INBOX_OTHER_TAB_CONFIRMED"
    }

    /** Passive entry facts; only a matching, current fact can start a local task worker. */
    fun start(live: () -> Boolean): AutoCloseable {
        val enabled = AtomicBoolean(true)
        val departed = AtomicBoolean(false)
        val lock = Any()
        val wake = ArrayBlockingQueue<Unit>(1)
        var worker: Thread? = null
        var latest: AccessibilityReadResult<PageSnapshot>? = null
        fun current() = enabled.get() && live()

        fun launchLocked() {
            if (!current() || worker != null) return
            val first = latest ?: return
            latest = null
            val page = factPage(first) ?: return
            if (!page.isCurrent(accessibility.status()) || admissionRejection(page) != null) return
            wake.clear()
            departed.set(false)
            val next = Thread({
                try {
                    var observed = first
                    while (current()) {
                        synchronized(lock) {
                            // A new entry belongs to the next round after departure.
                            if (!departed.get()) latest?.let { observed = it; latest = null }
                        }
                        if (departed.get()) {
                            stopRound("ROUND_DEFERRED")
                            break
                        }
                        val entry = factPage(observed)
                        if (round == null) {
                            val candidate = entry ?: break
                            if (!candidate.isCurrent(accessibility.status())) break
                            // A prior cancelled physical action must actually drain.
                            // Waiting here never requests nodes or admits a new task.
                            if (!actionConsumer.isDrained()) {
                                wake.poll(500L, TimeUnit.MILLISECONDS)
                                continue
                            }
                        }
                        val delay = execute(entry) { current() && !departed.get() }
                        if (!current() || round == null) break
                        if (delay != null) {
                            // Preserve the original business due time. Only a confirmed
                            // departure (or user stop) interrupts the local timed wait.
                            val due = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delay.coerceAtLeast(1L))
                            while (current() && !departed.get()) {
                                val left = due - System.nanoTime()
                                if (left <= 0L || wake.poll(left, TimeUnit.NANOSECONDS) == null) break
                            }
                        } else if (!departed.get()) wake.take()
                    }
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                } catch (_: RuntimeException) {
                    report("BUSINESS_WORKER_EXCEPTION", FactNature.FAULT)
                } finally {
                    try {
                        if (round != null) {
                            if (departed.get()) stopRound("ROUND_DEFERRED") else execute { false }
                        }
                    } finally {
                        synchronized(lock) {
                            if (departed.get()) completed = null
                            worker = null
                            launchLocked()
                        }
                    }
                }
            }, "private-messages-worker").apply { isDaemon = true }
            worker = next
            next.start()
        }

        val result = accessibility.subscribePageFacts(PageFactObserver { fact ->
            synchronized(lock) {
                if (!current()) return@synchronized
                latest = fact
                val departure = (round != null || completed != null) && when (fact) {
                    is AccessibilityReadResult.Rejected ->
                        fact.reason == ReadRejection.NOT_TARGET && fact.queryStage == "ROOT_IDENTITY"
                    else -> factPage(fact)?.let(::departureConfirmed) == true
                }
                if (departure) {
                    completed = null
                    departed.set(true)
                }
                if (worker == null) launchLocked() else wake.offer(Unit)
            }
        })
        val subscription = (result as? AccessibilityReadResult.Success)?.value
        if (subscription == null) {
            enabled.set(false)
            val reason = (result as? AccessibilityReadResult.Rejected)?.reason?.name ?: "UNAVAILABLE"
            report("PAGE_FACT_SUBSCRIPTION_$reason", FactNature.ANOMALY)
        }
        return AutoCloseable {
            enabled.set(false)
            subscription?.close()
            synchronized(lock) {
                latest = null
                worker?.interrupt()
            }
        }
    }

    fun execute(entry: PageSnapshot? = null, live: () -> Boolean): Long? {
        if (Looper.myLooper() == Looper.getMainLooper() || !busy.compareAndSet(false, true)) return null
        try {
            if (!live() || Thread.currentThread().isInterrupted) {
                stopRound()
                completed = null
                return null
            }
            val status = accessibility.status()
            if (round != null && !active(live)) stopRound()
            if (!usable(status)) return null
            // A cancelled scroll still belongs to the physical tool until its actual drain.
            if (round == null && !actionConsumer.isDrained()) return 500L
            if (round == null) {
                pending = null
                val first = entry?.takeIf { it.isCurrent(status) } ?: return null
                val rejection = admissionRejection(first)
                if (rejection != null) return if (rejection == "ADMISSION_IDLE") 30_000L else null
                requestedAfter = -1L
                requestedNotBefore = -1L
                round = first.finishedStatus
                roundIdentity = UUID.randomUUID().toString()
                report("ROUND_STARTED")
                traversal = Traversal()
                return if (drive(live, first)) 500L else if (round != null) 500L else 30_000L
            }
            val again = drive(live, entry)
            if (!active(live) && round != null) stopRound()
            return if (again || round != null) 500L else if (completed != null) 30_000L else null
        } finally {
            busy.set(false)
        }
    }

    private fun usable(status: AccessibilityStatus) =
        status.authorization == AccessibilityAuthorization.GRANTED && status.bound &&
            status.initialized && status.configurationApplied

    private fun samePlatform(expected: AccessibilityStatus, now: AccessibilityStatus) =
        usable(now) && expected.copy(windowRevision = now.windowRevision,
            windowTopologyRevision = now.windowTopologyRevision) == now

    private fun active(live: () -> Boolean) =
        !Thread.currentThread().isInterrupted && live() &&
            round?.let { samePlatform(it, accessibility.status()) } == true

    private fun current(live: () -> Boolean, page: PageSnapshot) =
        active(live) && page.isCurrent(accessibility.status())

    private fun factPage(fact: AccessibilityReadResult<PageSnapshot>): PageSnapshot? = when (fact) {
        is AccessibilityReadResult.Success -> fact.value
        is AccessibilityReadResult.Partial -> fact.value.takeIf {
            it.partialReason == fact.reason && fact.reason.isLocalTreeLimitation() && it.sampledRevisionsUnchanged
        }
        is AccessibilityReadResult.Rejected -> null
    }

    // Express only a missing version. The source owns collection and delivers
    // through the existing subscription; the same checkpoint cannot poll it.
    private fun requireFact(afterVersion: Long, notBeforeMillis: Long = -1L) {
        if (afterVersion <= requestedAfter && notBeforeMillis <= requestedNotBefore) return
        requestedAfter = maxOf(requestedAfter, afterVersion)
        requestedNotBefore = maxOf(requestedNotBefore, notBeforeMillis)
        accessibility.requirePageFact(requestedAfter, requestedNotBefore)
    }

    private fun report(reason: String, nature: FactNature = FactNature.NORMAL) {
        observe?.let { sink -> runCatching { sink(reason, nature.name, roundIdentity) } }
    }

    fun admissionRejection(page: PageSnapshot): String? {
        var reason = "INBOX_ANCHOR_STRUCTURE"
        val previous = completed
        fun unmatched(): String =
            if (reason != "INBOX_OTHER_TAB_CONFIRMED" && page.partialReason != null &&
                (page.sampledRevisionsUnchanged != true ||
                page.nodes.viewIdPresence("com.immomo.momo:id/recyclerview") != false)
            ) "ADMISSION_EVIDENCE_UNKNOWN" else reason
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
        val child: ConversationTransaction,
        val sourceVersion: Long
    ) {
        var receipt: ConversationResult? = null
    }

    private var flight: Flight? = null

    private fun list(page: PageSnapshot) = Inbox.read(page)

    private fun visits() = data.pendingVisits(id, "com.immomo.momo")

    /** Existing scroll checkpoint: physical receipt and fresh viewport evidence are separate. */
    internal class Pending(
        val pageVersion: Long,
        val actionId: String,
        val position: List<Pair<RowHint, ScreenBounds>>,
        val direction: VerticalSwipeDirection
    ) {
        val action = ActionStep()
        val status: GestureStatus? get() = action.status
        private var unchangedVersion: Long? = null
        private var unchangedAt = 0L

        fun needsConfirmation(page: PageSnapshot?): Boolean =
            page == null || !action.hasResultFact(page, pageVersion) ||
                unchangedVersion?.let { page.version <= it || page.capturedAtMillis - unchangedAt < 500L } == true

        fun confirmationAfter(page: PageSnapshot?): Long? {
            if (unchangedVersion != null && System.nanoTime() / 1_000_000L - unchangedAt < 500L) return null
            return maxOf(pageVersion, unchangedVersion ?: -1L, page?.version ?: -1L)
        }

        /** Called after the exact physical request drains and a fresh page is read. */
        fun check(inbox: Inbox): Decision? {
            val page = inbox.page
            if (!action.hasResultFact(page, pageVersion)) return Decision.Wait("SCROLL_RESULT_PENDING")
            val edge = if (direction == VerticalSwipeDirection.UP) inbox.bottom else inbox.top
            if (status == GestureStatus.NOT_DISPATCHED || position != inbox.position || edge) return null
            if (unchangedVersion == null) {
                unchangedVersion = page.version
                unchangedAt = page.capturedAtMillis
                return Decision.Wait("SCROLL_SETTLING")
            }
            if (page.version <= checkNotNull(unchangedVersion) || page.capturedAtMillis - unchangedAt < 500L)
                return Decision.Wait("SCROLL_SETTLING")
            // The channel is drained and two fresh views show no progress. End this round
            // without calling the action successful or replaying the old gesture.
            return Decision.Deferred("SCROLL_NO_PROGRESS",
                nature = if (status == GestureStatus.COMPLETED) FactNature.FAULT else FactNature.ANOMALY)
        }
    }

    @Volatile private var pending: Pending? = null

    private fun stopRound(reason: String = "ROUND_ABORTED") {
        if (roundIdentity != null) report(reason)
        roundIdentity = null
        round = null
        flight?.child?.execute { false }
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
        val p = Pending(page.version, action, inbox.position, next.direction)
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
        if (reason?.startsWith("SCROLL_") == true) report(reason, nature)
        val complete = !traversal.deferred && runCatching { visits().isEmpty() }.getOrDefault(false)
        completed = CompletedInbox(inbox)
        round = null
        report(if (complete) "ROUND_COMPLETE" else "ROUND_DEFERRED")
        roundIdentity = null
        return false
    }

    /** The inbox owns its traversal, the selected child, and the actual terminal result. */
    private fun drive(live: () -> Boolean, first: PageSnapshot? = null): Boolean {
        try {
            if (!active(live)) return false
            val visiting = flight
            if (visiting != null && first?.let(::departureConfirmed) == true) {
                stopRound("ROUND_DEFERRED")
                return false
            }
            if (visiting != null) {
                if (visiting.receipt == null) {
                    val result = visiting.child.execute { active(live) }
                    if (!result.finished) return false
                    visiting.receipt = result
                }
                val receipt = checkNotNull(visiting.receipt)
                if (!active(live)) return false
                val page = first?.takeIf { current(live, it) && it.version > visiting.sourceVersion }
                if (page == null && receipt.returnedToParent) {
                    requireFact(visiting.sourceVersion)
                    return false
                }
                if (page == null || !Inbox.matches(page) || !current(live, page)) {
                    if (!receipt.returnedToParent || page?.let(::departureConfirmed) == true) {
                        // No inbox proof: defer this round and retain the durable visit.
                        stopRound("ROUND_DEFERRED")
                    }
                    return false
                }
                if (receipt.returnedToParent &&
                    receipt.outcome in setOf(ConversationOutcome.SENT, ConversationOutcome.ALREADY_COMPLETED, ConversationOutcome.NO_REPLY)
                ) {
                    val cleared = runCatching {
                        val actual = visits().singleOrNull { it.taskId == visiting.visit.taskId }
                        actual == null || data.clearVisit(actual, completed = true)
                    }.getOrDefault(false)
                    if (!cleared) traversal.defer()
                } else traversal.defer()
                if (!current(live, page) || !traversal.returned(visiting.selection.hint)) return false
                flight = null
                return true
            }

            val supplied = first?.takeIf { current(live, it) }
            val scroll = pending
            val needsProof = if (scroll != null)
                scroll.status != null && actionConsumer.isDrained() && scroll.needsConfirmation(supplied)
            else traversal.needsConfirmation(supplied)
            if (needsProof) {
                val after = if (scroll != null) scroll.confirmationAfter(supplied) else traversal.confirmationAfter(supplied)
                after?.let { requireFact(it, scroll?.action?.resultNotBeforeMillis ?: -1L) }
                return false
            }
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
                            if (!runCatching { data.clearVisit(visit) }.getOrDefault(false)) traversal.defer()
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
                    { freshPage -> list(freshPage)?.takeIf {
                        matched == null || it.uniqueNickname(selected.hint.name)
                    }?.let { locateSelectedRow(selected, it) }?.let { row ->
                        row.target?.let { ConversationEntry.Selection(it, row.avatar) }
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
            val started = Flight(selected, visit, child, page.version)
            flight = started
            val result = child.execute { active(live) }
            if (result.finished) started.receipt = result
            return true
        } catch (_: RuntimeException) {
            report("PRIVATE_EXECUTION_UNCONFIRMED", FactNature.ANOMALY)
            return false
        }
    }

}
