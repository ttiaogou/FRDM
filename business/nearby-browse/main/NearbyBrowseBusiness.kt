package com.freedom.business.nearbybrowse

import com.freedom.accessibility.api.*
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.selectedMainTab
import java.util.concurrent.atomic.AtomicBoolean
import android.os.Looper
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.transactions.profile.profilePagePresent
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random

fun createNearbyBrowseBusiness(
    accessibility: AccessibilityClient,
    gesture: GestureApi,
    createProfile: (String, (PageSnapshot) -> Boolean, (PageSnapshot) -> ScreenBounds?) -> ProfileVisitTransaction,
    live: () -> Boolean,
    observe: ((String, String, String?) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
): AutoCloseable = NearbyBrowseBusiness(accessibility, gesture, createProfile, observe = observe, observeAction = observeAction).start(live)

/** Owns the original list, advertisement, profile visit and local budget. */
internal class NearbyBrowseBusiness(
    private val accessibility: AccessibilityClient,
    private val gesture: GestureApi,
    private val createProfile: (String, (PageSnapshot) -> Boolean, (PageSnapshot) -> ScreenBounds?) -> ProfileVisitTransaction,
    private val random: Random = Random.Default,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val observe: ((String, String, String?) -> Unit)? = null,
    private val observeAction: ((TransactionAction.Fact) -> Unit)? = null,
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

    private class PendingAction(val version: Long, val action: ActionStep = ActionStep()) {
        val status: GestureStatus? get() = action.status
    }

    private class Visit(val child: ProfileVisitTransaction, val sourceVersion: Long) {
        var result: ProfileVisitTransaction.Result? = null
    }

    private var deadline = 0L
    @Volatile private var endingAction: PendingAction? = null
    private var closing: PendingAction? = null
    private var closeAttempted = false
    private var swipe: PendingAction? = null
    private var preferProfile = false
    private var visit: Visit? = null

    fun admissionRejection(page: PageSnapshot): String? = when {
        NearbyPage.matches(page) -> null
        NearbyPage.dynamicSelected(page) -> "NEARBY_HOME_UNCONFIRMED"
        page.partialReason != null &&
            (page.sampledRevisionsUnchanged != true ||
                page.nodes.viewIdPresence("com.immomo.momo:id/home_page_layout") != false) ->
            "ADMISSION_EVIDENCE_UNKNOWN"
        else -> "NEARBY_HOME_UNCONFIRMED"
    }

    private fun stopRound(reason: String = "ROUND_ABORTED") {
        if (roundIdentity != null) report(reason)
        roundIdentity = null
        scope = null
        visit?.child?.execute { false }
        visit = null
        listOfNotNull(endingAction, closing, swipe).forEach { actionConsumer.retire(it.action) }
        endingAction = null
        closing = null
        swipe = null
        preferProfile = false
        closeAttempted = false
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: PageSnapshot): Boolean {
        if (!page.isCurrent(accessibility.status())) return false
        if (NearbyPage.dynamicSelected(page)) return endingAction == null
        return selectedMainTab(page)?.let { it != "maintab_layout_nearby" } == true || NearbyPage.otherCategorySelected(page)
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
            }, "nearby-browse-worker").apply { isDaemon = true }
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
            var first: PageSnapshot? = null
            if (scope == null) {
                if (!actionConsumer.isDrained()) return 500L
                first = entry?.takeIf { it.isCurrent(accessibility.status()) } ?: return null
                if (admissionRejection(first) != null) return null
                requestedAfter = -1L
                requestedNotBefore = -1L
                scope = first.finishedStatus
                roundIdentity = UUID.randomUUID().toString()
                report("ROUND_STARTED")
                deadline = clock() + random.nextLong(600L, 801L) * 1_000L
            }
            val next = drive(live, first ?: entry)
            if (scope != null && !active(live)) stopRound()
            return if (scope != null) next ?: 500L else null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            stopRound()
            return null
        } finally {
            busy.set(false)
        }
    }

    private fun drive(live: () -> Boolean, first: PageSnapshot?): Long? {
        if (!active(live)) return null
        val active = visit
        if ((active != null || endingAction != null) && first?.let(::departureConfirmed) == true) {
            stopRound("ROUND_DEFERRED")
            return null
        }
        if (active != null) {
            if (active.result == null) {
                val result = active.child.execute { active(live) }
                if (!result.finished) return 500L
                active.result = result
            }
            val receipt = checkNotNull(active.result)
            if (!receipt.returnedToParent) {
                stopRound("ROUND_DEFERRED")
                return null
            }
            val page = first?.takeIf { current(live, it) && it.version > active.sourceVersion }
            if (page == null) {
                requireFact(active.sourceVersion)
                return null
            }
            if (!NearbyPage.matches(page)) {
                if (departureConfirmed(page) || profilePagePresent(page)) { stopRound("ROUND_DEFERRED") }
                return null
            }
            // A failed but actually returned child ends this visit, not the main business.
            visit = null
            preferProfile = false
            return random.nextLong(500, 701)
        }

        if (endingAction != null) return finish(live, first)
        val supplied = first?.takeIf { current(live, it) }
        val action = swipe ?: closing
        val needsProof = action != null && action.status != null && actionConsumer.isDrained() &&
            (supplied == null || !action.action.hasResultFact(supplied, action.version))
        if (needsProof) {
            val checkpoint = checkNotNull(action)
            requireFact(maxOf(checkpoint.version, supplied?.version ?: -1L), checkpoint.action.resultNotBeforeMillis)
            return null
        }
        val page = supplied ?: return null
        val scope = NearbyPage.listScope(page) ?: run {
            if (departureConfirmed(page)) {
                stopRound("ROUND_DEFERRED")
            }
            return null
        }
        swipe?.let { action ->
            if (action.status == null || !actionConsumer.isDrained() || !action.action.hasResultFact(page, action.version)) return null
            swipe = null
            // The attempt is settled, not necessarily dispatched or successful.
            // Re-evaluate current targets; no historical swipe result grants or denies a visit.
            preferProfile = true
        }

        val content = scope.read()
        val ad = if (content != null) content.advertisement else scope.advertisement()
        closing?.let { action ->
            val status = action.status ?: return null
            if (!actionConsumer.isDrained() || !action.action.hasResultFact(page, action.version)) return null
            closing = null
            when {
                status == GestureStatus.NOT_DISPATCHED ->
                    report("NEARBY_AD_CLOSE_NOT_DISPATCHED", "ANOMALY")
                ad != null && ad.bounds == null ->
                    report("NEARBY_AD_CLOSE_UNCONFIRMED", "ANOMALY")
                ad != null ->
                    report("NEARBY_AD_STILL_PRESENT_AFTER_CLOSE", "ANOMALY")
                // The current complete page no longer contains the known component.
                // Its observed absence is not a successful physical receipt.
                else -> Unit
            }
        }
        if (ad == null) closeAttempted = false

        // Only an unresolved physical action or an active child delays the original deadline.
        if (clock() >= deadline) {
            preferProfile = false
            return finish(live, page)
        }

        val close = ad?.close
        if (close != null && !closeAttempted) {
            val coordinates = gesture.coordinates() ?: return null
            val actionId = UUID.randomUUID().toString()
            val rect = ScreenRect(close.left, close.top, close.right, close.bottom)
            closeAttempted = true
            val checkpoint = PendingAction(page.version)
            closing = checkpoint
            val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
                GestureExecutionContext(coordinates), "nearby-ad-close")
            actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
                awaitReceipt = false) { fresh -> NearbyPage.advertisement(fresh)?.takeIf { it == ad }?.close }
            return random.nextLong(500, 701)
        }

        content ?: return null
        val region = content.scrollRegion
        val target = if (preferProfile || region == null)
            content.targets().randomOrNull(random)
        else null
        if (target != null) {
            val child = createProfile(checkNotNull(roundIdentity), NearbyPage::matches) { fresh ->
                target.bounds.takeIf { NearbyPage.target(fresh, it) == target }
            }
            val started = Visit(child, page.version)
            visit = started
            val result = child.execute { active(live) }
            if (result.finished) started.result = result
            return 500L
        }

        if (region == null) return null
        val coordinates = gesture.coordinates() ?: return null
        val id = UUID.randomUUID().toString()
        val checkpoint = PendingAction(page.version)
        swipe = checkpoint
        val request = GestureIntentRequest(
            id, GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), "nearby-list-scroll"
        )
        val submitted = actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
            awaitReceipt = false) { fresh -> NearbyPage.read(fresh)?.scrollRegion }
        if (submitted == GestureStatus.NOT_DISPATCHED) preferProfile = true
        return random.nextLong(500, 701)
    }

    private fun finish(live: () -> Boolean, supplied: PageSnapshot?): Long? {
        if (!active(live) || !actionConsumer.isDrained()) return null
        val current = supplied?.takeIf { current(live, it) }
        val pending = endingAction
        val needsProof = pending != null && pending.status != null &&
            (current == null || !pending.action.hasResultFact(current, pending.version))
        if (needsProof) {
            val checkpoint = checkNotNull(pending)
            requireFact(maxOf(checkpoint.version, current?.version ?: -1L), checkpoint.action.resultNotBeforeMillis)
            return null
        }
        val page = current ?: return null
        endingAction?.let { action ->
            val status = action.status ?: return null
            if (!action.action.hasResultFact(page, action.version)) return null
            if (status == GestureStatus.COMPLETED && NearbyPage.dynamicSelected(page)) {
                endingAction = null
                stopRound("ROUND_COMPLETE")
                return null
            }
            if (status != GestureStatus.COMPLETED && status != GestureStatus.NOT_DISPATCHED) {
                // Failure or unknown is not a successful arrival; never replay it.
                stopRound("ROUND_DEFERRED")
                return null
            }
            if (status == GestureStatus.COMPLETED || !NearbyPage.matches(page)) {
                // Do not infer arrival or departure from missing partial evidence.
                if (NearbyPage.dynamicSelected(page) || NearbyPage.matches(page) || departureConfirmed(page))
                    stopRound("ROUND_DEFERRED")
                return null
            }
            // Only a definite non-dispatch on the still-valid nearby page permits another attempt.
            endingAction = null
        }
        val target = NearbyPage.dynamicControl(page) ?: return null
        val coordinate = gesture.coordinates() ?: return null
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        val actionId = UUID.randomUUID().toString()
        val checkpoint = PendingAction(page.version)
        endingAction = checkpoint
        val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
            GestureExecutionContext(coordinate), "nearby-close-dynamic")
        actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
            awaitReceipt = false, locateTarget = NearbyPage::dynamicControl)
        return random.nextLong(500, 701)
    }

}
