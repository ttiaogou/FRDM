package com.freedom.message.separation

import com.freedom.accessibility.api.ScreenBounds
import com.freedom.message.api.*
import com.freedom.ocr.OcrLineResult
import java.text.Normalizer
import java.util.Collections
import java.util.regex.Pattern
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Detached graph and text separation; no screenshot, OCR service, page or task ownership. */
internal object ContentSeparation {
    const val MAX_PIXELS = 2_097_152
    private const val MAX_REGIONS = 128
    private const val MAX_TEXT = 4000
    private const val MAX_LINES = 64
    private const val ISOLATION_GAP = 2
    // The engine provides line scores, not character scores. 0.80 is a conservative
    // initial line gate, using the already established independent-region threshold.
    private const val TEXT_CONFIDENCE = 0.80f
    private const val MIN_EDGE_CORROBORATION = 0.42f
    private val uncertaintyMarkers = listOf("[表情/图形未识别]", "[标点/符号待确认]", "[图形/符号内容待确认]")
    private val graphemes = Pattern.compile(uncertaintyMarkers.joinToString("|") { Pattern.quote(it) } + "|\\X")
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

    /** Standard text-bearing enclosed symbols only, never a label guessed from pixel color. */
    private fun recognizedLabel(cluster: String): String? {
        val cps = cluster.codePoints().toArray()
        if (cps.size !in 1..2 || cps.size == 2 && cps[1] !in 0xFE0E..0xFE0F) return null
        val cp = cps[0]
        return when (cp) {
            0x1F170 -> "A"; 0x1F171 -> "B"; 0x1F17E -> "O"; 0x1F17F -> "P"; 0x1F18E -> "AB"
            in 0x1F191..0x1F19A -> listOf("CL", "COOL", "FREE", "ID", "NEW", "NG", "OK", "SOS", "UP", "VS")[cp - 0x1F191]
            in 0x1F100..0x1F2FF -> {
                val raw = String(Character.toChars(cp))
                Normalizer.normalize(raw, Normalizer.Form.NFKC).takeIf { it != raw && it.isNotEmpty() &&
                    it.codePoints().allMatch { n -> Character.isLetterOrDigit(n) } }
            }
            else -> null
        }
    }
    private fun pictograph(cp: Int) = cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF ||
        cp in 0x2300..0x23FF || cp in setOf(0x00A9, 0x00AE, 0x203C, 0x2049, 0x2122, 0x2139,
            0x2934, 0x2935, 0x2B05, 0x2B06, 0x2B07, 0x2B1B, 0x2B1C, 0x2B50, 0x2B55)
    internal fun textOf(tokens: List<MessageToken>): String = tokens.filter { it.kind == TokenKind.TEXT }
        .joinToString("") { recognizedLabel(it.value) ?: it.value }

    /** The ordinary-text OCR policy is owned here, not inferred by consumers.
     * Standalone punctuation, emoji and uncertainty markers are not OCR conversational text. */
    private fun verifiedOcrText(tokens: List<MessageToken>): String? =
        textOf(tokens).takeIf { value -> tokens.isNotEmpty() &&
            tokens.none { it.kind == TokenKind.PLACEHOLDER } &&
            uncertaintyMarkers.none(value::contains) &&
            value.codePoints().anyMatch { Character.isLetterOrDigit(it) } &&
            !(tokens.any { it.kind == TokenKind.EMOJI && '\u20E3' in it.value } &&
                value.codePoints().noneMatch { Character.isLetter(it) })
        }

    internal fun tokenize(value: String): List<MessageToken> {
        val matcher = graphemes.matcher(value)
        val tokens = ArrayList<MessageToken>()
        while (matcher.find()) {
            val cluster = matcher.group()
            val cps = cluster.codePoints().toArray()
            val hasPictograph = cps.any(::pictograph)
            val keycap = cps.lastOrNull() == 0x20E3 && cps.firstOrNull()?.let {
                it in 0x30..0x39 || it == 0x23 || it == 0x2A } == true
            val uncertain = cluster in uncertaintyMarkers || cps.any {
                it == 0xFFFD || it == 0xFFFC || it in 0xD800..0xDFFF ||
                    Character.getType(it) == Character.PRIVATE_USE.toInt() ||
                    (Character.isISOControl(it) && it != 9 && it != 10 && it != 13)
            }
            val kind = when {
                uncertain -> TokenKind.PLACEHOLDER
                recognizedLabel(cluster) != null -> TokenKind.TEXT
                keycap || hasPictograph -> TokenKind.EMOJI
                cps.any { it == 0x20E3 || it == 0x200D || it in 0xFE0E..0xFE0F || it in 0xE0020..0xE007F } -> TokenKind.PLACEHOLDER
                else -> TokenKind.TEXT
            }
            tokens += MessageToken(kind, cluster)
        }
        return tokens.takeIf { it.joinToString("") { t -> t.value } == value }.orEmpty()
    }
    internal fun failed(reason: OcrFailure) =
        Projection(null, emptyList(), null, ProjectionStatus.NONE, ContentQuality.UNEXPOSED,
            MessageKind.UNKNOWN, MessageOcrEvidence(emptyList(), emptyList(), reason))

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
        var complete = !detected.ambiguous && detected.regions.all { r -> observed.count { belongs(r, it.box) } == 1 }
        for ((index, line) in observed.withIndex()) {
            val regions = detected.regions.filter { belongs(it, line.box) }
            val original = tokenize(line.text)
            val clean = !detected.ambiguous && regions.isEmpty() && original.isNotEmpty() &&
                original.none { it.kind == TokenKind.PLACEHOLDER } && line.confidence >= TEXT_CONFIDENCE
            val cleanText = if (clean) verifiedOcrText(original) else null
            val allText = cleanText != null && original.all { it.kind == TokenKind.TEXT }
            var independent: List<OcrRegionRead> = emptyList()
            var projection: String? = null
            var confidence: Float? = null
            var readFailed = false
            var status = ProjectionStatus.NONE
            val lineTokens = ArrayList<MessageToken>()
            if (clean) {
                for (token in original) lineTokens += MessageToken(token.kind, token.value, index, line.box,
                    TokenSource.OCR_LINE, cleanText != null && token.kind == TokenKind.TEXT)
                projection = cleanText
                if (projection != null) {
                    confidence = line.confidence
                    status = if (allText) ProjectionStatus.COMPLETE else ProjectionStatus.PARTIAL
                }
            } else {
                // The old lower score is only the minimum for initiating an independent
                // corroboration. It can never itself admit ordinary text.
                if (observed.size == 1 && !detected.ambiguous && regions.isNotEmpty() &&
                    regions.size == detected.regions.size && line.confidence >= MIN_EDGE_CORROBORATION) {
                    val edge = edgeRegion(line.box, regions)
                    if (edge != null) {
                        independent = isolate(pixels, line, edge) { bounds ->
                            try { read(bounds) } catch (_: Exception) { readFailed = true; null }
                        }
                        val plain = independent.firstOrNull()
                        if (plain != null) {
                            val visual = independent.getOrNull(1)
                            val rawText = verifiedOcrText(original)
                            val plainText = verifiedOcrText(tokenize(plain.text))
                            val leading = edge.leading
                            val explicitEmoji = if (leading) original.takeWhile { it.kind == TokenKind.EMOJI }
                                else original.takeLastWhile { it.kind == TokenKind.EMOJI }
                            val emojiText = explicitEmoji.joinToString("") { it.value }
                            val visualTokens = visual?.let { tokenize(it.text) }.orEmpty()
                            val visualLabel = verifiedOcrText(visualTokens)
                            val visualIsText = visualLabel != null && rawText != null &&
                                visualTokens.all { it.kind == TokenKind.TEXT } &&
                                (if (leading) rawText.startsWith(visualLabel) else rawText.endsWith(visualLabel))
                            val visualIsEmoji = emojiText.isNotEmpty() && visual != null && visual.text == emojiText
                            val noUnexpectedEmoji = original.filter { it.kind == TokenKind.EMOJI } == explicitEmoji
                            val plainMatches = plainText != null && rawText != null && noUnexpectedEmoji && plainText == rawText
                            val combined = if (visualIsText && plainText != null && visualLabel != null &&
                                original.all { it.kind == TokenKind.TEXT }) {
                                if (leading) visualLabel + plainText else plainText + visualLabel
                            } else null
                            val confirmed = when {
                                combined != null -> combined
                                plainMatches -> plainText
                                else -> null
                            }
                            if (confirmed != null) {
                                val marker = MessageToken(TokenKind.PLACEHOLDER, "", index, line.box,
                                    TokenSource.OCR_REGION, false, frozen(regions))
                                // Raw graphemes keep their original order and value. When a new
                                // regional read corrects the first read, do not certify its raw tokens.
                                val certifyRaw = plainMatches && combined == null && line.confidence >= TEXT_CONFIDENCE
                                val render = original.map { token ->
                                    MessageToken(token.kind, token.value, index, line.box,
                                        TokenSource.OCR_LINE, certifyRaw && token.kind == TokenKind.TEXT)
                                }
                                if (leading && !visualIsText && !visualIsEmoji) lineTokens += marker
                                lineTokens += render
                                if (!leading && !visualIsText && !visualIsEmoji) lineTokens += marker
                                projection = confirmed
                                confidence = if (combined != null && visual != null)
                                    minOf(line.confidence, plain.confidence, visual.confidence) else plain.confidence
                                status = ProjectionStatus.PARTIAL
                            }
                        }
                    }
                }
                if (lineTokens.isEmpty()) lineTokens += MessageToken(TokenKind.PLACEHOLDER, line.text, index,
                    line.box, TokenSource.OCR_LINE, false, regions)
            }
            if (index > 0) tokens += MessageToken(TokenKind.TEXT, "\n", index, line.box, TokenSource.OCR_LINE, false)
            tokens += lineTokens
            if (status != ProjectionStatus.COMPLETE) complete = false
            val failure = when {
                readFailed -> OcrFailure.RECOGNITION_FAILED
                projection != null -> if (status == ProjectionStatus.COMPLETE) null else OcrFailure.AMBIGUOUS
                line.confidence < TEXT_CONFIDENCE -> OcrFailure.LOW_CONFIDENCE
                clean -> OcrFailure.NON_TEXT
                else -> OcrFailure.AMBIGUOUS
            }
            evidence += OcrLineEvidence(index, line.box, line.confidence, frozen(regions), status, frozen(independent),
                projection, confidence, failure)
        }
        if (tokens.joinToString("") { it.value } != raw) return failed(OcrFailure.INVALID_RESULT)
        val text = evidence.mapNotNull { it.projectedText }.joinToString("\n").takeIf { it.isNotBlank() }
        if (text != null && text.length > MAX_TEXT) return failed(OcrFailure.INVALID_RESULT)
        val status = when { text == null -> ProjectionStatus.NONE; complete -> ProjectionStatus.COMPLETE; else -> ProjectionStatus.PARTIAL }
        val emojiOnly = tokens.any { it.kind == TokenKind.EMOJI } &&
            tokens.filter { it.value.isNotBlank() }.all { it.kind == TokenKind.EMOJI }
        val failure = when {
            complete && text != null -> null
            evidence.any { it.failure == OcrFailure.RECOGNITION_FAILED } -> OcrFailure.RECOGNITION_FAILED
            text != null -> OcrFailure.AMBIGUOUS
            evidence.any { it.failure == OcrFailure.LOW_CONFIDENCE } -> OcrFailure.LOW_CONFIDENCE
            evidence.all { it.failure == OcrFailure.NON_TEXT } && !detected.ambiguous && detected.regions.isEmpty() -> OcrFailure.NON_TEXT
            else -> OcrFailure.AMBIGUOUS
        }
        return Projection(raw, frozen(tokens), text, status,
            if (complete && text != null) ContentQuality.VERIFIED else ContentQuality.AMBIGUOUS,
            if (text != null) MessageKind.TEXT else if (emojiOnly) MessageKind.EMOJI else MessageKind.UNKNOWN,
            MessageOcrEvidence(frozen(evidence), detected.regions, failure))
    }

    private class Edge(val bounds: ScreenBounds, val leading: Boolean, val components: List<ScreenBounds>)
    /** Only a common horizontal band at exactly one edge may be isolated. */
    private fun edgeRegion(line: ScreenBounds, regions: List<ScreenBounds>): Edge? {
        if (regions.isEmpty() || regions.distinct().size != regions.size ||
            regions.any { minOf(it.bottom, line.bottom) <= maxOf(it.top, line.top) }) return null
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
        val union = ScreenBounds(ordered.first().left, ordered.minOf { it.top },
            ordered.maxOf { it.right }, ordered.maxOf { it.bottom })
        val tolerance = maxOf(4, (line.bottom - line.top) / 4)
        val leading = union.left <= line.left + tolerance && union.right > line.left
        val trailing = union.right >= line.right - tolerance && union.left < line.right
        return if (leading == trailing) null else Edge(union, leading, frozen(ordered))
    }

    private fun isolate(p: Pixels, line: Line, edge: Edge,
                        read: (ScreenBounds) -> List<OcrLineResult>?): List<OcrRegionRead> {
        val region = edge.bounds
        val cut = if (edge.leading) region.right + ISOLATION_GAP else region.left - ISOLATION_GAP
        val plain = if (edge.leading) ScreenBounds(cut, 0, p.width, p.height) else ScreenBounds(0, 0, cut, p.height)
        val visual = if (edge.leading) ScreenBounds(0, 0, cut, p.height) else ScreenBounds(cut, 0, p.width, p.height)
        val full = ScreenBounds(0, 0, p.width, p.height)
        if (!contains(full, plain) || !contains(full, visual) ||
            plain.right - plain.left < 8 || visual.right - visual.left < 8 ||
            edge.components.any { !contains(visual, it) }) return emptyList()
        val residue = detect(p.sub(plain))
        if (residue.ambiguous || residue.regions.isNotEmpty()) return emptyList()
        fun verified(box: ScreenBounds, colored: Boolean): OcrRegionRead? {
            val found = read(box) ?: return null
            val recognized = lines(found, box.right - box.left, box.bottom - box.top)?.singleOrNull() ?: return null
            val tokens = tokenize(recognized.text)
            if (recognized.confidence < TEXT_CONFIDENCE || tokens.isEmpty() ||
                tokens.any { it.kind == TokenKind.PLACEHOLDER } ||
                (!colored && (tokens.any { it.kind != TokenKind.TEXT } ||
                    verifiedOcrText(tokens) == null))) return null
            val b = recognized.box
            val observed = ScreenBounds(b.left + box.left, b.top + box.top, b.right + box.left, b.bottom + box.top)
            val lineMargin = ScreenBounds(line.box.left - 4, line.box.top - 4, line.box.right + 4, line.box.bottom + 4)
            if (!contains(box, observed) || !contains(lineMargin, observed) ||
                minOf(observed.bottom, line.box.bottom) <= maxOf(observed.top, line.box.top)) return null
            if (colored && (overlap(observed, region) == 0L || observed.left < region.left - 4 ||
                observed.right > region.right + 4)) return null
            return OcrRegionRead(box, observed, recognized.confidence, recognized.text)
        }
        val plainRead = verified(plain, false) ?: return emptyList()
        val visualRead = if (line.confidence >= TEXT_CONFIDENCE) verified(visual, true) else null
        return listOfNotNull(plainRead, visualRead)
    }
}
