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
    private val ocr: OcrRecognition? = null
) {
    internal fun count(
        auth: ChildAuthorization,
        page: PageSnapshot,
        samples: List<ReadingTextSample>,
        remainingMs: Long
    ): Int? {
        val deadline = if (capture != null && ocr != null && remainingMs > 0) SystemClock.elapsedRealtime() + remainingMs else 0L
        var known = false
        var total = 0
        val recognizer = ocr
        val reader = capture
        var attempts = 0
        for (sample in samples) {
            val native = sample.text
            val value = if (native != null) characters(native) else if (
                recognizer != null && reader != null && attempts < 4 &&
                SystemClock.elapsedRealtime() < deadline && reader.isPageCurrent(auth, page)
            ) {
                attempts++
                try {
                    val frame = (reader.capturePage(auth, page, sample.bounds) as? AccessibilityReadResult.Success)?.value
                    frame?.use {
                        val lines = recognizer.recognize(
                            it.bitmap, requestDeadlineElapsedMs = deadline,
                            diagnosticScope = auth.diagnosticScope,
                            isRequestCurrent = { reader.isPageCurrent(auth, page) }
                        )
                        if (!reader.isPageCurrent(auth, page) || lines.isEmpty()) null
                        else lines.filter { line -> line.confidence.isFinite() && line.confidence >= .65f }
                            .takeIf { accepted -> accepted.isNotEmpty() }?.sumOf { line -> characters(line.text) }
                    }
                } catch (_: Exception) {
                    null // optional recognition failure is unknown, not a navigation gate
                }
            } else null
            if (value != null) {
                known = true
                total = (total + value.coerceAtMost(1_000)).coerceAtMost(1_000)
            }
        }
        return total.takeIf { known }
    }

    internal companion object {
        fun characters(text: String): Int = text.codePoints().filter { Character.isLetterOrDigit(it) }.count().toInt()
    }
}
