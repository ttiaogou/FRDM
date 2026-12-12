package com.freedom.accessibility.screenshot

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import com.freedom.accessibility.api.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

private class ScreenshotCallbackFailure(val code: Int) : RuntimeException()

// AOSP uses 333 ms and rejects equality. This conservative process-wide
// cooldown starts at confirmed completion, not at the caller's wait deadline.
// It is an application policy, not a promise about every OEM implementation.
internal class ScreenshotAdmission(private val uptime: () -> Long) {
    private class Request {
        var returned = false
        var callback = false
        var abandoned = false
    }

    private var active: Request? = null
    private var completedAt: Long? = null

    @Synchronized fun acquire(): AccessibilityReadResult<Any> {
        active?.let {
            val stage = if (it.abandoned) CaptureStage.PLATFORM_COMPLETION_UNKNOWN
                else CaptureStage.PLATFORM_IN_FLIGHT
            return AccessibilityReadResult.Rejected(ReadRejection.BUSY, captureStage = stage)
        }
        if (completedAt?.let { uptime() - it < 334L } == true)
            return AccessibilityReadResult.Rejected(ReadRejection.BUSY, captureStage = CaptureStage.PLATFORM_INTERVAL)
        val request = Request()
        active = request
        return AccessibilityReadResult.Success(request)
    }

    /** Only a request proven not to have entered the platform may be discarded. */
    @Synchronized fun cancelBeforeDispatch(owner: Any) {
        if (active === owner) active = null
    }

    @Synchronized fun dispatchReturned(owner: Any) {
        val request = active ?: return
        if (request !== owner) return
        request.returned = true
        releaseIfComplete(request)
    }

    @Synchronized fun callbackCompleted(owner: Any) {
        val request = active ?: return
        if (request !== owner) return
        request.callback = true
        releaseIfComplete(request)
    }

    @Synchronized fun abandonWait(owner: Any) {
        active?.takeIf { it === owner }?.abandoned = true
    }

    private fun releaseIfComplete(request: Request) {
        if (!request.returned || !request.callback) return
        completedAt = uptime()
        active = null
    }
}

// Survives service replacement within this process. No queue or blocking wait
// is added. A missing callback leaves completion unknown; only the actual
// terminal callback can clear it, not a reconnect or an elapsed timeout.
private val screenshotAdmission = ScreenshotAdmission(SystemClock::uptimeMillis)

/** The only platform screenshot site. Returns the requested crop, not an ownership claim
 * about visible display pixels. Target identity and authorization remain caller supplied. */
internal fun captureScreenshot(
    service: AccessibilityService,
    expected: WindowSnapshot,
    region: ScreenBounds,
    current: () -> Boolean,
    validateBefore: Boolean,
    validate: () -> AccessibilityReadResult<Unit>
): AccessibilityReadResult<WindowImage> {
    fun fail(reason: ReadRejection, stage: CaptureStage, code: Int? = null) =
        AccessibilityReadResult.Rejected(reason, captureStage = stage, screenshotErrorCode = code)

    if (Build.VERSION.SDK_INT < 30) return fail(ReadRejection.PLATFORM_ERROR, CaptureStage.PLATFORM_UNSUPPORTED)
    if (!current()) return fail(ReadRejection.STALE, CaptureStage.PRE_CAPTURE)
    if (validateBefore) {
        val validation = validate()
        if (validation !is AccessibilityReadResult.Success)
            return when (validation) {
                is AccessibilityReadResult.Rejected -> validation.copy(captureStage = CaptureStage.PRE_CAPTURE)
                is AccessibilityReadResult.Partial -> fail(validation.reason, CaptureStage.PRE_CAPTURE)
                is AccessibilityReadResult.Success -> error("unreachable")
            }
    }
    val displayMetrics = if (Build.VERSION.SDK_INT < 34) {
        val display = service.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return fail(ReadRejection.NO_WINDOW, CaptureStage.PRE_CAPTURE)
        DisplayMetrics().also { display.getRealMetrics(it) }
    } else null
    val future = CompletableFuture<AccessibilityService.ScreenshotResult>()
    val executor = Executor { it.run() }
    if (!current()) return fail(ReadRejection.STALE, CaptureStage.PRE_CAPTURE)
    val owner = when (val admission = screenshotAdmission.acquire()) {
        is AccessibilityReadResult.Success -> admission.value
        is AccessibilityReadResult.Rejected -> return admission
        is AccessibilityReadResult.Partial -> error("Screenshot admission cannot be partial")
    }
    val callback = object : AccessibilityService.TakeScreenshotCallback {
        override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
            try {
                if (!future.complete(result)) result.hardwareBuffer.close()
            } finally {
                screenshotAdmission.callbackCompleted(owner)
            }
        }

        override fun onFailure(errorCode: Int) {
            try {
                future.completeExceptionally(ScreenshotCallbackFailure(errorCode))
            } finally {
                screenshotAdmission.callbackCompleted(owner)
            }
        }
    }
    val requestedAt = SystemClock.uptimeMillis()
    var dispatched = false
    val shot = try {
        if (!current()) {
            screenshotAdmission.cancelBeforeDispatch(owner)
            return fail(ReadRejection.STALE, CaptureStage.PRE_CAPTURE)
        }
        dispatched = true
        try {
            if (Build.VERSION.SDK_INT >= 34) service.takeScreenshotOfWindow(expected.windowId, executor, callback)
            else service.takeScreenshot(Display.DEFAULT_DISPLAY, executor, callback)
        } finally {
            screenshotAdmission.dispatchReturned(owner)
        }
        future.get(2, TimeUnit.SECONDS)
    } catch (_: InterruptedException) {
        if (dispatched) screenshotAdmission.abandonWait(owner)
        else screenshotAdmission.cancelBeforeDispatch(owner)
        if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
        Thread.currentThread().interrupt()
        return fail(ReadRejection.STALE, CaptureStage.PLATFORM_REQUEST)
    } catch (error: Exception) {
        if (dispatched) screenshotAdmission.abandonWait(owner)
        else screenshotAdmission.cancelBeforeDispatch(owner)
        if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
        val callbackFailure = (error as? java.util.concurrent.ExecutionException)?.cause as? ScreenshotCallbackFailure
        val stage = when {
            callbackFailure != null -> CaptureStage.PLATFORM_CALLBACK
            error is java.util.concurrent.TimeoutException -> CaptureStage.PLATFORM_TIMEOUT
            else -> CaptureStage.PLATFORM_REQUEST
        }
        return fail(ReadRejection.PLATFORM_ERROR, stage, callbackFailure?.code)
    }
    val buffer = shot.hardwareBuffer
    try {
        if (!current() || shot.timestamp < requestedAt || shot.timestamp > SystemClock.uptimeMillis())
            return fail(ReadRejection.STALE, CaptureStage.FRAME_VALIDATION)
        val w = buffer.width
        val h = buffer.height
        if (w !in 8..12000 || h !in 8..12000 || w.toLong() * h > 16_777_216L)
            return fail(ReadRejection.BUDGET_EXCEEDED, CaptureStage.FRAME_VALIDATION)
        val sourceBounds = if (displayMetrics == null) expected.bounds else {
            // The display fallback is admitted only with exact default-display coordinates.
            if (w != displayMetrics.widthPixels || h != displayMetrics.heightPixels)
                return fail(ReadRejection.STALE, CaptureStage.FRAME_VALIDATION)
            ScreenBounds(0, 0, w, h)
        }
        if (region.left < sourceBounds.left ||
            region.top < sourceBounds.top ||
            region.right > sourceBounds.right ||
            region.bottom > sourceBounds.bottom ||
            sourceBounds.left >= sourceBounds.right ||
            sourceBounds.top >= sourceBounds.bottom
        )
            return fail(ReadRejection.STALE, CaptureStage.FRAME_VALIDATION)
        val sx = w.toDouble() / (sourceBounds.right.toLong() - sourceBounds.left)
        val sy = h.toDouble() / (sourceBounds.bottom.toLong() - sourceBounds.top)
        val x = kotlin.math
            .floor((region.left.toLong() - sourceBounds.left) * sx)
            .toInt()
            .coerceIn(0, w)
        val y = kotlin.math
            .floor((region.top.toLong() - sourceBounds.top) * sy)
            .toInt()
            .coerceIn(0, h)
        val right = kotlin.math
            .ceil((region.right.toLong() - sourceBounds.left) * sx)
            .toInt()
            .coerceIn(0, w)
        val bottom = kotlin.math
            .ceil((region.bottom.toLong() - sourceBounds.top) * sy)
            .toInt()
            .coerceIn(0, h)
        if (right - x < 8 || bottom - y < 8) return fail(ReadRejection.STALE, CaptureStage.FRAME_VALIDATION)
        val hardware = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace) ?: return fail(ReadRejection.PLATFORM_ERROR, CaptureStage.IMAGE_CONVERSION)
        try {
            // Copy only the requested rectangle out of the platform buffer.
            val crop = Bitmap.createBitmap(hardware, x, y, right - x, bottom - y)
            try {
                val detached = crop.copy(Bitmap.Config.ARGB_8888, false)
                    ?: return fail(ReadRejection.PLATFORM_ERROR, CaptureStage.IMAGE_CONVERSION)
                var published = false
                try {
                    if (!current()) return fail(ReadRejection.STALE, CaptureStage.POST_CAPTURE)
                    val post = validate()
                    if (post !is AccessibilityReadResult.Success)
                        return when (post) {
                            is AccessibilityReadResult.Rejected -> post.copy(captureStage = CaptureStage.POST_CAPTURE)
                            is AccessibilityReadResult.Partial -> fail(post.reason, CaptureStage.POST_CAPTURE)
                            is AccessibilityReadResult.Success -> error("unreachable")
                        }
                    if (!current()) return fail(ReadRejection.STALE, CaptureStage.POST_CAPTURE)
                    val result = AccessibilityReadResult.Success(WindowImage(detached, region, sourceBounds, w, h, x, y,
                        windowIsolated = displayMetrics == null, frameUptimeMillis = shot.timestamp))
                    published = true
                    return result
                } finally {
                    if (!published) detached.recycle()
                }
            } finally {
                if (crop !== hardware) crop.recycle()
            }
        } finally {
            hardware.recycle()
        }
    } catch (_: RuntimeException) {
        return fail(ReadRejection.PLATFORM_ERROR, CaptureStage.IMAGE_CONVERSION)
    } finally {
        buffer.close()
    }
}
