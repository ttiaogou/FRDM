package com.freedom.transactions.dynamic

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Build
import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.screenshot.captureNative
import com.freedom.runtimelog.RuntimeLog
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import com.freedom.ocr.ContentSemantics
import com.freedom.ocr.OcrRecognition

internal data class ReadingTextSample(val bounds: Rect, val text: String?)

/** Text acquisition and interpretation; callers own reading decisions. */
internal class DynamicText(
    private val ocr: OcrRecognition? = null,
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime
) {
    internal val available get() = ocr != null

    @Suppress("DEPRECATION")
    internal fun captureCounts(
        service: AccessibilityService, page: AccessibilityNodeInfo,
        body: List<ReadingTextSample>, comments: List<ReadingTextSample>,
        native: Pair<Int?, Int?>, deadline: Long, clock: () -> Long,
        contentMatches: ((AccessibilityNodeInfo) -> Boolean)? = null
    ): Pair<Int?, Int?> {
        fun current() = !Thread.currentThread().isInterrupted && clock() < deadline
        if (!current()) return native
        if (!available || Build.VERSION.SDK_INT < 30) {
            RuntimeLog.fault("动态详情", "事务结果", if (!available) "DYNAMIC_OCR_UNAVAILABLE" else "DYNAMIC_CAPTURE_UNAVAILABLE")
            return native
        }
        val windowId = page.windowId
        val bounds = activeBounds(page) ?: return native
        val counts = captureNative(service, windowId, bounds, {
            if (!current()) false else {
                val root = service.rootInActiveWindow
                if (root == null) false else try {
                    root.windowId == windowId && activeBounds(root) == bounds && (contentMatches?.invoke(root) ?: true)
                } finally { root.recycle() }
            }
        }, { minOf(2_000L, (deadline - clock()).coerceAtLeast(0L)) },
            { _, _ -> native }, { native }, {
                if (current()) RuntimeLog.fault("动态详情", "事务结果", "DYNAMIC_CAPTURE_PLATFORM_ERROR")
                native
            }) { bitmap, source, _ ->
                count(bitmap, source, body, comments,
                    elapsedMs() + (deadline - clock()).coerceAtLeast(0L), native, ::current)
            }
        if (!current()) return native
        RuntimeLog.normal("动态详情", "OCR采集结果", "body=${counts.first}; comments=${counts.second}")
        return counts
    }

    internal fun count(
        image: Bitmap?,
        sourceBounds: Rect,
        body: List<ReadingTextSample>,
        comments: List<ReadingTextSample>,
        deadline: Long,
        native: Pair<Int?, Int?> = nativeCounts(body, comments),
        current: () -> Boolean
    ): Pair<Int?, Int?> {
        val recognizer = ocr
        fun eligible() = !Thread.currentThread().isInterrupted && elapsedMs() < deadline && current()
        var recognitionFailed = false

        fun countGroup(samples: List<ReadingTextSample>, nativeCount: Int?): Int? {
            var known = nativeCount != null
            var total = nativeCount ?: 0
            fun add(value: Int) {
                known = true
                total = (total + value.coerceAtMost(1_000)).coerceAtMost(1_000)
            }
            if (samples.none { it.text == null }) return total.takeIf { known }
            if (image == null || recognizer == null) {
                return total.takeIf { known }
            }
            if (recognitionFailed || sourceBounds.isEmpty) return total.takeIf { known }
            for (sample in samples.asSequence().filter { it.text == null }.take(4)) {
                if (!eligible()) break
                val b = sample.bounds
                if (b.isEmpty || !sourceBounds.contains(b)) continue
                val sx = image.width.toDouble() / sourceBounds.width()
                val sy = image.height.toDouble() / sourceBounds.height()
                val x = kotlin.math.floor((b.left - sourceBounds.left) * sx).toInt().coerceIn(0, image.width)
                val y = kotlin.math.floor((b.top - sourceBounds.top) * sy).toInt().coerceIn(0, image.height)
                val right = kotlin.math.ceil((b.right - sourceBounds.left) * sx).toInt().coerceIn(0, image.width)
                val bottom = kotlin.math.ceil((b.bottom - sourceBounds.top) * sy).toInt().coerceIn(0, image.height)
                if (right - x < 8 || bottom - y < 8) continue
                var crop: Bitmap? = null
                var pixels: Bitmap? = null
                try {
                    crop = Bitmap.createBitmap(image, x, y, right - x, bottom - y)
                    val input = if (crop.config == Bitmap.Config.HARDWARE)
                        crop.copy(Bitmap.Config.ARGB_8888, false) ?: continue else crop
                    pixels = input
                    if (!eligible()) break
                    val lines = recognizer.recognize(input, requestDeadlineElapsedMs = deadline)
                    if (eligible() && lines.isNotEmpty()) add(lines.sumOf { line -> characters(line.text) })
                } catch (_: Exception) {
                    recognitionFailed = true
                    break
                } finally {
                    if (pixels != null && pixels !== crop && pixels !== image) pixels.recycle()
                    if (crop != null && crop !== image) crop.recycle()
                }
            }
            return total.takeIf { known }
        }
        return countGroup(body, native.first) to countGroup(comments, native.second)
    }

    internal companion object {
        fun nativeCounts(body: List<ReadingTextSample>, comments: List<ReadingTextSample>): Pair<Int?, Int?> {
            fun count(samples: List<ReadingTextSample>): Int? =
                samples.mapNotNull { it.text }.fold(null as Int?) { total, value ->
                    ((total ?: 0) + characters(value).coerceAtMost(1_000)).coerceAtMost(1_000)
                }
            return count(body) to count(comments)
        }

        fun maximumCounts(
            body: List<ReadingTextSample>, comments: List<ReadingTextSample>, native: Pair<Int?, Int?>
        ): Pair<Int?, Int?> {
            fun upper(samples: List<ReadingTextSample>, known: Int?) =
                if (samples.any { it.text == null }) 1_000 else known
            return upper(body, native.first) to upper(comments, native.second)
        }

        fun characters(text: String): Int = ContentSemantics.text(text).codePoints()
            .filter { Character.isLetterOrDigit(it) }.count().toInt()
    }
}

private val countLabel = Regex("""^全部评论[(（](\d+)[)）]$""")
internal fun commentCount(value: String): Int? = countLabel.matchEntire(value)?.groupValues?.get(1)?.toIntOrNull()
