package com.freedom.transactions.screenshot

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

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
