package com.freedom.accessibility.screenshot

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Region
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import com.freedom.accessibility.api.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** Business images retain action-window validation. Older display fault images require
 * a verified target region and exclusion of unrelated or unidentified window pixels. */
internal fun requiresDisplayScopeCheck(sdk: Int, purpose: CapturePurpose): Boolean =
    sdk < 34 || purpose != CapturePurpose.FAULT_EVIDENCE

internal fun intersectScreenshotBounds(a: ScreenBounds, b: ScreenBounds): ScreenBounds? {
    val result = ScreenBounds(maxOf(a.left, b.left), maxOf(a.top, b.top),
        minOf(a.right, b.right), minOf(a.bottom, b.bottom))
    return result.takeIf { it.left < it.right && it.top < it.bottom }
}

private class ScreenshotCallbackFailure(val code: Int) : RuntimeException()

/** The only platform screenshot site. No persistence and no display image escapes on API 30–33.
 * A caller supplies the requested target region and the appropriate platform guard. */
internal fun captureScreenshot(
    service: AccessibilityService,
    expected: WindowSnapshot,
    region: ScreenBounds,
    purpose: CapturePurpose,
    current: () -> Boolean,
    validate: (MutableList<ScreenBounds>) -> AccessibilityReadResult<Unit>
): AccessibilityReadResult<WindowImage> {
    fun fail(reason: ReadRejection, stage: CaptureStage, code: Int? = null) =
        AccessibilityReadResult.Rejected(reason, captureStage = stage, screenshotErrorCode = code)

    if (Build.VERSION.SDK_INT < 30) return fail(ReadRejection.PLATFORM_ERROR, CaptureStage.PLATFORM_UNSUPPORTED)
    if (!current()) return fail(ReadRejection.STALE, CaptureStage.PRE_CAPTURE)
    val checkObstructions = requiresDisplayScopeCheck(Build.VERSION.SDK_INT, purpose)
    val masks = ArrayList<ScreenBounds>()
    val validation = validate(masks)
    if (validation !is AccessibilityReadResult.Success)
        return when (validation) {
            is AccessibilityReadResult.Rejected -> validation.copy(captureStage = CaptureStage.PRE_CAPTURE)
            is AccessibilityReadResult.Partial -> fail(
                if (purpose == CapturePurpose.FAULT_EVIDENCE) validation.reason else ReadRejection.STALE,
                CaptureStage.PRE_CAPTURE)
            is AccessibilityReadResult.Success -> error("unreachable")
        }
    if (masks.isNotEmpty()) {
        val visible = Region(region.left, region.top, region.right, region.bottom)
        for (mask in masks) visible.op(mask.left, mask.top, mask.right, mask.bottom, Region.Op.DIFFERENCE)
        if (visible.isEmpty) return fail(ReadRejection.NOT_TARGET, CaptureStage.PRIVACY_SCOPE)
    }
    val displayMetrics = if (Build.VERSION.SDK_INT < 34) {
        val display = service.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return fail(ReadRejection.NO_WINDOW, CaptureStage.PRE_CAPTURE)
        DisplayMetrics().also { display.getRealMetrics(it) }
    } else null
    val future = CompletableFuture<AccessibilityService.ScreenshotResult>()
    val executor = Executor { it.run() }
    val callback = object : AccessibilityService.TakeScreenshotCallback {
        override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
            if (!future.complete(result)) result.hardwareBuffer.close()
        }

        override fun onFailure(errorCode: Int) {
            future.completeExceptionally(ScreenshotCallbackFailure(errorCode))
        }
    }
    val requestedAt = SystemClock.uptimeMillis()
    val shot = try {
        if (!current()) return fail(ReadRejection.STALE, CaptureStage.PRE_CAPTURE)
        if (Build.VERSION.SDK_INT >= 34) service.takeScreenshotOfWindow(expected.windowId, executor, callback)
        else service.takeScreenshot(Display.DEFAULT_DISPLAY, executor, callback)
        future.get(2, TimeUnit.SECONDS)
    } catch (_: InterruptedException) {
        if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
        Thread.currentThread().interrupt()
        return fail(ReadRejection.STALE, CaptureStage.PLATFORM_REQUEST)
    } catch (error: Exception) {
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
                val detached = crop.copy(Bitmap.Config.ARGB_8888, masks.isNotEmpty())
                    ?: return fail(ReadRejection.PLATFORM_ERROR, CaptureStage.IMAGE_CONVERSION)
                var published = false
                try {
                    if (!current()) return fail(ReadRejection.STALE, CaptureStage.POST_CAPTURE)
                    if (purpose == CapturePurpose.BUSINESS || checkObstructions) {
                        val postMasks = ArrayList<ScreenBounds>()
                        val post = validate(postMasks)
                        if (post !is AccessibilityReadResult.Success)
                            return if (purpose == CapturePurpose.FAULT_EVIDENCE) when (post) {
                                is AccessibilityReadResult.Rejected -> post.copy(captureStage = CaptureStage.POST_CAPTURE)
                                is AccessibilityReadResult.Partial -> fail(post.reason, CaptureStage.POST_CAPTURE)
                                is AccessibilityReadResult.Success -> error("unreachable")
                            } else fail(ReadRejection.STALE, CaptureStage.POST_CAPTURE)
                        if (postMasks.toSet() != masks.toSet())
                            return fail(ReadRejection.STALE, CaptureStage.PRIVACY_SCOPE)
                    }
                    if (masks.isNotEmpty()) {
                        // API 30–33 display frames use exact 1:1 default-display coordinates.
                        // Mask before transferring any image to a caller, not during export.
                        val canvas = Canvas(detached)
                        val paint = Paint().apply { color = Color.BLACK; isAntiAlias = false }
                        for (mask in masks) {
                            canvas.drawRect((mask.left - region.left).toFloat(),
                                (mask.top - region.top).toFloat(), (mask.right - region.left).toFloat(),
                                (mask.bottom - region.top).toFloat(), paint)
                        }
                    }
                    if (!current()) return fail(ReadRejection.STALE, CaptureStage.POST_CAPTURE)
                    val result = AccessibilityReadResult.Success(WindowImage(detached, region, sourceBounds, w, h, x, y,
                        masks.distinct().size, shot.timestamp))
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
