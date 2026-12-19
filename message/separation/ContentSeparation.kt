package com.freedom.message.separation

import android.graphics.Rect
import com.freedom.message.api.*
import com.freedom.ocr.OcrLineResult
import com.freedom.ocr.ContentSemantics
import java.util.Collections
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Detached graph and text separation; no screenshot, OCR service, page or task ownership. */
internal object ContentSeparation {
    const val MAX_PIXELS = 2_097_152
    private const val MAX_REGIONS = 128
    private const val ISOLATION_GAP = 2

    private fun <T> frozen(list: List<T>): List<T> = Collections.unmodifiableList(ArrayList(list))

    internal class Pixels(
        val width: Int,
        val height: Int,
        val values: IntArray
    ) {
        init {
            require(
                width > 0 &&
                    height > 0 &&
                    width.toLong() * height <= MAX_PIXELS &&
                    values.size.toLong() == width.toLong() * height
            )
        }

        fun sub(box: Rect): Pixels {
            require(contains(Rect(0, 0, width, height), box))
            val w = box.right - box.left;
            val h = box.bottom - box.top
            val result = IntArray(w * h)
            for (y in 0 until h) values.copyInto(
                result, y * w, (y + box.top) * width + box.left,
                (y + box.top) * width + box.right
            )
            return Pixels(w, h, result)
        }
    }

    internal class Detected(
        val regions: List<Rect>,
        val ambiguous: Boolean
    )

    internal class Projection(
        val raw: String?,
        val tokens: List<MessageToken>,
        val text: String?,
        val status: ProjectionStatus,
        val quality: ContentQuality,
        val kind: MessageKind,
        val evidence: MessageOcrEvidence
    )

    internal fun textOf(tokens: List<MessageToken>): String =
        tokens.asSequence().filter { it.kind == TokenKind.TEXT }
            .joinToString("") { ContentSemantics.textLabel(it.value) ?: it.value.replace("\uFE0E", "") }

    internal fun tokenize(value: String): List<MessageToken> =
        ContentSemantics.split(value).map { token ->
            val kind = when (token.kind) {
                ContentSemantics.Kind.TEXT, ContentSemantics.Kind.TEXT_LABEL -> TokenKind.TEXT
                ContentSemantics.Kind.EMOJI -> TokenKind.EMOJI
                ContentSemantics.Kind.UNKNOWN -> TokenKind.UNKNOWN
            }
            MessageToken(kind, token.value)
        }

    internal fun failed(reason: OcrFailure) =
        Projection(
            null, emptyList(), null, ProjectionStatus.NONE, ContentQuality.UNEXPOSED,
            MessageKind.UNKNOWN, MessageOcrEvidence(emptyList(), emptyList(), reason)
        )

    private fun contains(
        outer: Rect,
        inner: Rect
    ) = inner.left < inner.right &&
        inner.top < inner.bottom &&
        inner.left >= outer.left &&
        inner.top >= outer.top &&
        inner.right <= outer.right &&
        inner.bottom <= outer.bottom

    private fun area(b: Rect): Long = (b.right - b.left).toLong() * (b.bottom - b.top)

    private fun overlap(
        a: Rect,
        b: Rect
    ): Long =
        maxOf(0, minOf(a.right, b.right) - maxOf(a.left, b.left)).toLong() *
            maxOf(0, minOf(a.bottom, b.bottom) - maxOf(a.top, b.top))

    private fun channel(
        pixel: Int,
        shift: Int
    ) = (pixel ushr shift) and 255

    private fun saturated(pixel: Int): Boolean {
        if (pixel ushr 24 < 160) return false
        val r = channel(pixel, 16);
        val g = channel(pixel, 8);
        val b = channel(pixel, 0)
        val hi = maxOf(r, g, b)
        return hi >= 125 && hi - minOf(r, g, b) >= 65
    }

    // A flat or gently varying surface must be supported by the actual perimeter and interior.
    // These tolerances describe RGB evidence, not a theme palette.
    private const val SURFACE_TOLERANCE = 2
    private const val MAX_SURFACE_CHANNEL_RANGE = 64
    private val rgbShifts = intArrayOf(16, 8, 0)

    private class Surface(
        val width: Int,
        val height: Int,
        val corners: IntArray
    ) {
        private val flat = corners.all { it == corners[0] }
        private val denominator = (width - 1) * (height - 1)
        var ink: Int? = null

        fun colorAt(index: Int): Int {
            if (flat) return corners[0]
            val x = index % width;
            val y = index / width
            val left = width - 1 - x;
            val top = height - 1 - y
            val a = left * top;
            val b = x * top
            val c = left * y;
            val d = x * y
            var result = 0xff000000.toInt()
            for (shift in rgbShifts) {
                val value = (
                    channel(corners[0], shift) * a + channel(corners[1], shift) * b +
                        channel(corners[2], shift) * c + channel(corners[3], shift) * d + denominator / 2
                ) / denominator
                result = result or (value shl shift)
            }
            return result
        }

        fun matches(
            pixel: Int,
            background: Int
        ): Boolean =
            pixel ushr 24 == 255 &&
                rgbShifts.all { abs(channel(pixel, it) - channel(background, it)) <= SURFACE_TOLERANCE }

        fun explains(
            index: Int,
            pixel: Int
        ): Boolean {
            val background = colorAt(index)
            if (matches(pixel, background)) return true
            val neutral = ink ?: return false
            if (pixel ushr 24 != 255) return false
            // Work from the measured neutral endpoint toward the background. Signed
            // channel spans support white ink just as black ink, including antialiasing.
            val major = rgbShifts.maxByOrNull { abs(channel(background, it) - neutral) }!!
            val signed = channel(background, major) - neutral
            if (signed == 0) return false
            val sign = if (signed > 0) 1 else -1
            val span = signed * sign
            val amount = (channel(pixel, major) - neutral) * sign
            if (amount !in 0..span) return false
            return rgbShifts.all {
                abs(
                    (channel(pixel, it) - neutral) * span -
                        amount * (channel(background, it) - neutral)
                ) <= span
            }
        }
    }

    private fun surface(p: Pixels): Surface? {
        val w = p.width;
        val h = p.height;
        if (w < 2 || h < 2) return null
        val v = p.values
        val corners = intArrayOf(v[0], v[w - 1], v[(h - 1) * w], v.last())
        if (corners.any { it ushr 24 != 255 } ||
            corners.none(::saturated) ||
            rgbShifts.any { shift ->
                corners.maxOf { channel(it, shift) } - corners.minOf { channel(it, shift) } > MAX_SURFACE_CHANNEL_RANGE
            }
        ) return null
        val surface = Surface(w, h, corners)

        fun edge(
            length: Int,
            index: (Int) -> Int
        ) = (0 until length).count {
            val i = index(it)
            surface.matches(v[i], surface.colorAt(i))
        } * 100L >= length * 95L
        if (!edge(w) { it } ||
            !edge(w) { (h - 1) * w + it } ||
            !edge(h) { it * w } ||
            !edge(h) { it * w + w - 1 }
        ) return null
        val hist = IntArray(256)
        var count = 0;
        var neutral = 0
        for (i in v.indices) {
            val pixel = v[i]
            val background = surface.colorAt(i)
            if (surface.matches(pixel, background)) count++
            else if (pixel ushr 24 == 255) {
                val r = channel(pixel, 16);
                val g = channel(pixel, 8);
                val b = channel(pixel, 0)
                val lo = minOf(channel(background, 16), channel(background, 8), channel(background, 0))
                val hi = maxOf(channel(background, 16), channel(background, 8), channel(background, 0))
                if (r == g &&
                    g == b &&
                    (r <= lo || r >= hi) &&
                    maxOf(abs(r - lo), abs(r - hi)) >= 24
                ) {
                    hist[r]++;
                    neutral++
                }
            }
        }
        if (count * 2L <= v.size) return null
        surface.ink = hist.indices.maxByOrNull { hist[it] }?.takeIf { hist[it] >= 18 && hist[it] * 10L >= neutral * 9L }
        return surface
    }

    /** Measured background/ink exclusion followed by bounded eight-connected components. */
    internal fun detect(p: Pixels): Detected {
        val background = surface(p)
        val w = p.width;
        val h = p.height;
        val v = p.values
        // A crop fully explained by the existing color/background predicate has no
        // components to traverse. Allocate the flood-fill buffers only when needed.
        val first = v.indices.firstOrNull { saturated(v[it]) && background?.explains(it, v[it]) != true }
            ?: return Detected(emptyList(), false)
        val marked = BooleanArray(v.size)
        marked[first] = true
        for (i in first + 1 until v.size) {
            marked[i] = saturated(v[i]) && background?.explains(i, v[i]) != true
        }
        val queue = IntArray(v.size)
        val regions = ArrayList<Rect>()
        var ambiguous = false
        for (i in first until v.size) {
            if (!marked[i]) continue
            var head = 0;
            var tail = 1
            queue[0] = i;
            marked[i] = false
            var left = i % w;
            var right = left;
            var top = i / w;
            var bottom = top
            while (head < tail) {
                val value = queue[head++];
                val x = value % w;
                val y = value / w
                left = minOf(left, x);
                right = maxOf(right, x)
                top = minOf(top, y);
                bottom = maxOf(bottom, y)
                for (ny in maxOf(0, y - 1)..minOf(h - 1, y + 1))
                    for (nx in maxOf(0, x - 1)..minOf(w - 1, x + 1)) {
                        val n = ny * w + nx
                        if (marked[n]) {
                            marked[n] = false;
                            queue[tail++] = n
                        }
                    }
            }
            val bw = right - left + 1;
            val bh = bottom - top + 1
            if (tail >= 18 && bw >= 6 && bh >= 6) {
                if (bw > 128 ||
                    bh > 128 ||
                    bw.toDouble() / bh !in 0.45..2.2 ||
                    tail.toDouble() / (bw * bh) < 0.04
                ) {
                    ambiguous = true;
                    continue
                }
                if (regions.size >= MAX_REGIONS) return Detected(emptyList(), true)
                regions += Rect(left, top, right + 1, bottom + 1)
            }
        }
        val merged = ArrayList<Rect>()
        for (candidate in regions) {
            var box = candidate
            var i = 0
            while (i < merged.size) {
                val other = merged[i]
                val dx = maxOf(0, maxOf(box.left - other.right, other.left - box.right))
                val dy = maxOf(0, maxOf(box.top - other.bottom, other.top - box.bottom))
                if (dx <= 3 && dy <= 3) {
                    box = Rect(
                        minOf(box.left, other.left), minOf(box.top, other.top),
                        maxOf(box.right, other.right), maxOf(box.bottom, other.bottom)
                    )
                    merged.removeAt(i);
                    i = 0
                } else i++
            }
            merged += box
        }
        return Detected(frozen(merged), ambiguous)
    }

    private class Line(
        val text: String,
        val box: Rect,
        val confidence: Float
    )

    private fun lines(input: List<OcrLineResult>, w: Int, h: Int): List<Line> =
        input.filter { it.text.isNotBlank() }.map { line ->
            val points = line.points
            val box = if (points.isEmpty() || points.any { (x, y) -> !x.isFinite() || !y.isFinite() }) Rect()
            else Rect(
                floor(points.minOf { it.first.toDouble() }).toInt().coerceIn(0, w),
                floor(points.minOf { it.second.toDouble() }).toInt().coerceIn(0, h),
                ceil(points.maxOf { it.first.toDouble() }).toInt().coerceIn(0, w),
                ceil(points.maxOf { it.second.toDouble() }).toInt().coerceIn(0, h)
            )
            Line(line.text, box, line.confidence)
        }.sortedWith(compareBy<Line> { it.box.top }.thenBy { it.box.left })

    private fun belongs(
        region: Rect,
        line: Rect
    ): Boolean {
        val x = (region.left + region.right) / 2.0;
        val y = (region.top + region.bottom) / 2.0
        return (x >= line.left - 4 && x <= line.right + 4 && y >= line.top - 6 && y <= line.bottom + 6) ||
            overlap(region, line).toDouble() / minOf(area(region), area(line)) >= 0.18
    }

    /** The only extra reads are at most two disjoint regions of the same immutable crop. */
    internal fun project(
        pixels: Pixels,
        recognized: List<OcrLineResult>,
        read: (Rect) -> List<OcrLineResult>? = { null }
    ): Projection {
        val observed = lines(recognized, pixels.width, pixels.height)
        val detected = detect(pixels)
        // A successful empty result means no returned text, not a recognized
        // sticker/image class. TODO(real OCR evidence): compare actual outputs.
        if (observed.isEmpty()) return Projection(
            "",
            if (detected.regions.isEmpty()) emptyList() else
                listOf(
                    MessageToken(
                        TokenKind.UNKNOWN, "", source = TokenSource.OCR_LINE,
                        verified = false, visualRegions = detected.regions
                    )
                ),
            null, ProjectionStatus.NONE,
            ContentQuality.UNEXPOSED, MessageKind.UNKNOWN,
            MessageOcrEvidence(emptyList(), detected.regions, OcrFailure.NO_TEXT)
        )
        val raw = observed.joinToString("\n") { it.text }
        val tokens = ArrayList<MessageToken>();
        val evidence = ArrayList<OcrLineEvidence>()
        var complete = true
        for ((index, line) in observed.withIndex()) {
            val regions = detected.regions.filter { !line.box.isEmpty && belongs(it, line.box) }
            val original = tokenize(line.text)
            var independent: List<OcrRegionRead> = emptyList()
            var readFailed = false
            val edge = if (original.none { it.kind == TokenKind.EMOJI }) edgeRegion(line.box, regions) else null
            if (edge != null) {
                independent = isolate(pixels, line, edge) { bounds ->
                    try {
                        read(bounds)
                    } catch (cancelled: java.util.concurrent.CancellationException) {
                        throw cancelled
                    } catch (interrupted: InterruptedException) {
                        throw interrupted
                    } catch (_: Exception) {
                        readFailed = true
                        null
                    }
                }
            }
            val plainReads = independent.filter { region ->
                edge != null && if (edge.leading) region.area.left >= edge.bounds.right
                else region.area.right <= edge.bounds.left
            }
            val useRegional = plainReads.any { textOf(tokenize(it.text)).isNotBlank() }
            val lineTokens = if (useRegional) independent.flatMap { region ->
                tokenize(region.text).map { token ->
                    MessageToken(token.kind, token.value, index, region.observed,
                        TokenSource.OCR_REGION, token.kind == TokenKind.TEXT)
                }
            } else original.map { token ->
                MessageToken(token.kind, token.value, index, line.box,
                    TokenSource.OCR_LINE, token.kind == TokenKind.TEXT)
            }
            val projection = textOf(lineTokens).takeIf { it.isNotBlank() }
            val confidence = if (projection == null) null else
                (if (!useRegional) listOf(line.confidence) else independent.map { it.confidence })
                    .filter { it.isFinite() && it in 0f..1f }.minOrNull()
            val status = when {
                projection == null -> ProjectionStatus.NONE
                independent.isNotEmpty() || regions.isNotEmpty() || lineTokens.any { it.kind != TokenKind.TEXT } -> ProjectionStatus.PARTIAL
                else -> ProjectionStatus.COMPLETE
            }
            if (index > 0) tokens += MessageToken(TokenKind.TEXT, "\n", index, line.box, TokenSource.OCR_LINE, false)
            tokens += lineTokens
            if (status != ProjectionStatus.COMPLETE) complete = false
            val failure = when {
                readFailed -> OcrFailure.RECOGNITION_FAILED
                projection != null -> null
                lineTokens.any { it.kind == TokenKind.UNKNOWN } -> OcrFailure.AMBIGUOUS
                else -> OcrFailure.NON_TEXT
            }
            evidence += OcrLineEvidence(
                index, line.box, line.confidence, frozen(regions), status, frozen(independent),
                projection, confidence, failure
            )
        }
        val text = evidence.mapNotNull { it.projectedText }.joinToString("\n").takeIf { it.isNotBlank() }
        val status = when {
            text == null -> ProjectionStatus.NONE;
            complete -> ProjectionStatus.COMPLETE;
            else -> ProjectionStatus.PARTIAL
        }
        val emojiOnly = tokens.any { it.kind == TokenKind.EMOJI } &&
            tokens.filter { it.value.isNotBlank() }.all { it.kind == TokenKind.EMOJI }
        val failure = when {
            complete && text != null -> null
            emojiOnly -> OcrFailure.NON_TEXT
            evidence.any { it.failure == OcrFailure.RECOGNITION_FAILED } -> OcrFailure.RECOGNITION_FAILED
            text != null -> OcrFailure.AMBIGUOUS
            evidence.all { it.failure == OcrFailure.NON_TEXT } && !detected.ambiguous && detected.regions.isEmpty() -> OcrFailure.NON_TEXT
            else -> OcrFailure.AMBIGUOUS
        }
        return Projection(
            raw, frozen(tokens), text, status,
            when {
                emojiOnly -> ContentQuality.NOT_TEXT
                complete && text != null -> ContentQuality.VERIFIED
                else -> ContentQuality.AMBIGUOUS
            },
            if (text != null) MessageKind.TEXT else if (emojiOnly) MessageKind.EMOJI else MessageKind.UNKNOWN,
            MessageOcrEvidence(frozen(evidence), detected.regions, failure)
        )
    }

    private class Edge(
        val bounds: Rect,
        val leading: Boolean
    )

    /** Only a common horizontal band at exactly one edge may be isolated. */
    private fun edgeRegion(
        line: Rect,
        regions: List<Rect>
    ): Edge? {
        if (regions.isEmpty() ||
            regions.any { minOf(it.bottom, line.bottom) <= maxOf(it.top, line.top) }
        ) return null
        val ordered = regions.sortedBy { it.left }
        val height = minOf(line.bottom - line.top, ordered.minOf { it.bottom - it.top })
        if (ordered.size > 1) {
            val top = maxOf(line.top, ordered.maxOf { it.top })
            val bottom = minOf(line.bottom, ordered.minOf { it.bottom })
            if (bottom - top < maxOf(1, height / 2)) return null
            var right = ordered.first().right
            for (next in ordered.drop(1)) {
                if (next.left - right > maxOf(4, height / 4)) return null
                right = maxOf(right, next.right)
            }
        }
        val union = Rect(
            ordered.first().left, ordered.minOf { it.top },
            ordered.maxOf { it.right }, ordered.maxOf { it.bottom }
        )
        val tolerance = maxOf(4, (line.bottom - line.top) / 4)
        val leading = union.left <= line.left + tolerance && union.right > line.left
        val trailing = union.right >= line.right - tolerance && union.left < line.right
        return if (leading == trailing) null else Edge(union, leading)
    }

    private fun isolate(
        p: Pixels,
        line: Line,
        edge: Edge,
        read: (Rect) -> List<OcrLineResult>?
    ): List<OcrRegionRead> {
        val region = edge.bounds
        val cut = if (edge.leading) region.right + ISOLATION_GAP else region.left - ISOLATION_GAP
        val plain = if (edge.leading) Rect(cut, line.box.top, line.box.right, line.box.bottom)
            else Rect(line.box.left, line.box.top, cut, line.box.bottom)
        val visual = if (edge.leading) Rect(line.box.left, line.box.top, cut, line.box.bottom)
            else Rect(cut, line.box.top, line.box.right, line.box.bottom)
        val full = Rect(0, 0, p.width, p.height)
        if (!contains(full, plain) || !contains(full, visual)) return emptyList()
        fun recognized(box: Rect): List<OcrRegionRead> =
            lines(read(box).orEmpty(), box.width(), box.height()).map { result ->
                val observed = Rect(result.box).apply { offset(box.left, box.top) }
                OcrRegionRead(box, observed, result.confidence, result.text)
            }
        val plainReads = recognized(plain)
        val visualReads = recognized(visual)
        return if (edge.leading) visualReads + plainReads else plainReads + visualReads
    }
}
