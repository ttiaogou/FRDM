package com.freedom.message.momo

import android.graphics.Bitmap
import android.os.SystemClock
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.message.api.*
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrLineResult
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.PublicRuntime
import com.freedom.runtime.api.OperationAuthorization
import java.security.MessageDigest
import java.util.Collections
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Stateless visual interpretation. All recognition uses the existing process OCR manager. */
internal object MessageVisualOcr {
    private const val MAX_PIXELS = 2_097_152
    private const val MAX_REGIONS = 128
    private const val MAX_TEXT = 4000
    private const val MAX_LINES = 64
    private const val MAX_TARGETS = 20
    private const val BATCH_MS = 60_000L
    private fun <T> frozen(list: List<T>): List<T> = Collections.unmodifiableList(ArrayList(list))

    internal class Pixels(val width: Int, val height: Int, val values: IntArray) {
        init { require(width >= 8 && height >= 8 && width.toLong() * height <= MAX_PIXELS &&
            values.size.toLong() == width.toLong() * height) }
        fun sub(box: ScreenBounds): Pixels {
            require(contains(ScreenBounds(0, 0, width, height), box))
            val w = box.right - box.left; val h = box.bottom - box.top
            val result = IntArray(w * h)
            for (y in 0 until h) values.copyInto(result, y * w, (y + box.top) * width + box.left,
                (y + box.top) * width + box.right)
            return Pixels(w, h, result)
        }
    }
    internal class Detected(val regions: List<ScreenBounds>, val ambiguous: Boolean)
    internal class Projection(val raw: String?, val tokens: List<MessageToken>, val text: String?,
                              val status: ProjectionStatus, val quality: ContentQuality,
                              val kind: MessageKind, val evidence: MessageOcrEvidence)

    fun complete(native: MessageObservation, page: PageSnapshot, runtime: PublicRuntime,
                 authorization: OperationAuthorization, ocr: OcrManager,
                 callerCurrent: () -> Boolean): MessageObservation {
        val candidates = native.rows.filter { it.status == RowStatus.OCR_REQUIRED && it.ocrRegion != null }
        val deadline = SystemClock.elapsedRealtime() + BATCH_MS
        fun current() = try { callerCurrent() && runtime.isPageCurrent(authorization, page) }
            catch (_: RuntimeException) { false }
        fun failedBatch(reason: OcrFailure, batch: OcrBatchStatus) =
            MessageObservation(native.id, native.chatCandidate,
                if (batch == OcrBatchStatus.STALE) ObservationStatus.STALE else ObservationStatus.PARTIAL,
                native.listBounds, if (batch == OcrBatchStatus.STALE) emptyList() else
                    frozen(native.rows.map { row -> if (row in candidates) update(row, failed(reason)) else row }), batch)
        if (!current()) return failedBatch(OcrFailure.STALE, OcrBatchStatus.STALE)
        if (candidates.isEmpty()) return native
        val list = native.listBounds ?: return failedBatch(OcrFailure.CAPTURE_UNAVAILABLE, OcrBatchStatus.FAILED)
        val frame = when (val captured = runtime.capturePage(authorization, page, list)) {
            is AccessibilityReadResult.Success -> captured.value
            else -> return if (current()) failedBatch(OcrFailure.CAPTURE_UNAVAILABLE, OcrBatchStatus.FAILED)
                else failedBatch(OcrFailure.STALE, OcrBatchStatus.STALE)
        }
        frame.use {
            val completed = ArrayList<MessageRow>()
            var usable = 0
            var attempted = 0
            for (row in native.rows) {
                val area = row.ocrRegion
                if (row !in candidates || area == null) { completed += row; continue }
                if (!current()) return failedBatch(OcrFailure.STALE, OcrBatchStatus.STALE)
                if (attempted++ >= MAX_TARGETS || SystemClock.elapsedRealtime() >= deadline) {
                    completed += update(row, failed(OcrFailure.BUDGET)); continue
                }
                val mapped = if (contains(frame.bounds, area))
                    pixelRegion(frame.sourceBounds, frame.sourceWidth, frame.sourceHeight, area) else null
                val box = mapped?.let {
                    ScreenBounds(it.left - frame.pixelLeft, it.top - frame.pixelTop,
                        it.right - frame.pixelLeft, it.bottom - frame.pixelTop)
                }?.takeIf { contains(ScreenBounds(0, 0, frame.bitmap.width, frame.bitmap.height), it) }
                if (box == null || (box.right.toLong() - box.left) * (box.bottom.toLong() - box.top) > MAX_PIXELS) {
                    completed += update(row, failed(OcrFailure.BUDGET)); continue
                }
                val crop = try { Bitmap.createBitmap(frame.bitmap, box.left, box.top, box.right - box.left, box.bottom - box.top) }
                    catch (_: RuntimeException) { completed += update(row, failed(OcrFailure.INVALID_RESULT)); continue }
                val projection = try {
                    fun recognize(rect: ScreenBounds): List<OcrLineResult> {
                        check(current() && SystemClock.elapsedRealtime() < deadline)
                        val image = Bitmap.createBitmap(crop, rect.left, rect.top, rect.right - rect.left, rect.bottom - rect.top)
                        try {
                            val correlation = listOf("message", native.id.generation, native.id.version, row.rowIndex).joinToString("-")
                            return ocr.recognize(image, correlationId = correlation,
                                requestDeadlineElapsedMs = deadline, isRequestCurrent = ::current)
                        } finally { if (image !== crop) image.recycle() }
                    }
                    val values = IntArray(crop.width * crop.height)
                    crop.getPixels(values, 0, crop.width, 0, 0, crop.width, crop.height)
                    val pixels = Pixels(crop.width, crop.height, values)
                    project(pixels, recognize(ScreenBounds(0, 0, crop.width, crop.height))) { rect ->
                        if (!current() || SystemClock.elapsedRealtime() >= deadline) null
                        else try { recognize(rect) } catch (_: Exception) { null }
                    }
                } catch (_: Exception) { failed(OcrFailure.RECOGNITION_FAILED) }
                finally { if (crop !== frame.bitmap) crop.recycle() }
                if (!current()) return failedBatch(OcrFailure.STALE, OcrBatchStatus.STALE)
                if (projection.text != null || projection.quality == ContentQuality.VERIFIED) usable++
                completed += update(row, projection)
            }
            if (!current()) return failedBatch(OcrFailure.STALE, OcrBatchStatus.STALE)
            val allResolved = completed.none { it.status in setOf(RowStatus.OCR_REQUIRED, RowStatus.UNRESOLVED, RowStatus.UNKNOWN_DIRECTION) }
            val batch = when {
                completed.filter { it.ocrEvidence != null }.all { it.ocrEvidence?.failure == null } -> OcrBatchStatus.COMPLETE
                usable > 0 -> OcrBatchStatus.PARTIAL
                else -> OcrBatchStatus.FAILED
            }
            return MessageObservation(native.id, native.chatCandidate,
                if (allResolved && batch == OcrBatchStatus.COMPLETE) ObservationStatus.COMPLETE else ObservationStatus.PARTIAL,
                native.listBounds, frozen(completed), batch)
        }
    }

    private fun update(row: MessageRow, p: Projection): MessageRow {
        val resolved = p.quality == ContentQuality.VERIFIED && p.status == ProjectionStatus.COMPLETE
        return MessageRow(row.rowIndex, row.rowBounds, row.bubbleBounds, row.avatarBounds, row.direction,
            row.directionEvidence, p.kind, if (resolved) RowStatus.CONFIRMED else RowStatus.UNRESOLVED,
            if (p.raw == null && row.rawText != null) ContentQuality.AMBIGUOUS else p.quality,
            p.raw ?: row.rawText, frozen(if (p.raw == null) row.tokens else p.tokens), p.text, row.timeLabel, row.visualIdentity,
            p.raw?.let { digest(it) } ?: row.contentRevision, row.ocrRegion, p.status, p.evidence)
    }

    private fun failed(reason: OcrFailure) =
        Projection(null, emptyList(), null, ProjectionStatus.NONE, ContentQuality.UNEXPOSED,
            MessageKind.UNKNOWN, MessageOcrEvidence(emptyList(), emptyList(), reason))

    internal fun pixelRegion(frame: ScreenBounds, width: Int, height: Int, area: ScreenBounds): ScreenBounds? {
        if (width <= 0 || height <= 0 || !contains(frame, area)) return null
        val sx = width.toDouble() / (frame.right.toLong() - frame.left)
        val sy = height.toDouble() / (frame.bottom.toLong() - frame.top)
        return ScreenBounds(floor((area.left.toLong() - frame.left) * sx).toInt().coerceIn(0, width),
            floor((area.top.toLong() - frame.top) * sy).toInt().coerceIn(0, height),
            ceil((area.right.toLong() - frame.left) * sx).toInt().coerceIn(0, width),
            ceil((area.bottom.toLong() - frame.top) * sy).toInt().coerceIn(0, height))
            .takeIf { it.right - it.left >= 8 && it.bottom - it.top >= 8 }
    }
    private fun contains(outer: ScreenBounds, inner: ScreenBounds) = inner.left < inner.right &&
        inner.top < inner.bottom && inner.left >= outer.left && inner.top >= outer.top &&
        inner.right <= outer.right && inner.bottom <= outer.bottom
    private fun area(b: ScreenBounds): Long = (b.right - b.left).toLong() * (b.bottom - b.top)
    private fun overlap(a: ScreenBounds, b: ScreenBounds): Long =
        maxOf(0, minOf(a.right, b.right) - maxOf(a.left, b.left)).toLong() *
            maxOf(0, minOf(a.bottom, b.bottom) - maxOf(a.top, b.top))
    private fun channel(pixel: Int, shift: Int) = (pixel ushr shift) and 255
    private fun saturated(pixel: Int): Boolean {
        if (pixel ushr 24 < 160) return false
        val r = channel(pixel, 16); val g = channel(pixel, 8); val b = channel(pixel, 0)
        val hi = maxOf(r, g, b)
        return hi >= 125 && hi - minOf(r, g, b) >= 65
    }
    private class Surface(val color: Int, val ink: Int?) {
        private val shifts = intArrayOf(16, 8, 0)
        private val major = shifts.maxByOrNull { channel(color, it) }!!
        fun explains(pixel: Int): Boolean {
            if (pixel == color) return true
            val dark = ink ?: return false
            if (pixel ushr 24 != 255) return false
            val span = channel(color, major) - dark
            val amount = channel(pixel, major) - dark
            if (span <= 0 || amount !in 0..span) return false
            return shifts.all { abs((channel(pixel, it) - dark) * span - amount * (channel(color, it) - dark)) <= span }
        }
    }

    private fun surface(p: Pixels): Surface? {
        val w = p.width; val h = p.height; val v = p.values; val base = v[0]
        if (base ushr 24 != 255 || !saturated(base) || v[w - 1] != base ||
            v[(h - 1) * w] != base || v.last() != base) return null
        fun edge(length: Int, at: (Int) -> Int) = (0 until length).count { at(it) == base } * 100L >= length * 95L
        if (!edge(w) { v[it] } || !edge(w) { v[(h - 1) * w + it] } ||
            !edge(h) { v[it * w] } || !edge(h) { v[it * w + w - 1] }) return null
        val hist = IntArray(256); val minimum = minOf(channel(base, 16), channel(base, 8), channel(base, 0))
        var count = 0; var neutral = 0
        for (pixel in v) {
            if (pixel == base) count++ else if (pixel ushr 24 == 255) {
                val r = channel(pixel, 16); val g = channel(pixel, 8); val b = channel(pixel, 0)
                if (r == g && g == b && r < minimum) { hist[r]++; neutral++ }
            }
        }
        if (count * 2L <= v.size) return null
        val ink = hist.indices.maxByOrNull { hist[it] }?.takeIf { hist[it] >= 18 && hist[it] * 10L >= neutral * 9L }
        return Surface(base, ink)
    }

    /** Measured background/ink exclusion followed by bounded eight-connected components. */
    internal fun detect(p: Pixels): Detected {
        val background = surface(p)
        val w = p.width; val h = p.height; val v = p.values
        val marked = BooleanArray(v.size) { saturated(v[it]) && background?.explains(v[it]) != true }
        val queue = IntArray(v.size)
        val regions = ArrayList<ScreenBounds>()
        var ambiguous = false
        for (i in v.indices) {
            if (!marked[i]) continue
            var head = 0; var tail = 1
            queue[0] = i; marked[i] = false
            var left = i % w; var right = left; var top = i / w; var bottom = top
            while (head < tail) {
                val value = queue[head++]; val x = value % w; val y = value / w
                left = minOf(left, x); right = maxOf(right, x)
                top = minOf(top, y); bottom = maxOf(bottom, y)
                for (ny in maxOf(0, y - 1)..minOf(h - 1, y + 1))
                    for (nx in maxOf(0, x - 1)..minOf(w - 1, x + 1)) {
                        val n = ny * w + nx
                        if (marked[n]) { marked[n] = false; queue[tail++] = n }
                    }
            }
            val bw = right - left + 1; val bh = bottom - top + 1
            if (tail >= 18 && bw >= 6 && bh >= 6) {
                if (bw > 128 || bh > 128 || bw.toDouble() / bh !in 0.45..2.2 ||
                    tail.toDouble() / (bw * bh) < 0.04) {
                    ambiguous = true; continue
                }
                if (regions.size >= MAX_REGIONS) return Detected(emptyList(), true)
                regions += ScreenBounds(left, top, right + 1, bottom + 1)
            }
        }
        val merged = ArrayList<ScreenBounds>()
        for (candidate in regions) {
            var box = candidate
            var i = 0
            while (i < merged.size) {
                val other = merged[i]
                val dx = maxOf(0, maxOf(box.left - other.right, other.left - box.right))
                val dy = maxOf(0, maxOf(box.top - other.bottom, other.top - box.bottom))
                if (dx <= 3 && dy <= 3) {
                    box = ScreenBounds(minOf(box.left, other.left), minOf(box.top, other.top),
                        maxOf(box.right, other.right), maxOf(box.bottom, other.bottom))
                    merged.removeAt(i); i = 0
                } else i++
            }
            merged += box
        }
        return Detected(frozen(merged), ambiguous)
    }

    private class Line(val text: String, val box: ScreenBounds, val confidence: Float)
    private fun lines(input: List<OcrLineResult>, w: Int, h: Int): List<Line>? {
        if (input.size > MAX_LINES || input.sumOf { it.text.length.toLong() } + maxOf(0, input.size - 1) > MAX_TEXT) return null
        val output = ArrayList<Line>()
        for (line in input) {
            if (line.text.isBlank() || line.text.any { it == '\n' || it == '\r' || Character.isISOControl(it) && it != '\t' } ||
                !line.confidence.isFinite() || line.confidence !in 0f..1f ||
                line.points.size != 4 || line.points.any { (x, y) -> !x.isFinite() || !y.isFinite() || x !in 0f..w.toFloat() || y !in 0f..h.toFloat() }) return null
            val b = ScreenBounds(floor(line.points.minOf { it.first.toDouble() }).toInt(),
                floor(line.points.minOf { it.second.toDouble() }).toInt(),
                ceil(line.points.maxOf { it.first.toDouble() }).toInt(),
                ceil(line.points.maxOf { it.second.toDouble() }).toInt())
            if (!contains(ScreenBounds(0, 0, w, h), b)) return null
            output += Line(line.text, b, line.confidence)
        }
        val sorted = output.sortedWith(compareBy<Line> { it.box.top }.thenBy { it.box.left })
        if (sorted.indices.any { i -> sorted.drop(i + 1).any { overlap(sorted[i].box, it.box) > 0 } }) return null
        return sorted
    }
    private fun belongs(region: ScreenBounds, line: ScreenBounds): Boolean {
        val x = (region.left + region.right) / 2.0; val y = (region.top + region.bottom) / 2.0
        return (x >= line.left - 4 && x <= line.right + 4 && y >= line.top - 6 && y <= line.bottom + 6) ||
            overlap(region, line).toDouble() / minOf(area(region), area(line)) >= 0.18
    }

    /** The only extra reads are at most two disjoint regions of the same immutable crop. */
    internal fun project(pixels: Pixels, recognized: List<OcrLineResult>,
                         read: (ScreenBounds) -> List<OcrLineResult>? = { null }): Projection {
        val observed = lines(recognized, pixels.width, pixels.height) ?: return failed(OcrFailure.INVALID_RESULT)
        val detected = detect(pixels)
        if (observed.isEmpty()) return Projection("", if (detected.regions.isEmpty()) emptyList() else
            listOf(MessageToken(TokenKind.PLACEHOLDER, "", source = TokenSource.OCR_LINE,
                verified = false, visualRegions = detected.regions)), null, ProjectionStatus.NONE,
            ContentQuality.UNEXPOSED, MessageKind.UNKNOWN,
            MessageOcrEvidence(emptyList(), detected.regions, OcrFailure.NO_TEXT))
        val raw = observed.joinToString("\n") { it.text }
        val tokens = ArrayList<MessageToken>(); val evidence = ArrayList<OcrLineEvidence>()
        val projected = ArrayList<String>()
        var complete = !detected.ambiguous && detected.regions.all { r -> observed.count { belongs(r, it.box) } == 1 }
        for ((index, line) in observed.withIndex()) {
            val regions = detected.regions.filter { belongs(it, line.box) }
            val original = MomoMessages.tokenize(line.text)
            val clean = !detected.ambiguous && regions.isEmpty() && original.isNotEmpty() &&
                original.none { it.kind == TokenKind.PLACEHOLDER } && line.confidence >= 0.42f
            val allText = clean && original.all { it.kind == TokenKind.TEXT }
            var independent: List<OcrRegionRead> = emptyList()
            var projection: String? = null
            var status = ProjectionStatus.NONE
            val lineTokens = ArrayList<MessageToken>()
            if (clean) {
                for (token in original) lineTokens += MessageToken(token.kind, token.value, index, line.box,
                    TokenSource.OCR_LINE, token.kind == TokenKind.TEXT)
                projection = original.filter { it.kind == TokenKind.TEXT }.joinToString("") { it.value }.takeIf { it.isNotBlank() }
                if (projection != null) status = if (allText) ProjectionStatus.COMPLETE else ProjectionStatus.PARTIAL
            } else {
                if (observed.size == 1 && !detected.ambiguous && regions.isNotEmpty() &&
                    regions.size == detected.regions.size && line.confidence >= 0.42f) {
                    independent = isolate(pixels, line, regions, read)
                    if (independent.isNotEmpty()) {
                        val plain = independent.first()
                        val visual = independent.getOrNull(1)
                        val combined = visual?.let { if (it.area.left < plain.area.left) it.text + plain.text else plain.text + it.text }
                        if (combined == line.text && visual != null) {
                            independent.sortedBy { it.area.left }.forEach { r ->
                                lineTokens += MessageToken(TokenKind.TEXT, r.text, index, line.box,
                                    TokenSource.OCR_REGION, true, regions)
                            }
                            projection = combined
                        } else if (plain.text == line.text) {
                            lineTokens += MessageToken(TokenKind.TEXT, line.text, index, line.box, TokenSource.OCR_REGION, true)
                            lineTokens += MessageToken(TokenKind.PLACEHOLDER, "", index, line.box, TokenSource.OCR_LINE, false, regions)
                            projection = plain.text
                        }
                        if (projection != null) status = ProjectionStatus.PARTIAL
                    }
                }
                if (lineTokens.isEmpty()) lineTokens += MessageToken(TokenKind.PLACEHOLDER, line.text, index,
                    line.box, TokenSource.OCR_LINE, false, regions)
            }
            if (index > 0) tokens += MessageToken(TokenKind.TEXT, "\n", index, line.box, TokenSource.OCR_LINE, allText)
            tokens += lineTokens
            if (projection != null) projected += projection
            if (status != ProjectionStatus.COMPLETE) complete = false
            evidence += OcrLineEvidence(index, line.box, line.confidence, frozen(regions), status, frozen(independent))
        }
        if (tokens.joinToString("") { it.value } != raw) return failed(OcrFailure.INVALID_RESULT)
        val text = projected.joinToString("\n").takeIf { it.isNotBlank() }
        val status = when { text == null -> ProjectionStatus.NONE; complete -> ProjectionStatus.COMPLETE; else -> ProjectionStatus.PARTIAL }
        val emojiOnly = tokens.any { it.kind == TokenKind.EMOJI } &&
            tokens.filter { it.value.isNotBlank() }.all { it.kind == TokenKind.EMOJI }
        return Projection(raw, frozen(tokens), text, status,
            if (complete && text != null) ContentQuality.VERIFIED else ContentQuality.AMBIGUOUS,
            if (text != null) MessageKind.TEXT else if (emojiOnly) MessageKind.EMOJI else MessageKind.UNKNOWN,
            MessageOcrEvidence(frozen(evidence), detected.regions, if (complete && text != null) null else OcrFailure.AMBIGUOUS))
    }

    private fun isolate(p: Pixels, line: Line, regions: List<ScreenBounds>,
                        read: (ScreenBounds) -> List<OcrLineResult>?): List<OcrRegionRead> {
        val left = regions.minOf { it.left }; val right = regions.maxOf { it.right }
        val onLeft = left <= line.box.left + 4 && right < line.box.right
        val onRight = right >= line.box.right - 4 && left > line.box.left
        if (onLeft == onRight) return emptyList()
        val cut = if (onLeft) right else left
        val plain = if (onLeft) ScreenBounds(cut, 0, p.width, p.height) else ScreenBounds(0, 0, cut, p.height)
        val visual = if (onLeft) ScreenBounds(0, 0, cut, p.height) else ScreenBounds(cut, 0, p.width, p.height)
        if (plain.right - plain.left < 8 || visual.right - visual.left < 8 || overlap(plain, visual) != 0L ||
            regions.any { !contains(visual, it) }) return emptyList()
        val residue = detect(p.sub(plain))
        if (residue.ambiguous || residue.regions.isNotEmpty()) return emptyList()
        fun verified(box: ScreenBounds): OcrRegionRead? {
            val found = read(box) ?: return null
            val recognized = lines(found, box.right - box.left, box.bottom - box.top)?.singleOrNull() ?: return null
            val tokens = MomoMessages.tokenize(recognized.text)
            if (recognized.confidence < 0.80f || tokens.isEmpty() || tokens.any { it.kind != TokenKind.TEXT }) return null
            val b = recognized.box
            val observed = ScreenBounds(b.left + box.left, b.top + box.top, b.right + box.left, b.bottom + box.top)
            if (!contains(box, observed) || overlap(observed, line.box) == 0L) return null
            return OcrRegionRead(box, observed, recognized.confidence, recognized.text)
        }
        val plainRead = verified(plain) ?: return emptyList()
        val visualRead = if (line.confidence >= 0.80f) verified(visual) else null
        return listOfNotNull(plainRead, visualRead)
    }
    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
