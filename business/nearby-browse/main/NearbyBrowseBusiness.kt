package com.freedom.business.nearbybrowse

import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.RoundOrigin
import com.freedom.observation.event.ObservationCyclePhase

import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.selectedMainTab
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
import kotlin.random.Random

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
    @Volatile private var roundIdentity: String? = null
    private val actionConsumer = TransactionAction(service, gesture, origin = { roundIdentity }, observeAction = observeAction, factClock = factClock,
        observation = observation, observationOrigin = RoundOrigin("nearby-browse", generation, null, null))

    private fun active(live: () -> Boolean) =
        live() && roundIdentity != null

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

    @Suppress("DEPRECATION")
    private fun nativeActive(page: AccessibilityNodeInfo): Boolean {
        if (page.packageName?.toString() != "com.immomo.momo") return false
        val window = page.window ?: return false
        return try { window.isActive && window.id == page.windowId } finally { window.recycle() }
    }

    @Suppress("DEPRECATION")
    private fun execute(live: () -> Boolean) {
        while (true) {
            var owned: AccessibilityNodeInfo? = null
            try {
                val root = service.rootInActiveWindow ?: return
                owned = root
                if (!live()) { stopRound(); return }
                if (root.packageName?.toString() != "com.immomo.momo" ||
                    roundIdentity != null && departureConfirmed(root)) {
                    if (roundIdentity != null) stopRound("ROUND_DEFERRED")
                    return
                }
                if (!nativeActive(root)) return
                if (roundIdentity == null) {
                    if (admissionRejection(root) != null) return
                    roundIdentity = UUID.randomUUID().toString()
                    report("ROUND_STARTED", phase = ObservationCyclePhase.START)
                    deadline = clock() + random.nextLong(600L, 801L) * 1_000L
                }
                val previousSwipe = swipe
                val previousClose = closing
                val previousEnding = endingAction
                val previousChild = visit
                val previousResult = previousChild?.result
                drive(live, root)
                if (roundIdentity != null && !active(live)) stopRound()
                if (roundIdentity == null) return
                if (actionConsumer.isDrained() && (
                    swipe?.let { it !== previousSwipe && it.status != null && it.status != GestureStatus.NOT_DISPATCHED } == true ||
                    closing?.let { it !== previousClose && it.status != null } == true ||
                    endingAction?.let { it !== previousEnding && it.status != null &&
                        it.status != GestureStatus.NOT_DISPATCHED } == true)) continue
                val currentChild = visit
                // Continue on a newly settled action or confirmed child transition.
                if (currentChild?.result != null && (currentChild !== previousChild || previousResult == null)) continue
                if (previousChild != null && previousResult != null && currentChild == null) continue
                return
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                stopRound()
                return
            } finally {
                owned?.recycle()
            }
        }
    }

    private fun drive(live: () -> Boolean, first: AccessibilityNodeInfo?) {
        if (!active(live)) return
        val active = visit
        if ((active != null || endingAction != null) && first?.let(::departureConfirmed) == true) {
            stopRound("ROUND_DEFERRED")
            return
        }
        if (active != null) {
            if (active.result == null) {
                val result = active.child.execute { active(live) }
                if (!result.finished) return
                active.result = result
                // Re-read the parent only after the child result, on the next step.
                return
            }
            val receipt = checkNotNull(active.result)
            if (!receipt.returnedToParent) {
                stopRound("ROUND_DEFERRED")
                return
            }
            val page = first?.takeIf { current(live, it) }
            if (page == null) return
            if (!NearbyPage.matches(page)) {
                if (departureConfirmed(page) || profilePagePresent(page)) { stopRound("ROUND_DEFERRED") }
                return
            }
            // A failed but actually returned child ends this visit, not the main business.
            visit = null
            preferProfile = false
            return
        }

        if (endingAction != null) return finish(live, first)
        val supplied = first?.takeIf { current(live, it) }
        val page = supplied ?: return
        val scope = NearbyPage.listScope(page) ?: run {
            if (departureConfirmed(page)) {
                stopRound("ROUND_DEFERRED")
            }
            return
        }
        scope.use {
            swipe?.let { action ->
                if (action.status == null || !actionConsumer.isDrained()) return
                swipe = null
                // The attempt is settled, not necessarily dispatched or successful.
                // Re-evaluate current targets; no historical swipe result grants or denies a visit.
                preferProfile = true
            }

            val ad = scope.advertisement()
            closing?.let { action ->
                val status = action.status ?: return
                if (!actionConsumer.isDrained()) return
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
                val coordinates = gesture.coordinates() ?: return
                val actionId = UUID.randomUUID().toString()
                val rect = ScreenRect(close.left, close.top, close.right, close.bottom)
                closeAttempted = true
                val checkpoint = PendingAction()
                closing = checkpoint
                val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
                    GestureExecutionContext(coordinates), "nearby-ad-close")
                actionConsumer.submit({ active(live) }, page, request, checkpoint.action) { fresh -> NearbyPage.advertisement(fresh)?.takeIf { it == ad }?.close }
                return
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
                return
            }

            if (region == null) return
            val coordinates = gesture.coordinates() ?: return
            val id = UUID.randomUUID().toString()
            val checkpoint = PendingAction()
            swipe = checkpoint
            val request = GestureIntentRequest(
                id, GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                    VerticalSwipeDirection.UP, 520L),
                GestureExecutionContext(coordinates), "nearby-list-scroll"
            )
            val submitted = actionConsumer.submit({ active(live) }, page, request, checkpoint.action) { fresh -> NearbyPage.scrollRegion(fresh) }
            if (submitted == GestureStatus.NOT_DISPATCHED) {
                preferProfile = true
                if (actionConsumer.isDrained()) swipe = null
            }
            return
        }
    }

    private fun finish(live: () -> Boolean, supplied: AccessibilityNodeInfo?) {
        if (!active(live) || !actionConsumer.isDrained()) return
        val current = supplied?.takeIf { current(live, it) }
        val page = current ?: return
        endingAction?.let { action ->
            val status = action.status ?: return
            if (status == GestureStatus.COMPLETED && NearbyPage.dynamicSelected(page)) {
                endingAction = null
                stopRound("ROUND_COMPLETE")
                return
            }
            if (status != GestureStatus.COMPLETED && status != GestureStatus.NOT_DISPATCHED) {
                // Failure or unknown is not a successful arrival; never replay it.
                stopRound("ROUND_DEFERRED")
                return
            }
            if (status == GestureStatus.COMPLETED || !NearbyPage.matches(page)) {
                // Do not infer arrival or departure from missing partial evidence.
                if (NearbyPage.dynamicSelected(page) || NearbyPage.matches(page) || departureConfirmed(page)) {
                    if (status == GestureStatus.COMPLETED && NearbyPage.matches(page))
                        stopRound("NEARBY_RETURN_NO_PROGRESS", "FAULT")
                    else stopRound("ROUND_DEFERRED")
                }
                return
            }
            // Only a definite non-dispatch on the still-valid nearby page permits another attempt.
            endingAction = null
        }
        val target = NearbyPage.dynamicControl(page) ?: return
        val coordinate = gesture.coordinates() ?: return
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        val actionId = UUID.randomUUID().toString()
        val checkpoint = PendingAction()
        endingAction = checkpoint
        val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
            GestureExecutionContext(coordinate), "nearby-close-dynamic")
        val status = actionConsumer.submit({ active(live) }, page, request, checkpoint.action, locateTarget = NearbyPage::dynamicControl)
        if (status == GestureStatus.NOT_DISPATCHED && actionConsumer.isDrained()) endingAction = null
        return
    }

}
