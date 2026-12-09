package com.freedom.business.dynamicbrowsing

import android.os.SystemClock
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.ocr.OcrRecognition
import com.freedom.runtime.api.CaptureRuntime
import com.freedom.runtime.api.ChildAuthorization
import com.freedom.runtime.api.PageSnapshot

/** The sole optional dynamic-content OCR adapter. It receives only the existing read-only
 * capture and recognition roles. No image, recognized text or owner is retained. */
internal class DynamicText(
    private val capture: CaptureRuntime? = null,
    private val ocr: OcrRecognition? = null,
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime
) {
    internal fun count(
        auth: ChildAuthorization,
        page: PageSnapshot,
        body: List<ReadingTextSample>,
        comments: List<ReadingTextSample>
    ): Pair<Int?, Int?> {
        val reader = capture
        val recognizer = ocr
        // Same bounded batch ceiling as the existing message OCR consumer. This is
        // preparation, not reading dwell, and is never a minimum waiting duration.
        val deadline = if (reader != null && recognizer != null &&
            (body.any { it.text == null } || comments.any { it.text == null })
        ) elapsedMs() + PREPARATION_BUDGET_MS else 0L
        var recognitionFailed = false

        fun countGroup(samples: List<ReadingTextSample>): Int? {
            var known = false
            var total = 0
            fun add(value: Int) {
                known = true
                total = (total + value.coerceAtMost(1_000)).coerceAtMost(1_000)
            }
            // Native text is authoritative where available; never OCR those samples.
            samples.mapNotNull { it.text }.forEach { add(characters(it)) }
            if (reader == null || recognizer == null || recognitionFailed) return total.takeIf { known }
            for (sample in samples.asSequence().filter { it.text == null }.take(4)) {
                if (elapsedMs() >= deadline || !reader.isPageCurrent(auth, page)) break
                try {
                    val frame = (reader.capturePage(auth, page, sample.bounds) as? AccessibilityReadResult.Success)?.value
                        ?: continue
                    frame.use {
                        if (elapsedMs() >= deadline || !reader.isPageCurrent(auth, page)) return@use
                        val lines = recognizer.recognize(
                            it.bitmap, requestDeadlineElapsedMs = deadline,
                            diagnosticScope = auth.diagnosticScope,
                            isRequestCurrent = { reader.isPageCurrent(auth, page) }
                        )
                        if (reader.isPageCurrent(auth, page) && elapsedMs() < deadline) {
                            val accepted = lines.filter { line -> line.confidence.isFinite() && line.confidence >= .65f }
                            if (accepted.isNotEmpty()) add(accepted.sumOf { line -> characters(line.text) })
                        }
                    }
                } catch (_: Exception) {
                    // The shared OCR owner records the actual failure and owns reconnection.
                    // Do not start a new binding/retry sequence for every crop in this batch.
                    recognitionFailed = true
                    break
                }
            }
            return total.takeIf { known }
        }
        return countGroup(body) to countGroup(comments)
    }

    internal companion object {
        private const val PREPARATION_BUDGET_MS = 60_000L

        fun characters(text: String): Int = text.codePoints().filter { Character.isLetterOrDigit(it) }.count().toInt()
    }
}
