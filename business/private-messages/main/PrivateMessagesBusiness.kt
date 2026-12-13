package com.freedom.business.privatemessages

import android.os.Looper
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.conversation.api.ConversationVisits
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.conversation.api.Badge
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
import com.freedom.runtime.api.*
import java.util.UUID

/** Selected row and its durable visit intent have one owner: this traversal. */
internal class SessionSelection(
    val hint: RowHint,
    val badge: Badge,
    var visit: VisitCheckpoint?,
    val historical: Boolean
) {
    val unreadCount get() = if (historical) visit?.unreadCount else badge.count
    val taskId = visit?.taskId ?: UUID.randomUUID().toString()
    val newVisit = visit == null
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

    data class Deferred(val reason: String, val nature: RuntimeFactNature = RuntimeFactNature.NORMAL) : Decision

    data object Done : Decision
}

private fun scope(inbox: Inbox): List<Any> =
    listOf(
        inbox.page.generation, inbox.page.connectionGeneration,
        inbox.page.configurationGeneration, inbox.page.window
    )

private fun scrollDecision(
    inbox: Inbox,
    direction: VerticalSwipeDirection
): Decision {
    val available = if (direction == VerticalSwipeDirection.UP) inbox.list.canScrollForward
    else inbox.list.canScrollBackward
    val b = inbox.scrollRegion ?: return Decision.Deferred("SCROLL_REGION_UNAVAILABLE")
    return if (available == true || available == null && inbox.list.scrollable) Decision.Scroll(direction, b)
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
        selection = SessionSelection(row.hint, row.badge, visit, historical)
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
                    it.nameKey == candidate.hint.nameKey &&
                    it.unreadCount == candidate.badge.count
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

/** Admission is solely the verified inbox page. The runtime invokes the worker step;
 * this business owns neither account management nor a scheduler. */
fun createPrivateMessagesBusiness(
    runtime: PublicRuntime,
    data: ConversationVisits,
    createConversation: (ConversationEntry, MessageRequest) -> ConversationTransaction
): RuntimeBusiness = PrivateMessagesBusiness(runtime, data, createConversation)

internal class PrivateMessagesBusiness(
    private val runtime: PublicRuntime,
    private val data: ConversationVisits,
    private val createConversation: (ConversationEntry, MessageRequest) -> ConversationTransaction
) : RuntimeBusiness {
    override val id = "private-messages"
    override val needsPageText = true

    @Volatile private var completed: CompletedInbox? = null

    override fun execute(lease: OperationLease): Long? =
        if (drive(lease)) 500L else null

    override fun admissionRejection(page: PageSnapshot): String? {
        var reason = "INBOX_ANCHOR_STRUCTURE"
        val previous = completed
        fun unmatched(): String =
            if (reason != "INBOX_OTHER_TAB_CONFIRMED" && page.partialReason != null &&
                (page.sampledRevisionsUnchanged != true ||
                page.nodes.viewIdPresence("com.immomo.momo:id/recyclerview") != false)
            ) RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN else reason
        if (previous == null) return if (Inbox.matches(page) { reason = it }) null else unmatched()
        val inbox = Inbox.read(page) { reason = it }
        if (inbox == null) {
            // Known ownership with temporarily unavailable row evidence is not
            // a positive rescan decision and not exclusion of this business.
            return if (Inbox.matches(page) { reason = it }) "ADMISSION_IDLE" else unmatched()
        }
        return if (previous.shouldRescan(inbox)) null else "ADMISSION_IDLE"
    }


    private var lease: OperationLease? = null
    private var traversal = Traversal()

    private class Flight(
        val owner: ChildAuthorization,
        val selection: SessionSelection,
        val visit: VisitCheckpoint,
        val child: ConversationTransaction
    ) {
        @Volatile var receipt: ChildResult? = null
    }

    private var flight: Flight? = null

    private fun list(page: PageSnapshot) = Inbox.read(page)

    private fun visits() = data.pendingVisits(id, "com.immomo.momo")

    private fun fresh() = when (val result = runtime.refreshPage()) {
        is AccessibilityReadResult.Success -> result.value
        is AccessibilityReadResult.Partial -> result.value
        is AccessibilityReadResult.Rejected -> null
    }

    /** Existing scroll checkpoint: physical receipt and fresh viewport evidence are separate. */
    internal class Pending(
        val pageVersion: Long,
        val actionId: String,
        val position: List<Pair<RowHint, ScreenBounds>>,
        val direction: VerticalSwipeDirection
    ) {
        var status: GestureStatus? = null
        private var unchangedVersion: Long? = null
        private var unchangedAt = 0L

        /** Called only after runtime.isPageCurrent confirms the physical channel is free. */
        fun check(inbox: Inbox): Decision? {
            val page = inbox.page
            if (page.version <= pageVersion) return Decision.Wait("SCROLL_RESULT_PENDING")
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
                nature = if (status == GestureStatus.COMPLETED) RuntimeFactNature.FAULT else RuntimeFactNature.ANOMALY)
        }
    }

    private var pending: Pending? = null

    @Synchronized override fun onActionResult(receipt: RuntimeActionReceipt) {
        val p = pending ?: return
        if (receipt.authorization === lease && receipt.pageVersion == p.pageVersion &&
            receipt.result.id == p.actionId
        ) {
            p.status = receipt.result.status
        }
    }

    @Synchronized private fun reset(auth: OperationLease) {
        lease = auth
        traversal = Traversal()
        pending = null
        flight = null
    }

    @Synchronized private fun settleScroll(inbox: Inbox): Decision? {
        val p = pending ?: return null
        val result = p.check(inbox)
        if (result is Decision.Wait) return result
        pending = null
        if (p.status != GestureStatus.NOT_DISPATCHED && p.position != inbox.position &&
            p.position.none { old -> inbox.position.any { it.first == old.first } }
        ) traversal.coverageInterrupted()
        return result
    }

    @Synchronized private fun submitScroll(auth: OperationLease, inbox: Inbox, next: Decision.Scroll): Boolean {
        val page = inbox.page
        val coordinates = runtime.gestureCoordinates(auth, page) ?: return false
        val b = next.bounds
        val action = UUID.randomUUID().toString()
        pending = Pending(page.version, action, inbox.position, next.direction)
        val request = GestureIntentRequest(
            action,
            GestureIntent.VerticalSwipe(ScreenRect(b.left, b.top, b.right, b.bottom), next.direction, 520L),
            GestureExecutionContext(coordinates), "private-list-scroll"
        )
        val result = runtime.submitAction(auth, page.version, request) { fresh ->
            list(fresh)?.let { scrollDecision(it, next.direction) as? Decision.Scroll }?.bounds
        }
        return when (result) {
            is ActionResult.Submitted -> true
            is ActionResult.SubmissionUnknown -> false
            is ActionResult.Rejected -> {
                pending = null
                false
            }
        }
    }

    /** Do not retain old nodes/coordinates. Reuse the already parsed current snapshot. */
    private fun locateSelectedRow(current: SessionSelection, inbox: Inbox): InboxRow? {
        // The selected immutable row identity is bound to the issued child authority.
        // Do not read the mutable traversal from the gesture dispatch thread.
        return inbox.rows.singleOrNull { it.hint == current.hint }
            ?.takeIf {
                it.full && it.target != null && it.badge == current.badge &&
                    (current.historical || it.badge.status == Unread.UNREAD)
            }
    }

    private fun finishRound(auth: OperationLease, inbox: Inbox, reason: String? = null,
                            nature: RuntimeFactNature = RuntimeFactNature.NORMAL): Boolean {
        if (reason != null) traversal.defer()
        if (!runtime.isPageCurrent(auth, inbox.page)) return false
        if (reason?.startsWith("SCROLL_") == true)
            runtime.reportPageFact(auth, reason, nature)
        val outcome = if (!traversal.deferred && runCatching { visits().isEmpty() }.getOrDefault(false))
            RuntimeRoundOutcome.COMPLETE else RuntimeRoundOutcome.DEFERRED
        val previous = completed
        completed = CompletedInbox(inbox)
        if (!runtime.release(auth, outcome)) completed = previous
        return false
    }

    /** The runtime owns serial execution; the main business owns only its current work. */
    private fun drive(auth: OperationLease): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper() || auth.businessId != id) return false
        try {
            val newlyAdmitted = lease !== auth
            if (newlyAdmitted) {
                if (!runtime.isCurrent(auth)) return false
                reset(auth)
            }
            val active = flight
            if (active != null) {
                if (active.receipt == null || !runtime.isCurrent(auth)) active.child.execute(active.owner)
                val receipt = active.receipt ?: return false
                if (!runtime.isCurrent(auth)) return false
                val page = fresh()
                if (page == null || !Inbox.matches(page) || !runtime.isPageCurrent(auth, page)) {
                    if (!receipt.returnedToParent && runtime.release(auth, RuntimeRoundOutcome.DEFERRED)) {
                        // No inbox proof: relinquish the round, retain the visit, never guess a navigation action.
                        flight = null
                    }
                    return false
                }
                val outcome = active.child.resultFor(active.owner)?.outcome
                if (receipt.returnedToParent && receipt.status == ChildResult.Status.COMPLETED &&
                    outcome in setOf(ConversationOutcome.SENT, ConversationOutcome.ALREADY_COMPLETED, ConversationOutcome.NO_REPLY)
                ) {
                    // A failed cleanup preserves the durable visit for later recovery.
                    val cleared = runCatching {
                        val actual = visits().singleOrNull { it.taskId == active.visit.taskId }
                        actual == null || data.clearVisit(actual, completed = true)
                    }.getOrDefault(false)
                    if (!cleared) traversal.defer()
                } else traversal.defer()
                if (!runtime.isPageCurrent(auth, page) ||
                    !traversal.returned(active.selection.hint)) return false
                flight = null
                return true
            }

            if (!runtime.isCurrent(auth)) return false
            val page = (if (newlyAdmitted) runtime.currentPage(auth) else null) ?: fresh() ?: return false
            val inbox = list(page) ?: return false
            if (!runtime.isPageCurrent(auth, page)) return false
            when (val settled = settleScroll(inbox)) {
                is Decision.Wait -> return false
                is Decision.Deferred -> return finishRound(auth, inbox, settled.reason, settled.nature)
                else -> Unit
            }
            val history = try { visits() } catch (_: RuntimeException) {
                return finishRound(auth, inbox, "VISITS_UNAVAILABLE")
            }
            if (traversal.selection == null) {
                when (val next = traversal.next(inbox, history)) {
                    is Decision.Wait -> return false
                    is Decision.Deferred -> return finishRound(auth, inbox, next.reason, next.nature)
                    is Decision.Scroll -> return submitScroll(auth, inbox, next)
                    is Decision.HistoryExhausted -> {
                        for (visit in next.absent) {
                            if (!runtime.isPageCurrent(auth, page)) {
                                traversal.defer()
                                break
                            }
                            // A retained obligation defers this round, not the cleanup
                            // of other independently absent locators.
                            if (!runCatching { data.clearVisit(visit) }.getOrDefault(false)) traversal.defer()
                        }
                        return finishRound(auth, inbox)
                    }
                    Decision.Done -> return finishRound(auth, inbox)
                    is Decision.Select -> Unit
                }
            }
            val selected = checkNotNull(traversal.selection)
            val count = selected.unreadCount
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
                    VisitCheckpoint(id, "com.immomo.momo", selected.taskId, selected.hint.nameKey, selected.hint.rowKey, count)
                ).also { selected.visit = it }
            } catch (_: RuntimeException) {
                traversal.returned(selected.hint)
                traversal.defer()
                return true
            }
            if (!runtime.isPageCurrent(auth, page)) return false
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
                    MessageMode.Generated(count, true, selected.hint.preview.takeIf { count == null }),
                    resumeOnly
                )
                val entry = ConversationEntry(
                    selected.hint.name, visit.contactId,
                    { Inbox.matches(it) },
                    { freshPage -> list(freshPage)?.takeIf {
                        matched == null || it.uniqueNickname(selected.hint.name)
                    }?.let { locateSelectedRow(selected, it)?.target } },
                    { freshPage -> list(freshPage)?.let { locateSelectedRow(selected, it)?.avatar } },
                    { contact ->
                        data.bindVisit(visit, contact)
                        data.rememberIdentity(visit.platform, selected.hint.name, contact)
                    },
                    matchedContactId = matched
                )
                createConversation(entry, request)
            } catch (_: RuntimeException) {
                traversal.returned(selected.hint)
                traversal.defer()
                return true
            }
            var holder: Flight? = null
            val childAuth = runtime.authorizeChild(auth, page.version, child) { owner, result ->
                val current = checkNotNull(holder)
                check(owner === current.owner)
                current.receipt = result
            } ?: return false
            val started = Flight(childAuth, selected, visit, child)
            holder = started
            flight = started
            child.execute(childAuth)
            return true
        } catch (_: RuntimeException) {
            return false // runtime's existing bounded recheck; no second scheduler
        }
    }

}
