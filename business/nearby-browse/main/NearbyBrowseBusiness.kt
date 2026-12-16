package com.freedom.business.nearbybrowse

import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.RoundOrigin
import com.freedom.observation.event.ObservationCyclePhase

import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.selectedMainTab
import java.util.concurrent.atomic.AtomicBoolean
import android.os.Looper
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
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
    service: AccessibilityService,
    registerEvent: (() -> Unit) -> AutoCloseable,
    gesture: GestureApi,
    createProfile: (String, (AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> Rect?) -> ProfileVisitTransaction,
    live: () -> Boolean,
    generation: Long,
    observation: Observation?,
    uiSink: ((String, String, String?) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
): AutoCloseable = NearbyBrowseBusiness(service, gesture, createProfile, generation = generation, observation = observation, uiSink = uiSink, observeAction = observeAction).start(live, registerEvent)

/** Owns the original list, advertisement, profile visit and local budget. */
internal class NearbyBrowseBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val createProfile: (String, (AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> Rect?) -> ProfileVisitTransaction,
    private val random: Random = Random.Default,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val generation: Long,
    private val observation: Observation?,
    private val uiSink: ((String, String, String?) -> Unit)? = null,
    private val observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    private val factClock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val busy = AtomicBoolean(false)
    @Volatile private var roundIdentity: String? = null
    private val actionConsumer = TransactionAction(service, gesture, origin = { roundIdentity }, observeAction = observeAction, factClock = factClock,
        observation = observation, observationOrigin = RoundOrigin("nearby-browse", generation, null, null))

    private fun active(live: () -> Boolean) =
        !Thread.currentThread().isInterrupted && live() && roundIdentity != null

    private fun current(live: () -> Boolean, page: AccessibilityNodeInfo) =
        active(live) && nativeActive(page)

    private fun report(reason: String, nature: String = "NORMAL",
                       phase: ObservationCyclePhase = ObservationCyclePhase.STEP) {
        val round = roundIdentity
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromBusiness("nearby-browse", generation, round,
                reason, phase, nature == "FAULT"), occurredAtNanos = System.nanoTime())
        } }
        uiSink?.let { sink -> runCatching { sink(reason, nature, round) } }
    }

    private class PendingAction(val action: ActionStep = ActionStep()) {
        val status: GestureStatus? get() = action.status
    }

    private class Visit(val child: ProfileVisitTransaction) {
        var result: ProfileVisitTransaction.Result? = null
    }

    private var deadline = 0L
    @Volatile private var endingAction: PendingAction? = null
    private var closing: PendingAction? = null
    private var closeAttempted = false
    private var swipe: PendingAction? = null
    private var preferProfile = false
    private var visit: Visit? = null

    fun admissionRejection(page: AccessibilityNodeInfo): String? = when {
        NearbyPage.matches(page) -> null
        NearbyPage.dynamicSelected(page) -> "NEARBY_HOME_UNCONFIRMED"
        else -> "NEARBY_HOME_UNCONFIRMED"
    }

    private fun stopRound(reason: String = "ROUND_ABORTED", nature: String = "NORMAL") {
        if (roundIdentity != null) report(reason, nature, phase = when (reason) {
            "ROUND_COMPLETE" -> ObservationCyclePhase.COMPLETE
            "ROUND_DEFERRED" -> ObservationCyclePhase.DEFERRED
            else -> ObservationCyclePhase.ABORT
        })
        roundIdentity = null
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
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (NearbyPage.dynamicSelected(page)) return endingAction == null
        return selectedMainTab(page)?.let { it != "maintab_layout_nearby" } == true || NearbyPage.otherCategorySelected(page)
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
            }, "nearby-browse-worker").apply { isDaemon = true }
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
            if (!actionConsumer.isDrained()) return 500L
            val root = service.rootInActiveWindow ?: return null
            owned = root
            if (root.packageName?.toString() != "com.immomo.momo" ||
                roundIdentity != null && departureConfirmed(root)) {
                if (roundIdentity != null) stopRound("ROUND_DEFERRED")
                return null
            }
            if (!nativeActive(root)) return null
            if (roundIdentity == null) {
                if (admissionRejection(root) != null) return null
                roundIdentity = UUID.randomUUID().toString()
                report("ROUND_STARTED", phase = ObservationCyclePhase.START)
                deadline = clock() + random.nextLong(600L, 801L) * 1_000L
            }
            val next = drive(live, root)
            if (roundIdentity != null && !active(live)) stopRound()
            return if (roundIdentity != null) next ?: 500L else null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            stopRound()
            return null
        } finally {
            owned?.recycle()
            busy.set(false)
        }
    }

    private fun drive(live: () -> Boolean, first: AccessibilityNodeInfo?): Long? {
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
                // Re-read the parent only after the child result, on the next step.
                return 500L
            }
            val receipt = checkNotNull(active.result)
            if (!receipt.returnedToParent) {
                stopRound("ROUND_DEFERRED")
                return null
            }
            val page = first?.takeIf { current(live, it) }
            if (page == null) return null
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
        val page = supplied ?: return null
        val scope = NearbyPage.listScope(page) ?: run {
            if (departureConfirmed(page)) {
                stopRound("ROUND_DEFERRED")
            }
            return null
        }
        scope.use {
            swipe?.let { action ->
                if (action.status == null || !actionConsumer.isDrained()) return null
                swipe = null
                // The attempt is settled, not necessarily dispatched or successful.
                // Re-evaluate current targets; no historical swipe result grants or denies a visit.
                preferProfile = true
            }

            val ad = scope.advertisement()
            closing?.let { action ->
                val status = action.status ?: return null
                if (!actionConsumer.isDrained()) return null
                closing = null
                when {
                    status == GestureStatus.NOT_DISPATCHED ->
                        report("NEARBY_AD_CLOSE_NOT_DISPATCHED", "NORMAL")
                    ad != null && ad.bounds == null ->
                        report("NEARBY_AD_CLOSE_UNCONFIRMED", if (status == GestureStatus.CANCELLED) "NORMAL" else "FAULT")
                    ad != null ->
                        report("NEARBY_AD_STILL_PRESENT_AFTER_CLOSE", if (status == GestureStatus.CANCELLED) "NORMAL" else "FAULT")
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
                val checkpoint = PendingAction()
                closing = checkpoint
                val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
                    GestureExecutionContext(coordinates), "nearby-ad-close")
                actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
                    awaitReceipt = false) { fresh -> NearbyPage.advertisement(fresh)?.takeIf { it == ad }?.close }
                return random.nextLong(500, 701)
            }

            val region = scope.scrollRegion(ad)
            val target = if (preferProfile || region == null)
                scope.read(ad)?.targets()?.randomOrNull(random)
            else null
            if (target != null) {
                val child = createProfile(checkNotNull(roundIdentity), NearbyPage::matches) { fresh ->
                    target.bounds.takeIf { NearbyPage.target(fresh, it) == target }
                }
                val started = Visit(child)
                visit = started
                val result = child.execute { active(live) }
                if (result.finished) started.result = result
                return 500L
            }

            if (region == null) return null
            val coordinates = gesture.coordinates() ?: return null
            val id = UUID.randomUUID().toString()
            val checkpoint = PendingAction()
            swipe = checkpoint
            val request = GestureIntentRequest(
                id, GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                    VerticalSwipeDirection.UP, 520L),
                GestureExecutionContext(coordinates), "nearby-list-scroll"
            )
            val submitted = actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
                awaitReceipt = false) { fresh -> NearbyPage.scrollRegion(fresh) }
            if (submitted == GestureStatus.NOT_DISPATCHED) preferProfile = true
            return random.nextLong(500, 701)
        }
    }

    private fun finish(live: () -> Boolean, supplied: AccessibilityNodeInfo?): Long? {
        if (!active(live) || !actionConsumer.isDrained()) return null
        val current = supplied?.takeIf { current(live, it) }
        val page = current ?: return null
        endingAction?.let { action ->
            val status = action.status ?: return null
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
                if (NearbyPage.dynamicSelected(page) || NearbyPage.matches(page) || departureConfirmed(page)) {
                    if (status == GestureStatus.COMPLETED && NearbyPage.matches(page))
                        stopRound("NEARBY_RETURN_NO_PROGRESS", "FAULT")
                    else stopRound("ROUND_DEFERRED")
                }
                return null
            }
            // Only a definite non-dispatch on the still-valid nearby page permits another attempt.
            endingAction = null
        }
        val target = NearbyPage.dynamicControl(page) ?: return null
        val coordinate = gesture.coordinates() ?: return null
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        val actionId = UUID.randomUUID().toString()
        val checkpoint = PendingAction()
        endingAction = checkpoint
        val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
            GestureExecutionContext(coordinate), "nearby-close-dynamic")
        actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
            awaitReceipt = false, locateTarget = NearbyPage::dynamicControl)
        return random.nextLong(500, 701)
    }

}
