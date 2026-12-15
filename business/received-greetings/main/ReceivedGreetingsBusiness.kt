package com.freedom.business.receivedgreetings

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
import android.os.Looper
import com.freedom.accessibility.api.*
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.conversation.ConversationResult
import java.util.concurrent.atomic.AtomicBoolean
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationOutcome
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageMode
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.navigation.createComponentReturn
import com.freedom.transactions.page.messageInboxWorkspace
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Sole process construction entry. Configuration is read only when a new root starts. */
fun createReceivedGreetingsBusiness(
    accessibility: AccessibilityClient,
    gesture: GestureApi,
    visits: VisitRounds,
    configuration: GreetingConfiguration,
    createConversation: (String, ConversationEntry, MessageRequest) -> ConversationTransaction,
    live: () -> Boolean,
    observe: ((String, String, String?) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
): AutoCloseable = ReceivedGreetingsBusiness(accessibility, gesture, visits,
    configuration::read, createConversation, observe, observeAction).start(live)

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
    private val accessibility: AccessibilityClient,
    private val gesture: GestureApi,
    private val visits: VisitRounds,
    private val configuration: () -> GreetingSettings?,
    private val createConversation: (String, ConversationEntry, MessageRequest) -> ConversationTransaction,
    private val observe: ((String, String, String?) -> Unit)? = null,
    private val observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    private val factClock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val id = "received-greetings"
    private val actionConsumer = TransactionAction(accessibility, gesture, origin = { roundIdentity }, observeAction = observeAction, factClock = factClock)
    private val busy = AtomicBoolean(false)
    private var requestedAfter = -1L
    private var requestedNotBefore = -1L
    private var roundIdentity: String? = null
    @Volatile private var scope: AccessibilityStatus? = null
    private var round: GreetingRound? = null
    private var returnNavigation = createComponentReturn(accessibility, gesture, { roundIdentity }, observeAction)

    private fun usable(status: AccessibilityStatus) =
        status.authorization == AccessibilityAuthorization.GRANTED && status.bound &&
            status.initialized && status.configurationApplied

    private fun samePlatform(expected: AccessibilityStatus, now: AccessibilityStatus) =
        usable(now) && expected.copy(windowRevision = now.windowRevision,
            windowTopologyRevision = now.windowTopologyRevision) == now

    private fun active(live: () -> Boolean) =
        !Thread.currentThread().isInterrupted && live() &&
            scope?.let { samePlatform(it, accessibility.status()) } == true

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

    private fun report(reason: String, nature: String = "NORMAL") {
        observe?.let { sink -> runCatching { sink(reason, nature, roundIdentity) } }
    }

    private class Ending(
        val checkpoint: VisitRoundCheckpoint,
        val outcome: GreetingRoundOutcome
    ) {
        @Volatile var confirmed = false
    }
    @Volatile private var ending: Ending? = null

    private class Flight(
        val row: GreetingRow,
        val visit: VisitCheckpoint,
        val child: ConversationTransaction,
        val binding: Binding,
        val sourceVersion: Long
    ) {
        var receipt: ConversationResult? = null
    }

    private class Binding {
        var contact: String? = null
    }

    private var flight: Flight? = null

    private class Scroll(
        val version: Long,
        val id: String,
        val position: List<Pair<String, com.freedom.accessibility.api.ScreenBounds>>
    ) {
        val action = ActionStep()
        val status: GestureStatus? get() = action.status
        var stableVersion: Long? = null
        var stableAt = 0L
    }

    @Volatile private var scroll: Scroll? = null
    private data class Bottom(val signature: List<Any?>, val version: Long, val at: Long, val window: Int)
    private var bottom: Bottom? = null

    fun admissionRejection(page: PageSnapshot): String? = when {
        GreetingList.matches(page) -> null
        page.partialReason != null &&
            (page.sampledRevisionsUnchanged != true ||
                page.nodes.viewIdPresence("com.immomo.momo:id/listview") != false) ->
            "ADMISSION_EVIDENCE_UNKNOWN"
        else -> "GREETINGS_LIST_UNCONFIRMED"
    }

    private fun close(end: Ending): Boolean {
        if (end.confirmed) return true
        val committed = runCatching { visits.commitRound(end.checkpoint, null) }.getOrDefault(false)
        if (committed) end.confirmed = true
        return committed
    }

    private fun stopRound(reason: String = "ROUND_ABORTED") {
        if (roundIdentity != null) report(reason)
        roundIdentity = null
        scope = null
        flight?.child?.execute { false }
        flight = null
        scroll?.let { actionConsumer.retire(it.action) }
        if (actionConsumer.isDrained()) scroll = null
        // Cancel only this navigation's local request. Durable checkpoint is retained.
        returnNavigation.returnTo({ false }, { false }, { false }) { null }
        round = null
        ending = null
        bottom = null
    }

    private fun begin(live: () -> Boolean, first: PageSnapshot): Boolean {
        if (!live() || !first.isCurrent(accessibility.status())) return false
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
        requestedAfter = -1L
        requestedNotBefore = -1L
        scope = first.finishedStatus
        round = work
        roundIdentity = work.checkpoint.roundId
        report("ROUND_STARTED")
        returnNavigation = createComponentReturn(accessibility, gesture, { roundIdentity }, observeAction)
        ending = null
        flight = null
        scroll = null
        bottom = null
        return true
    }

    private fun finish(live: () -> Boolean, work: GreetingRound): Long? {
        if (!active(live) || !actionConsumer.isDrained()) return null
        if (ending == null) {
            val outstanding = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull() ?: return null
            val outcome = work.closing ?: if (work.deferred || outstanding.isNotEmpty())
                GreetingRoundOutcome.DEFERRED else GreetingRoundOutcome.COMPLETE
            val checkpoint = work.closingCheckpoint(outcome)
            if (work.closing == null &&
                !runCatching { visits.commitRound(work.checkpoint, checkpoint) }.getOrDefault(false)) return null
            round = work.adopt(checkpoint)
            ending = Ending(checkpoint, outcome)
        }
        val arrived = returnNavigation.returnTo({ active(live) },
            { page ->
                if (!GreetingList.matches(page)) false else {
                    var rejection: String? = null
                    messageInboxWorkspace(page, requireRows = false) { rejection = it }
                    rejection == "INBOX_LIST_EXCLUDED" || rejection == "INBOX_OTHER_TAB_CONFIRMED"
                }
            },
            { page -> messageInboxWorkspace(page, requireRows = false) != null && GreetingList.excludes(page) },
            control = GreetingList::backControl)
        if (arrived != null && current(live, arrived)) {
            val end = checkNotNull(ending)
            if (close(end)) {
                report("ROUND_" + end.outcome.name)
                roundIdentity = null
                scope = null
                round = null
                ending = null
                scroll = null
                bottom = null
            }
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
        if (!actionConsumer.isDrained() || pending.status == null || !pending.action.hasResultFact(page, pending.version) || list.loading) return false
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
        report("GREETINGS_SCROLL_NO_PROGRESS",
            if (pending.status == GestureStatus.COMPLETED) "FAULT" else "ANOMALY")
        return false
    }

    private fun submitScroll(live: () -> Boolean, page: PageSnapshot, list: GreetingList): Long? {
        fun scrollTarget(candidate: GreetingList) =
            candidate.scrollRegion?.takeIf { candidate.forward == true && !candidate.loading }
        val region = scrollTarget(list) ?: return null
        if (!current(live, page) || scroll != null) return null
        val coordinates = gesture.coordinates() ?: return null
        val action = UUID.randomUUID().toString()
        val pending = Scroll(page.version, action, list.position)
        scroll = pending
        bottom = null
        val request = GestureIntentRequest(action,
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L), GestureExecutionContext(coordinates), "greetings-list-scroll")
        actionConsumer.submit({ active(live) }, page, request, pending.action,
            awaitReceipt = false) { fresh ->
            GreetingList.read(fresh)?.let(::scrollTarget)
        }
        return 500L
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: PageSnapshot): Boolean {
        if (!page.isCurrent(accessibility.status())) return false
        if (GreetingList.matches(page)) return false
        val inbox = messageInboxWorkspace(page, requireRows = false) != null
        if (inbox) return ending == null
        return selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true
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
                        if (scope == null) {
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
                        if (!current() || scope == null) break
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
                    report("BUSINESS_WORKER_EXCEPTION", "FAULT")
                } finally {
                    try {
                        if (scope != null) {
                            if (departed.get()) stopRound("ROUND_DEFERRED") else execute { false }
                        }
                    } finally {
                        synchronized(lock) {
                            worker = null
                            launchLocked()
                        }
                    }
                }
            }, "received-greetings-worker").apply { isDaemon = true }
            worker = next
            next.start()
        }

        val result = accessibility.subscribePageFacts(PageFactObserver { fact ->
            synchronized(lock) {
                if (!current()) return@synchronized
                latest = fact
                val departure = (scope != null) && when (fact) {
                    is AccessibilityReadResult.Rejected ->
                        fact.reason == ReadRejection.NOT_TARGET && fact.queryStage == "ROOT_IDENTITY"
                    else -> factPage(fact)?.let(::departureConfirmed) == true
                }
                if (departure) {
                    if (scope != null) departed.set(true)
                }
                if (worker == null) launchLocked() else wake.offer(Unit)
            }
        })
        val subscription = (result as? AccessibilityReadResult.Success)?.value
        if (subscription == null) {
            enabled.set(false)
            val reason = (result as? AccessibilityReadResult.Rejected)?.reason?.name ?: "UNAVAILABLE"
            report("PAGE_FACT_SUBSCRIPTION_$reason", "ANOMALY")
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
                return null
            }
            if (scope != null && !active(live)) stopRound()
            if (!usable(accessibility.status())) return null
            if (scope == null) {
                if (!actionConsumer.isDrained()) return 500L
                val first = entry?.takeIf { it.isCurrent(accessibility.status()) } ?: return null
                if (admissionRejection(first) != null || !begin(live, first)) return null
                val delay = drive(live, first)
                return if (scope != null) delay ?: 500L else null
            }
            val delay = drive(live, entry)
            if (scope != null && !active(live)) stopRound()
            return if (scope != null) delay ?: 500L else null
        } finally {
            busy.set(false)
        }
    }

    private fun drive(live: () -> Boolean, first: PageSnapshot? = null): Long? {
        if (!active(live)) return null
        val work = checkNotNull(round)
        if ((flight != null || ending != null || work.closing != null || work.reachedLimit) &&
            first?.let(::departureConfirmed) == true) {
            stopRound("ROUND_DEFERRED")
            return null
        }
        val active = flight
        if (active != null) {
            if (active.receipt == null) {
                val result = active.child.execute { active(live) }
                if (!result.finished) return null
                active.receipt = result
            }
            val receipt = checkNotNull(active.receipt)
            if (!active(live)) return null
            if (!receipt.returnedToParent) {
                // Keep the durable visit. No return proof means no counting or sibling action.
                stopRound("ROUND_DEFERRED")
                return null
            }
            val page = first?.takeIf { current(live, it) && it.version > active.sourceVersion }
            if (page == null) {
                requireFact(active.sourceVersion)
                return null
            }
            if (!current(live, page)) return null
            if (!GreetingList.matches(page)) {
                if (departureConfirmed(page)) {
                    stopRound("ROUND_DEFERRED")
                }
                return null
            }
            val outcome = receipt.outcome
            val successful = outcome in setOf(ConversationOutcome.SENT, ConversationOutcome.ALREADY_COMPLETED, ConversationOutcome.NO_REPLY)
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
                    val countable = outcome == ConversationOutcome.SENT || actual.ownsReplyTask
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

        if (!active(live)) return null
        if (ending != null || work.closing != null || work.reachedLimit) return finish(live, work)
        val supplied = first?.takeIf { current(live, it) }
        val pendingScroll = scroll
        val needsProof = if (pendingScroll != null)
            pendingScroll.status != null && actionConsumer.isDrained() &&
                (supplied == null || !pendingScroll.action.hasResultFact(supplied, pendingScroll.version) ||
                    pendingScroll.stableVersion?.let {
                        supplied.version <= it || supplied.capturedAtMillis - pendingScroll.stableAt < 500L
                    } == true)
        else bottom?.let {
            supplied == null || supplied.version <= it.version || supplied.capturedAtMillis - it.at < 500L
        } == true
        if (needsProof) {
            val now = System.nanoTime() / 1_000_000L
            val after = if (pendingScroll != null) {
                if (pendingScroll.stableVersion != null && now - pendingScroll.stableAt < 500L) null
                else maxOf(pendingScroll.version, pendingScroll.stableVersion ?: -1L, supplied?.version ?: -1L)
            } else bottom?.takeIf { now - it.at >= 500L }
                ?.let { maxOf(it.version, supplied?.version ?: -1L) }
            after?.let { requireFact(it, pendingScroll?.action?.resultNotBeforeMillis ?: -1L) }
            return null
        }
        val page = supplied ?: return null
        if (!current(live, page)) return null
        val list = GreetingList.read(page) ?: run {
            if (departureConfirmed(page)) {
                stopRound("ROUND_DEFERRED")
            }
            return null
        }
        if (!settleScroll(list, page) || list.loading) return null
        if (work.capacityReached) {
            work.defer()
            report("GREETINGS_ROUND_CAPACITY")
            return null
        }
        val pending = runCatching { visits.pendingVisits(id, "com.immomo.momo") }.getOrNull()
            ?: return null
        val selected = work.select(list, pending)
        if (selected == null) {
            if (confirmBottom(list, page)) {
                if (list.unresolvedRows || pending.isNotEmpty()) work.defer()
                return finish(live, work)
            }
            return submitScroll(live, page, list)
        }
        val row = selected.row
        bottom = null
        val existing = selected.visit
        val visit = existing ?: runCatching {
            visits.rememberVisit(VisitCheckpoint(id, "com.immomo.momo", UUID.randomUUID().toString(),
                row.nameKey, row.rowKey))
        }.getOrNull() ?: return null
        val binding = Binding()
        val changed = existing != null && existing.rowKey != row.rowKey
        fun locate(page: PageSnapshot): GreetingRow? {
            val current = GreetingList.read(page) ?: return null
            if (changed && current.rows.count { it.nameKey == row.nameKey } != 1) return null
            return current.rows.singleOrNull { it.rowKey == row.rowKey }
                ?.takeIf { it.target != null && it.targetRegion != null && it.badge.status != Unread.UNKNOWN &&
                    (existing != null || it.badge.status == row.badge.status && it.rejection(work.settings) == null) }
        }
        val entry = ConversationEntry(row.name, visit.contactId, GreetingList::matches,
            { current -> locate(current)?.let { target ->
                ConversationEntry.Selection(checkNotNull(target.target), region = checkNotNull(target.targetRegion))
            } },
            false,
            { contact -> visits.bindVisit(visit, contact); binding.contact = contact },
            browsePersonalDynamics = visit.contactId == null)
        val request = MessageRequest(visit.replyTaskId ?: visit.taskId,
            MessageMode.Generated(includeHistory = false),
            resumeOnly = changed)
        val child = createConversation(checkNotNull(roundIdentity), entry, request)
        if (!current(live, page)) {
            // No child has been invoked; preserve the original never-opened intent rule.
            if (existing == null) runCatching { visits.clearVisit(visit) }
            return null
        }
        val started = Flight(row, visit, child, binding, page.version)
        flight = started
        val result = child.execute { active(live) }
        if (result.finished) started.receipt = result
        return 500L
    }
}
