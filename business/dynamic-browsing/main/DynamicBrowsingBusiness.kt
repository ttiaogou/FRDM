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
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.nativeActive
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import java.util.UUID
import kotlin.random.Random

private const val LIST_SWIPE_MS = 1800L
private const val LIST_CLICK_MS = 1000L

internal sealed interface ListStep {
    data class Selected(val card: DynamicCard, val shape: FeedShape) : ListStep
    data object Scrolling : ListStep
    data object Finishing : ListStep
    data object Waiting : ListStep
    data class PlannedWait(val millis: Long) : ListStep
}

/** Each business owns the direct detail invocation and its own reading budget. */
internal class DynamicBrowsingBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val observation: Observation?,
    private val createDetail: (String?, (AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction =
        { _, source, locate -> createDynamicDetailTransaction(service, gesture, null, source, locate) },
    private val factClock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    @Volatile private var roundIdentity: String? = null
    private val actionConsumer = TransactionAction(service, gesture, origin = { roundIdentity }, factClock = factClock,
        observation = observation, observationOrigin = RoundOrigin("dynamic-browsing", null, null))

    private fun report(reason: String, nature: String = "NORMAL",
                       phase: ObservationCyclePhase = ObservationCyclePhase.STEP) {
        val round = roundIdentity
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromBusiness("dynamic-browsing", round,
                reason, phase, nature == "FAULT"), occurredAtNanos = System.nanoTime())
        } }
    }

    private var plan: ListReadingPlan? = null
    private var started = 0L
    private var index = 0
    @Volatile private var ending = false
    private val exitStep = ActionStep()
    private var selection: ListStep.Selected? = null

    private class Flight(val chosen: ListStep.Selected, val child: DynamicDetailTransaction) {
        var result: DynamicDetailTransaction.Result? = null
    }
    private var flight: Flight? = null

    private var pending: ActionStep? = null

    fun admissionRejection(page: AccessibilityNodeInfo): String? =
        if (DynamicFeed.matches(page)) null else "DYNAMIC_HOME_UNCONFIRMED"

    /** Dynamic browsing owns feed evidence and decides whether its round has returned. */
    @Suppress("DEPRECATION")
    private fun returnToFeed(live: () -> Boolean): AccessibilityNodeInfo? {
        if (!live()) return null
        fun readSide(): Pair<AccessibilityNodeInfo, Boolean>? {
            val page = service.rootInActiveWindow ?: return null
            if (!nativeActive(page) || !live()) { page.recycle(); return null }
            val source = DynamicFeed.matches(page)
            val destination = DynamicFeed.nearbySelected(page)
            return if (source == destination) { page.recycle(); null } else page to destination
        }
        var observation = readSide() ?: return null
        if (exitStep.submitted || observation.second) {
            if (observation.second) {
                actionConsumer.clearReturnCheckpoint(exitStep)
                return observation.first
            }
            if (exitStep.status == null) return null
            actionConsumer.clearReturnCheckpoint(exitStep)
        }
        val target = DynamicFeed.nearbyControl(observation.first) ?: return null
        if (actionConsumer.tap(live, observation.first, target, exitStep) { fresh ->
                if (!DynamicFeed.nearbySelected(fresh)) DynamicFeed.nearbyControl(fresh) else null
            } == GestureStatus.NOT_DISPATCHED) return null
        val arrived = readSide() ?: return null
        if (!arrived.second || !live()) { arrived.first.recycle(); return null }
        actionConsumer.clearReturnCheckpoint(exitStep)
        return arrived.first
    }

    private fun finishTask(reason: String = "ROUND_ABORTED", nature: String = "NORMAL") {
        if (plan != null) report(reason, nature, phase = when (reason) {
            "ROUND_COMPLETE" -> ObservationCyclePhase.COMPLETE
            "ROUND_DEFERRED" -> ObservationCyclePhase.DEFERRED
            else -> ObservationCyclePhase.ABORT
        })
        roundIdentity = null
        flight?.child?.execute { false }
        flight = null
        pending?.let(actionConsumer::retire)
        pending = null
        actionConsumer.clearReturnCheckpoint(exitStep)
        plan = null
        selection = null
        ending = false
    }

    internal fun advance(live: () -> Boolean, page: AccessibilityNodeInfo): ListStep {
        if (!live()) return ListStep.Waiting
        val home = DynamicFeed.homeScope(page) ?: return ListStep.Waiting
        home.use {
            if (plan == null) {
                plan = ReadingPolicy.listPlan(random.nextLong(120_000L, 300_001L), LIST_SWIPE_MS, LIST_CLICK_MS, random)
                started = clock()
                index = 0
                roundIdentity = UUID.randomUUID().toString()
                report("ROUND_STARTED", phase = ObservationCyclePhase.START)
            }
            if (!live()) return ListStep.Waiting
            val current = checkNotNull(plan)
            pending?.let { action ->
                val status = action.status ?: return ListStep.Waiting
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
            val action = current.actions.getOrNull(index) ?: return ListStep.PlannedWait(current.totalMs - elapsed)
            if (elapsed < action.timing.startOffsetMs) return ListStep.PlannedWait(action.timing.startOffsetMs - elapsed)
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
            val checkpoint = ActionStep()
            pending = checkpoint
            val request = GestureIntentRequest(
                actionId,
                GestureIntent.VerticalSwipe(ScreenRect(target.left, target.top, target.right, target.bottom),
                    VerticalSwipeDirection.UP, 520L),
                GestureExecutionContext(coordinates), "dynamic-list-scroll"
            )
            val result = actionConsumer.submit(live, page, request, checkpoint) { fresh ->
                DynamicFeed.scrollRegion(fresh)
            }
            if (result == GestureStatus.NOT_DISPATCHED) {
                pending = null
                return ListStep.Waiting
            }
            return ListStep.Scrolling
        }
    }

    /** A verified returned visit occupies its scheduled slot, not a successful-read count. */
    internal fun acceptReturned(live: () -> Boolean, chosen: ListStep.Selected,
                                result: DynamicDetailTransaction.Result, page: AccessibilityNodeInfo): Boolean {
        if (selection !== chosen || !live() || !result.returnedToParent ||
            !DynamicFeed.matches(page)) return false
        index++
        selection = null
        return true
    }

    private fun finish(live: () -> Boolean) {
        val arrived = returnToFeed(live)
        try {
            if (arrived != null && live()) {
                finishTask("ROUND_COMPLETE")
            }
        } finally { arrived?.recycle() }
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (DynamicFeed.nearbySelected(page)) return !ending
        return selectedMainTab(page)?.let { it != "maintab_layout_nearby" } == true ||
            DynamicFeed.otherCategorySelected(page)
    }


    @Suppress("DEPRECATION")
    private fun execute(live: () -> Boolean) {
        while (true) {
            var owned: AccessibilityNodeInfo? = null
            try {
                if (!live()) { finishTask(); return }
                val entry = service.rootInActiveWindow ?: return
                owned = entry
                if (entry.packageName?.toString() != "com.immomo.momo" || plan != null && departureConfirmed(entry)) {
                    if (plan != null) finishTask("ROUND_DEFERRED")
                    return
                }
                val visiting = flight
                if (visiting != null) {
                    if (!nativeActive(entry)) return
                    val result = visiting.result
                    if (result == null) {
                        visiting.result = visiting.child.execute(live) ?: return
                        // Read the parent from a fresh native root after the child result.
                        continue
                    }
                    if (!result.returnedToParent) {
                        finishTask("ROUND_DEFERRED")
                        return
                    }
                    if (!acceptReturned(live, visiting.chosen, result, entry)) return
                    flight = null
                    continue
                }
                if (ending) return finish(live)
                return when (val next = advance(live, entry)) {
                    ListStep.Scrolling -> {
                        if (pending?.status != null) continue
                        Unit
                    }
                    ListStep.Finishing -> finish(live)
                    ListStep.Waiting -> Unit
                    is ListStep.PlannedWait -> {
                        owned?.recycle()
                        owned = null
                        Thread.sleep(next.millis)
                        continue
                    }
                    is ListStep.Selected -> {
                        val child = createDetail(roundIdentity, DynamicFeed::matches) { page ->
                            DynamicFeed.read(page)?.regionsFor(next.card, next.shape).orEmpty()
                        }
                        flight = Flight(next, child)
                        continue
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                finishTask()
                return
            } finally {
                owned?.recycle()
            }
        }
    }
}
