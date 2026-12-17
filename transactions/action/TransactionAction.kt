package com.freedom.transactions.action

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureListener
import com.freedom.gesture.api.GestureRequestGuard
import com.freedom.gesture.api.GestureResult
import com.freedom.gesture.api.GestureSegmentFact
import com.freedom.gesture.api.GestureStatus
import com.freedom.observation.api.Observation
import com.freedom.observation.event.*
import com.freedom.transactions.page.nativeActive

/** Caller-owned action checkpoint. Physical queue, receipt and drain belong to GestureApi. */
class ActionStep {
    enum class Reason { STALE_PAGE, NOT_AVAILABLE, TARGET_CHANGED, DRAFT_CHANGED, WINDOW_REJECTED, SUBMISSION_REJECTED }
    @Volatile var submitted = false
        private set
    @Volatile var status: GestureStatus? = null
        private set
    var rejection: Reason? = null
        private set
    var receipt: GestureResult? = null
        private set
    @Volatile private var drainedAtMillis = -1L
    val resultNotBeforeMillis: Long get() = if (status == GestureStatus.NOT_DISPATCHED) -1L else drainedAtMillis
    internal var requestId: String? = null
    internal var requestLive = false

    internal fun reserve(id: String) { requestId = id; requestLive = true; drainedAtMillis = -1L; submitted = true; status = null; rejection = null; receipt = null }
    internal fun markDrained(atMillis: Long) { drainedAtMillis = atMillis; requestLive = false }
    internal fun settle(value: GestureStatus) { status = value; if (value == GestureStatus.NOT_DISPATCHED) submitted = false }
    internal fun settleResult(result: GestureResult, reason: Reason? = null) { receipt = result; if (result.status == GestureStatus.NOT_DISPATCHED) rejection = reason; settle(result.status) }
    internal fun settle(result: GestureResult, reason: Reason?) { receipt = result; if (result.status == GestureStatus.NOT_DISPATCHED) rejection = reason; settle(result.status) }
    internal fun reject(reason: Reason): GestureStatus { rejection = reason; settle(GestureStatus.NOT_DISPATCHED); return GestureStatus.NOT_DISPATCHED }
    internal fun reset() { requestId = null; requestLive = false; drainedAtMillis = -1L; submitted = false; status = null; rejection = null; receipt = null }
}

/** Local action safety and result association. It delegates physical ownership directly to GestureApi. */
class TransactionAction(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val origin: () -> String? = { null },
    private val factClock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null
) {
    private fun recordFact(event: String, id: String, windowId: Int, description: String, status: GestureStatus? = null, reason: String? = null, fault: Boolean = false, segment: GestureSegmentFact? = null) {
        val archive = observation ?: return
        runCatching {
            val scope = observationOrigin
            val record = ObservationRecord.fromTransaction("transactions.action", scope, scope?.transactionId ?: origin(),
                reason ?: status?.name ?: event, fault = fault, actionId = id,
                result = when (status) { GestureStatus.COMPLETED -> ObservationResult.SUCCESS; GestureStatus.CANCELLED -> ObservationResult.CANCELLED; GestureStatus.FAILED -> ObservationResult.FAILURE; else -> ObservationResult.UNKNOWN }
            ).copy(attributes = buildMap {
                    put("gesture_description", description); put("window_id", windowId.toString()); status?.let { put("gesture_status", it.name) }
                    segment?.let { put("gesture_segment_index", it.index.toString()); put("gesture_segment_elapsed_ms", "ms${it.elapsedMs}"); put("gesture_segment_duration_ms", it.segmentDurationMs.toString()); put("gesture_plan_duration_ms", it.plannedDurationMs.toString()); it.pointerReleaseReason?.let { r -> put("gesture_release_reason", r) } }
                })
            archive.submit(record, occurredAtNanos = System.nanoTime())
        }
    }

    fun retire(step: ActionStep) { val id = synchronized(step) { step.requestId?.takeIf { step.requestLive }.also { step.requestLive = false } }; id?.let(gesture::cancel) }
    fun clearReturnCheckpoint(step: ActionStep): GestureStatus? { val id: String?; val result: GestureStatus?; synchronized(step) { id = step.requestId?.takeIf { step.requestLive }; result = step.status; step.reset() }; id?.let(gesture::cancel); return result }
    private fun active(current: () -> Boolean) = !Thread.currentThread().isInterrupted && current()

    @Suppress("DEPRECATION")
    private fun permitsWindow(windowId: Int, type: Int, expectedBounds: Rect, area: Rect): Boolean {
        if (area.isEmpty || !expectedBounds.contains(area)) return false
        val windows = service.windows
        try {
            val target = windows.singleOrNull { it.id == windowId && it.isActive } ?: return false
            if (target.type != type || Rect().also { target.getBoundsInScreen(it) } != expectedBounds) return false
            val root = target.root ?: return false
            try { if (root.packageName?.toString() != "com.immomo.momo" || root.windowId != windowId) return false } finally { root.recycle() }
            for (other in windows) {
                if (other.layer <= target.layer || !Rect.intersects(Rect().also { other.getBoundsInScreen(it) }, area)) continue
                if (other.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY || other.isActive || other.isFocused) return false
                val overlay = other.root ?: return false
                try { if (overlay.windowId != other.id || overlay.packageName?.toString() != service.packageName || overlay.contentDescription?.toString() != "FRDM physical gesture visualization" || overlay.isClickable || overlay.isLongClickable || overlay.isFocusable || overlay.isEditable) return false } finally { overlay.recycle() }
            }
            return true
        } finally { windows.forEach { it.recycle() } }
    }

    fun tap(current: () -> Boolean, page: AccessibilityNodeInfo, target: Rect, step: ActionStep, locateTarget: (AccessibilityNodeInfo) -> Rect?): GestureStatus {
        if (target.isEmpty) return GestureStatus.NOT_DISPATCHED
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        return perform(current, page, GestureIntent.Tap(rect, rect, 90L), step, "transaction-tap", locateTarget)
    }
    fun swipeUp(current: () -> Boolean, page: AccessibilityNodeInfo, viewport: Rect, step: ActionStep, description: String = "profile-id-scroll", locateTarget: (AccessibilityNodeInfo) -> Rect?): GestureStatus {
        if (viewport.isEmpty) return GestureStatus.NOT_DISPATCHED
        val rect = ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom)
        return perform(current, page, GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520L), step, description, locateTarget)
    }
    private fun perform(current: () -> Boolean, page: AccessibilityNodeInfo, intent: GestureIntent, step: ActionStep, description: String, locateTarget: (AccessibilityNodeInfo) -> Rect?): GestureStatus {
        if (step.submitted) return step.status.takeIf { step.resultNotBeforeMillis >= 0L } ?: GestureStatus.UNKNOWN
        val coordinate = gesture.coordinates() ?: return step.reject(ActionStep.Reason.NOT_AVAILABLE)
        return submit(current, page, GestureIntentRequest(java.util.UUID.randomUUID().toString(), intent, GestureExecutionContext(coordinate), description), step, locateTarget = locateTarget)
    }

    fun submit(current: () -> Boolean, page: AccessibilityNodeInfo, request: GestureIntentRequest, step: ActionStep, verifyDraft: ((AccessibilityNodeInfo) -> Boolean)? = null, locateTarget: (AccessibilityNodeInfo) -> Rect?): GestureStatus {
        if (step.submitted) return step.status.takeIf { step.resultNotBeforeMillis >= 0L } ?: GestureStatus.UNKNOWN
        if (!active(current) || page.packageName?.toString() != "com.immomo.momo") return step.reject(ActionStep.Reason.STALE_PAGE)
        val windowId = page.windowId
        val window = page.window ?: return step.reject(ActionStep.Reason.WINDOW_REJECTED)
        val type: Int; val bounds: Rect
        try { if (!window.isActive || window.id != windowId) return step.reject(ActionStep.Reason.WINDOW_REJECTED); type = window.type; bounds = Rect().also { window.getBoundsInScreen(it) }; if (bounds.isEmpty) return step.reject(ActionStep.Reason.WINDOW_REJECTED) } finally { window.recycle() }
        synchronized(step) { if (step.submitted) return step.status.takeIf { step.resultNotBeforeMillis >= 0L } ?: GestureStatus.UNKNOWN; if (!active(current)) return step.reject(ActionStep.Reason.STALE_PAGE); step.reserve(request.id) }
        fun live() = step.requestId == request.id && step.requestLive && active(current)
        val guard = GestureRequestGuard { actual, trajectory, segment, dispatch ->
            if (actual !== request || !live()) return@GestureRequestGuard false
            val area = Rect(trajectory.left, trajectory.top, trajectory.right, trajectory.bottom)
            if (segment == 0) {
                val fresh = service.rootInActiveWindow ?: return@GestureRequestGuard false
                try { if (fresh.windowId != windowId || fresh.packageName?.toString() != "com.immomo.momo") return@GestureRequestGuard false; val target = locateTarget(fresh) ?: return@GestureRequestGuard false; if (area.isEmpty || !target.contains(area) || (verifyDraft != null && !verifyDraft(fresh))) return@GestureRequestGuard false } finally { fresh.recycle() }
            }
            if (!permitsWindow(windowId, type, bounds, area) || !live()) return@GestureRequestGuard false
            dispatch { }
        }
        recordFact("ACTION_REQUESTED", request.id, windowId, request.description)
        return try {
            val status = gesture.submitAndAwait(request, guard, object : GestureListener {
                override fun onResult(result: GestureResult) { if (result.id != request.id) return; synchronized(step) { if (step.requestId == request.id) step.settleResult(result) }; recordFact("ACTION_RESULT", request.id, windowId, request.description, result.status, result.reason, result.faultConfirmed) }
                override fun onReceiptWaitStarted(id: String, limitMs: Long) { if (id == request.id) recordFact("ACTION_RECEIPT_WAIT_STARTED", id, windowId, request.description, reason = limitMs.toString()) }
                override val onSegmentFact: ((String, GestureSegmentFact) -> Unit)? = { id, segment -> if (id == request.id) recordFact("ACTION_SEGMENT", id, windowId, request.description, segment = segment, status = segment.status) }
                override fun onDrained(id: String) { if (id == request.id) synchronized(step) { if (step.requestId == request.id) step.markDrained(factClock()) } }
            }, 8_000L)
            synchronized(step) { if (step.requestId == request.id && step.status == null) { if (status == GestureStatus.NOT_DISPATCHED) step.reject(ActionStep.Reason.SUBMISSION_REJECTED) else step.settle(status) } }
            status
        } catch (interrupted: InterruptedException) { throw interrupted }
        catch (_: RuntimeException) { synchronized(step) { if (step.requestId == request.id && step.status == null) step.settle(GestureStatus.UNKNOWN) }; GestureStatus.UNKNOWN }
    }

    private fun readSide(current: () -> Boolean, side: (AccessibilityNodeInfo) -> Boolean?): Pair<AccessibilityNodeInfo, Boolean>? {
        if (!active(current)) return null
        val page = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            if (!nativeActive(page) || !active(current)) return null
            val value = side(page) ?: return null
            if (!active(current) || !nativeActive(page)) return null
            retained = true
            return page to value
        } finally { if (!retained) page.recycle() }
    }

    fun confirmed(current: () -> Boolean, accept: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        readSide(current) { if (accept(it)) true else null }?.first

    private fun transitionSide(page: AccessibilityNodeInfo, source: (AccessibilityNodeInfo) -> Boolean,
                               destination: (AccessibilityNodeInfo) -> Boolean): Boolean? {
        val from = source(page)
        val to = destination(page)
        return if (from == to) null else to
    }

    fun settledTransition(current: () -> Boolean, source: (AccessibilityNodeInfo) -> Boolean,
                          destination: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        readSide(current) { transitionSide(it, source, destination) }?.first

    fun returnToComponent(current: () -> Boolean, step: ActionStep,
                          sourceMatches: (AccessibilityNodeInfo) -> Boolean,
                          destination: (AccessibilityNodeInfo) -> Boolean,
                          existing: AccessibilityNodeInfo? = null,
                          control: (AccessibilityNodeInfo) -> Rect?): AccessibilityNodeInfo? =
        returnToComponent(current, step, { transitionSide(it, sourceMatches, destination) }, existing, control)

    fun returnToComponent(current: () -> Boolean, step: ActionStep,
                          side: (AccessibilityNodeInfo) -> Boolean?,
                          existing: AccessibilityNodeInfo? = null,
                          control: (AccessibilityNodeInfo) -> Rect?): AccessibilityNodeInfo? {
        if (!active(current)) return null
        val owned = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        var returned: AccessibilityNodeInfo? = null
        fun report(reason: String) { this@TransactionAction.observation?.let { archive -> runCatching {
            val scope = observationOrigin
            archive.submit(ObservationRecord.fromTransaction("transactions.action", scope,
                scope?.transactionId, reason, fault = true), occurredAtNanos = System.nanoTime())
        } } }
        try {
            val prepared = if (!step.submitted && existing != null && nativeActive(existing)) side(existing)?.let { existing to it } else null
            var observation = prepared ?: readSide(current, side)?.also { owned.add(it.first) } ?: return null
            if (step.submitted || observation.second) {
                if (prepared != null) observation = readSide(current, side)?.also { owned.add(it.first) } ?: return null
                if (observation.second) {
                    if (!active(current)) return null
                    clearReturnCheckpoint(step); returned = observation.first; return returned
                }
                if (step.submitted && step.status == null) return null
                if (clearReturnCheckpoint(step) == GestureStatus.COMPLETED) report("RETURN_NO_PROGRESS")
            }
            val page = observation.first
            val target = control(page) ?: run { report("RETURN_CONTROL_UNAVAILABLE"); return null }
            val status = tap(current, page, target, step) { fresh -> if (side(fresh) == false) control(fresh) else null }
            if (status == GestureStatus.NOT_DISPATCHED) return null
            val arrived = confirmed(current) { side(it) == true }?.also { owned.add(it) } ?: return null
            if (!active(current)) return null
            clearReturnCheckpoint(step); returned = arrived; return arrived
        } finally { owned.forEach { if (it !== returned) it.recycle() } }
    }
}
