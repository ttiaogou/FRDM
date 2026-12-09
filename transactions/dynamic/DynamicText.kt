package com.freedom.transactions.dynamic

import android.os.SystemClock
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.ocr.OcrRecognition
import com.freedom.ocr.OcrPluginException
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
        comments: List<ReadingTextSample>,
        onFailure: (String) -> Unit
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
            if (samples.none { it.text == null }) return total.takeIf { known }
            if (reader == null || recognizer == null) {
                onFailure(if (reader == null) "DYNAMIC_CAPTURE_UNAVAILABLE" else "DYNAMIC_OCR_UNAVAILABLE")
                return total.takeIf { known }
            }
            if (recognitionFailed) return total.takeIf { known }
            for (sample in samples.asSequence().filter { it.text == null }.take(4)) {
                if (elapsedMs() >= deadline) {
                    onFailure("DYNAMIC_OCR_PREPARATION_TIMEOUT")
                    break
                }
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
                        onFailure(listOfNotNull("DYNAMIC_CAPTURE", stage, captured.reason.name,
                            captured.screenshotErrorCode?.let { "CODE_" + it.toString().replace("-", "NEG_") }).joinToString("_"))
                        continue
                    }
                }
                try {
                    frame.use {
                        // Detached pixels remain valid OCR input even if the page changes.
                        val lines = recognizer.recognize(
                            it.bitmap, requestDeadlineElapsedMs = deadline,
                            correlationId = "dynamic-${page.generation.value}-${page.version}",
                            diagnosticScope = auth.diagnosticWaitScope
                        )
                        if (reader.isPageCurrent(auth, page) && elapsedMs() < deadline) {
                            val accepted = lines.filter { line -> line.confidence.isFinite() && line.confidence >= .65f }
                            if (accepted.isNotEmpty()) add(accepted.sumOf { line -> characters(line.text) })
                        }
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
        return countGroup(body) to countGroup(comments)
    }

    internal companion object {
        private const val PREPARATION_BUDGET_MS = 60_000L

        fun characters(text: String): Int = text.codePoints().filter { Character.isLetterOrDigit(it) }.count().toInt()
    }
}
