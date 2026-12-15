package com.freedom.business.dynamicbrowsing

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.ocr.OcrRecognition
import com.freedom.accessibility.api.*
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.selectedMainTab
import java.util.concurrent.atomic.AtomicBoolean
import android.os.Looper
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.transactions.navigation.createComponentReturn
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random

private const val LIST_SWIPE_MS = 1800L
private const val LIST_CLICK_MS = 1000L

internal sealed interface ListStep {
    data class Selected(val page: PageSnapshot, val card: DynamicCard, val shape: FeedShape) : ListStep
    data object Scrolling : ListStep
    data object Finishing : ListStep
    data object Waiting : ListStep
}

/** Each business owns the direct detail invocation and its own reading budget. */
fun createDynamicBrowsingBusiness(
    accessibility: AccessibilityClient,
    gesture: GestureApi,
    ocr: OcrRecognition,
    live: () -> Boolean,
    observe: ((String, String, String?) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    createDetail: (String, (PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction =
        { _, source, locate -> createDynamicDetailTransaction(accessibility, gesture, accessibility, ocr, source, locate) }
): AutoCloseable = DynamicBrowsingBusiness(accessibility, gesture, observe = observe,
    observeAction = observeAction, createDetail = createDetail).start(live)

internal class DynamicBrowsingBusiness(
    private val accessibility: AccessibilityClient,
    private val gesture: GestureApi,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val observe: ((String, String, String?) -> Unit)? = null,
    private val observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    private val createDetail: (String, (PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction =
        { _, source, locate -> createDynamicDetailTransaction(accessibility, gesture, null, null, source, locate) },
    private val factClock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val busy = AtomicBoolean(false)
    private var requestedAfter = -1L
    private var requestedNotBefore = -1L
    private var roundIdentity: String? = null
    @Volatile private var scope: AccessibilityStatus? = null
    private val actionConsumer = TransactionAction(accessibility, gesture, origin = { roundIdentity }, observeAction = observeAction, factClock = factClock)

    private fun usable(status: AccessibilityStatus) =
        status.authorization == AccessibilityAuthorization.GRANTED && status.bound &&
            status.initialized && status.configurationApplied

    private fun active(live: () -> Boolean) = live() && !Thread.currentThread().isInterrupted &&
        scope?.let { old ->
            val now = accessibility.status()
            usable(now) && old.copy(windowRevision = now.windowRevision,
                windowTopologyRevision = now.windowTopologyRevision) == now
        } == true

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

    private var plan: ListReadingPlan? = null
    private var started = 0L
    private var index = 0
    @Volatile private var ending = false
    private var exitNavigation = createComponentReturn(accessibility, gesture, { roundIdentity }, observeAction)
    private var selection: ListStep.Selected? = null

    private class Flight(val chosen: ListStep.Selected, val child: DynamicDetailTransaction) {
        var result: DynamicDetailTransaction.Result? = null
    }
    private var flight: Flight? = null

    private class Pending(val version: Long, val action: ActionStep = ActionStep())
    private var pending: Pending? = null

    fun admissionRejection(page: PageSnapshot): String? = when {
        DynamicFeed.matches(page) -> null
        DynamicFeed.nearbySelected(page) -> "DYNAMIC_HOME_UNCONFIRMED"
        page.partialReason != null &&
            (page.sampledRevisionsUnchanged != true ||
                page.nodes.viewIdPresence("com.immomo.momo:id/home_page_layout") != false) ->
            "ADMISSION_EVIDENCE_UNKNOWN"
        else -> "DYNAMIC_HOME_UNCONFIRMED"
    }

    private fun stopRound(reason: String = "ROUND_ABORTED") {
        if (roundIdentity != null) report(reason)
        roundIdentity = null
        scope = null
        flight?.child?.execute { false }
        flight = null
        pending?.let { actionConsumer.retire(it.action) }
        if (actionConsumer.isDrained()) pending = null
        exitNavigation.returnTo({ false }, { false }, { false }) { null }
        plan = null
        selection = null
        ending = false
    }

    internal fun advance(live: () -> Boolean, entry: PageSnapshot? = null): ListStep {
        val supplied = entry?.takeIf { it.isCurrent(accessibility.status()) }
        val action = pending
        val needsProof = scope != null && action != null && action.action.status != null &&
            actionConsumer.isDrained() && (supplied == null || !action.action.hasResultFact(supplied, action.version))
        if (needsProof) {
            val checkpoint = checkNotNull(action)
            requireFact(maxOf(checkpoint.version, supplied?.version ?: -1L), checkpoint.action.resultNotBeforeMillis)
            return ListStep.Waiting
        }
        val page = supplied ?: return ListStep.Waiting
        return advancePage(live, page)
    }

    private fun advancePage(live: () -> Boolean, page: PageSnapshot): ListStep {
        if (!live() || !page.isCurrent(accessibility.status())) return ListStep.Waiting
        val home = DynamicFeed.homeScope(page) ?: run {
            if (scope != null && departureConfirmed(page)) {
                stopRound("ROUND_DEFERRED")
            }
            return ListStep.Waiting
        }
        if (scope == null) {
            if (!actionConsumer.isDrained() || admissionRejection(page) != null) return ListStep.Waiting
            requestedAfter = -1L
            requestedNotBefore = -1L
            scope = page.finishedStatus
            roundIdentity = UUID.randomUUID().toString()
            report("ROUND_STARTED")
            ending = false
            exitNavigation = createComponentReturn(accessibility, gesture, { roundIdentity }, observeAction)
            plan = ReadingPolicy.listPlan(random.nextLong(120_000L, 300_001L), LIST_SWIPE_MS, LIST_CLICK_MS, random)
            started = clock()
            index = 0
            pending = null
            selection = null
        }
        if (!current(live, page)) return ListStep.Waiting
        val current = checkNotNull(plan)
        pending?.let { action ->
            val status = action.action.status ?: return ListStep.Waiting
            if (!actionConsumer.isDrained() || !action.action.hasResultFact(page, action.version)) return ListStep.Waiting
            // A settled, dispatched action occupies its scheduled slot, not a successful
            // reading result. The next decision uses the current page, without requiring
            // movement or a second stable viewport observation of the previous action.
            if (status != GestureStatus.NOT_DISPATCHED) index++
            pending = null
        }
        selection = null
        val elapsed = (clock() - started).coerceAtLeast(0L)
        // The root budget includes detail visits. No new reading action starts at expiry.
        if (elapsed >= current.totalMs) {
            ending = true
            return ListStep.Finishing
        }
        val feed = home.read() ?: return ListStep.Waiting
        if (feed.loading) return ListStep.Waiting
        while (index + 1 < current.actions.size &&
            elapsed >= current.actions[index + 1].timing.startOffsetMs) index++
        val action = current.actions.getOrNull(index) ?: return ListStep.Waiting
        if (elapsed < action.timing.startOffsetMs) return ListStep.Waiting
        // The scheduled preference applies when both actions are available. A missing
        // safe target region excludes only its own action; an alternative must fit the
        // original round budget using its own serial gesture allowance.
        val remaining = current.totalMs - elapsed
        fun scrollTarget(candidate: DynamicFeed) = candidate.scrollRegion?.takeIf {
            !candidate.loading
        }
        val scrollRegion = scrollTarget(feed)?.takeIf { remaining >= LIST_SWIPE_MS }
        val canClick = feed.cards.isNotEmpty() && remaining >= LIST_CLICK_MS
        if (canClick && (action.action == ListReadingAction.CLICK || scrollRegion == null)) {
            // Random current card; the shared detail chooses a safe region and reconfirms it.
            val card = feed.cards.random(random)
            return ListStep.Selected(page, card, feed.shape).also { selection = it }
        }
        val region = scrollRegion ?: return ListStep.Waiting
        val coordinates = gesture.coordinates() ?: return ListStep.Waiting
        val actionId = UUID.randomUUID().toString()
        val checkpoint = Pending(page.version)
        pending = checkpoint
        val request = GestureIntentRequest(
            actionId,
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), "dynamic-list-scroll"
        )
        val result = actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
            awaitReceipt = false) { fresh ->
            DynamicFeed.read(fresh)?.let(::scrollTarget)
        }
        return if (result == GestureStatus.NOT_DISPATCHED) ListStep.Waiting else ListStep.Scrolling
    }

    /** A verified returned visit occupies its scheduled slot, not a successful-read count. */
    internal fun acceptReturned(live: () -> Boolean, chosen: ListStep.Selected,
                                result: DynamicDetailTransaction.Result, page: PageSnapshot): Boolean {
        if (selection !== chosen || !current(live, page) || !result.returnedToParent ||
            !DynamicFeed.matches(page)) return false
        index++
        selection = null
        return true
    }

    private fun nextWake(): Long? {
        if (scope == null) return null
        if (pending != null) return 500L
        val current = plan ?: return null
        val elapsed = (clock() - started).coerceAtLeast(0L)
        val remaining = current.totalMs - elapsed
        if (remaining <= 0) return null
        val due = current.actions.getOrNull(index)?.timing?.startOffsetMs ?: current.totalMs
        return minOf(remaining, if (due > elapsed) due - elapsed else 500L)
    }

    private fun finish(live: () -> Boolean): Long? {
        if (!actionConsumer.isDrained()) return 500L
        val arrived = exitNavigation.returnTo({ active(live) }, DynamicFeed::matches,
            DynamicFeed::nearbySelected, control = DynamicFeed::nearbyControl)
        if (arrived != null && current(live, arrived)) {
            stopRound("ROUND_COMPLETE")
            return null
        }
        return 500L
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: PageSnapshot): Boolean {
        if (!page.isCurrent(accessibility.status())) return false
        if (DynamicFeed.nearbySelected(page)) return !ending
        return selectedMainTab(page)?.let { it != "maintab_layout_nearby" } == true ||
            DynamicFeed.homeScope(page, "AI小陌") != null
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
            }, "dynamic-browsing-worker").apply { isDaemon = true }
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
            if (!live() || Thread.currentThread().isInterrupted) { stopRound(); return null }
            if (scope != null && !active(live)) stopRound()
            if (!usable(accessibility.status())) return null
            if (scope == null && !actionConsumer.isDrained()) return 500L
            val visiting = flight
            if ((visiting != null || ending) && entry?.let(::departureConfirmed) == true) {
                stopRound("ROUND_DEFERRED")
                return null
            }
            if (visiting != null) {
                if (visiting.result == null) {
                    val step = visiting.child.execute { active(live) }
                    visiting.result = step.result
                    if (step.result == null) return step.nextDelayMillis ?: 500L
                }
                val result = checkNotNull(visiting.result)
                if (!result.returnedToParent) {
                    stopRound("ROUND_DEFERRED")
                    return null
                }
                val page = entry?.takeIf { current(live, it) && it.version > visiting.chosen.page.version }
                if (page == null) {
                    requireFact(visiting.chosen.page.version)
                    return 500L
                }
                if (!acceptReturned(live, visiting.chosen, result, page)) {
                    if (departureConfirmed(page)) {
                        stopRound("ROUND_DEFERRED")
                        return null
                    }
                    return 500L
                }
                flight = null
                return nextWake() ?: 1L
            }
            if (ending) return finish(live)
            return when (val next = advance(live, entry)) {
                ListStep.Scrolling -> 500L
                ListStep.Finishing -> finish(live)
                ListStep.Waiting -> nextWake()
                is ListStep.Selected -> {
                    val child = createDetail(checkNotNull(roundIdentity), DynamicFeed::matches) { page ->
                        val current = DynamicFeed.read(page)
                        if (current == null) emptyList() else current.regionsFor(next.card, next.shape)
                    }
                    val started = Flight(next, child)
                    flight = started
                    val step = child.execute { active(live) }
                    started.result = step.result
                    step.nextDelayMillis ?: 1L
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            stopRound()
            return null
        } finally {
            busy.set(false)
        }
    }
}
