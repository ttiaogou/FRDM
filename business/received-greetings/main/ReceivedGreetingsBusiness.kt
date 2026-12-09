package com.freedom.business.receivedgreetings

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.conversation.api.ConversationVisits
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
import com.freedom.transactions.navigation.messageInboxWorkspace
import java.util.UUID

/** Sole process construction entry. Configuration is read only when a new root starts. */
fun createReceivedGreetingsBusiness(
    runtime: PublicRuntime,
    visits: ConversationVisits,
    configuration: GreetingConfiguration,
    createConversation: (ConversationEntry, MessageRequest) -> ConversationTransaction
): RuntimeBusiness = ReceivedGreetingsBusiness(runtime, visits, configuration::read, createConversation)

internal class GreetingRound(val settings: GreetingSettings) {
    // One round-local set of attempted row hints; never a contact identity or history lookup.
    private val attempted = HashSet<String>()
    private val completed = HashSet<String>()
    var deferred = false
        private set

    val count get() = completed.size
    val reachedLimit get() = settings.roundLimit > 0 && count >= settings.roundLimit
    val capacityReached get() = attempted.size >= 4096
    fun defer() { deferred = true }

    fun select(list: GreetingList): GreetingRow? {
        if (reachedLimit || capacityReached) return null
        val multiplicity = list.rows.groupingBy { it.rowKey }.eachCount()
        return list.rows.firstOrNull {
            it.rowKey !in attempted && multiplicity[it.rowKey] == 1 && it.rejection(settings) == null
        }
    }

    fun attempted(row: GreetingRow) { attempted += row.rowKey }
    fun returned(row: GreetingRow, contact: String?, successful: Boolean) {
        attempted(row)
        if (successful && contact != null) completed += contact
        else if (!successful) deferred = true
    }

    fun hasAmbiguousEligible(list: GreetingList) = list.rows.groupBy { it.rowKey }.values.any { group ->
        group.size > 1 && group.any { it.rowKey !in attempted && it.rejection(settings) == null }
    }
}

/** The main business owns only normal top-to-bottom traversal and direct conversation authorization.
 * Durable per-visit intent reuses the common data owner. Cross-interruption round restoration is RG-05. */
internal class ReceivedGreetingsBusiness(
    private val runtime: PublicRuntime,
    private val visits: ConversationVisits,
    private val configuration: () -> GreetingSettings?,
    private val createConversation: (ConversationEntry, MessageRequest) -> ConversationTransaction
) : RuntimeBusiness {
    override val id = "received-greetings"
    override val needsPageText = true

    private var root: OperationLease? = null
    private var round: GreetingRound? = null
    @Volatile private var returnNavigation = createComponentReturn(runtime)

    private data class Ending(val root: OperationLease, val outcome: RuntimeRoundOutcome)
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

    override fun admissionRejection(page: PageSnapshot): String? =
        if (GreetingList.read(page) != null) null else "GREETINGS_LIST_UNCONFIRMED"

    override fun roundOutcomeOnHandoff(lease: OperationLease, destination: PageSnapshot): RuntimeRoundOutcome? =
        ending?.takeIf { it.root === lease && messageInboxWorkspace(destination) != null }?.outcome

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

    private fun fresh() = (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value

    private fun begin(lease: OperationLease): Boolean {
        if (!runtime.isCurrent(lease)) return false
        val settings = configuration() ?: return false
        root = lease
        round = GreetingRound(settings)
        returnNavigation = createComponentReturn(runtime)
        ending = null
        flight = null
        scroll = null
        bottom = null
        return true
    }

    private fun finish(lease: OperationLease, work: GreetingRound): Long? {
        if (ending == null) ending = Ending(lease,
            if (work.deferred) RuntimeRoundOutcome.DEFERRED else RuntimeRoundOutcome.COMPLETE)
        val arrived = returnNavigation.returnTo(lease,
            { GreetingList.read(it) != null },
            { messageInboxWorkspace(it) != null },
            { GreetingList.read(it)?.back?.bounds })
        // With private messages registered, the existing runtime handoff releases this root
        // on the actual destination. Without that module, Navigation confirms and we release.
        if (arrived != null && runtime.isPageCurrent(lease, arrived))
            runtime.release(lease, checkNotNull(ending).outcome)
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
        runtime.reportPageFault(pending.root, "GREETINGS_SCROLL_NO_PROGRESS")
        return false
    }

    private fun submitScroll(lease: OperationLease, page: PageSnapshot, list: GreetingList): Long? {
        if (list.forward != true || list.loading) return null
        val region = list.scrollRegion ?: return null
        val coordinates = runtime.gestureCoordinates(lease, page) ?: return null
        val action = UUID.randomUUID().toString()
        val pending = Scroll(lease, page.version, action, list.position)
        scroll = pending
        bottom = null
        val request = GestureIntentRequest(action,
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L), GestureExecutionContext(coordinates), "greetings-list-scroll")
        return when (val result = runtime.submitAction(lease, page.version, request)) {
            is ActionResult.Submitted -> 500L
            is ActionResult.Rejected -> {
                if (result.reason != ActionResult.Reason.ACTION_PENDING) scroll = null
                else pending.status = GestureStatus.UNKNOWN
                null
            }
        }
    }

    override fun execute(lease: OperationLease): Long? {
        if (lease.businessId != id || Thread.currentThread().isInterrupted) return null
        if (root !== lease && !begin(lease)) return null
        val work = checkNotNull(round)
        val active = flight
        if (active != null) {
            if (active.receipt == null || !runtime.isCurrent(lease)) active.child.execute(active.authorization)
            val receipt = active.receipt ?: return null
            if (!receipt.returnedToParent || !runtime.isCurrent(lease)) return null
            val page = fresh() ?: return null
            if (GreetingList.read(page) == null || !runtime.isPageCurrent(lease, page)) return null
            val outcome = active.child.resultFor(active.authorization)?.outcome ?: return null
            val successful = receipt.status == ChildResult.Status.COMPLETED &&
                outcome in setOf(ConversationOutcome.SENT, ConversationOutcome.ALREADY_COMPLETED)
            if (successful) {
                val saved = runCatching {
                    visits.pendingVisits(id, "com.immomo.momo").singleOrNull { it.taskId == active.visit.taskId }
                }
                val actual = saved.getOrNull()
                val cleared = saved.isSuccess && (actual == null || runCatching { visits.clearVisit(actual) }.getOrDefault(false))
                if (!cleared) work.defer()
                // A canonical reply already completed by another task is not a new successful person.
                val canonical = actual?.replyTaskId
                val countable = outcome == ConversationOutcome.SENT ||
                    (saved.isSuccess && (canonical == null || canonical == active.visit.taskId))
                if (countable && active.binding.contact != null) work.returned(active.row, active.binding.contact, true)
                else { work.attempted(active.row); if (active.binding.contact == null) work.defer() }
            } else work.returned(active.row, null, false)
            flight = null
            bottom = null
            return 500L
        }

        if (!runtime.isCurrent(lease)) return null
        if (ending?.root === lease || work.reachedLimit) return finish(lease, work)
        val page = fresh() ?: return null
        val list = GreetingList.read(page) ?: return null
        if (!runtime.isPageCurrent(lease, page) || !settleScroll(list, page) || list.loading) return null
        if (work.capacityReached) {
            work.defer()
            runtime.reportPageFault(lease, "GREETINGS_ROUND_CAPACITY")
            return null
        }
        if (work.hasAmbiguousEligible(list)) work.defer()
        val row = work.select(list)
        if (row == null) {
            if (confirmBottom(list, page)) {
                if (list.unresolvedRows || work.hasAmbiguousEligible(list)) work.defer()
                return finish(lease, work)
            }
            return submitScroll(lease, page, list)
        }
        bottom = null

        // New visits only in RG-04. Existing unfinished intents remain intact for RG-05.
        // This is an own-task lookup, never a lookup of stranger conversation history.
        val pending = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull()
            ?: return null
        if (pending.any { it.rowKey == row.rowKey }) {
            work.attempted(row)
            work.defer()
            return 500L
        }
        val visit = runCatching {
            visits.rememberVisit(VisitCheckpoint(id, "com.immomo.momo", UUID.randomUUID().toString(),
                row.nameKey, row.rowKey, row.badge.count))
        }.getOrNull() ?: return null
        val binding = Binding()
        fun locate(page: PageSnapshot): GreetingRow? = GreetingList.read(page)?.rows
            ?.singleOrNull { it.rowKey == row.rowKey }
            ?.takeIf { it.badge == row.badge && it.rejection(work.settings) == null }
        val entry = ConversationEntry(row.name, null, { GreetingList.read(it) != null },
            { locate(it)?.target },
            { contact -> visits.bindVisit(visit, contact); binding.contact = contact },
            browsePersonalDynamics = true,
            locateEntryRegion = { current, node -> locate(current)?.takeIf { it.target === node }?.targetRegion })
        val request = MessageRequest(visit.taskId,
            MessageMode.Generated(visit.unreadCount, false, row.preview.takeIf { visit.unreadCount == null }))
        val child = createConversation(entry, request)
        var holder: Flight? = null
        val auth = runtime.authorizeChild(lease, page.version, child) { owner, result ->
            val current = checkNotNull(holder)
            check(owner === current.authorization && result.returnedToParent)
            current.receipt = result
        }
        if (auth == null) {
            // No child received permission to open this row. Retract only that never-opened intent.
            runCatching { visits.clearVisit(visit) }
            return null
        }
        flight = Flight(auth, row, visit, child, binding).also { holder = it }
        child.execute(auth)
        return 500L
    }
}
