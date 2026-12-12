package com.freedom.transactions.dynamic

import android.os.SystemClock
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.ocr.ContentSemantics
import com.freedom.ocr.OcrRecognition
import com.freedom.ocr.OcrPluginException
import com.freedom.runtime.api.CaptureRuntime
import com.freedom.runtime.api.ChildAuthorization
import com.freedom.runtime.api.PageSnapshot
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** The sole optional dynamic-content OCR adapter. It receives only the existing read-only
 * capture and recognition roles. No image, recognized text or owner is retained. */
internal class DynamicText(
    private val capture: CaptureRuntime? = null,
    private val ocr: OcrRecognition? = null,
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime,
    private val executor: Executor = auxiliaryWorker
) {
    /** The deadline is the original reading plan's remaining time, not an OCR wait. */
    internal fun start(
        auth: ChildAuthorization,
        page: PageSnapshot,
        body: List<ReadingTextSample>,
        comments: List<ReadingTextSample>,
        native: Pair<Int?, Int?>,
        remainingMs: Long,
        current: () -> Boolean,
        onFailure: (String) -> Unit
    ): FutureTask<Pair<Int?, Int?>>? {
        if (remainingMs <= 0L) return null
        if (capture == null || ocr == null) {
            onFailure(if (capture == null) "DYNAMIC_CAPTURE_UNAVAILABLE" else "DYNAMIC_OCR_UNAVAILABLE")
            return null
        }
        val deadline = elapsedMs() + remainingMs
        val task = FutureTask<Pair<Int?, Int?>> {
            count(auth, page, body, comments, deadline, native, current) { reason ->
                // A late adapter report must not attach to the next page.
                // The underlying capture/OCR owners retain their original facts.
                if (!Thread.currentThread().isInterrupted && elapsedMs() < deadline &&
                    current() && capture.isPageCurrent(auth, page)) onFailure(reason)
            }
        }
        return try {
            executor.execute(task)
            task
        } catch (_: RejectedExecutionException) {
            // Another physical auxiliary operation still owns the only worker.
            // Do not queue, wait, retry, or change the reading plan.
            onFailure("DYNAMIC_OCR_BUSY_DEFERRED")
            null
        }
    }

    internal fun count(
        auth: ChildAuthorization,
        page: PageSnapshot,
        body: List<ReadingTextSample>,
        comments: List<ReadingTextSample>,
        deadline: Long,
        native: Pair<Int?, Int?> = nativeCounts(body, comments),
        current: () -> Boolean = { true },
        onFailure: (String) -> Unit
    ): Pair<Int?, Int?> {
        val reader = capture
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
            // Native text is authoritative where available; never OCR those samples.
            if (samples.none { it.text == null }) return total.takeIf { known }
            if (reader == null || recognizer == null) {
                onFailure(if (reader == null) "DYNAMIC_CAPTURE_UNAVAILABLE" else "DYNAMIC_OCR_UNAVAILABLE")
                return total.takeIf { known }
            }
            if (recognitionFailed) return total.takeIf { known }
            for (sample in samples.asSequence().filter { it.text == null }.take(4)) {
                if (!eligible()) break
                // Source validation belongs to the screenshot provider.
                val captured = try {
                    reader.capturePage(auth, page, sample.bounds)
                } catch (_: RuntimeException) {
                    onFailure("DYNAMIC_CAPTURE_PLATFORM_ERROR")
                    continue
                }
                val frame = when (captured) {
                    is AccessibilityReadResult.Success -> captured.value
                    is AccessibilityReadResult.Partial -> {
                        captured.value.close()
                        onFailure("DYNAMIC_CAPTURE_${captured.reason.name}")
                        continue
                    }
                    is AccessibilityReadResult.Rejected -> {
                        val stage = captured.captureStage?.name
                        onFailure(listOfNotNull("DYNAMIC_CAPTURE", stage, captured.reason.name).joinToString("_"))
                        continue
                    }
                }
                try {
                    frame.use {
                        // Captured pixels belong to the original authorized page.
                        // A phase expiry or revocation prevents further submission.
                        if (!eligible()) return@use
                        val lines = recognizer.recognize(
                            it.bitmap, requestDeadlineElapsedMs = deadline,
                            correlationId = "dynamic-${page.generation.value}-${page.version}",
                            diagnosticScope = { auth.diagnosticWaitScope }
                        )
                        if (eligible() && lines.isNotEmpty())
                            add(lines.sumOf { line -> characters(line.text) })
                    }
                } catch (failure: Exception) {
                    val reason = when (failure) {
                        is OcrPluginException -> failure.failureKind.name
                        is java.util.concurrent.CancellationException -> "REQUEST_CANCELLED"
                        else -> "UNEXPECTED_EXCEPTION"
                    }
                    onFailure("DYNAMIC_OCR_$reason")
                    // A recognition exception ends this bounded batch, not access
                    // to the independent recognition capability.
                    recognitionFailed = true
                    break
                }
            }
            return total.takeIf { known }
        }
        return countGroup(body, native.first) to countGroup(comments, native.second)
    }

    internal companion object {
        // One physical auxiliary worker across visits, with no queued work and
        // no idle thread retention. It does not own the shared OCR engine.
        private val auxiliaryWorker = ThreadPoolExecutor(
            0, 1, 0L, TimeUnit.MILLISECONDS, SynchronousQueue(),
            { task -> Thread(task, "Freedom-DynamicText").apply { isDaemon = true } }
        )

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
