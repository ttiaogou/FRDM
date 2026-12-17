package com.freedom.transactions.action

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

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
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One caller-owned action checkpoint. Submitted is a local reservation, not physical dispatch. */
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
    val resultNotBeforeMillis: Long get() =
        if (status == GestureStatus.NOT_DISPATCHED) -1L else drainedAtMillis

    internal fun markDrained(atMillis: Long) { drainedAtMillis = atMillis }

    internal var requestId: String? = null
    internal var requestLive = false

    internal fun reserve(id: String) {
        requestId = id
        requestLive = true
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
        requestId = null
        requestLive = false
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
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val origin: () -> String? = { null },
    private val factClock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null
) {
    /** Read-only evidence of this exact request. Origin is captured before submission. */
    data class Fact(
        val origin: String?,
        val actionId: String,
        val eventType: String,
        val windowId: Int,
        val description: String,
        val status: GestureStatus? = null,
        val reason: String? = null,
        val faultConfirmed: Boolean = false,
        val waitLimitMs: Long? = null,
        val segment: GestureSegmentFact? = null,
        val occurredAtNanos: Long = System.nanoTime()
    )

    private fun recordFact(fact: Fact) {
        val archive = observation ?: return
        runCatching {
            val task = observationOrigin?.taskId ?: fact.origin
            val transaction = fact.origin
            val type = fact.eventType
            val nature = if (fact.faultConfirmed) ObservationNature.FAULT else ObservationNature.NORMAL
            val attributes = buildMap {
                put("gesture_description", fact.description)
                fact.status?.let { put("gesture_status", it.name) }
                when (type) {
                    "ACTION_REQUESTED" -> {
                        put("wait_phase", "STARTED"); put("wait_object", "GESTURE_RESULT")
                        put("wait_reason", "ACTION_RESERVED")
                    }
                    "ACTION_RECEIPT_WAIT_STARTED" -> {
                        put("wait_phase", "CHANGED"); put("wait_stage", "PLATFORM_CALLBACK_WAIT")
                    }
                    "WAIT_STARTED" -> {
                        put("wait_phase", "STARTED"); put("wait_object", "ACTION_RECEIPT")
                        put("wait_reason", fact.reason ?: "AWAIT_ACTION_RECEIPT")
                    }
                    "WAIT_ENDED", "ACTION_RESULT" -> {
                        put("wait_phase", "ENDED")
                        put("wait_end_reason", fact.reason ?: fact.status?.name ?: "UNKNOWN")
                    }
                    "ACTION_SUBMISSION" -> if (fact.reason == "ENGINE_REJECTED") {
                        put("wait_phase", "ENDED"); put("wait_end_reason", "ENGINE_REJECTED")
                    }
                }
                if ("wait_phase" in this) fact.waitLimitMs?.let { put("wait_limit_ms", it.toString()) }
                fact.segment?.let {
                    put("gesture_segment_index", it.index.toString())
                    put("gesture_segment_elapsed_ms", "ms" + it.elapsedMs)
                    put("gesture_segment_duration_ms", it.segmentDurationMs.toString())
                    put("gesture_plan_duration_ms", it.plannedDurationMs.toString())
                    it.pointerReleaseReason?.let { reason -> put("gesture_release_reason", reason) }
                    it.generatedStart?.let { point -> put("gesture_start", "${point.first},${point.second}") }
                    it.generatedEnd?.let { point -> put("gesture_end", "${point.first},${point.second}") }
                }
            }
            val record = ObservationRecord(
                level = if (nature == ObservationNature.NORMAL) ObservationLevel.INFO else ObservationLevel.WARN,
                component = "transactions.action", eventType = type,
                result = when (fact.status) {
                    GestureStatus.COMPLETED -> ObservationResult.SUCCESS
                    GestureStatus.CANCELLED -> ObservationResult.CANCELLED
                    GestureStatus.FAILED -> ObservationResult.FAILURE
                    else -> ObservationResult.UNKNOWN
                },
                reason = fact.reason, correlation = ObservationCorrelation(taskId = task, transactionId = transaction,
                    actionId = fact.actionId, requestId = if (type.startsWith("WAIT_")) "wait-${fact.actionId}" else null,
                    windowIdentity = "window-${fact.windowId}"),
                attributes = attributes, nonSensitiveContentConfirmed = true,
                cycle = observationOrigin?.let { scope -> task?.let { ObservationCycle(scope.businessId, it, ObservationCyclePhase.STEP) } },
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { fact.faultConfirmed },
                nonFaultNature = nature.takeUnless { it == ObservationNature.FAULT }
            )
            archive.submit(record, occurredAtNanos = fact.occurredAtNanos)
        }
    }

    private class Pending(val id: String, val step: ActionStep) {
        val result = CompletableFuture<GestureStatus>()
        @Volatile var rejection: ActionStep.Reason? = null
        var receipt: GestureResult? = null
    }

    // The caller's checkpoint owns its identity; cancellation does not erase receipt identity.
    @Synchronized private fun owns(p: Pending) = p.step.requestId == p.id && p.step.requestLive

    @Synchronized private fun receipt(p: Pending, result: GestureResult) {
        if (result.id != p.id) return
        p.receipt = result
        if (p.step.requestId == p.id) p.step.settle(result, p.rejection)
        // Unknown outcomes return immediately; normal results consume physical release.
        if (result.status == GestureStatus.UNKNOWN)
            p.result.complete(result.status)
    }

    /** Retirement cancels only the exact local request; it does not claim physical drain. */
    fun retire(step: ActionStep) {
        val old = synchronized(this) {
            step.requestId?.takeIf { step.requestLive }.also { step.requestLive = false }
        }
        old?.let { gesture.cancel(it) }
    }

    /** Navigation decides from independent page evidence; the gesture tool owns the slot. */
    fun clearReturnCheckpoint(step: ActionStep): GestureStatus? {
        val (status, old) = synchronized(this) {
            val old = step.requestId?.takeIf { step.requestLive }
            (step.status to old).also { step.reset() }
        }
        old?.let { gesture.cancel(it) }
        return status
    }

    private fun active(current: () -> Boolean) =
        !Thread.currentThread().isInterrupted && current()

    /** Inspect only actual windows that could obstruct the requested physical area.
     * The existing noninteractive, self-owned gesture visualization is the sole exception. */
    @Suppress("DEPRECATION")
    private fun permitsWindow(windowId: Int, type: Int, expectedBounds: Rect, area: Rect): Boolean {
        if (area.isEmpty || !expectedBounds.contains(area)) return false
        val windows = service.windows
        try {
            val target = windows.singleOrNull { it.id == windowId && it.isActive } ?: return false
            if (target.type != type || Rect().also { target.getBoundsInScreen(it) } != expectedBounds) return false
            val root = target.root ?: return false
            try {
                if (root.packageName?.toString() != "com.immomo.momo" || root.windowId != windowId) return false
            } finally { root.recycle() }
            for (other in windows) {
                if (other.layer <= target.layer || !Rect.intersects(Rect().also { other.getBoundsInScreen(it) }, area)) continue
                if (other.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY || other.isActive || other.isFocused)
                    return false
                val overlay = other.root ?: return false
                try {
                    if (overlay.windowId != other.id || overlay.packageName?.toString() != service.packageName ||
                        overlay.contentDescription?.toString() != "FRDM physical gesture visualization" ||
                        overlay.isClickable || overlay.isLongClickable || overlay.isFocusable || overlay.isEditable) return false
                } finally { overlay.recycle() }
            }
            return true
        } finally { windows.forEach { it.recycle() } }
    }

    fun tap(
        current: () -> Boolean,
        page: AccessibilityNodeInfo,
        target: Rect,
        step: ActionStep,
        locateTarget: (AccessibilityNodeInfo) -> Rect?
    ): GestureStatus {
        if (target.isEmpty) return GestureStatus.NOT_DISPATCHED
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        return perform(current, page, GestureIntent.Tap(rect, rect, 90L),
            step, "transaction-tap", locateTarget)
    }

    fun swipeUp(
        current: () -> Boolean,
        page: AccessibilityNodeInfo,
        viewport: Rect,
        step: ActionStep,
        description: String = "profile-id-scroll",
        locateTarget: (AccessibilityNodeInfo) -> Rect?
    ): GestureStatus {
        if (viewport.isEmpty) return GestureStatus.NOT_DISPATCHED
        val rect = ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom)
        return perform(current, page, GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520L),
            step, description, locateTarget)
    }

    private fun perform(
        current: () -> Boolean,
        page: AccessibilityNodeInfo,
        intent: GestureIntent,
        step: ActionStep,
        description: String,
        locateTarget: (AccessibilityNodeInfo) -> Rect?
    ): GestureStatus {
        if (step.submitted) return step.status.takeIf { step.resultNotBeforeMillis >= 0L } ?: GestureStatus.UNKNOWN
        if (!active(current)) return step.reject(ActionStep.Reason.STALE_PAGE)
        val coordinate = gesture.coordinates() ?: return step.reject(ActionStep.Reason.NOT_AVAILABLE)
        return submit(current, page,
            GestureIntentRequest(UUID.randomUUID().toString(), intent, GestureExecutionContext(coordinate), description),
            step, locateTarget = locateTarget)
    }

    /** One exact request, direct listener and bounded wait. Target selection remains caller-owned.
     * Optional draft proof is the actual caller's existing input comparison, not a second writer. */
    fun submit(
        current: () -> Boolean,
        page: AccessibilityNodeInfo,
        request: GestureIntentRequest,
        step: ActionStep,
        verifyDraft: ((AccessibilityNodeInfo) -> Boolean)? = null,
        locateTarget: (AccessibilityNodeInfo) -> Rect?
    ): GestureStatus {
        if (step.submitted) return step.status.takeIf { step.resultNotBeforeMillis >= 0L } ?: GestureStatus.UNKNOWN
        if (!active(current) || page.packageName?.toString() != "com.immomo.momo")
            return step.reject(ActionStep.Reason.STALE_PAGE)
        val windowId = page.windowId
        val window = page.window ?: return step.reject(ActionStep.Reason.WINDOW_REJECTED)
        val type: Int
        val bounds: Rect
        try {
            if (!window.isActive || window.id != windowId)
                return step.reject(ActionStep.Reason.WINDOW_REJECTED)
            type = window.type
            bounds = Rect().also { window.getBoundsInScreen(it) }
            if (bounds.isEmpty) return step.reject(ActionStep.Reason.WINDOW_REJECTED)
        } finally { window.recycle() }
        // Only the detached physical target identity crosses the gesture queue.
        val p = synchronized(this) {
            if (step.submitted) return step.status.takeIf { step.resultNotBeforeMillis >= 0L } ?: GestureStatus.UNKNOWN
            if (!active(current)) return step.reject(ActionStep.Reason.STALE_PAGE)
            Pending(request.id, step).also { step.reserve(request.id) }
        }
        val sourceOrigin = if (observation != null) runCatching { origin() }.getOrNull() else null
        fun emit(type: String, status: GestureStatus? = null, reason: String? = null,
                 fault: Boolean = false, limit: Long? = null, segment: GestureSegmentFact? = null) {
            if (observation == null) return
            val fact = Fact(sourceOrigin, request.id, type, windowId,
                request.description, status, reason, fault, limit, segment)
            recordFact(fact)
        }
        emit("ACTION_REQUESTED")
        val caller = Thread.currentThread()
        fun live() = owns(p) && !caller.isInterrupted && current()
        fun deny(reason: ActionStep.Reason): Boolean {
            p.rejection = reason
            return false
        }
        val guard = GestureRequestGuard { actual, trajectory, segment, dispatch ->
            if (actual !== request || !live()) return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
            val area = Rect(trajectory.left, trajectory.top, trajectory.right, trajectory.bottom)
            if (segment == 0) {
                // The actual target is rechecked immediately before physical dispatch.
                // Only the caller's necessary locator consumes this native root.
                val fresh = service.rootInActiveWindow
                    ?: return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
                try {
                    if (fresh.windowId != windowId || fresh.packageName?.toString() != "com.immomo.momo")
                        return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
                    val target = locateTarget(fresh)
                        ?: return@GestureRequestGuard deny(ActionStep.Reason.TARGET_CHANGED)
                    if (area.isEmpty || !target.contains(area))
                        return@GestureRequestGuard deny(ActionStep.Reason.TARGET_CHANGED)
                    if (verifyDraft != null && !verifyDraft(fresh))
                        return@GestureRequestGuard deny(ActionStep.Reason.DRAFT_CHANGED)
                } finally { fresh.recycle() }
            }
            // Retained-pointer continuation checks physical window/obstruction only.
            if (!permitsWindow(windowId, type, bounds, area))
                return@GestureRequestGuard deny(ActionStep.Reason.WINDOW_REJECTED)
            if (!live()) return@GestureRequestGuard deny(ActionStep.Reason.STALE_PAGE)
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
                        if (observation == null) null else { id, segment ->
                            if (id == p.id) emit("ACTION_SEGMENT", status = segment.status, segment = segment)
                        }
                    override fun onDrained(id: String) {
                        if (id != p.id) return
                        synchronized(this@TransactionAction) {
                            if (p.step.requestId == p.id) {
                                p.step.markDrained(factClock())
                                p.step.requestLive = false
                            }
                            p.receipt?.let { p.result.complete(it.status) }
                        }
                        emit("ACTION_CHANNEL_RELEASED")
                    }
                })
            } catch (_: RuntimeException) {
                // A precise receipt already consumed is authoritative even when submission throws.
                // Without one, the call may have entered the physical tool: never invent non-dispatch.
                val known = synchronized(this) {
                    p.receipt?.status ?: p.result.getNow(GestureStatus.UNKNOWN)
                }
                if (synchronized(this) { p.receipt == null } && !p.result.isDone) gesture.cancel(request.id)
                emit("ACTION_SUBMISSION", known, "SUBMISSION_UNCONFIRMED")
                if (known == GestureStatus.UNKNOWN) return known
                // A consumed receipt follows the same synchronous completion path.
                true
            }
            if (!accepted) {
                emit("ACTION_SUBMISSION", GestureStatus.NOT_DISPATCHED, "ENGINE_REJECTED")
                return synchronized(this) {
                // The tool refused ownership; no physical drain callback is required.
                if (step.requestId == p.id) step.requestLive = false
                p.receipt?.status ?: if (p.result.isDone) p.result.getNow(GestureStatus.UNKNOWN)
                else if (step.requestId == p.id) step.reject(ActionStep.Reason.SUBMISSION_REJECTED)
                else GestureStatus.NOT_DISPATCHED
                }
            }
            if (p.result.isDone) return p.result.getNow(GestureStatus.UNKNOWN)
            val limitMs = TimeUnit.SECONDS.toMillis(8)
            fun fact(started: Boolean, reason: String, status: GestureStatus?, fault: Boolean = false) {
                emit(if (started) "WAIT_STARTED" else "WAIT_ENDED", status, reason, fault, limitMs)
            }
            fact(true, "AWAIT_ACTION_RECEIPT", null)
            var received: GestureStatus? = null
            var endReason = "WAIT_ABORTED"
            var fault = false
            return try {
                p.result.get(limitMs, TimeUnit.MILLISECONDS).also { received = it }
            } catch (_: TimeoutException) {
                val known = synchronized(this) { p.receipt?.status }
                endReason = if (known == null) "ACTION_RECEIPT_TIMEOUT" else "ACTION_DRAIN_PENDING"
                fault = active(current)
                // A receipt without physical release is not a completed synchronous action.
                p.result.getNow(GestureStatus.UNKNOWN)
            } catch (interrupted: InterruptedException) {
                endReason = "INTERRUPTED"
                gesture.cancel(request.id)
                throw interrupted
            } finally {
                fact(false, received?.name ?: endReason, received, fault)
            }
        } finally {
            synchronized(this) {
                if (owns(p) && !step.submitted) step.requestLive = false
            }
        }
    }
}


/** One native capture. The caller owns content validation and consumes the bitmap
 * synchronously; this tool owns the callback, buffer and bitmap lifetime. */
@Suppress("DEPRECATION")
internal fun <T> captureNative(
    service: AccessibilityService,
    windowId: Int,
    windowBounds: Rect,
    current: () -> Boolean,
    contentMatches: () -> Boolean,
    waitMillis: () -> Long,
    unavailable: (Rect, Boolean) -> T,
    invalid: () -> T,
    platformFailure: (Boolean) -> T,
    consume: (android.graphics.Bitmap, Rect, Boolean) -> T
): T {
    val isolated = android.os.Build.VERSION.SDK_INT >= 34
    val display = if (isolated) null else
        service.getSystemService(android.hardware.display.DisplayManager::class.java)
            ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
            ?.let { android.util.DisplayMetrics().also(it::getRealMetrics) }
    if (!isolated && display == null) return unavailable(windowBounds, false)
    val future = CompletableFuture<AccessibilityService.ScreenshotResult>()
    val callback = object : AccessibilityService.TakeScreenshotCallback {
        override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
            if (!future.complete(result)) result.hardwareBuffer.close()
        }
        override fun onFailure(errorCode: Int) {
            future.completeExceptionally(IllegalStateException("SCREENSHOT_" + errorCode))
        }
    }
    val requestedAt = android.os.SystemClock.uptimeMillis()
    val shot = try {
        if (!current()) return invalid()
        val executor = java.util.concurrent.Executor { it.run() }
        if (isolated) service.takeScreenshotOfWindow(windowId, executor, callback)
        else service.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, executor, callback)
        future.get(waitMillis(), TimeUnit.MILLISECONDS)
    } catch (failure: Exception) {
        if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
        if (failure is InterruptedException) {
            Thread.currentThread().interrupt()
            return invalid()
        }
        return platformFailure(isolated)
    }
    val buffer = shot.hardwareBuffer
    try {
        if (!current() || shot.timestamp < requestedAt || shot.timestamp > android.os.SystemClock.uptimeMillis() ||
            buffer.width !in 8..12000 || buffer.height !in 8..12000 ||
            buffer.width.toLong() * buffer.height > 16_777_216L || !contentMatches()) return invalid()
        val source = if (isolated) windowBounds else {
            val metrics = display ?: return invalid()
            if (metrics.widthPixels != buffer.width || metrics.heightPixels != buffer.height) return invalid()
            Rect(0, 0, buffer.width, buffer.height)
        }
        val bitmap = android.graphics.Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)
            ?: return unavailable(source, isolated)
        try { return consume(bitmap, source, isolated) }
        finally { bitmap.recycle() }
    } finally { buffer.close() }
}
