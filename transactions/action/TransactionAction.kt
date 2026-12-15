package com.freedom.transactions.action

import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.AccessibilityStatus
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureListener
import com.freedom.gesture.api.GestureRequestGuard
import com.freedom.gesture.api.GestureResult
import com.freedom.gesture.api.GestureSegmentFact
import com.freedom.gesture.api.GestureStatus
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One caller-owned action checkpoint. Submitted is a local reservation, not physical dispatch. */
class ActionStep {
    enum class Reason { ACTION_CHANNEL_BUSY, STALE_PAGE, NOT_AVAILABLE, TARGET_CHANGED, DRAFT_CHANGED, WINDOW_REJECTED, SUBMISSION_REJECTED }

    @Volatile var submitted = false
        private set

    @Volatile var status: GestureStatus? = null
        private set

    var rejection: Reason? = null
        private set

    var receipt: GestureResult? = null
        private set

    @Volatile private var drainedAtMillis = -1L
    val resultNotBeforeMillis: Long get() =
        if (status == GestureStatus.NOT_DISPATCHED) -1L else drainedAtMillis

    fun hasResultFact(page: PageSnapshot, sourceVersion: Long): Boolean =
        page.version > sourceVersion && page.capturedAtMillis >= resultNotBeforeMillis

    internal fun markDrained(atMillis: Long) { drainedAtMillis = atMillis }

    internal fun reserve() {
        drainedAtMillis = -1L
        submitted = true
        status = null
        rejection = null
        receipt = null
    }

    internal fun settle(value: GestureStatus) {
        status = value
        if (value == GestureStatus.NOT_DISPATCHED) submitted = false
    }

    internal fun settle(result: GestureResult, reason: Reason?) {
        receipt = result
        if (result.status == GestureStatus.NOT_DISPATCHED) rejection = reason
        settle(result.status)
    }

    internal fun reject(reason: Reason): GestureStatus {
        rejection = reason
        settle(GestureStatus.NOT_DISPATCHED)
        return GestureStatus.NOT_DISPATCHED
    }

    /** Reset only the local checkpoint after independent return evidence. */
    internal fun reset() {
        drainedAtMillis = -1L
        submitted = false
        status = null
        rejection = null
        receipt = null
    }
}

/** Existing per-transaction checkpoint consumes the physical tool's own listener directly.
 * No shared authority, physical queue, cross-task receipt map or physical release. */
class TransactionAction(
    private val accessibility: AccessibilityClient,
    private val gesture: GestureApi,
    private val observeWait: ((WaitFact) -> Unit)? = null,
    private val origin: () -> String? = { null },
    private val observeAction: ((Fact) -> Unit)? = null,
    private val factClock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    /** Read-only evidence of this exact request. Origin is captured before submission. */
    data class Fact(
        val origin: String?,
        val actionId: String,
        val eventType: String,
        val pageVersion: Long,
        val windowId: Int,
        val connectionGeneration: Long,
        val configurationGeneration: Long,
        val description: String,
        val status: GestureStatus? = null,
        val reason: String? = null,
        val faultConfirmed: Boolean = false,
        val waitLimitMs: Long? = null,
        val segment: GestureSegmentFact? = null,
        val occurredAtNanos: Long = System.nanoTime()
    )

    data class WaitFact(
        val actionId: String,
        val started: Boolean,
        val limitMs: Long,
        val reason: String,
        val status: GestureStatus?,
        val faultConfirmed: Boolean = false
    )

    private class Pending(val id: String, val step: ActionStep) {
        val result = CompletableFuture<GestureStatus>()
        @Volatile var rejection: ActionStep.Reason? = null
    }

    private var pending: Pending? = null
    // Receipt completion and actual physical drain are different facts. Retiring a local
    // checkpoint must not erase the physical tool's outstanding request identity.
    private val undrained = mutableSetOf<Pending>()

    @Synchronized fun isDrained(): Boolean = undrained.isEmpty()

    @Synchronized private fun owns(p: Pending) = pending === p

    @Synchronized private fun receipt(p: Pending, result: GestureResult) {
        if (pending !== p || result.id != p.id) return
        pending = null
        p.step.settle(result, p.rejection)
        p.result.complete(result.status)
    }

    /** Retirement cancels only the exact local request; it does not claim physical drain. */
    fun retire(step: ActionStep) {
        val old = synchronized(this) {
            (pending?.takeIf { it.step === step } ?: undrained.firstOrNull { it.step === step })
                ?.also { if (pending === it) pending = null }
        }
        old?.let { gesture.cancel(it.id) }
    }

    /** Navigation decides from independent page evidence; the gesture tool owns the slot. */
    fun clearReturnCheckpoint(step: ActionStep): GestureStatus? {
        val (status, old) = synchronized(this) {
            if (undrained.isNotEmpty()) return null
            val old = pending?.takeIf { it.step === step }?.also { pending = null }
            (step.status to old).also { step.reset() }
        }
        old?.let { gesture.cancel(it.id) }
        return status
    }

    private fun active(current: () -> Boolean) =
        !Thread.currentThread().isInterrupted && current()

    private fun samePlatform(expected: AccessibilityStatus, actual: AccessibilityStatus) =
        expected.copy(windowRevision = actual.windowRevision,
            windowTopologyRevision = actual.windowTopologyRevision) == actual

    fun tap(
        current: () -> Boolean,
        page: PageSnapshot,
        target: ScreenBounds,
        step: ActionStep,
        locateTarget: (PageSnapshot) -> ScreenBounds?
    ): GestureStatus {
        if (page.window.bounds.intersect(target) != target) return GestureStatus.NOT_DISPATCHED
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        return perform(current, page, GestureIntent.Tap(rect, rect, 90L),
            step, "transaction-tap", locateTarget)
    }

    fun swipeUp(
        current: () -> Boolean,
        page: PageSnapshot,
        viewport: ScreenBounds,
        step: ActionStep,
        description: String = "profile-id-scroll",
        locateTarget: (PageSnapshot) -> ScreenBounds?
    ): GestureStatus {
        if (page.window.bounds.intersect(viewport) != viewport) return GestureStatus.NOT_DISPATCHED
        val rect = ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom)
        return perform(current, page, GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520L),
            step, description, locateTarget)
    }

    private fun perform(
        current: () -> Boolean,
        page: PageSnapshot,
        intent: GestureIntent,
        step: ActionStep,
        description: String,
        locateTarget: (PageSnapshot) -> ScreenBounds?
    ): GestureStatus {
        if (step.submitted) return step.status ?: GestureStatus.UNKNOWN
        if (!active(current) || !page.isCurrent(accessibility.status())) return step.reject(ActionStep.Reason.STALE_PAGE)
        val coordinate = gesture.coordinates() ?: return step.reject(ActionStep.Reason.NOT_AVAILABLE)
        return submit(current, page,
            GestureIntentRequest(UUID.randomUUID().toString(), intent, GestureExecutionContext(coordinate), description),
            step, locateTarget = locateTarget)
    }

    /** One exact request, direct listener and bounded wait. Target selection remains caller-owned.
     * Optional draft proof is the actual caller's existing input comparison, not a second writer. */
    fun submit(
        current: () -> Boolean,
        page: PageSnapshot,
        request: GestureIntentRequest,
        step: ActionStep,
        verifyDraft: ((PageSnapshot) -> Boolean)? = null,
        awaitReceipt: Boolean = true,
        locateTarget: (PageSnapshot) -> ScreenBounds?
    ): GestureStatus {
        val p = synchronized(this) {
            if (step.submitted) return step.status ?: GestureStatus.UNKNOWN
            if (pending != null || undrained.isNotEmpty()) return step.reject(ActionStep.Reason.ACTION_CHANNEL_BUSY)
            if (!active(current) || !page.isCurrent(accessibility.status()))
                return step.reject(ActionStep.Reason.STALE_PAGE)
            Pending(request.id, step).also { pending = it; undrained.add(it); step.reserve() }
        }
        val sourceOrigin = if (observeAction != null) runCatching { origin() }.getOrNull() else null
        fun emit(type: String, status: GestureStatus? = null, reason: String? = null,
                 fault: Boolean = false, limit: Long? = null, segment: GestureSegmentFact? = null) {
            observeAction?.let { sink -> runCatching {
                sink(Fact(sourceOrigin, request.id, type, page.version, page.window.windowId,
                    page.finishedStatus.connectionGeneration, page.finishedStatus.configurationGeneration,
                    request.description, status, reason, fault, limit, segment))
            } }
        }
        emit("ACTION_REQUESTED")
        val caller = Thread.currentThread()
        fun live() = owns(p) && !caller.isInterrupted && current()
        fun deny(reason: ActionStep.Reason): Boolean {
            p.rejection = reason
            return false
        }
        var firstDispatch: AccessibilityStatus? = null
        val guard = GestureRequestGuard { actual, trajectory, segment, dispatch ->
            if (actual !== request || !live()) return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
            val area = ScreenBounds(trajectory.left, trajectory.top, trajectory.right, trajectory.bottom)
            val before = accessibility.status()
            if (!samePlatform(page.finishedStatus, before))
                return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
            val checked = if (segment == 0) {
                // One actual fresh tree. Never assign a new tree an old or invented version.
                val fresh = when (val read = accessibility.readPage(includeText = true)) {
                    is AccessibilityReadResult.Success -> read.value
                    is AccessibilityReadResult.Partial -> read.value.takeIf {
                        it.partialReason == read.reason && read.reason.isLocalTreeLimitation() &&
                            it.sampledRevisionsUnchanged
                    }
                    is AccessibilityReadResult.Rejected -> null
                } ?: return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
                if (fresh.window != page.window || !samePlatform(page.finishedStatus, fresh.finishedStatus) ||
                    !fresh.isCurrent(accessibility.status()))
                    return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
                val target = locateTarget(fresh)
                    ?: return@GestureRequestGuard deny(ActionStep.Reason.TARGET_CHANGED)
                if (target.intersect(area) != area)
                    return@GestureRequestGuard deny(ActionStep.Reason.TARGET_CHANGED)
                if (verifyDraft != null && !verifyDraft(fresh))
                    return@GestureRequestGuard deny(ActionStep.Reason.DRAFT_CHANGED)
                fresh.finishedStatus
            } else {
                // Retained-pointer continuation needs topology, not another tree or business admission.
                val first = firstDispatch ?: return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
                if (first.windowTopologyRevision != before.windowTopologyRevision)
                    return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
                before
            }
            // The existing platform action lane verifies the actual trajectory and obstruction;
            // topology-only validation does not duplicate the tree read above.
            if (accessibility.validateActionWindow(page.window, area, includeText = null)
                !is AccessibilityReadResult.Success)
                return@GestureRequestGuard deny(ActionStep.Reason.WINDOW_REJECTED)
            val after = accessibility.status()
            val unchanged = if (segment == 0) checked == after
                else checked.copy(windowRevision = after.windowRevision) == after
            if (!live() || !unchanged) return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
            if (segment == 0) firstDispatch = after
            dispatch {}
        }
        try {
            val accepted = try {
                gesture.submit(request, guard, object : GestureListener {
                    override fun onResult(result: GestureResult) {
                        if (result.id != p.id) return
                        receipt(p, result)
                        emit("ACTION_RESULT", result.status, result.reason.takeIf { it.isNotBlank() }, result.faultConfirmed)
                    }
                    override fun onReceiptWaitStarted(id: String, limitMs: Long) {
                        if (id == p.id) emit("ACTION_RECEIPT_WAIT_STARTED", limit = limitMs)
                    }
                    override val onSegmentFact: ((String, GestureSegmentFact) -> Unit)? =
                        observeAction?.let { { id, segment ->
                            if (id == p.id) emit("ACTION_SEGMENT", status = segment.status, segment = segment)
                        } }
                    override fun onDrained(id: String) {
                        if (id != p.id) return
                        synchronized(this@TransactionAction) {
                            if (p in undrained) {
                                p.step.markDrained(factClock())
                                undrained.remove(p)
                            }
                        }
                        emit("ACTION_CHANNEL_RELEASED")
                    }
                })
            } catch (_: RuntimeException) {
                // A precise receipt already consumed is authoritative even when submission throws.
                // Without one, the call may have entered the physical tool: never invent non-dispatch.
                val known = synchronized(this) {
                    if (!awaitReceipt && !p.result.isDone && pending === p) step.settle(GestureStatus.UNKNOWN)
                    p.result.getNow(GestureStatus.UNKNOWN)
                }
                if (!p.result.isDone) gesture.cancel(request.id)
                emit("ACTION_SUBMISSION", known, "SUBMISSION_UNCONFIRMED")
                return known
            }
            if (!accepted) {
                emit("ACTION_SUBMISSION", GestureStatus.NOT_DISPATCHED, "ENGINE_REJECTED")
                return synchronized(this) {
                // The tool refused ownership; no physical drain callback is required.
                undrained.remove(p)
                if (p.result.isDone) p.result.getNow(GestureStatus.UNKNOWN)
                else step.reject(ActionStep.Reason.SUBMISSION_REJECTED)
                }
            }
            // Non-blocking detail execution consumes the same checkpoint later. UNKNOWN here
            // means a result is not yet available; it does not manufacture a physical receipt.
            if (!awaitReceipt || p.result.isDone) return p.result.getNow(GestureStatus.UNKNOWN)
            val limitMs = TimeUnit.SECONDS.toMillis(8)
            fun fact(started: Boolean, reason: String, status: GestureStatus?, fault: Boolean = false) {
                observeWait?.let { sink ->
                    runCatching { sink(WaitFact(request.id, started, limitMs, reason, status, fault)) }
                }
                emit(if (started) "WAIT_STARTED" else "WAIT_ENDED", status, reason, fault, limitMs)
            }
            fact(true, "AWAIT_ACTION_RECEIPT", null)
            var received: GestureStatus? = null
            var endReason = "WAIT_ABORTED"
            var fault = false
            return try {
                p.result.get(limitMs, TimeUnit.MILLISECONDS).also { received = it }
            } catch (_: TimeoutException) {
                endReason = "ACTION_RECEIPT_TIMEOUT"
                fault = active(current)
                GestureStatus.UNKNOWN
            } catch (interrupted: InterruptedException) {
                endReason = "INTERRUPTED"
                gesture.cancel(request.id)
                throw interrupted
            } finally {
                fact(false, received?.name ?: endReason, received, fault)
            }
        } finally {
            synchronized(this) {
                if (pending === p && (p.result.isDone || !step.submitted)) pending = null
            }
        }
    }
}
