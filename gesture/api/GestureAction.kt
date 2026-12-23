package com.freedom.gesture.api

import com.freedom.runtimelog.RuntimeLog

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*

@Suppress("DEPRECATION")
private fun permitsWindow(service: AccessibilityService, windowId: Int, area: Rect,
                          expectedPackage: String): Boolean {
    if (area.isEmpty) return false
    val windows = service.windows
    try {
        val target = windows.singleOrNull { it.id == windowId && it.isActive } ?: return false
        if (!Rect().also { target.getBoundsInScreen(it) }.contains(area)) return false
        val root = target.root ?: return false
        try { if (root.packageName?.toString() != expectedPackage || root.windowId != windowId) return false } finally { root.recycle() }
        for (other in windows) {
            if (other.layer <= target.layer || !Rect.intersects(Rect().also { other.getBoundsInScreen(it) }, area)) continue
            if (other.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY || other.isActive || other.isFocused) return false
            val overlay = other.root ?: return false
            try {
                if (overlay.windowId != other.id || overlay.packageName?.toString() != service.packageName ||
                    overlay.contentDescription?.toString() != "FRDM physical gesture visualization") return false
            } finally { overlay.recycle() }
        }
        return true
    } finally { windows.forEach { it.recycle() } }
}

private fun GestureApi.perform(
    service: AccessibilityService,
    page: AccessibilityNodeInfo,
    request: GestureIntentRequest
): GestureStatus {
    val expectedPackage = page.packageName?.toString()
    if (expectedPackage.isNullOrBlank()) {
        RuntimeLog.fault("手势", request.description, "NOT_DISPATCHED: STALE_PAGE")
        return GestureStatus.NOT_DISPATCHED
    }
    val windowId = page.windowId
    val guard = GestureRequestGuard { actual, trajectory, _, dispatch ->
        if (actual !== request) return@GestureRequestGuard false
        val area = Rect(trajectory.left, trajectory.top, trajectory.right, trajectory.bottom)
        if (!permitsWindow(service, windowId, area, expectedPackage)) return@GestureRequestGuard false
        dispatch { }
    }
    return try {
        submitAndAwait(request, guard, 8_000L)
    } catch (interrupted: InterruptedException) {
        throw interrupted
    } catch (failure: RuntimeException) {
        RuntimeLog.fault("手势", request.description, "调用异常: ${failure.javaClass.simpleName}; UNKNOWN")
        GestureStatus.UNKNOWN
    }
}

/** Geometry availability only; actual dispatch retains its original safety checks. */
fun GestureApi.hasTapRegion(target: Rect): Boolean {
    val context = coordinates() ?: return false
    val safe = GestureGeometryPolicy.safeDisplayBounds(
        ScreenRect(0, 0, context.widthPixels, context.heightPixels), context.density
    ) ?: return false
    val region = Rect(target)
    if (!region.intersect(safe.left, safe.top, safe.right, safe.bottom)) return false
    return GestureGeometryPolicy.tapValidationRegion(
        ScreenRect(region.left, region.top, region.right, region.bottom)
    ) != null
}

fun GestureApi.tap(service: AccessibilityService, page: AccessibilityNodeInfo,
                   target: Rect,
                   requestId: String = java.util.UUID.randomUUID().toString(), durationMs: Long = 90L,
                   description: String = "transaction-tap"): GestureStatus {
    if (target.isEmpty) {
        RuntimeLog.fault("手势", description, "NOT_DISPATCHED: empty target")
        return GestureStatus.NOT_DISPATCHED
    }
    val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
    val coordinates = coordinates() ?: run {
        RuntimeLog.fault("手势", description, "NOT_DISPATCHED: coordinates unavailable")
        return GestureStatus.NOT_DISPATCHED
    }
    return perform(service, page,
        GestureIntentRequest(requestId, GestureIntent.Tap(rect, rect, durationMs),
            GestureExecutionContext(coordinates), description))
}

fun GestureApi.swipeUp(service: AccessibilityService, page: AccessibilityNodeInfo,
                        viewport: Rect, description: String = "profile-id-scroll"): GestureStatus {
    if (viewport.isEmpty) {
        RuntimeLog.fault("手势", description, "NOT_DISPATCHED: empty viewport")
        return GestureStatus.NOT_DISPATCHED
    }
    val rect = ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom)
    val coordinates = coordinates() ?: run {
        RuntimeLog.fault("手势", description, "NOT_DISPATCHED: coordinates unavailable")
        return GestureStatus.NOT_DISPATCHED
    }
    return perform(service, page,
        GestureIntentRequest(java.util.UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), description))
}

/** Use the existing physical double-tap intent and the same safety/result path as tap. */
fun GestureApi.doubleTap(service: AccessibilityService, page: AccessibilityNodeInfo,
                         target: Rect, description: String): GestureStatus {
    if (target.isEmpty) {
        RuntimeLog.fault("手势", description, "NOT_DISPATCHED: empty target")
        return GestureStatus.NOT_DISPATCHED
    }
    val coordinates = coordinates() ?: run {
        RuntimeLog.fault("手势", description, "NOT_DISPATCHED: coordinates unavailable")
        return GestureStatus.NOT_DISPATCHED
    }
    val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
    return perform(service, page, GestureIntentRequest(java.util.UUID.randomUUID().toString(),
        GestureIntent.DoubleTap(rect, rect, 90L, kotlin.random.Random.nextLong(140L, 181L)),
        GestureExecutionContext(coordinates), description))
}

/** One edge-back request using the existing window safety and result path. */
fun GestureApi.edgeBack(service: AccessibilityService, page: AccessibilityNodeInfo,
                        description: String = "edge-back"): GestureStatus {
    val coordinates = coordinates() ?: run {
        RuntimeLog.fault("手势", description, "NOT_DISPATCHED: coordinates unavailable")
        return GestureStatus.NOT_DISPATCHED
    }
    return perform(service, page, GestureIntentRequest(java.util.UUID.randomUUID().toString(),
        GestureIntent.EdgeBack, GestureExecutionContext(coordinates), description))
}

fun GestureApi.submitDirect(service: AccessibilityService, page: AccessibilityNodeInfo,
                            request: GestureIntentRequest): GestureStatus =
    perform(service, page, request)

