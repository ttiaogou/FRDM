package com.freedom.gesture.api

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*

/** Caller-owned physical request state. Page meaning and business decisions stay outside gesture. */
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
    internal fun reject(reason: Reason): GestureStatus { rejection = reason; settle(GestureStatus.NOT_DISPATCHED); return GestureStatus.NOT_DISPATCHED }
    internal fun reset() { requestId = null; requestLive = false; drainedAtMillis = -1L; submitted = false; status = null; rejection = null; receipt = null }
}

private fun active(current: () -> Boolean) = !Thread.currentThread().isInterrupted && current()

@Suppress("DEPRECATION")
private fun permitsWindow(service: AccessibilityService, windowId: Int, type: Int, expectedBounds: Rect, area: Rect,
                          expectedPackage: String): Boolean {
    if (area.isEmpty || !expectedBounds.contains(area)) return false
    val windows = service.windows
    try {
        val target = windows.singleOrNull { it.id == windowId && it.isActive } ?: return false
        if (target.type != type || Rect().also { target.getBoundsInScreen(it) } != expectedBounds) return false
        val root = target.root ?: return false
        try { if (root.packageName?.toString() != expectedPackage || root.windowId != windowId) return false } finally { root.recycle() }
        for (other in windows) {
            if (other.layer <= target.layer || !Rect.intersects(Rect().also { other.getBoundsInScreen(it) }, area)) continue
            if (other.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY || other.isActive || other.isFocused) return false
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

private fun GestureApi.perform(
    service: AccessibilityService,
    current: () -> Boolean,
    page: AccessibilityNodeInfo,
    request: GestureIntentRequest,
    step: ActionStep,
    verifyDraft: ((AccessibilityNodeInfo) -> Boolean)? = null,
    locateTarget: (AccessibilityNodeInfo) -> Rect?,
    factListener: GestureListener? = null
): GestureStatus {
    if (step.submitted) return step.status.takeIf { step.resultNotBeforeMillis >= 0L } ?: GestureStatus.UNKNOWN
    val expectedPackage = page.packageName?.toString()
    if (!active(current) || expectedPackage.isNullOrBlank()) return step.reject(ActionStep.Reason.STALE_PAGE)
    val windowId = page.windowId
    val window = page.window ?: return step.reject(ActionStep.Reason.WINDOW_REJECTED)
    val type: Int; val bounds: Rect
    try {
        if (!window.isActive || window.id != windowId) return step.reject(ActionStep.Reason.WINDOW_REJECTED)
        type = window.type
        bounds = Rect().also { window.getBoundsInScreen(it) }
        if (bounds.isEmpty) return step.reject(ActionStep.Reason.WINDOW_REJECTED)
    } finally { window.recycle() }
    synchronized(step) {
        if (step.submitted) return step.status.takeIf { step.resultNotBeforeMillis >= 0L } ?: GestureStatus.UNKNOWN
        if (!active(current)) return step.reject(ActionStep.Reason.STALE_PAGE)
        step.reserve(request.id)
    }
    fun live() = step.requestId == request.id && step.requestLive && active(current)
    val guard = GestureRequestGuard { actual, trajectory, segment, dispatch ->
        if (actual !== request || !live()) return@GestureRequestGuard false
        val area = Rect(trajectory.left, trajectory.top, trajectory.right, trajectory.bottom)
        if (segment == 0) {
            val fresh = service.rootInActiveWindow ?: return@GestureRequestGuard false
            try {
                if (fresh.windowId != windowId || fresh.packageName?.toString() != expectedPackage) return@GestureRequestGuard false
                val target = locateTarget(fresh) ?: return@GestureRequestGuard false
                if (area.isEmpty || !target.contains(area) || (verifyDraft != null && !verifyDraft(fresh))) return@GestureRequestGuard false
            } finally { fresh.recycle() }
        }
        if (!permitsWindow(service, windowId, type, bounds, area, expectedPackage) || !live()) return@GestureRequestGuard false
        dispatch { }
    }
    return try {
        val status = submitAndAwait(request, guard, object : GestureListener {
            override fun onResult(result: GestureResult) {
                if (result.id != request.id) return
                synchronized(step) { if (step.requestId == request.id) step.settleResult(result) }
                factListener?.onResult(result)
            }
            override fun onReceiptWaitStarted(id: String, limitMs: Long) {
                if (id == request.id) factListener?.onReceiptWaitStarted(id, limitMs)
            }
            override val onSegmentFact: ((String, GestureSegmentFact) -> Unit)? = { id, fact ->
                if (id == request.id) factListener?.onSegmentFact?.invoke(id, fact)
            }
            override fun onDrained(id: String) {
                if (id == request.id) synchronized(step) { if (step.requestId == request.id) step.markDrained(System.nanoTime() / 1_000_000L) }
                if (id == request.id) factListener?.onDrained(id)
            }
        }, 8_000L)
        synchronized(step) {
            if (step.requestId == request.id && step.status == null) {
                if (status == GestureStatus.NOT_DISPATCHED) step.reject(ActionStep.Reason.SUBMISSION_REJECTED) else step.settle(status)
            }
        }
        status
    } catch (interrupted: InterruptedException) {
        throw interrupted
    } catch (_: RuntimeException) {
        synchronized(step) { if (step.requestId == request.id && step.status == null) step.settle(GestureStatus.UNKNOWN) }
        GestureStatus.UNKNOWN
    }
}

fun GestureApi.tap(service: AccessibilityService, current: () -> Boolean, page: AccessibilityNodeInfo,
                   target: Rect, step: ActionStep, locateTarget: (AccessibilityNodeInfo) -> Rect?): GestureStatus {
    if (target.isEmpty) return GestureStatus.NOT_DISPATCHED
    val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
    val coordinates = coordinates() ?: return step.reject(ActionStep.Reason.NOT_AVAILABLE)
    return perform(service, current, page,
        GestureIntentRequest(java.util.UUID.randomUUID().toString(), GestureIntent.Tap(rect, rect, 90L),
            GestureExecutionContext(coordinates), "transaction-tap"), step, locateTarget = locateTarget,
        factListener = null)
}

fun GestureApi.tapWithFacts(service: AccessibilityService, current: () -> Boolean, page: AccessibilityNodeInfo,
                            target: Rect, step: ActionStep, factListener: GestureListener,
                            locateTarget: (AccessibilityNodeInfo) -> Rect?): GestureStatus {
    if (target.isEmpty) return GestureStatus.NOT_DISPATCHED
    val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
    val coordinates = coordinates() ?: return step.reject(ActionStep.Reason.NOT_AVAILABLE)
    return perform(service, current, page,
        GestureIntentRequest(java.util.UUID.randomUUID().toString(), GestureIntent.Tap(rect, rect, 90L),
            GestureExecutionContext(coordinates), "transaction-tap"), step, locateTarget = locateTarget,
        factListener = factListener)
}

fun GestureApi.swipeUp(service: AccessibilityService, current: () -> Boolean, page: AccessibilityNodeInfo,
                        viewport: Rect, step: ActionStep, description: String = "profile-id-scroll",
                        locateTarget: (AccessibilityNodeInfo) -> Rect?): GestureStatus {
    if (viewport.isEmpty) return GestureStatus.NOT_DISPATCHED
    val rect = ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom)
    val coordinates = coordinates() ?: return step.reject(ActionStep.Reason.NOT_AVAILABLE)
    return perform(service, current, page,
        GestureIntentRequest(java.util.UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), description), step, locateTarget = locateTarget,
            factListener = null)
}

fun GestureApi.swipeUpWithFacts(service: AccessibilityService, current: () -> Boolean, page: AccessibilityNodeInfo,
                                viewport: Rect, step: ActionStep, description: String,
                                factListener: GestureListener,
                                locateTarget: (AccessibilityNodeInfo) -> Rect?): GestureStatus {
    if (viewport.isEmpty) return GestureStatus.NOT_DISPATCHED
    val rect = ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom)
    val coordinates = coordinates() ?: return step.reject(ActionStep.Reason.NOT_AVAILABLE)
    return perform(service, current, page,
        GestureIntentRequest(java.util.UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), description), step, locateTarget = locateTarget,
        factListener = factListener)
}

fun GestureApi.submitDirect(service: AccessibilityService, current: () -> Boolean, page: AccessibilityNodeInfo,
                            request: GestureIntentRequest, step: ActionStep,
                            verifyDraft: ((AccessibilityNodeInfo) -> Boolean)? = null,
                            locateTarget: (AccessibilityNodeInfo) -> Rect?): GestureStatus =
    perform(service, current, page, request, step, verifyDraft, locateTarget, null)

fun GestureApi.submitDirectWithFacts(service: AccessibilityService, current: () -> Boolean, page: AccessibilityNodeInfo,
                                     request: GestureIntentRequest, step: ActionStep,
                                     factListener: GestureListener,
                                     verifyDraft: ((AccessibilityNodeInfo) -> Boolean)? = null,
                                     locateTarget: (AccessibilityNodeInfo) -> Rect?): GestureStatus =
    perform(service, current, page, request, step, verifyDraft, locateTarget, factListener)

fun GestureApi.retire(step: ActionStep) {
    val id = synchronized(step) { step.requestId?.takeIf { step.requestLive }.also { step.requestLive = false } }
    id?.let(::cancel)
}

fun GestureApi.clearActionStep(step: ActionStep): GestureStatus? {
    val id: String?
    val result: GestureStatus?
    synchronized(step) { id = step.requestId?.takeIf { step.requestLive }; result = step.status; step.reset() }
    id?.let(::cancel)
    return result
}
