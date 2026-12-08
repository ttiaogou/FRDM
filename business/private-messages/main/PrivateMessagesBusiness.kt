package com.freedom.business.privatemessages

import android.os.Looper
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.conversation.api.ConversationData
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationOutcome
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageMode
import com.freedom.transactions.message.MessageRequest
import java.util.concurrent.atomic.AtomicBoolean
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.*
import java.util.UUID

/** The list badge is not the number of proven formal incoming chat messages. */
class SessionSelection internal constructor(
    internal val hint: RowHint,
    val unreadCount: Int?,
    val fire: Boolean,
    internal val badge: Badge,
    internal var visit: VisitCheckpoint?,
    internal val historical: Boolean
) {
    val peerName get() = hint.name
    internal val taskId = visit?.taskId ?: UUID.randomUUID().toString()
    internal val newVisit = visit == null
}

private sealed interface PrivateMessagesStep {
    data class Waiting(
        val reason: String
    ) : PrivateMessagesStep

    data class Scrolling(
        val direction: VerticalSwipeDirection
    ) : PrivateMessagesStep

    data class Selected(
        val selection: SessionSelection
    ) : PrivateMessagesStep

    data class ChildReturned(
        val outcome: ConversationOutcome
    ) : PrivateMessagesStep

    data object DetailStarted : PrivateMessagesStep

    data class RoundComplete(val inbox: Inbox) : PrivateMessagesStep
}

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

    data object Done : Decision
}

private fun scope(inbox: Inbox): List<Any> =
    listOf(
        inbox.page.generation, inbox.page.connectionGeneration,
        inbox.page.configurationGeneration, inbox.page.window
    )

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
    private val observed = HashSet<RowHint>()
    private val unresolved = HashSet<RowHint>()
    private val attempted = HashSet<RowHint>()
    private var selected: RowHint? = null
    private var selectedVisit: String? = null
    private val attemptedHistory = HashSet<String>()
    private val seenNames = HashSet<String>()
    private val historyObserved = HashSet<RowHint>()
    private val incompleteHistoryRows = HashSet<RowHint>()
    private var historyCoverageLost = false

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

    fun reposition() {
        phase = Phase.SEEK_READ_BOUNDARY
        observed.clear();
        unresolved.clear();
        mark = null
        seenNames.clear();
        historyObserved.clear();
        incompleteHistoryRows.clear();
        historyCoverageLost = false
    }

    fun returned(hint: RowHint): Boolean {
        if (selected != hint) return false
        attempted += hint
        selectedVisit?.let { attemptedHistory += it }
        selectedVisit = null
        selected = null
        mark = null
        return true
    }

    fun next(
        inbox: Inbox,
        history: List<VisitCheckpoint> = emptyList()
    ): Decision {
        if (selected != null) return Decision.Wait("CHILD_RETURN_PENDING")
        if (phase == Phase.DONE) return Decision.Done
        if (!inbox.hasFullRow) return Decision.Wait("LIST_USER_EVIDENCE_UNAVAILABLE")
        if (phase == Phase.HISTORY_DOWN) return historical(inbox, history)
        if (phase == Phase.SEEK_READ_BOUNDARY) {
            val boundary = when {
                inbox.allRead -> "READ_PAGE"
                inbox.bottom -> "PHYSICAL_BOTTOM"
                else -> null
            }
            if (boundary != null) {
                if (!stable(inbox, boundary)) return Decision.Wait("BOUNDARY_CONFIRMATION_PENDING")
                phase = Phase.SCAN_UP
            } else {
                mark = null
                return scroll(inbox, VerticalSwipeDirection.UP)
            }
        }
        if (observed.size + unresolved.size + attempted.size >= 4096)
            return Decision.Wait("ROUND_EVIDENCE_LIMIT")
        val duplicates = inbox.duplicates
        for (row in inbox.rows) {
            if (row.hint in duplicates) {
                unresolved += row.hint
            } else if (row.full && row.badge.status != Unread.UNKNOWN) {
                observed += row.hint
                unresolved.remove(row.hint)
            } else if (row.hint !in observed || row.full) {
                unresolved += row.hint
            }
        }
        val candidate = inbox.rows.asReversed().firstOrNull {
            it.full &&
                it.target != null &&
                it.badge.status == Unread.UNREAD &&
                it.hint !in duplicates &&
                it.hint !in attempted
        }
        if (candidate != null) {
            mark = null
            selected = candidate.hint
            val old = history.filter {
                it.rowKey == candidate.hint.rowKey &&
                    it.nameKey == candidate.hint.nameKey &&
                    it.unreadCount == candidate.badge.count
            }
            if (old.size > 1) {
                attempted += candidate.hint
                selected = null
                return Decision.Wait("VISIT_HINT_AMBIGUOUS")
            }
            return Decision.Select(candidate, old.singleOrNull())
        }
        if (inbox.anonymous) return Decision.Wait("UNRESOLVED_LIST_STRUCTURE")
        if (inbox.rows.any { it.full && it.badge.status == Unread.UNREAD && it.hint !in attempted })
            return Decision.Wait("UNREAD_ROW_NOT_ACTIONABLE")
        if (inbox.top) {
            if (unresolved.isNotEmpty()) return Decision.Wait("UNRESOLVED_UNREAD_EVIDENCE")
            if (!stable(inbox, "PHYSICAL_TOP")) return Decision.Wait("TOP_CONFIRMATION_PENDING")
            if (history.isNotEmpty()) {
                phase = Phase.HISTORY_DOWN
                seenNames.clear();
                historyObserved.clear();
                incompleteHistoryRows.clear();
                historyCoverageLost = false
                return historical(inbox, history)
            }
            phase = Phase.DONE
            return Decision.Done
        }
        mark = null
        return scroll(inbox, VerticalSwipeDirection.DOWN)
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
        if (seenNames.size + historyObserved.size + incompleteHistoryRows.size >= 4096)
            return Decision.Wait("HISTORY_EVIDENCE_LIMIT")
        if (inbox.anonymous) historyCoverageLost = true
        val duplicates = inbox.duplicates
        for (row in inbox.rows) {
            seenNames += row.hint.nameKey
            if (row.full && row.badge.status != Unread.UNKNOWN && row.hint !in duplicates) {
                historyObserved += row.hint
                incompleteHistoryRows.remove(row.hint)
            } else if (row.full || row.hint !in historyObserved) incompleteHistoryRows += row.hint
        }
        for (row in inbox.rows) {
            if (!row.full || row.target == null || row.badge.status == Unread.UNKNOWN || row.hint in duplicates) continue
            val matches = remaining.filter { v ->
                v.nameKey == row.hint.nameKey &&
                    (v.rowKey == row.hint.rowKey || v.contactId != null)
            }
            val v = matches.singleOrNull() ?: continue
            // Same-name fallback is allowed only for an already verified contact. The
            // detail transaction must independently recapture and compare that contact ID.
            val candidates = inbox.rows.filter { r ->
                r.hint.nameKey == v.nameKey &&
                    (r.hint.rowKey == v.rowKey || v.contactId != null)
            }
            if (candidates.size != 1) continue
            selected = row.hint
            selectedVisit = v.taskId
            mark = null
            return Decision.Select(row, v, true)
        }
        if (inbox.bottom) {
            if (!stable(inbox, "HISTORY_BOTTOM")) return Decision.Wait("HISTORY_BOTTOM_CONFIRMATION_PENDING")
            phase = Phase.DONE
            // A complete uninterrupted scan can retire an absent remembered locator.
            // This never deletes the contact, reply task, or send receipt; if a renamed
            // contact reappears as a new unread row the shared data owner still protects it.
            val absent = if (!historyCoverageLost && incompleteHistoryRows.isEmpty())
                remaining.filter { it.nameKey !in seenNames } else emptyList()
            return Decision.HistoryExhausted(absent)
        }
        mark = null
        return scroll(inbox, VerticalSwipeDirection.UP)
    }

    private fun scroll(
        inbox: Inbox,
        direction: VerticalSwipeDirection
    ): Decision {
        val available = if (direction == VerticalSwipeDirection.UP) inbox.list.canScrollForward
        else inbox.list.canScrollBackward
        val b = inbox.scrollRegion ?: return Decision.Wait("SCROLL_REGION_UNAVAILABLE")
        return if (available == true || available == null && inbox.list.scrollable) Decision.Scroll(direction, b)
        else Decision.Wait("SCROLL_CAPABILITY_UNCONFIRMED")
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

/** Admission is solely the verified inbox page. The runtime invokes the worker step;
 * this business owns neither account management nor a scheduler. */
class PrivateMessagesBusiness(
    private val runtime: PublicRuntime,
    private val data: ConversationData,
    private val createConversation: (ConversationEntry, MessageRequest) -> ConversationTransaction
) : RuntimeBusiness {
    override val id = "private-messages"
    override val needsPageText = true
    override val automatic = true

    @Volatile private var completed: CompletedInbox? = null
    // The existing serial business worker records whether a completed traversal deferred any item.
    private var roundDeferred = false

    override fun runStep(lease: OperationLease): Boolean = data.withDiagnosticScope(lease.diagnosticScope) {
        when (val step = drive(lease)) {
            is PrivateMessagesStep.RoundComplete -> {
                // Publish the completed observation before release wakes the scheduler.
                // A scan's end never confirms an unfinished send.
                completed = CompletedInbox(step.inbox)
                val outcome = if (!roundDeferred && runCatching { visits().isEmpty() }.getOrDefault(false))
                    RuntimeRoundOutcome.COMPLETE else RuntimeRoundOutcome.DEFERRED
                runtime.release(lease, outcome)
                false
            }
            is PrivateMessagesStep.Scrolling, is PrivateMessagesStep.ChildReturned,
            PrivateMessagesStep.DetailStarted -> true
            is PrivateMessagesStep.Waiting, is PrivateMessagesStep.Selected -> false
        }
    }

    override fun canAdmit(page: PageSnapshot): Boolean = admissionRejection(page) == null

    override fun admissionRejection(page: PageSnapshot): String? {
        var reason = "INBOX_ANCHOR_STRUCTURE"
        val previous = completed
        if (previous == null) return if (Inbox.matches(page) { reason = it }) null else reason
        val inbox = Inbox.read(page) { reason = it } ?: return reason
        return if (previous.shouldRescan(inbox)) null else "ADMISSION_IDLE"
    }

    override fun onPage(snapshot: PageSnapshot) = Unit

    private var lease: OperationLease? = null
    private var traversal = Traversal()
    private var selection: SessionSelection? = null
    private val driving = AtomicBoolean(false)

    private class Flight(
        val root: OperationLease,
        val owner: ChildAuthorization,
        val selection: SessionSelection,
        val visit: VisitCheckpoint,
        val child: ConversationTransaction,
        val origin: List<RowHint>
    ) {
        @Volatile var receipt: ChildResult? = null
    }

    @Volatile private var flight: Flight? = null

    private fun list(page: PageSnapshot) = Inbox.read(page)

    private fun visits() = data.pendingVisits(id, "com.immomo.momo")

    private fun fresh() = (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value

    private class Pending(
        val lease: OperationLease,
        val pageVersion: Long,
        val actionId: String,
        val position: List<Pair<RowHint, ScreenBounds>>,
        val direction: VerticalSwipeDirection
    ) {
        var status: GestureStatus? = null
        var drained = false
        var unchangedVersion: Long? = null
        var unchangedAt = 0L
    }

    private var pending: Pending? = null

    @Synchronized override fun onActionResult(receipt: RuntimeActionReceipt) {
        val p = pending ?: return
        if (receipt.authorization === p.lease &&
            receipt.pageVersion == p.pageVersion &&
            receipt.result.id == p.actionId
        ) {
            p.status = receipt.result.status
            if (receipt.result.status != GestureStatus.UNKNOWN) p.drained = true
        }
    }

    @Synchronized override fun onActionChannelReleased(actionId: String) {
        pending?.takeIf { it.actionId == actionId }?.drained = true
    }

    /** Called on the process worker with the runtime's current immutable page evidence. */
    @Synchronized private fun advance(
        auth: OperationLease,
        page: PageSnapshot,
        history: List<VisitCheckpoint>
    ): PrivateMessagesStep {
        if (auth.businessId != id ||
            auth.generation != page.generation ||
            !runtime.isCurrent(auth) ||
            !runtime.isPageCurrent(auth, page)
        )
            return PrivateMessagesStep.Waiting("CURRENT_AUTHORIZATION_REQUIRED")
        if (lease !== auth) {
            lease = auth;
            traversal = Traversal();
            roundDeferred = false
            pending = null;
            selection = null
        }
        val inbox = list(page) ?: return PrivateMessagesStep.Waiting("LIST_UNCONFIRMED")
        pending?.let { p ->
            if (!p.drained || p.status == null || page.version <= p.pageVersion)
                return PrivateMessagesStep.Waiting("SCROLL_RESULT_PENDING")
            val edge = if (p.direction == VerticalSwipeDirection.UP) inbox.bottom else inbox.top
            if (p.status != GestureStatus.NOT_DISPATCHED && p.position == inbox.position && !edge) {
                if (p.status != GestureStatus.COMPLETED)
                    return PrivateMessagesStep.Waiting("SCROLL_NO_PROGRESS_RECHECK")
                if (p.unchangedVersion == null) {
                    p.unchangedVersion = page.version;
                    p.unchangedAt = page.capturedAtMillis
                    return PrivateMessagesStep.Waiting("SCROLL_SETTLING")
                }
                if (page.version <= checkNotNull(p.unchangedVersion) ||
                    page.capturedAtMillis - p.unchangedAt < 500L
                )
                    return PrivateMessagesStep.Waiting("SCROLL_SETTLING")
                // A terminal physical completion plus stable, unchanged viewport permits a
                // fresh authorized scroll. Unknown dispatches are never blindly replayed.
            }
            pending = null
            if (p.status != GestureStatus.NOT_DISPATCHED &&
                p.position != inbox.position &&
                p.position.none { old -> inbox.position.any { it.first == old.first } }
            ) {
                traversal.reposition()
                return PrivateMessagesStep.Waiting("VIEWPORT_CONTINUITY_LOST")
            }
        }
        selection?.let { return PrivateMessagesStep.Selected(it) }
        return when (val next = traversal.next(inbox, history)) {
            is Decision.Wait -> {
                if (next.reason == "VISIT_HINT_AMBIGUOUS") roundDeferred = true
                PrivateMessagesStep.Waiting(next.reason)
            }
            is Decision.Select -> {
                val result = SessionSelection(
                    next.row.hint,
                    if (next.historical) next.visit?.unreadCount else next.row.badge.count,
                    next.row.fire, next.row.badge, next.visit, next.historical
                )
                selection = result
                PrivateMessagesStep.Selected(result)
            }
            is Decision.Scroll -> {
                val coordinates = runtime.gestureCoordinates(auth, page)
                    ?: return PrivateMessagesStep.Waiting("GESTURE_COORDINATES_UNAVAILABLE")
                val b = next.bounds
                val action = UUID.randomUUID().toString()
                pending = Pending(auth, page.version, action, inbox.position, next.direction)
                val request = GestureIntentRequest(
                    action,
                    GestureIntent.VerticalSwipe(ScreenRect(b.left, b.top, b.right, b.bottom), next.direction, 520L),
                    GestureExecutionContext(coordinates), "private-list-scroll"
                )
                when (runtime.submitAction(auth, page.version, request)) {
                    is ActionResult.Submitted -> PrivateMessagesStep.Scrolling(next.direction)
                    is ActionResult.Rejected -> {
                        pending = null
                        PrivateMessagesStep.Waiting("SCROLL_NOT_DISPATCHED")
                    }
                }
            }
            is Decision.HistoryExhausted -> {
                for (visit in next.absent) {
                    if (!runtime.isCurrent(auth) ||
                        !runtime.isPageCurrent(auth, page) ||
                        !runCatching { data.clearVisit(visit) }.getOrDefault(false)
                    ) {
                        traversal.reposition()
                        return PrivateMessagesStep.Waiting("HISTORY_ABSENCE_NOT_COMMITTED")
                    }
                }
                PrivateMessagesStep.RoundComplete(inbox)
            }
            Decision.Done -> PrivateMessagesStep.RoundComplete(inbox)
        }
    }

    /** Relocate the selected row from new evidence; do not retain its old node/coordinates. */
    @Synchronized private fun locateSelectedRow(
        current: SessionSelection,
        page: PageSnapshot
    ): NodeSnapshot? {
        if (selection !== current) return null
        val inbox = list(page) ?: return null
        return inbox.rows
            .singleOrNull { it.hint == current.hint }
            ?.takeIf {
                it.full &&
                    it.badge == current.badge &&
                    (current.historical || it.badge.status == Unread.UNREAD)
            }?.target
    }

    /** Only the direct child's confirmed return can advance the selected row. */
    @Synchronized private fun returned(
        auth: OperationLease,
        current: SessionSelection,
        page: PageSnapshot
    ): Boolean {
        if (lease !== auth ||
            selection !== current ||
            !runtime.isCurrent(auth) ||
            !runtime.isPageCurrent(auth, page) ||
            !Inbox.matches(page)
        ) return false
        if (!traversal.returned(current.hint)) return false
        selection = null
        return true
    }

    /** Actual PM-03 entry: list operation -> write-ahead visit -> child authorization -> same
     * public detail transaction -> confirmed parent return. Call serially on the host worker. */
    private fun drive(auth: OperationLease): PrivateMessagesStep {
        if (Looper.myLooper() == Looper.getMainLooper() || !driving.compareAndSet(false, true))
            return PrivateMessagesStep.Waiting("WORKER_OR_INVOCATION_BUSY")
        try {
            if (auth.businessId != id) return PrivateMessagesStep.Waiting("CURRENT_AUTHORIZATION_REQUIRED")
            val active = flight
            if (active != null) {
                if (active.root !== auth) {
                    if (!runtime.isCurrent(auth)) return PrivateMessagesStep.Waiting("CHILD_AUTHORIZATION_UNAVAILABLE")
                    flight = null // old visit stays durable; never reuse an old child in a new lease
                } else {
                    if (active.receipt == null || !runtime.isCurrent(auth)) active.child.execute(active.owner)
                    val receipt = active.receipt
                        ?: return PrivateMessagesStep.Waiting("DETAIL_EXECUTION_PENDING")
                    if (!receipt.returnedToParent || !runtime.isCurrent(auth))
                        return PrivateMessagesStep.Waiting("DETAIL_RETURN_PENDING")
                    val page = fresh() ?: return PrivateMessagesStep.Waiting("PARENT_LIST_RECHECK")
                    val parent = list(page) ?: return PrivateMessagesStep.Waiting("PARENT_LIST_RECHECK")
                    if (!runtime.isPageCurrent(auth, page))
                        return PrivateMessagesStep.Waiting("PARENT_LIST_RECHECK")
                    val outcome = active.child.resultFor(active.owner)?.outcome
                        ?: return PrivateMessagesStep.Waiting("DETAIL_RESULT_UNAVAILABLE")
                    if (receipt.status == ChildResult.Status.COMPLETED &&
                        outcome in setOf(ConversationOutcome.SENT, ConversationOutcome.ALREADY_COMPLETED)
                    ) {
                        val actual = visits().singleOrNull { it.taskId == active.visit.taskId }
                        if (actual != null && !data.clearVisit(actual))
                            return PrivateMessagesStep.Waiting("VISIT_COMPLETION_NOT_COMMITTED")
                    } else roundDeferred = true
                    if (!returned(auth, active.selection, page))
                        return PrivateMessagesStep.Waiting("PARENT_LIST_RECHECK")
                    if (active.origin.none { hint -> parent.rows.any { it.hint == hint } })
                        traversal.reposition()
                    flight = null
                    return PrivateMessagesStep.ChildReturned(outcome)
                }
            }
            if (!runtime.isCurrent(auth)) return PrivateMessagesStep.Waiting("CURRENT_AUTHORIZATION_REQUIRED")
            val page = fresh() ?: return PrivateMessagesStep.Waiting("LIST_UNCONFIRMED")
            val history = visits()
            val step = advance(auth, page, history)
            if (step !is PrivateMessagesStep.Selected) return step
            val selected = step.selection
            val count = selected.unreadCount
            if (count == null || count !in 1..48) {
                // No guessed unread count; continue other rows and observe this row next round.
                if (traversal.returned(selected.hint)) selection = null
                roundDeferred = true
                return PrivateMessagesStep.Waiting("UNREAD_COUNT_UNAVAILABLE")
            }
            if (locateSelectedRow(selected, page) == null) {
                // The child has not been authorized; only a new, never-dispatched intent
                // from this selection may be retracted. Historical evidence is retained.
                if (selected.newVisit) {
                    val saved = history.singleOrNull { it.taskId == selected.taskId }
                    if (saved != null && saved.contactId == null && !data.clearVisit(saved))
                        return PrivateMessagesStep.Waiting("VISIT_RETRACTION_PENDING")
                }
                traversal.returned(selected.hint);
                roundDeferred = true
                selection = null;
                traversal.reposition()
                return PrivateMessagesStep.Waiting("SELECTED_ROW_CHANGED")
            }
            val visit = selected.visit ?: data
                .rememberVisit(
                    VisitCheckpoint(
                        id, "com.immomo.momo",
                        selected.taskId, selected.hint.nameKey, selected.hint.rowKey, count
                    )
                ).also { selected.visit = it }
            if (!runtime.isPageCurrent(auth, page))
                return PrivateMessagesStep.Waiting("SELECTED_ROW_RECHECK")
            // The original exact row hint and saved unread count can recover a visit that
            // stopped before task creation; the detail still verifies the peer and unread tail.
            // Changed row evidence only authorizes recovery of an existing durable task.
            val resumeOnly = selected.historical && visit.rowKey != selected.hint.rowKey
            val request = MessageRequest(visit.replyTaskId ?: visit.taskId, MessageMode.Generated(count, true), resumeOnly)
            val entry = ConversationEntry(
                selected.peerName, visit.contactId,
                { Inbox.matches(it) },
                { locateSelectedRow(selected, it) },
                { contact ->
                    data.bindVisit(visit, contact);
                    Unit
                }
            )
            val child = createConversation(entry, request)
            var holder: Flight? = null
            val childAuth = runtime.authorizeChild(auth, page.version, child) { owner, result ->
                val current = checkNotNull(holder)
                check(owner === current.owner && result.returnedToParent)
                current.receipt = result
            } ?: return PrivateMessagesStep.Waiting("DETAIL_AUTHORIZATION_PENDING")
            val started = Flight(
                auth, childAuth, selected, visit, child,
                checkNotNull(list(page)).rows.map { it.hint }
            )
            holder = started
            flight = started
            child.execute(childAuth)
            return PrivateMessagesStep.DetailStarted
        } catch (_: RuntimeException) {
            return PrivateMessagesStep.Waiting("VISIT_OR_DETAIL_RECHECK")
        } finally {
            driving.set(false)
        }
    }

}
