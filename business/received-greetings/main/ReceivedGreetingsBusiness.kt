package com.freedom.business.receivedgreetings

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.conversation.api.VisitRounds
import com.freedom.conversation.api.VisitRoundCheckpoint
import com.freedom.conversation.api.Unread
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.*
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationOutcome
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageMode
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.navigation.createComponentReturn
import com.freedom.transactions.page.messageInboxWorkspace
import java.util.UUID

/** Sole process construction entry. Configuration is read only when a new root starts. */
fun createReceivedGreetingsBusiness(
    runtime: PublicRuntime,
    visits: VisitRounds,
    configuration: GreetingConfiguration,
    createConversation: (ConversationEntry, MessageRequest) -> ConversationTransaction
): RuntimeBusiness = ReceivedGreetingsBusiness(runtime, visits, configuration::read, createConversation)

/** The encrypted checkpoint is the only durable round authority. The in-memory attempt set
 * is deliberately per admission: failed work becomes eligible again only on a later traversal. */
internal class GreetingRound private constructor(
    val checkpoint: VisitRoundCheckpoint,
    val settings: GreetingSettings,
    private val completed: Map<String, String>,
    val closing: RuntimeRoundOutcome?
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

    fun closingCheckpoint(outcome: RuntimeRoundOutcome) =
        checkpoint.copy(payload = encode(settings, completed, outcome))

    fun adopt(next: VisitRoundCheckpoint): GreetingRound =
        restore(next).also { restored ->
            restored.attempted.addAll(attempted)
            restored.attemptedVisits.addAll(attemptedVisits)
            restored.deferred = deferred
        }

    companion object {
        private fun encode(settings: GreetingSettings, completed: Map<String, String>, closing: RuntimeRoundOutcome?): String =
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
            val closing = lines[1].takeUnless { it == "-" }?.let(RuntimeRoundOutcome::valueOf)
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

/** The main business owns normal traversal, round progress, and direct conversation authorization.
 * Encrypted storage remains passive; the shared message transaction owns reply recovery. */
internal class ReceivedGreetingsBusiness(
    private val runtime: PublicRuntime,
    private val visits: VisitRounds,
    private val configuration: () -> GreetingSettings?,
    private val createConversation: (ConversationEntry, MessageRequest) -> ConversationTransaction
) : RuntimeBusiness {
    override val id = "received-greetings"
    override val needsPageText = true

    private var root: OperationLease? = null
    private var round: GreetingRound? = null
    @Volatile private var returnNavigation = createComponentReturn(runtime)

    private class Ending(
        val root: OperationLease,
        val checkpoint: VisitRoundCheckpoint,
        val outcome: RuntimeRoundOutcome
    ) {
        @Volatile var confirmed = false
    }
    @Volatile private var ending: Ending? = null

    private class Flight(
        val authorization: ChildAuthorization,
        val row: GreetingRow,
        val visit: VisitCheckpoint,
        val child: ConversationTransaction,
        val binding: Binding
    ) {
        @Volatile var receipt: ChildResult? = null
    }

    private class Binding {
        var contact: String? = null
    }

    private var flight: Flight? = null

    private class Scroll(
        val root: OperationLease,
        val version: Long,
        val id: String,
        val position: List<Pair<String, com.freedom.accessibility.api.ScreenBounds>>
    ) {
        @Volatile var status: GestureStatus? = null
        @Volatile var drained = false
        var stableVersion: Long? = null
        var stableAt = 0L
    }

    @Volatile private var scroll: Scroll? = null
    private data class Bottom(val signature: List<Any?>, val version: Long, val at: Long, val window: Int)
    private var bottom: Bottom? = null

    override fun admissionRejection(page: PageSnapshot): String? = when {
        GreetingList.matches(page) -> null
        page.partialReason != null &&
            (page.sampledRevisionsUnchanged != true ||
                page.nodes.viewIdPresence("com.immomo.momo:id/listview") != false) ->
            RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
        else -> "GREETINGS_LIST_UNCONFIRMED"
    }

    override fun roundOutcomeOnHandoff(
        lease: OperationLease,
        destination: PageSnapshot,
        isDestinationCurrent: () -> Boolean
    ): RuntimeRoundOutcome? {
        val end = ending?.takeIf { it.root === lease && messageInboxWorkspace(destination, requireRows = false) != null } ?: return null
        if (end.confirmed) return end.outcome
        if (!isDestinationCurrent()) return null
        return if (close(end)) end.outcome else RuntimeRoundOutcome.DEFERRED
    }

    private fun close(end: Ending): Boolean {
        if (end.confirmed) return true
        val committed = runCatching { visits.commitRound(end.checkpoint, null) }.getOrDefault(false)
        if (committed) end.confirmed = true
        return committed
    }

    override fun onActionResult(receipt: RuntimeActionReceipt) {
        returnNavigation.onActionResult(receipt)
        val pending = scroll ?: return
        if (receipt.authorization === pending.root && receipt.pageVersion == pending.version &&
            receipt.result.id == pending.id) {
            pending.status = receipt.result.status
            if (receipt.result.status != GestureStatus.UNKNOWN) pending.drained = true
        }
    }

    override fun onActionChannelReleased(actionId: String) {
        scroll?.takeIf { it.id == actionId }?.drained = true
    }

    private fun fresh() = when (val result = runtime.refreshPage()) {
        is AccessibilityReadResult.Success -> result.value
        is AccessibilityReadResult.Partial -> result.value
        is AccessibilityReadResult.Rejected -> null
    }

    private fun begin(lease: OperationLease): Boolean {
        if (!runtime.isCurrent(lease)) return false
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
        root = lease
        round = work
        returnNavigation = createComponentReturn(runtime)
        ending = null
        flight = null
        scroll = null
        bottom = null
        return true
    }

    private fun finish(lease: OperationLease, work: GreetingRound): Long? {
        if (ending == null) {
            val outstanding = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull() ?: return null
            val outcome = work.closing ?: if (work.deferred || outstanding.isNotEmpty())
                RuntimeRoundOutcome.DEFERRED else RuntimeRoundOutcome.COMPLETE
            val checkpoint = work.closingCheckpoint(outcome)
            if (work.closing == null &&
                !runCatching { visits.commitRound(work.checkpoint, checkpoint) }.getOrDefault(false)) return null
            round = work.adopt(checkpoint)
            ending = Ending(lease, checkpoint, outcome)
        }
        val arrived = returnNavigation.returnTo(lease,
            { page ->
                if (!GreetingList.matches(page)) false else {
                    var rejection: String? = null
                    messageInboxWorkspace(page, requireRows = false) { rejection = it }
                    rejection == "INBOX_LIST_EXCLUDED" || rejection == "INBOX_OTHER_TAB_CONFIRMED"
                }
            },
            { page -> messageInboxWorkspace(page, requireRows = false) != null && GreetingList.excludes(page) },
            GreetingList::backControl)
        // With private messages registered, the existing runtime handoff releases this root
        // on the actual destination. Without that module, Navigation confirms and we release.
        if (arrived != null && runtime.isPageCurrent(lease, arrived)) {
            val end = checkNotNull(ending)
            if (close(end)) runtime.release(lease, end.outcome)
        }
        return null
    }

    private fun confirmBottom(list: GreetingList, page: PageSnapshot): Boolean {
        if (list.forward != false || list.loading) { bottom = null; return false }
        val old = bottom
        if (old == null || old.signature != list.signature || old.window != page.window.windowId) {
            bottom = Bottom(list.signature, page.version, page.capturedAtMillis, page.window.windowId)
            return false
        }
        return page.version > old.version && page.capturedAtMillis - old.at >= 500L
    }

    private fun settleScroll(list: GreetingList, page: PageSnapshot): Boolean {
        val pending = scroll ?: return true
        if (!pending.drained || pending.status == null || page.version <= pending.version || list.loading) return false
        if (pending.status == GestureStatus.NOT_DISPATCHED || list.forward == false ||
            pending.position != list.position) {
            scroll = null
            bottom = null
            return true
        }
        val stable = pending.stableVersion
        if (stable == null) {
            pending.stableVersion = page.version
            pending.stableAt = page.capturedAtMillis
            return false
        }
        if (page.version <= stable || page.capturedAtMillis - pending.stableAt < 500L) return false
        // Never infer bottom from a failed/unchanged swipe. A fresh action may be
        // considered only after the old physical channel drained and stable source proof.
        scroll = null
        runtime.reportPageFact(pending.root, "GREETINGS_SCROLL_NO_PROGRESS",
            if (pending.status == GestureStatus.COMPLETED) RuntimeFactNature.FAULT else RuntimeFactNature.ANOMALY)
        return false
    }

    private fun submitScroll(lease: OperationLease, page: PageSnapshot, list: GreetingList): Long? {
        fun scrollTarget(candidate: GreetingList) =
            candidate.scrollRegion?.takeIf { candidate.forward == true && !candidate.loading }
        val region = scrollTarget(list) ?: return null
        val coordinates = runtime.gestureCoordinates(lease, page) ?: return null
        val action = UUID.randomUUID().toString()
        val pending = Scroll(lease, page.version, action, list.position)
        scroll = pending
        bottom = null
        val request = GestureIntentRequest(action,
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L), GestureExecutionContext(coordinates), "greetings-list-scroll")
        val result = runtime.submitAction(lease, page.version, request) { fresh ->
            GreetingList.read(fresh)?.let(::scrollTarget)
        }
        return when (result) {
            is ActionResult.Submitted -> 500L
            is ActionResult.SubmissionUnknown -> null
            is ActionResult.Rejected -> {
                scroll = null
                null
            }
        }
    }

    override fun execute(lease: OperationLease): Long? {
        if (lease.businessId != id || Thread.currentThread().isInterrupted) return null
        val newlyAdmitted = root !== lease
        if (newlyAdmitted && !begin(lease)) return null
        val work = checkNotNull(round)
        val active = flight
        if (active != null) {
            if (active.receipt == null || !runtime.isCurrent(lease)) active.child.execute(active.authorization)
            val receipt = active.receipt ?: return null
            if (!receipt.returnedToParent || !runtime.isCurrent(lease)) return null
            val page = fresh() ?: return null
            if (!GreetingList.matches(page) || !runtime.isPageCurrent(lease, page)) return null
            val outcome = active.child.resultFor(active.authorization)?.outcome ?: return null
            val successful = receipt.status == ChildResult.Status.COMPLETED &&
                outcome in setOf(ConversationOutcome.SENT, ConversationOutcome.ALREADY_COMPLETED, ConversationOutcome.NO_REPLY)
            if (successful) {
                val contact = active.binding.contact ?: return null
                val saved = runCatching {
                    visits.pendingVisits(id, "com.immomo.momo").singleOrNull { it.taskId == active.visit.taskId }
                }
                if (saved.isFailure) return null
                val actual = saved.getOrNull()
                if (outcome == ConversationOutcome.NO_REPLY) {
                    // A normal visit without sending owns no reply task or count.
                    // Keep the original completed-send CAS gate unchanged.
                    if (actual != null && (actual.contactId != contact ||
                            !runCatching { visits.clearVisit(actual, completed = true) }.getOrDefault(false))) return null
                } else if (actual == null) {
                    // A commit may have succeeded on disk even when its acknowledgement was lost.
                    val persisted = runCatching { visits.roundCheckpoint(id, "com.immomo.momo") }.getOrNull()
                        ?: return null
                    if (persisted.roundId != work.checkpoint.roundId) return null
                    round = work.adopt(persisted)
                } else {
                    if (actual.contactId != contact) return null
                    val canonical = actual.replyTaskId
                    val countable = outcome == ConversationOutcome.SENT ||
                        canonical == null || canonical == active.visit.taskId
                    val next = work.completedCheckpoint(active.visit.taskId, contact, countable)
                    if (!runCatching { visits.commitRound(work.checkpoint, next, actual) }.getOrDefault(false))
                        return null
                    round = work.adopt(next)
                }
                checkNotNull(round).attempted(active.row, active.visit)
            } else {
                work.attempted(active.row, active.visit)
                work.defer()
            }
            flight = null
            bottom = null
            return 500L
        }

        if (!runtime.isCurrent(lease)) return null
        if (ending?.root === lease || work.closing != null || work.reachedLimit) return finish(lease, work)
        val page = (if (newlyAdmitted) runtime.currentPage(lease) else null) ?: fresh() ?: return null
        val list = GreetingList.read(page) ?: return null
        if (!runtime.isPageCurrent(lease, page) || !settleScroll(list, page) || list.loading) return null
        if (work.capacityReached) {
            work.defer()
            runtime.reportPageFact(lease, "GREETINGS_ROUND_CAPACITY", RuntimeFactNature.NORMAL)
            return null
        }
        val pending = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull()
            ?: return null
        val selected = work.select(list, pending)
        if (selected == null) {
            if (confirmBottom(list, page)) {
                if (list.unresolvedRows || pending.isNotEmpty()) work.defer()
                return finish(lease, work)
            }
            return submitScroll(lease, page, list)
        }
        val row = selected.row
        bottom = null
        val existing = selected.visit
        val visit = existing ?: runCatching {
            visits.rememberVisit(VisitCheckpoint(id, "com.immomo.momo", UUID.randomUUID().toString(),
                row.nameKey, row.rowKey, row.badge.count))
        }.getOrNull() ?: return null
        val binding = Binding()
        val changed = existing != null && existing.rowKey != row.rowKey
        fun locate(page: PageSnapshot): GreetingRow? {
            val current = GreetingList.read(page) ?: return null
            if (changed && current.rows.count { it.nameKey == row.nameKey } != 1) return null
            return current.rows.singleOrNull { it.rowKey == row.rowKey }
                ?.takeIf { it.target != null && it.targetRegion != null && it.badge.status != Unread.UNKNOWN &&
                    (existing != null || it.badge == row.badge && it.rejection(work.settings) == null) }
        }
        val entry = ConversationEntry(row.name, visit.contactId, GreetingList::matches,
            { locate(it)?.target },
            null,
            { contact -> visits.bindVisit(visit, contact); binding.contact = contact },
            browsePersonalDynamics = visit.contactId == null,
            locateEntryRegion = { current, node -> locate(current)?.takeIf { it.target === node }?.targetRegion })
        val request = MessageRequest(visit.replyTaskId ?: visit.taskId,
            MessageMode.Generated(visit.unreadCount, false, row.preview.takeIf { visit.unreadCount == null && !changed }),
            resumeOnly = changed)
        val child = createConversation(entry, request)
        var holder: Flight? = null
        val auth = runtime.authorizeChild(lease, page.version, child) { owner, result ->
            val current = checkNotNull(holder)
            check(owner === current.authorization && result.returnedToParent)
            current.receipt = result
        }
        if (auth == null) {
            // No child received permission to open this row. Retract only that never-opened intent.
            if (existing == null) runCatching { visits.clearVisit(visit) }
            return null
        }
        flight = Flight(auth, row, visit, child, binding).also { holder = it }
        child.execute(auth)
        return 500L
    }
}
