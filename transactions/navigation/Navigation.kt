package com.freedom.transactions.navigation

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import kotlin.random.Random

/** Owns only actual page transitions and return results.
 * The caller supplies its own local page rules. No generic page supply or version gate. */
@Suppress("DEPRECATION")
internal class Navigation(
    private val service: AccessibilityService,
    private val actionConsumer: TransactionAction,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val observation: Observation? = null,
    private val observationOrigin: () -> RoundOrigin? = { null }
) {
    private fun active(current: () -> Boolean) = !Thread.currentThread().isInterrupted && current()

    private fun activeRoot(page: AccessibilityNodeInfo): Boolean {
        if (page.packageName?.toString() != "com.immomo.momo") return false
        val window = page.window ?: return false
        return try { window.isActive && window.id == page.windowId } finally { window.recycle() }
    }

    private fun report(reason: String, faultConfirmed: Boolean = false) {
        observation?.let { archive -> runCatching {
            val scope = observationOrigin()
            archive.submit(ObservationRecord.fromTransaction("transactions.navigation", scope,
                scope?.transactionId, reason, faultConfirmed), occurredAtNanos = System.nanoTime())
        } }
    }

    /** A single actual transition-side read. A successful result belongs to its caller. */
    private fun readSide(
        current: () -> Boolean,
        side: (AccessibilityNodeInfo) -> Boolean?
    ): Pair<AccessibilityNodeInfo, Boolean>? {
        if (!active(current)) return null
        val page = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            if (!activeRoot(page) || !active(current)) return null
            val value = side(page) ?: return null
            if (!active(current) || !activeRoot(page)) return null
            retained = true
            return page to value
        } finally { if (!retained) page.recycle() }
    }

    /** The original settled-transition protection uses independent actual observations.
     * It applies to navigation only, never to ordinary node/field reads. A borrowed
     * first sample is not recycled here; the returned fresh root is caller-owned.
     * A mismatch stops this invocation instead of polling a shared source. */
    private fun confirmSide(
        current: () -> Boolean,
        first: AccessibilityNodeInfo?,
        side: (AccessibilityNodeInfo) -> Boolean?
    ): Pair<AccessibilityNodeInfo, Boolean>? {
        val observed = if (first != null) {
            if (!active(current) || !activeRoot(first)) return null
            first to (side(first) ?: return null)
        } else readSide(current, side) ?: return null
        val firstWindow = observed.first.windowId
        val expectedSide = observed.second
        if (first == null) observed.first.recycle()
        if (!active(current)) return null
        pause(Random.nextLong(500, 701))
        val result = readSide(current, side) ?: return null
        if (result.first.windowId != firstWindow || result.second != expectedSide) {
            result.first.recycle()
            return null
        }
        return result
    }

    fun confirmed(
        current: () -> Boolean,
        first: AccessibilityNodeInfo? = null,
        accept: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? = confirmSide(current, first) { if (accept(it)) true else null }?.first

    private fun transitionSide(
        page: AccessibilityNodeInfo,
        source: (AccessibilityNodeInfo) -> Boolean,
        destination: (AccessibilityNodeInfo) -> Boolean
    ): Boolean? {
        val from = source(page)
        val to = destination(page)
        return if (from == to) null else to
    }

    fun settledTransition(
        current: () -> Boolean,
        source: (AccessibilityNodeInfo) -> Boolean,
        destination: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? = confirmSide(current, null) { transitionSide(it, source, destination) }?.first

    fun returnToComponent(
        current: () -> Boolean,
        step: ActionStep,
        sourceMatches: (AccessibilityNodeInfo) -> Boolean,
        destination: (AccessibilityNodeInfo) -> Boolean,
        existing: AccessibilityNodeInfo? = null,
        control: (AccessibilityNodeInfo) -> Rect?
    ): AccessibilityNodeInfo? = returnToComponent(current, step,
        side = { transitionSide(it, sourceMatches, destination) }, control = control, existing = existing)

    /** Return only a confirmed actual destination. The borrowed existing root is
     * never retained; a newly acquired successful return root belongs to the caller. */
    internal fun returnToComponent(
        current: () -> Boolean,
        step: ActionStep,
        side: (AccessibilityNodeInfo) -> Boolean?,
        control: (AccessibilityNodeInfo) -> Rect?,
        existing: AccessibilityNodeInfo? = null
    ): AccessibilityNodeInfo? {
        if (!active(current) || !actionConsumer.isDrained()) return null
        val owned = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        var returned: AccessibilityNodeInfo? = null
        try {
            val prepared = if (!step.submitted && existing != null && activeRoot(existing))
                side(existing)?.let { existing to it } else null
            var observation = prepared ?: readSide(current, side)?.also { owned.add(it.first) } ?: return null

            if (step.submitted || observation.second) {
                observation = confirmSide(current, observation.first, side)?.also { owned.add(it.first) } ?: return null
                if (observation.second) {
                    if (!active(current) || !actionConsumer.isDrained()) return null
                    actionConsumer.clearReturnCheckpoint(step)
                    returned = observation.first
                    return returned
                }
                // A physically drained prior return may be reopened only on a
                // positively settled source, never on missing or ambiguous evidence.
                if (actionConsumer.clearReturnCheckpoint(step) == GestureStatus.COMPLETED)
                    report("RETURN_NO_PROGRESS", faultConfirmed = true)
            }

            val page = observation.first
            val target = control(page) ?: run {
                report("RETURN_CONTROL_UNAVAILABLE", faultConfirmed = true)
                return null
            }
            val status = actionConsumer.tap(current, page, target, step) { fresh ->
                if (side(fresh) == false) control(fresh) else null
            }
            if (status == GestureStatus.NOT_DISPATCHED || !actionConsumer.isDrained()) return null
            // Physical completion is not arrival. Confirm the actual destination.
            val arrived = confirmed(current, accept = { side(it) == true })?.also { owned.add(it) } ?: return null
            if (!active(current) || !actionConsumer.isDrained()) return null
            actionConsumer.clearReturnCheckpoint(step)
            returned = arrived
            return arrived
        } finally { owned.forEach { if (it !== returned) it.recycle() } }
    }
}

/** Public component-based return. The actual caller owns its target and lifetime. */
interface ComponentReturn {
    fun returnTo(
        current: () -> Boolean,
        sourceMatches: (AccessibilityNodeInfo) -> Boolean,
        destination: (AccessibilityNodeInfo) -> Boolean,
        existing: AccessibilityNodeInfo? = null,
        control: (AccessibilityNodeInfo) -> Rect?
    ): AccessibilityNodeInfo?
}

fun createComponentReturn(service: AccessibilityService, gesture: GestureApi,
                          origin: () -> String? = { null },
                          observeAction: ((TransactionAction.Fact) -> Unit)? = null,
                          observation: Observation? = null,
                          observationOrigin: RoundOrigin? = null): ComponentReturn =
    ComponentReturnImpl(service, gesture, origin, observeAction, observation, observationOrigin)

internal class ComponentReturnImpl(service: AccessibilityService, gesture: GestureApi,
                                   origin: () -> String? = { null },
                                   observeAction: ((TransactionAction.Fact) -> Unit)? = null,
                                   observation: Observation? = null,
                                   observationOrigin: RoundOrigin? = null) : ComponentReturn {
    private val actionConsumer = TransactionAction(service, gesture, origin = origin, observeAction = observeAction,
        observation = observation, observationOrigin = observationOrigin)
    private val navigation = Navigation(service, actionConsumer, observation = observation, observationOrigin = {
        val id = origin()
        observationOrigin?.copy(taskId = observationOrigin.taskId ?: id, transactionId = id)
    })
    private val step = ActionStep()

    @Suppress("DEPRECATION")
    override fun returnTo(
        current: () -> Boolean,
        sourceMatches: (AccessibilityNodeInfo) -> Boolean,
        destination: (AccessibilityNodeInfo) -> Boolean,
        existing: AccessibilityNodeInfo?,
        control: (AccessibilityNodeInfo) -> Rect?
    ): AccessibilityNodeInfo? {
        if (!current() || Thread.currentThread().isInterrupted) {
            actionConsumer.retire(step)
            return null
        }
        if (!actionConsumer.isDrained()) return null
        val arrived = navigation.returnToComponent(current, step, sourceMatches, destination, existing, control) ?: return null
        if (!actionConsumer.isDrained()) {
            arrived.recycle()
            return null
        }
        return arrived
    }
}
