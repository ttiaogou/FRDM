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
                          expectedPackage: String, request: GestureIntentRequest,
                          reject: (String) -> Boolean): Boolean {
    if (area.isEmpty) return reject("trajectory_empty; trajectory=$area")
    val windows = service.windows
    try {
        val target = windows.singleOrNull { it.id == windowId && it.isActive }
            ?: return reject("active_window_mismatch; expected=$windowId; windows=${windows.map { "${it.id}:${it.isActive}" }}")
        val bounds = Rect().also { target.getBoundsInScreen(it) }
        if (!bounds.contains(area)) return reject("trajectory_outside_window; window=$bounds; trajectory=$area")
        val root = target.root ?: return reject("target_root_unavailable; window=$windowId")
        try { if (root.packageName?.toString() != expectedPackage || root.windowId != windowId) return reject("target_root_mismatch; expected=$expectedPackage/$windowId; actual=${root.packageName}/${root.windowId}") } finally { root.recycle() }
        for (other in windows) {
            if (other.layer <= target.layer) continue
            val otherBounds = Rect().also { other.getBoundsInScreen(it) }
            if (!Rect.intersects(otherBounds, area)) continue
            // 边缘返回的起点允许位于非活动、非焦点的右侧系统边缘带；
            // 普通手势及覆盖轨迹内部的系统窗口仍沿用原有拒绝规则。
            if (request.intent == GestureIntent.EdgeBack &&
                other.type == AccessibilityWindowInfo.TYPE_SYSTEM && !other.isActive && !other.isFocused) {
                val coordinates = request.executionContext.coordinateContext
                val safe = GestureGeometryPolicy.safeDisplayBounds(
                    ScreenRect(0, 0, coordinates.widthPixels, coordinates.heightPixels), coordinates.density
                )
                if (safe != null && otherBounds.right == coordinates.widthPixels &&
                    otherBounds.left >= safe.right && otherBounds.left > area.left &&
                    otherBounds.top <= area.top && otherBounds.bottom >= area.bottom) {
                    runCatching {
                        RuntimeLog.normal("手势", request.description,
                            "EDGE_BACK_SYSTEM_EDGE; requestId=${request.id}; window=${other.id}; bounds=$otherBounds; trajectory=$area")
                    }
                    continue
                }
            }
            if (other.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY || other.isActive || other.isFocused) return reject("overlapping_window; id=${other.id}; type=${other.type}; layer=${other.layer}; active=${other.isActive}; focused=${other.isFocused}; bounds=${Rect().also { other.getBoundsInScreen(it) }}; trajectory=$area")
            val overlay = other.root ?: return reject("overlay_root_unavailable; window=${other.id}")
            try {
                if (overlay.windowId != other.id || overlay.packageName?.toString() != service.packageName ||
                    overlay.contentDescription?.toString() != "FRDM physical gesture visualization") return reject("overlay_identity_mismatch; window=${other.id}; rootWindow=${overlay.windowId}; package=${overlay.packageName}; descriptionMatches=${overlay.contentDescription?.toString() == "FRDM physical gesture visualization"}")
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
        fun reject(reason: String): Boolean {
            runCatching { RuntimeLog.fault("手势", request.description, "DISPATCH_REJECT; requestId=${request.id}; $reason") }
            return false
        }
        if (actual !== request) return@GestureRequestGuard reject("request_identity_mismatch")
        val area = Rect(trajectory.left, trajectory.top, trajectory.right, trajectory.bottom)
        if (!permitsWindow(service, windowId, area, expectedPackage, request, ::reject)) return@GestureRequestGuard false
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

/**
 * 非预期任务恢复：执行一次从屏幕边缘向内的返回手势。
 *
 * 适用场景：
 * 当前业务或子事务已经开始执行，由于非预期页面变化，
 * 超出原有任务的正常执行范围，导致任务无法继续推进时，
 * 由当前任务执行者调用本能力，尝试恢复原有任务。
 *
 * 使用原则：
 * 1. 以任务受到非预期阻断为触发依据，而非页面类型。
 * 2. 不要求识别阻断任务的页面、弹窗、广告或具体控件。
 * 3. 非预期页面或弹窗存在但不阻断任务时，
 *    继续原有任务，不主动调用本能力。
 * 4. 对同一次任务阻断仅尝试一次恢复，不连续返回。
 * 5. 恢复后由调用者复用原有业务事实确认任务能否继续。
 * 6. 恢复成功则继续原有任务，失败则走原有故障出口。
 * 7. 不替代正常业务返回，不用于主动停止、线程中断
 *    或离开目标应用后的恢复。
 *
 * 职责边界：
 * 本能力仅执行物理手势，不识别页面、不裁决业务、
 * 不管理任务状态、不负责确认任务是否恢复。
 * 手势 COMPLETED 仅代表物理动作完成，
 * 不代表原有任务已经恢复。
 */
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

