package com.freedom.message.momo

import android.graphics.Bitmap
import android.os.SystemClock
import android.graphics.Rect
import com.freedom.message.api.*
import com.freedom.message.separation.ContentSeparation
import com.freedom.message.separation.ContentSeparation.Projection
import com.freedom.message.momo.MomoMessages.contains
import com.freedom.message.momo.MomoMessages.digest
import com.freedom.ocr.OcrRecognition
import com.freedom.ocr.OcrLineResult
import java.util.Collections
import kotlin.math.ceil
import kotlin.math.floor

/** Current platform crop and recognition adapter; interpretation belongs to ContentSeparation. */
internal object MessageVisualOcr {
    private const val MAX_TARGETS = 20
    private const val BATCH_MS = 60_000L

    private fun <T> frozen(list: List<T>): List<T> = Collections.unmodifiableList(ArrayList(list))

    internal fun recognitionCandidates(native: MessageObservation): List<MessageRow> =
        native.rows.filter { it.status == RowStatus.OCR_REQUIRED && it.ocrRegion != null }

    fun complete(
        native: MessageObservation,
        image: Bitmap?,
        sourceBounds: Rect,
        ocr: OcrRecognition
    ): MessageObservation {
        val candidates = recognitionCandidates(native)
        if (candidates.isEmpty()) return native
        val deadline = SystemClock.elapsedRealtime() + BATCH_MS
        if (image == null)
            return failedBatch(native, candidates, OcrFailure.CAPTURE_UNAVAILABLE, OcrBatchStatus.FAILED)
        run {
            val completed = ArrayList<MessageRow>()
            var attempted = 0
            // Spend the existing bounded recognition budget on the most recent message rows first.
            // Keep original ordered slots, including structurally excluded and unattempted rows.
            for (row in native.rows.asReversed()) {
                val area = row.ocrRegion
                if (row !in candidates || area == null) {
                    completed += row;
                    continue
                }
                if (attempted++ >= MAX_TARGETS || SystemClock.elapsedRealtime() >= deadline) {
                    completed += update(row, ContentSeparation.failed(OcrFailure.BUDGET));
                    continue
                }
                val box = pixelRegion(sourceBounds, image.width, image.height, area)
                if (box == null || (box.right.toLong() - box.left) * (box.bottom.toLong() - box.top) > ContentSeparation.MAX_PIXELS) {
                    completed += update(row, ContentSeparation.failed(OcrFailure.BUDGET));
                    continue
                }
                val crop = try {
                    Bitmap.createBitmap(image, box.left, box.top, box.right - box.left, box.bottom - box.top)
                } catch (
                    _: RuntimeException
                ) {
                    completed += update(row, ContentSeparation.failed(OcrFailure.INVALID_RESULT));
                    continue
                }
                val projection = try {
                    val full = Rect(0, 0, crop.width, crop.height)
                    fun recognize(rect: Rect): List<OcrLineResult> {
                        check(SystemClock.elapsedRealtime() < deadline)
                        val image = if (rect == full) crop else
                            Bitmap.createBitmap(crop, rect.left, rect.top, rect.right - rect.left, rect.bottom - rect.top)
                        try {
                            return ocr.recognize(image, requestDeadlineElapsedMs = deadline)
                        } finally {
                            if (image !== crop) image.recycle()
                        }
                    }
                    val values = IntArray(crop.width * crop.height)
                    crop.getPixels(values, 0, crop.width, 0, 0, crop.width, crop.height)
                    val pixels = ContentSeparation.Pixels(crop.width, crop.height, values)
                    ContentSeparation.project(pixels, recognize(full), ::recognize)
                } catch (
                    _: Exception
                ) {
                    ContentSeparation.failed(OcrFailure.RECOGNITION_FAILED)
                } finally {
                    if (crop !== image) crop.recycle()
                }
                completed += update(row, projection)
            }
            completed.reverse()
            val allResolved = completed.none {
                it.status in setOf(RowStatus.OCR_REQUIRED, RowStatus.UNRESOLVED, RowStatus.UNKNOWN_DIRECTION)
            }
            val evidence = completed.mapNotNull { it.ocrEvidence }
            val batch = when {
                evidence.all { it.executionFailure == null } -> OcrBatchStatus.COMPLETE
                evidence.any { it.executionFailure == null || it.lines.isNotEmpty() } -> OcrBatchStatus.PARTIAL
                else -> OcrBatchStatus.FAILED
            }
            return MessageObservation(
                native.id, native.chatCandidate,
                if (allResolved && batch == OcrBatchStatus.COMPLETE) ObservationStatus.COMPLETE else ObservationStatus.PARTIAL,
                native.listBounds, frozen(completed), batch
            )
        }
    }

    private fun failedBatch(
        native: MessageObservation,
        candidates: List<MessageRow>,
        reason: OcrFailure,
        batch: OcrBatchStatus
    ) = MessageObservation(
        native.id, native.chatCandidate,
        ObservationStatus.PARTIAL,
        native.listBounds,
        frozen(native.rows.map { row -> if (row in candidates) update(row, ContentSeparation.failed(reason)) else row }),
        batch
    )

    internal fun update(
        row: MessageRow,
        p: Projection
    ): MessageRow {
        // A usable text projection or positively classified nontext content is
        // independent of whether every original graphic contributed to the body.
        val resolved = row.structureConfirmed &&
            (p.text != null || p.quality == ContentQuality.NOT_TEXT)
        return MessageRow(
            row.rowIndex, row.rowBounds, row.bubbleBounds, row.avatarBounds, row.direction,
            row.directionEvidence, p.kind, if (resolved) RowStatus.CONFIRMED else RowStatus.UNRESOLVED,
            if (p.raw == null && row.rawText != null) ContentQuality.AMBIGUOUS else p.quality,
            p.raw ?: row.rawText, frozen(if (p.raw == null) row.tokens else p.tokens), p.text, row.timeLabel, row.visualIdentity,
            p.raw?.let { digest(it) } ?: row.contentRevision, row.ocrRegion, p.status, p.evidence, row.structureConfirmed
        )
    }

    internal fun pixelRegion(
        frame: Rect,
        width: Int,
        height: Int,
        area: Rect
    ): Rect? {
        if (width <= 0 || height <= 0 || !contains(frame, area)) return null
        val sx = width.toDouble() / (frame.right.toLong() - frame.left)
        val sy = height.toDouble() / (frame.bottom.toLong() - frame.top)
        return Rect(
            floor((area.left.toLong() - frame.left) * sx).toInt().coerceIn(0, width),
            floor((area.top.toLong() - frame.top) * sy).toInt().coerceIn(0, height),
            ceil((area.right.toLong() - frame.left) * sx).toInt().coerceIn(0, width),
            ceil((area.bottom.toLong() - frame.top) * sy).toInt().coerceIn(0, height)
        ).takeIf { it.right - it.left >= 8 && it.bottom - it.top >= 8 }
    }


    /** Interpret the supplied actual image, without requesting another screenshot. */
    internal fun imageStatus(image: Bitmap, sourceBounds: Rect, region: Rect,
                             clickable: Boolean, callerCurrent: () -> Boolean): MessageParser.ImageStatus {
        val unknown = MessageParser.ImageStatus.UNKNOWN
        if (!callerCurrent() || !contains(sourceBounds, region) ||
            region.width() > 160 || region.height() > 160) return unknown
        val box = pixelRegion(sourceBounds, image.width, image.height, region) ?: return unknown
        val width = box.width()
        val height = box.height()
        if (width > 160 || height > 160) return unknown
        val pixels = IntArray(width * height)
        image.getPixels(pixels, 0, width, box.left, box.top, width, height)
        return if (callerCurrent()) classifyImageStatus(pixels, clickable) else unknown
    }

    /** PP-DEV positive color proof; conflicting colors or flags remain unknown. */
    internal fun classifyImageStatus(pixels: IntArray, clickable: Boolean): MessageParser.ImageStatus {
        var success = 0
        var failure = 0
        var colored = 0
        for (pixel in pixels) {
            val r = (pixel ushr 16) and 255
            val g = (pixel ushr 8) and 255
            val b = pixel and 255
            if (maxOf(r, g, b) < 100 || maxOf(r, g, b) - minOf(r, g, b) < 55) continue
            colored++
            if ((r >= 150 && g >= 70 && r >= g + 25 && g >= b + 35) ||
                (g >= 110 && g >= r + 35 && g >= b + 20)) success++
            else if (r >= 150 && r >= g + 45 && b >= g + 20) failure++
        }
        val minimum = maxOf(8, pixels.size / 20)
        if (colored < minimum) return MessageParser.ImageStatus.UNKNOWN
        return when {
            !clickable && success >= minimum && success * 10 >= colored * 8 && failure == 0 -> MessageParser.ImageStatus.SUCCESS
            clickable && failure >= minimum && failure * 10 >= colored * 8 && success == 0 -> MessageParser.ImageStatus.FAILED
            else -> MessageParser.ImageStatus.UNKNOWN
        }
    }

}
