package com.freedom.business.dynamicbrowsing

import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.RoundOrigin
import com.freedom.observation.event.ObservationCyclePhase

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.ocr.OcrRecognition
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.selectedMainTab
import java.util.concurrent.atomic.AtomicBoolean
import android.os.Looper
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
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
    data class Selected(val card: DynamicCard, val shape: FeedShape) : ListStep
    data object Scrolling : ListStep
    data object Finishing : ListStep
    data object Waiting : ListStep
}

/** Each business owns the direct detail invocation and its own reading budget. */
fun createDynamicBrowsingBusiness(
    service: AccessibilityService,
    registerEvent: (() -> Unit) -> AutoCloseable,
    gesture: GestureApi,
    ocr: OcrRecognition,
    live: () -> Boolean,
    generation: Long,
    observation: Observation?,
    uiSink: ((String, String, String?) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    createDetail: (String, (AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction =
        { _, source, locate -> createDynamicDetailTransaction(service, gesture, ocr, source, locate) }
): AutoCloseable = DynamicBrowsingBusiness(service, gesture, generation = generation, observation = observation, uiSink = uiSink,
    observeAction = observeAction, createDetail = createDetail).start(live, registerEvent)

internal class DynamicBrowsingBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val generation: Long,
    private val observation: Observation?,
    private val uiSink: ((String, String, String?) -> Unit)? = null,
    private val observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    private val createDetail: (String, (AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction =
        { _, source, locate -> createDynamicDetailTransaction(service, gesture, null, source, locate) },
    private val factClock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val busy = AtomicBoolean(false)
    @Volatile private var roundIdentity: String? = null
    private val actionConsumer = TransactionAction(service, gesture, origin = { roundIdentity }, observeAction = observeAction, factClock = factClock,
        observation = observation, observationOrigin = RoundOrigin("dynamic-browsing", generation, null, null))

    private fun active(live: () -> Boolean) =
        !Thread.currentThread().isInterrupted && live() && roundIdentity != null

    private fun current(live: () -> Boolean, page: AccessibilityNodeInfo) =
        active(live) && nativeActive(page)

    private fun report(reason: String, nature: String = "NORMAL",
                       phase: ObservationCyclePhase = ObservationCyclePhase.STEP) {
        val round = roundIdentity
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromBusiness("dynamic-browsing", generation, round,
                reason, phase, nature == "FAULT"), occurredAtNanos = System.nanoTime())
        } }
        uiSink?.let { sink -> runCatching { sink(reason, nature, round) } }
    }

    private var plan: ListReadingPlan? = null
    private var started = 0L
    private var index = 0
    @Volatile private var ending = false
    private var exitNavigation = createComponentReturn(service, gesture, { roundIdentity }, observeAction,
            observation, RoundOrigin("dynamic-browsing", generation, null, null))
    private var selection: ListStep.Selected? = null

    private class Flight(val chosen: ListStep.Selected, val child: DynamicDetailTransaction) {
        var result: DynamicDetailTransaction.Result? = null
    }
    private var flight: Flight? = null

    private class Pending(val action: ActionStep = ActionStep())
    private var pending: Pending? = null

    fun admissionRejection(page: AccessibilityNodeInfo): String? = when {
        DynamicFeed.matches(page) -> null
        DynamicFeed.nearbySelected(page) -> "DYNAMIC_HOME_UNCONFIRMED"
        else -> "DYNAMIC_HOME_UNCONFIRMED"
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
        pending?.let { actionConsumer.retire(it.action) }
        if (actionConsumer.isDrained()) pending = null
        exitNavigation.returnTo({ false }, { false }, { false }) { null }
        plan = null
        selection = null
        ending = false
    }

    internal fun advance(live: () -> Boolean, entry: AccessibilityNodeInfo): ListStep =
        advancePage(live, entry)

    private fun advancePage(live: () -> Boolean, page: AccessibilityNodeInfo): ListStep {
        if (!live() || !nativeActive(page)) return ListStep.Waiting
        val home = DynamicFeed.homeScope(page) ?: run {
            if (roundIdentity != null && departureConfirmed(page)) {
                stopRound("ROUND_DEFERRED")
            }
            return ListStep.Waiting
        }
        home.use {
            if (roundIdentity == null) {
                if (!actionConsumer.isDrained()) return ListStep.Waiting
                roundIdentity = UUID.randomUUID().toString()
                report("ROUND_STARTED", phase = ObservationCyclePhase.START)
                ending = false
                exitNavigation = createComponentReturn(service, gesture, { roundIdentity }, observeAction,
            observation, RoundOrigin("dynamic-browsing", generation, null, null))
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
                if (!actionConsumer.isDrained()) return ListStep.Waiting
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
            while (index + 1 < current.actions.size &&
                elapsed >= current.actions[index + 1].timing.startOffsetMs) index++
            val action = current.actions.getOrNull(index) ?: return ListStep.Waiting
            if (elapsed < action.timing.startOffsetMs) return ListStep.Waiting
            // The scheduled preference applies when both actions are available. A missing
            // safe target region excludes only its own action; an alternative must fit the
            // original round budget using its own serial gesture allowance.
            val remaining = current.totalMs - elapsed
            // Scheduled swipes need no card content. Parse cards only for an eligible click.
            var region = if (action.action != ListReadingAction.CLICK && remaining >= LIST_SWIPE_MS)
                home.scrollRegion() else null
            if (region == null && remaining >= LIST_CLICK_MS) {
                val feed = home.read() ?: return ListStep.Waiting
                if (feed.loading) return ListStep.Waiting
                if (feed.cards.isNotEmpty()) {
                    val card = feed.cards.random(random)
                    return ListStep.Selected(card, feed.shape).also { selection = it }
                }
                region = feed.scrollRegion?.takeIf { remaining >= LIST_SWIPE_MS }
            } else if (region == null && remaining >= LIST_SWIPE_MS && action.action == ListReadingAction.CLICK) {
                region = home.scrollRegion()
            }
            val target = region ?: return ListStep.Waiting
            val coordinates = gesture.coordinates() ?: return ListStep.Waiting
            val actionId = UUID.randomUUID().toString()
            val checkpoint = Pending()
            pending = checkpoint
            val request = GestureIntentRequest(
                actionId,
                GestureIntent.VerticalSwipe(ScreenRect(target.left, target.top, target.right, target.bottom),
                    VerticalSwipeDirection.UP, 520L),
                GestureExecutionContext(coordinates), "dynamic-list-scroll"
            )
            val result = actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
                awaitReceipt = false) { fresh ->
                DynamicFeed.scrollRegion(fresh)
            }
            return if (result == GestureStatus.NOT_DISPATCHED) ListStep.Waiting else ListStep.Scrolling
        }
    }

    /** A verified returned visit occupies its scheduled slot, not a successful-read count. */
    internal fun acceptReturned(live: () -> Boolean, chosen: ListStep.Selected,
                                result: DynamicDetailTransaction.Result, page: AccessibilityNodeInfo): Boolean {
        if (selection !== chosen || !current(live, page) || !result.returnedToParent ||
            !DynamicFeed.matches(page)) return false
        index++
        selection = null
        return true
    }

    private fun nextWake(): Long? {
        if (roundIdentity == null) return null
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
        try {
            if (arrived != null && current(live, arrived)) {
                stopRound("ROUND_COMPLETE")
                return null
            }
            return 500L
        } finally { arrived?.recycle() }
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (DynamicFeed.nearbySelected(page)) return !ending
        return selectedMainTab(page)?.let { it != "maintab_layout_nearby" } == true ||
            DynamicFeed.otherCategorySelected(page)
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
                        if (!current() || roundIdentity == null) break
                        if (delay == null) wake.take()
                        else {
                            val due = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delay.coerceAtLeast(1L))
                            while (current()) {
                                val left = due - System.nanoTime()
                                if (left <= 0L || wake.poll(left, TimeUnit.NANOSECONDS) == null) break
                                if (departureNow()) { stopRound("ROUND_DEFERRED"); break }
                            }
                        }
                        if (roundIdentity == null) break
                    }
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                } catch (_: RuntimeException) {
                    if (roundIdentity != null) stopRound("BUSINESS_WORKER_EXCEPTION", "FAULT")
                    else report("BUSINESS_WORKER_EXCEPTION", "FAULT")
                } finally {
                    try { if (roundIdentity != null) stopRound() }
                    finally { synchronized(lock) { worker = null; launchLocked() } }
                }
            }, "dynamic-browsing-worker").apply { isDaemon = true }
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

    @Suppress("DEPRECATION")
    fun execute(live: () -> Boolean): Long? {
        if (Looper.myLooper() == Looper.getMainLooper() || !busy.compareAndSet(false, true)) return null
        var owned: AccessibilityNodeInfo? = null
        try {
            if (!live() || Thread.currentThread().isInterrupted) { stopRound(); return null }
            if (roundIdentity != null && !active(live)) stopRound()
            if (!actionConsumer.isDrained()) return 500L
            val entry = service.rootInActiveWindow ?: return null
            owned = entry
            if (entry.packageName?.toString() != "com.immomo.momo" || roundIdentity != null && departureConfirmed(entry)) {
                if (roundIdentity != null) stopRound("ROUND_DEFERRED")
                return null
            }
            if (!nativeActive(entry)) return null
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
                    // Read the parent after the child has actually finished, on the next step.
                    return 1L
                }
                val result = checkNotNull(visiting.result)
                if (!result.returnedToParent) {
                    stopRound("ROUND_DEFERRED")
                    return null
                }
                val page = entry.takeIf { current(live, it) }
                if (page == null) return 500L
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
            owned?.recycle()
            busy.set(false)
        }
    }
}
