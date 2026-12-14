package com.freedom.message.momo

import android.graphics.Bitmap
import android.os.SystemClock
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.message.api.*
import com.freedom.message.separation.ContentSeparation
import com.freedom.message.separation.ContentSeparation.Projection
import com.freedom.message.momo.MomoMessages.contains
import com.freedom.message.momo.MomoMessages.digest
import com.freedom.ocr.OcrRecognition
import com.freedom.ocr.OcrLineResult
import com.freedom.accessibility.api.PageSnapshot
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Collections
import kotlin.math.ceil
import kotlin.math.floor

/** Current platform crop and recognition adapter; interpretation belongs to ContentSeparation. */
internal object MessageVisualOcr {
    private const val MAX_TARGETS = 20
    private const val BATCH_MS = 60_000L

    private fun <T> frozen(list: List<T>): List<T> = Collections.unmodifiableList(ArrayList(list))

    /** Do not recognize rows outside the same contiguous evidence range the
     * transaction can bind. An uncertain body alone does not cut that range. */
    internal fun recognitionCandidates(native: MessageObservation): List<MessageRow> =
        native.structurallyProvenSuffix.filter { it.status == RowStatus.OCR_REQUIRED && it.ocrRegion != null }

    fun complete(
        native: MessageObservation,
        page: PageSnapshot,
        accessibility: AccessibilityClient,
        ocr: OcrRecognition,
        diagnosticScope: () -> String,
        previous: MessageObservation?,
        callerCurrent: () -> Boolean,
        onRecognition: ((Int, String) -> Unit)?,
        reuseIncomingOnly: Boolean = false,
        receiptBoundary: MessageObservation? = null
    ): MessageObservation {
        fun fact(row: Int, reason: String) {
            onRecognition?.let { sink -> runCatching { sink(row, reason) } }
        }
        val candidates = recognitionCandidates(native)
        val oldPrefix = if (reuseIncomingOnly) oldReceiptPrefix(native, receiptBoundary) else emptySet()
        fun current() =
            try {
                callerCurrent() && page.isCurrent(accessibility.status())
            } catch (_: RuntimeException) {
                false
            }

        if (!current()) return failedBatch(native, candidates, OcrFailure.STALE, OcrBatchStatus.STALE)
        if (candidates.isEmpty()) return native
        val deadline = SystemClock.elapsedRealtime() + BATCH_MS
        val list = native.listBounds ?: return failedBatch(native, candidates, OcrFailure.CAPTURE_UNAVAILABLE, OcrBatchStatus.FAILED)
        val frame = when (val captured = accessibility.captureWindow(page.window, page.finishedStatus, list,
            isCurrent = ::current)) {
            is AccessibilityReadResult.Success -> captured.value
            is AccessibilityReadResult.Rejected -> return captureFailed(native, candidates, captured, current())
            is AccessibilityReadResult.Partial -> {
                captured.value.close()
                return captureFailed(native, candidates, AccessibilityReadResult.Rejected(captured.reason), current())
            }
        }
        frame.use {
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
                if (!current()) return failedBatch(native, candidates, OcrFailure.STALE, OcrBatchStatus.STALE)
                if (attempted++ >= MAX_TARGETS || SystemClock.elapsedRealtime() >= deadline) {
                    completed += update(row, ContentSeparation.failed(OcrFailure.BUDGET));
                    continue
                }
                val mapped = if (contains(frame.bounds, area))
                    pixelRegion(frame.sourceBounds, frame.sourceWidth, frame.sourceHeight, area) else null
                val box = mapped
                    ?.let {
                        ScreenBounds(
                            it.left - frame.pixelLeft, it.top - frame.pixelTop,
                            it.right - frame.pixelLeft, it.bottom - frame.pixelTop
                        )
                    }?.takeIf { contains(ScreenBounds(0, 0, frame.bitmap.width, frame.bitmap.height), it) }
                if (box == null || (box.right.toLong() - box.left) * (box.bottom.toLong() - box.top) > ContentSeparation.MAX_PIXELS) {
                    completed += update(row, ContentSeparation.failed(OcrFailure.BUDGET));
                    continue
                }
                val crop = try {
                    Bitmap.createBitmap(frame.bitmap, box.left, box.top, box.right - box.left, box.bottom - box.top)
                } catch (
                    _: RuntimeException
                ) {
                    completed += update(row, ContentSeparation.failed(OcrFailure.INVALID_RESULT));
                    continue
                }
                var fingerprint: String? = null
                var recognitionReused = false
                val projection = try {
                    val full = ScreenBounds(0, 0, crop.width, crop.height)
                    fun recognize(rect: ScreenBounds): List<OcrLineResult> {
                        check(current() && SystemClock.elapsedRealtime() < deadline)
                        val image = if (rect == full) crop else
                            Bitmap.createBitmap(crop, rect.left, rect.top, rect.right - rect.left, rect.bottom - rect.top)
                        try {
                            val correlation = listOf("message", native.id.connection, native.id.configuration,
                                native.id.version, row.rowIndex).joinToString("-")
                            fact(row.rowIndex, if (rect == full) "OCR_REQUEST_FULL" else "OCR_REQUEST_REGION")
                            return ocr.recognize(
                                image, correlationId = correlation,
                                requestDeadlineElapsedMs = deadline, diagnosticScope = diagnosticScope
                            )
                        } finally {
                            if (image !== crop) image.recycle()
                        }
                    }
                    val values = IntArray(crop.width * crop.height)
                    crop.getPixels(values, 0, crop.width, 0, 0, crop.width, crop.height)
                    val pixels = ContentSeparation.Pixels(crop.width, crop.height, values)
                    val digest = cropDigest(pixels, frame.windowIsolated)
                    fingerprint = digest
                    projectCurrent(native, row, previous, digest,
                        onFact = onRecognition?.let { { reason: String -> fact(row.rowIndex, reason) } },
                        reuseIncomingOnly = reuseIncomingOnly && row.rowIndex !in oldPrefix,
                        onReuse = { recognitionReused = true }) {
                        ContentSeparation.project(pixels, recognize(full), ::recognize)
                    }
                } catch (
                    _: Exception
                ) {
                    ContentSeparation.failed(OcrFailure.RECOGNITION_FAILED)
                } finally {
                    if (crop !== frame.bitmap) crop.recycle()
                }
                if (!current()) return failedBatch(native, candidates, OcrFailure.STALE, OcrBatchStatus.STALE)
                completed += update(row, projection, fingerprint, recognitionReused)
            }
            if (!current()) return failedBatch(native, candidates, OcrFailure.STALE, OcrBatchStatus.STALE)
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
                native.listBounds, frozen(completed), batch, native = native
            )
        }
    }

    /** A capture failure is batch-wide; preserve its original platform facts without inventing OCR results. */
    internal fun captureFailed(
        native: MessageObservation,
        candidates: List<MessageRow>,
        rejection: AccessibilityReadResult.Rejected,
        current: Boolean
    ): MessageObservation = failedBatch(
        native, candidates,
        if (current) OcrFailure.CAPTURE_UNAVAILABLE else OcrFailure.STALE,
        if (current) OcrBatchStatus.FAILED else OcrBatchStatus.STALE,
        rejection
    )

    private fun failedBatch(
        native: MessageObservation,
        candidates: List<MessageRow>,
        reason: OcrFailure,
        batch: OcrBatchStatus,
        captureFailure: AccessibilityReadResult.Rejected? = null
    ) = MessageObservation(
        native.id, native.chatCandidate,
        if (batch == OcrBatchStatus.STALE) ObservationStatus.STALE else ObservationStatus.PARTIAL,
        native.listBounds,
        if (batch == OcrBatchStatus.STALE) emptyList() else
            frozen(native.rows.map { row -> if (row in candidates) update(row, ContentSeparation.failed(reason)) else row }),
        batch, captureFailure, native
    )

    /** Exact current pixels, not unchanged resource IDs or a provisional visual identity alone. */
    internal fun cropDigest(pixels: ContentSeparation.Pixels, windowIsolated: Boolean): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteBuffer.allocate(4096)
        buffer.putInt(pixels.width).putInt(pixels.height).putInt(if (windowIsolated) 1 else 0)
        for (value in pixels.values) {
            if (!buffer.hasRemaining()) {
                hash.update(buffer.array(), 0, buffer.position())
                buffer.clear()
            }
            buffer.putInt(value)
        }
        hash.update(buffer.array(), 0, buffer.position())
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    /** A uniquely matched native text anchor from the pre-dispatch sample
     * delimits the prefix eligible for recognition reuse. Pixel reuse alone is
     * not occurrence proof: the actual new receipt must independently resolve.
     * No anchor or a changed scope preserves the original outgoing recognition. */
    internal fun oldReceiptPrefix(current: MessageObservation, boundary: MessageObservation?): Set<Int> {
        val old = boundary?.nativeObservation ?: return emptySet()
        if (current.recognitionScope == null || old.recognitionScope !== current.recognitionScope ||
            old.id.connection != current.id.connection ||
            old.id.configuration != current.id.configuration || old.id.windowId != current.id.windowId ||
            old.id.version >= current.id.version || !old.structureComplete && old.structurallyProvenSuffix.isEmpty())
            return emptySet()
        val prior = old.structurallyProvenSuffix
        val rows = current.structurallyProvenSuffix
        fun key(row: MessageRow): List<Any?> = listOf(row.direction, row.directionEvidence, row.kind,
            row.contentRevision, row.rawText)
        val priorKeys = prior.groupingBy(::key).eachCount()
        val currentKeys = rows.groupingBy(::key).eachCount()
        val nativeRows = rows.withIndex().filter { (_, row) ->
            row.kind == MessageKind.TEXT && row.quality == ContentQuality.VERIFIED &&
                row.ocrRegion == null && !row.rawText.isNullOrBlank()
        }.groupBy { key(it.value) }
        val index = prior.asReversed().firstNotNullOfOrNull { anchor ->
            if (anchor.kind != MessageKind.TEXT || anchor.quality != ContentQuality.VERIFIED ||
                anchor.ocrRegion != null || anchor.rawText.isNullOrBlank()) null
            else key(anchor).let { signature ->
                if (priorKeys[signature] != 1 || currentKeys[signature] != 1) null
                else nativeRows[signature]?.singleOrNull()?.index
            }
        } ?: return emptySet()
        // A current prefix before this anchor may be narrower than the old
        // viewport. Reuse still independently requires exact current pixels.
        return rows.take(index).filter { it.direction == MessageDirection.OUTGOING }
            .mapTo(HashSet()) { it.rowIndex }
    }

    /** The existing crop path decides whether to invoke recognition at all.
     * The recognition lambda is evaluated only when the current crop cannot reuse prior evidence. */
    internal fun projectCurrent(
        native: MessageObservation,
        row: MessageRow,
        previous: MessageObservation?,
        digest: String,
        onFact: ((String) -> Unit)?,
        reuseIncomingOnly: Boolean = false,
        onReuse: (() -> Unit)? = null,
        recognize: () -> Projection
    ): Projection {
        val source = previous.takeUnless { reuseIncomingOnly && row.direction != MessageDirection.INCOMING }
        val reused = reusableProjection(native, row, source, digest, onFact)
        if (reused == null) return recognize()
        onReuse?.invoke()
        onFact?.invoke(if (reused.status == ProjectionStatus.PARTIAL) "OCR_REUSED_PARTIAL" else "OCR_REUSED")
        return reused
    }

    /** Only the preceding observation of this transaction may supply OCR evidence.
     * A valid PARTIAL retains its original coverage and evidence; history admission is independent.
     * New snapshot/geometry/pixels are still verified by the caller and capture path.
     * A unique locally proven matching crop may move or change its observation slot. */
    internal fun reusableProjection(
        native: MessageObservation,
        row: MessageRow,
        previous: MessageObservation?,
        digest: String,
        onRejection: ((String) -> Unit)? = null
    ): Projection? {
        fun rejected(reason: String): Projection? {
            onRejection?.invoke(reason)
            return null
        }
        if (previous == null) return rejected("OCR_REUSE_NO_PREVIOUS")
        if (previous.ocrStatus == OcrBatchStatus.STALE) return rejected("OCR_REUSE_PREVIOUS_STALE")
        if (native.recognitionScope == null || previous.recognitionScope !== native.recognitionScope ||
            previous.id.connection != native.id.connection ||
            previous.id.configuration != native.id.configuration ||
            previous.id.windowId != native.id.windowId
        ) return rejected("OCR_REUSE_SCOPE_CHANGED")
        if (previous.id.version >= native.id.version) return rejected("OCR_REUSE_NOT_NEWER")
        if (!row.structureConfirmed || row.ocrRegion == null)
            return rejected("OCR_REUSE_STRUCTURE_UNPROVEN")
        // Exact crop pixels (including dimensions and source) identify recognition
        // evidence, not a message occurrence. The current row owns its geometry.
        val samePixels = previous.rows.filter { it.cropDigest == digest }
        if (samePixels.isEmpty()) return rejected(
            if (previous.rows.any { it.cropDigest != null }) "OCR_REUSE_PIXELS_CHANGED"
            else "OCR_REUSE_PREVIOUS_PIXELS_UNAVAILABLE"
        )
        val candidates = samePixels.filter {
            it.structureConfirmed && it.ocrRegion != null &&
                it.direction == row.direction && it.directionEvidence == row.directionEvidence
        }
        val prior = candidates.singleOrNull() ?: return rejected(
            if (candidates.isEmpty()) "OCR_REUSE_LOCAL_EVIDENCE_UNPROVEN" else "OCR_REUSE_AMBIGUOUS_ROW"
        )
        if (!(prior.quality == ContentQuality.VERIFIED && prior.projectionStatus == ProjectionStatus.COMPLETE ||
                prior.projectionStatus == ProjectionStatus.PARTIAL &&
                prior.kind == MessageKind.TEXT && !prior.textProjection.isNullOrBlank()))
            return rejected("OCR_REUSE_PROJECTION_INCOMPLETE")
        val evidence = prior.ocrEvidence?.takeIf {
            it.executionFailure == null &&
                (prior.projectionStatus == ProjectionStatus.PARTIAL || it.failure == null)
        } ?: return rejected("OCR_REUSE_EVIDENCE_UNAVAILABLE")
        return Projection(prior.rawText, prior.tokens, prior.textProjection, prior.projectionStatus,
            prior.quality, prior.kind, evidence)
    }

    internal fun update(
        row: MessageRow,
        p: Projection,
        cropDigest: String? = null,
        recognitionReused: Boolean = false
    ): MessageRow {
        // A usable text projection or positively classified nontext content is
        // independent of whether every original graphic contributed to the body.
        val resolved = row.structureConfirmed &&
            (p.text != null || p.quality == ContentQuality.NOT_TEXT)
        // Retain the existing transient pixel digest also for a successfully obtained
        // partial projection. Reuse still requires fresh matching pixels and original evidence.
        val reusable = p.evidence.executionFailure == null &&
            (p.quality == ContentQuality.VERIFIED && p.status == ProjectionStatus.COMPLETE &&
                p.evidence.failure == null ||
                p.status == ProjectionStatus.PARTIAL && p.kind == MessageKind.TEXT && !p.text.isNullOrBlank())
        return MessageRow(
            row.rowIndex, row.rowBounds, row.bubbleBounds, row.avatarBounds, row.direction,
            row.directionEvidence, p.kind, if (resolved) RowStatus.CONFIRMED else RowStatus.UNRESOLVED,
            if (p.raw == null && row.rawText != null) ContentQuality.AMBIGUOUS else p.quality,
            p.raw ?: row.rawText, frozen(if (p.raw == null) row.tokens else p.tokens), p.text, row.timeLabel, row.visualIdentity,
            p.raw?.let { digest(it) } ?: row.contentRevision, row.ocrRegion, p.status, p.evidence, row.structureConfirmed,
            cropDigest.takeIf { resolved && reusable }, recognitionReused
        )
    }

    internal fun pixelRegion(
        frame: ScreenBounds,
        width: Int,
        height: Int,
        area: ScreenBounds
    ): ScreenBounds? {
        if (width <= 0 || height <= 0 || !contains(frame, area)) return null
        val sx = width.toDouble() / (frame.right.toLong() - frame.left)
        val sy = height.toDouble() / (frame.bottom.toLong() - frame.top)
        return ScreenBounds(
            floor((area.left.toLong() - frame.left) * sx).toInt().coerceIn(0, width),
            floor((area.top.toLong() - frame.top) * sy).toInt().coerceIn(0, height),
            ceil((area.right.toLong() - frame.left) * sx).toInt().coerceIn(0, width),
            ceil((area.bottom.toLong() - frame.top) * sy).toInt().coerceIn(0, height)
        ).takeIf { it.right - it.left >= 8 && it.bottom - it.top >= 8 }
    }


    /** A bounded local status crop; no OCR request or separate capture owner. */
    internal fun imageStatus(page: PageSnapshot, accessibility: AccessibilityClient,
                             region: ScreenBounds, clickable: Boolean, callerCurrent: () -> Boolean): MessageParser.ImageStatus {
        val unknown = MessageParser.ImageStatus.UNKNOWN
        fun current() = callerCurrent() && page.isCurrent(accessibility.status())
        if (!current()) return unknown
        if (!contains(page.window.bounds, region) || region.right - region.left > 160 ||
            region.bottom - region.top > 160) return unknown
        val frame = when (val result = accessibility.captureWindow(page.window, page.finishedStatus, region,
            isCurrent = ::current)) {
            is AccessibilityReadResult.Success -> result.value
            is AccessibilityReadResult.Partial -> { result.value.close(); return unknown }
            is AccessibilityReadResult.Rejected -> return unknown
        }
        frame.use {
            if (!contains(frame.bounds, region) || !current()) return unknown
            val mapped = pixelRegion(frame.sourceBounds, frame.sourceWidth, frame.sourceHeight, region) ?: return unknown
            val box = ScreenBounds(mapped.left - frame.pixelLeft, mapped.top - frame.pixelTop,
                mapped.right - frame.pixelLeft, mapped.bottom - frame.pixelTop)
            if (!contains(ScreenBounds(0, 0, frame.bitmap.width, frame.bitmap.height), box)) return unknown
            val width = box.right - box.left
            val height = box.bottom - box.top
            if (width > 160 || height > 160) return unknown
            val pixels = IntArray(width * height)
            frame.bitmap.getPixels(pixels, 0, width, box.left, box.top, width, height)
            return if (current()) classifyImageStatus(pixels, clickable) else unknown
        }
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
