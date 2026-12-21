package com.freedom.message.momo

import android.graphics.Bitmap
import android.graphics.Rect
import com.freedom.message.api.*
import com.freedom.message.separation.ContentSeparation
import com.freedom.message.separation.ContentSeparation.Projection
import com.freedom.message.momo.MomoMessages.contains
import com.freedom.message.momo.MomoMessages.digest
import com.freedom.ocr.OcrRecognition
import com.freedom.ocr.OcrLineResult
import java.util.Collections
import java.util.concurrent.CancellationException
import kotlin.math.ceil
import kotlin.math.floor

/** Current platform crop and recognition adapter; interpretation belongs to ContentSeparation. */
internal object MessageVisualOcr {

    private fun <T> frozen(list: List<T>): List<T> = Collections.unmodifiableList(ArrayList(list))

    fun complete(
        native: MessageObservation,
        candidates: List<MessageRow>,
        image: Bitmap?,
        sourceBounds: Rect,
        ocr: OcrRecognition,
        precedingTextBefore: Int?
    ): MessageObservation {
        if (image == null)
            return failedBatch(native, candidates, OcrFailure.CAPTURE_UNAVAILABLE, OcrBatchStatus.FAILED)
        run {
            val completed = ArrayList<MessageRow>()
            // In a first contact, older text is needed only until the nearest readable predecessor.
            // The caller supplies that boundary; this loop only consumes actual text results.
            var precedingFound = false
            for (index in native.rows.indices.reversed()) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val row = native.rows[index]
                val preceding = precedingTextBefore != null && index < precedingTextBefore
                val area = row.ocrRegion
                if (row !in candidates || area == null || preceding && precedingFound) {
                    completed += row;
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
                        val image = if (rect == full) crop else
                            Bitmap.createBitmap(crop, rect.left, rect.top, rect.right - rect.left, rect.bottom - rect.top)
                        try {
                            return ocr.recognize(image)
                        } finally {
                            if (image !== crop) image.recycle()
                        }
                    }
                    val values = IntArray(crop.width * crop.height)
                    crop.getPixels(values, 0, crop.width, 0, 0, crop.width, crop.height)
                    val pixels = ContentSeparation.Pixels(crop.width, crop.height, values)
                    ContentSeparation.project(pixels, recognize(full), ::recognize)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (interrupted: InterruptedException) {
                    throw interrupted
                } catch (_: Exception) {
                    ContentSeparation.failed(OcrFailure.RECOGNITION_FAILED)
                } finally {
                    if (crop !== image) crop.recycle()
                }
                val resolved = update(row, projection)
                completed += resolved
                if (preceding && resolved.direction != MessageDirection.UNKNOWN &&
                    !resolved.textProjection.isNullOrBlank()) precedingFound = true
            }
            completed.reverse()
            val allResolved = completed.none {
                it.status in setOf(RowStatus.OCR_REQUIRED, RowStatus.UNRESOLVED, RowStatus.UNKNOWN_DIRECTION)
            }
            val evidence = completed.mapNotNull { it.ocrEvidence }
            val failures = evidence.map { it.executionFailure }
            val batch = when {
                failures.all { it == null } -> OcrBatchStatus.COMPLETE
                failures.any { it == null } || evidence.any { it.lines.isNotEmpty() } -> OcrBatchStatus.PARTIAL
                else -> OcrBatchStatus.FAILED
            }
            return MessageObservation(
                native.id,
                if (allResolved && batch == OcrBatchStatus.COMPLETE) ObservationStatus.COMPLETE else ObservationStatus.PARTIAL,
                native.listBounds, frozen(completed), batch, native.atLatest
            )
        }
    }

    private fun failedBatch(
        native: MessageObservation,
        candidates: List<MessageRow>,
        reason: OcrFailure,
        batch: OcrBatchStatus
    ) = MessageObservation(
        native.id,
        ObservationStatus.PARTIAL,
        native.listBounds,
        frozen(native.rows.map { row -> if (row in candidates) update(row, ContentSeparation.failed(reason)) else row }),
        batch, native.atLatest
    )

    private fun update(
        row: MessageRow,
        p: Projection
    ): MessageRow {
        // A usable text projection or positively classified nontext content is
        // independent of whether every original graphic contributed to the body.
        if (p.evidence.executionFailure != null && p.raw == null && p.text == null) {
            return MessageRow(
                row.rowBounds, row.bubbleBounds, row.avatarBounds, row.direction,
                row.directionEvidence, row.kind, row.status, row.quality, row.rawText, row.tokens,
                row.textProjection, row.visualIdentity, row.contentRevision, row.ocrRegion,
                row.projectionStatus, p.evidence, row.structureConfirmed
            )
        }
        val resolved = p.text != null || p.quality == ContentQuality.NOT_TEXT
        return MessageRow(
            row.rowBounds, row.bubbleBounds, row.avatarBounds, row.direction,
            row.directionEvidence, p.kind, if (!resolved) RowStatus.UNRESOLVED else if (row.direction == MessageDirection.UNKNOWN) RowStatus.UNKNOWN_DIRECTION else RowStatus.CONFIRMED,
            if (p.raw == null && row.rawText != null) ContentQuality.AMBIGUOUS else p.quality,
            p.raw ?: row.rawText, frozen(if (p.raw == null) row.tokens else p.tokens), p.text, row.visualIdentity,
            p.raw?.let { digest(it) } ?: row.contentRevision, row.ocrRegion, p.status, p.evidence, row.structureConfirmed
        )
    }

    internal fun pixelRegion(
        frame: Rect,
        width: Int,
        height: Int,
        area: Rect
    ): Rect? {
        if (width <= 0 || height <= 0 || frame.isEmpty || area.isEmpty) return null
        val sx = width.toDouble() / (frame.right.toLong() - frame.left)
        val sy = height.toDouble() / (frame.bottom.toLong() - frame.top)
        return Rect(
            floor((area.left.toLong() - frame.left) * sx).toInt().coerceIn(0, width),
            floor((area.top.toLong() - frame.top) * sy).toInt().coerceIn(0, height),
            ceil((area.right.toLong() - frame.left) * sx).toInt().coerceIn(0, width),
            ceil((area.bottom.toLong() - frame.top) * sy).toInt().coerceIn(0, height)
        ).takeIf { !it.isEmpty }
    }


    /** Interpret the supplied actual image, without requesting another screenshot. */
    internal fun imageStatus(image: Bitmap, sourceBounds: Rect, region: Rect,
                             clickable: Boolean): MessageParser.ImageStatus {
        val unknown = MessageParser.ImageStatus.UNKNOWN
        if (region.width() > 160 || region.height() > 160 || !contains(sourceBounds, region)) return unknown
        val box = pixelRegion(sourceBounds, image.width, image.height, region) ?: return unknown
        val width = box.width()
        val height = box.height()
        if (width !in 8..160 || height !in 8..160) return unknown
        val pixels = IntArray(width * height)
        image.getPixels(pixels, 0, width, box.left, box.top, width, height)
        return classifyImageStatus(pixels, clickable)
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
