package com.freedom.message.separation

import com.freedom.accessibility.api.ScreenBounds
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
    private const val MAX_TEXT = 4000
    private const val MAX_LINES = 64
    private const val ISOLATION_GAP = 2

    // TODO(real OCR evidence): mixed image/text region behavior has only
    // synthetic coverage. Preserve existing spatial separation and correction
    // protection; revisit using collected real outputs, not guessed image classes.
    // Ordinary isolated text is not subjected to a second confidence gate.
    private const val TEXT_CONFIDENCE = 0.80f
    private fun <T> frozen(list: List<T>): List<T> = Collections.unmodifiableList(ArrayList(list))

    internal class Pixels(
        val width: Int,
        val height: Int,
        val values: IntArray
    ) {
        init {
            require(
                width >= 8 &&
                    height >= 8 &&
                    width.toLong() * height <= MAX_PIXELS &&
                    values.size.toLong() == width.toLong() * height
            )
        }

        fun sub(box: ScreenBounds): Pixels {
            require(contains(ScreenBounds(0, 0, width, height), box))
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
        val regions: List<ScreenBounds>,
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

    // Regional reads distinguish overlapping graphic and text areas, not the
    // correctness of ordinary OCR words. Keep the existing spatial evidence rules.
    private fun regionalText(tokens: List<MessageToken>): String? =
        textOf(tokens).takeIf { value ->
            tokens.isNotEmpty() &&
                tokens.none { it.kind == TokenKind.PLACEHOLDER } &&
                value.isNotBlank() &&
                !(tokens.any { it.kind == TokenKind.EMOJI && '\u20E3' in it.value } &&
                    value.codePoints().noneMatch { Character.isLetter(it) })
        }

    internal fun tokenize(value: String): List<MessageToken> =
        ContentSemantics.split(value).map { token ->
            val kind = when (token.kind) {
                ContentSemantics.Kind.TEXT, ContentSemantics.Kind.TEXT_LABEL -> TokenKind.TEXT
                ContentSemantics.Kind.EMOJI -> TokenKind.EMOJI
                ContentSemantics.Kind.GRAPHIC -> TokenKind.PLACEHOLDER
            }
            MessageToken(kind, token.value)
        }

    internal fun failed(reason: OcrFailure) =
        Projection(
            null, emptyList(), null, ProjectionStatus.NONE, ContentQuality.UNEXPOSED,
            MessageKind.UNKNOWN, MessageOcrEvidence(emptyList(), emptyList(), reason)
        )

    private fun contains(
        outer: ScreenBounds,
        inner: ScreenBounds
    ) = inner.left < inner.right &&
        inner.top < inner.bottom &&
        inner.left >= outer.left &&
        inner.top >= outer.top &&
        inner.right <= outer.right &&
        inner.bottom <= outer.bottom

    private fun area(b: ScreenBounds): Long = (b.right - b.left).toLong() * (b.bottom - b.top)

    private fun overlap(
        a: ScreenBounds,
        b: ScreenBounds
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
        val regions = ArrayList<ScreenBounds>()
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
                    box = ScreenBounds(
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
        val box: ScreenBounds,
        val confidence: Float
    )

    private fun lines(
        input: List<OcrLineResult>,
        w: Int,
        h: Int
    ): List<Line>? {
        if (input.size > MAX_LINES || input.sumOf { it.text.length.toLong() } + maxOf(0, input.size - 1) > MAX_TEXT) return null
        val output = ArrayList<Line>()
        for (line in input) {
            if (line.text.isBlank() ||
                line.text.any { it == '\n' || it == '\r' || Character.isISOControl(it) && it != '\t' } ||
                !line.confidence.isFinite() ||
                line.confidence !in 0f..1f ||
                line.points.size != 4 ||
                line.points.any { (x, y) ->
                    !x.isFinite() || !y.isFinite() || x !in 0f..w.toFloat() || y !in 0f..h.toFloat()
                }
            ) return null
            val b = ScreenBounds(
                floor(line.points.minOf { it.first.toDouble() }).toInt(),
                floor(line.points.minOf { it.second.toDouble() }).toInt(),
                ceil(line.points.maxOf { it.first.toDouble() }).toInt(),
                ceil(line.points.maxOf { it.second.toDouble() }).toInt()
            )
            if (!contains(ScreenBounds(0, 0, w, h), b)) return null
            output += Line(line.text, b, line.confidence)
        }
        val sorted = output.sortedWith(compareBy<Line> { it.box.top }.thenBy { it.box.left })
        if (sorted.indices.any { i -> sorted.drop(i + 1).any { overlap(sorted[i].box, it.box) > 0 } }) return null
        return sorted
    }

    private fun belongs(
        region: ScreenBounds,
        line: ScreenBounds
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
        read: (ScreenBounds) -> List<OcrLineResult>? = { null }
    ): Projection {
        val observed = lines(recognized, pixels.width, pixels.height) ?: return failed(OcrFailure.INVALID_RESULT)
        val detected = detect(pixels)
        // A successful empty result means no returned text, not a recognized
        // sticker/image class. TODO(real OCR evidence): compare actual outputs.
        if (observed.isEmpty()) return Projection(
            "",
            if (detected.regions.isEmpty()) emptyList() else
                listOf(
                    MessageToken(
                        TokenKind.PLACEHOLDER, "", source = TokenSource.OCR_LINE,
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
        var complete = !detected.ambiguous && detected.regions.all { r -> observed.count { belongs(r, it.box) } == 1 }
        for ((index, line) in observed.withIndex()) {
            val regions = detected.regions.filter { belongs(it, line.box) }
            val original = tokenize(line.text)
            val emojiOnly = original.any { it.kind == TokenKind.EMOJI } &&
                original.filter { it.value.isNotBlank() }.all { it.kind == TokenKind.EMOJI }
            // Explicit returned emoji/text tokens are already classified by the
            // shared result semantics; do not second-guess them from pixel color.
            val explicitMixed = original.any { it.kind == TokenKind.EMOJI } &&
                original.any { it.kind == TokenKind.TEXT && it.value.isNotBlank() } &&
                original.none { it.kind == TokenKind.PLACEHOLDER }
            val clean = original.isNotEmpty() &&
                ((!detected.ambiguous && regions.isEmpty()) || emojiOnly || explicitMixed)
            // In a text-only region the engine's returned text is the source.
            // Scores remain available as evidence; they do not gate the text.
            val cleanText = if (clean) textOf(original).takeIf { it.isNotBlank() } else null
            val allText = cleanText != null && original.all { it.kind == TokenKind.TEXT }
            var independent: List<OcrRegionRead> = emptyList()
            var projection: String? = null
            var confidence: Float? = null
            var readFailed = false
            var status = ProjectionStatus.NONE
            val lineTokens = ArrayList<MessageToken>()
            if (clean) {
                for (token in original) lineTokens += MessageToken(
                    token.kind, token.value, index, line.box,
                    TokenSource.OCR_LINE, cleanText != null && token.kind == TokenKind.TEXT
                )
                projection = cleanText
                if (projection != null) {
                    confidence = line.confidence
                    status = if (allText) ProjectionStatus.COMPLETE else ProjectionStatus.PARTIAL
                }
            } else {
                // Geometry decides whether a disjoint ordinary-text region can
                // be read. The whole-line engine score is not an admission gate.
                if (observed.size == 1 &&
                    !detected.ambiguous &&
                    regions.isNotEmpty() &&
                    regions.size == detected.regions.size
                ) {
                    val edge = edgeRegion(line.box, regions)
                    if (edge != null) {
                        independent = isolate(pixels, line, edge) { bounds ->
                            try {
                                read(bounds)
                            } catch (_: Exception) {
                                readFailed = true;
                                null
                            }
                        }
                        val plain = independent.firstOrNull()
                        if (plain != null) {
                            val visual = independent.getOrNull(1)
                            val rawText = regionalText(original)?.trim()
                            val plainText = regionalText(tokenize(plain.text))?.trim()
                            val leading = edge.leading
                            val explicitEmoji = if (leading) original.takeWhile { it.kind == TokenKind.EMOJI }
                            else original.takeLastWhile { it.kind == TokenKind.EMOJI }
                            val emojiText = explicitEmoji.joinToString("") { it.value }
                            val visualTokens = visual?.let { tokenize(it.text) }.orEmpty()
                            val visualLabel = regionalText(visualTokens)
                                ?.trim()
                                ?.takeIf { visualTokens.all { t -> t.kind == TokenKind.TEXT } }
                            val visualIsEmoji = visualTokens.isNotEmpty() &&
                                visualTokens.all { it.kind == TokenKind.EMOJI }
                            val noUnexpectedEmoji = original.filter { it.kind == TokenKind.EMOJI } == explicitEmoji
                            val plainMatches = plainText != null && rawText != null && noUnexpectedEmoji && plainText == rawText

                            // Compare the first OCR line to both independently read regions
                            // in their actual spatial order. Preserve the initial whitespace
                            // and wording if corroborated; do not invent an OCR character.
                            val rawRemainder = if (rawText != null && visualLabel != null) {
                                when {
                                    leading && rawText.startsWith(visualLabel) -> rawText.removePrefix(visualLabel).trimStart()
                                    !leading && rawText.endsWith(visualLabel) -> rawText.removeSuffix(visualLabel).trimEnd()
                                    else -> null
                                }
                            } else null
                            val allOriginalText = original.all { it.kind == TokenKind.TEXT }
                            val exactComposition = allOriginalText && rawRemainder != null && rawRemainder == plainText
                            // Keep the established explicit Unicode label correction case:
                            // only a real encoded label anchors correction of the other region.
                            // A guessed OCR edge character is not that evidence.
                            val encodedEdge = (if (leading) original.firstOrNull() else original.lastOrNull())
                                ?.let { ContentSemantics.textLabel(it.value) }
                            val explicitCorrection = allOriginalText &&
                                !plainMatches &&
                                rawRemainder != null &&
                                !rawRemainder.isBlank() &&
                                plainText != null &&
                                visualLabel != null &&
                                encodedEdge == visualLabel &&
                                plain.confidence >= TEXT_CONFIDENCE &&
                                line.confidence >= TEXT_CONFIDENCE

                            // Removing a character from the first read needs positive nontext
                            // evidence, not an empty/failed read. With line-level boxes the only
                            // allowed correction is one edge grapheme and one fully covered region.
                            val omitted = if (rawText != null && plainText != null && !plainMatches && allOriginalText) {
                                when {
                                    leading && rawText.endsWith(plainText) -> rawText.removeSuffix(plainText).trimEnd()
                                    !leading && rawText.startsWith(plainText) -> rawText.removePrefix(plainText).trimStart()
                                    else -> null
                                }
                            } else null
                            val removed = omitted?.let(::tokenize)?.singleOrNull()
                            val graphicConfirmed = visual != null &&
                                visualIsEmoji &&
                                visualTokens.size == 1 &&
                                edge.components.size == 1 &&
                                contains(
                                    ScreenBounds(
                                        visual.observed.left - 2, visual.observed.top - 2,
                                        visual.observed.right + 2, visual.observed.bottom + 2
                                    ),
                                    edge.bounds
                                )
                            val provenNontextCorrection = graphicConfirmed &&
                                encodedEdge == null &&
                                removed?.kind == TokenKind.TEXT &&
                                plain.confidence >= TEXT_CONFIDENCE &&
                                line.confidence >= TEXT_CONFIDENCE

                            val confirmed = when {
                                exactComposition -> rawText
                                explicitCorrection -> if (leading) checkNotNull(visualLabel) + checkNotNull(plainText)
                                else checkNotNull(plainText) + checkNotNull(visualLabel)
                                provenNontextCorrection -> plainText
                                // The plain region accounts for the entire known text;
                                // an additional successful text read that disagrees is a conflict.
                                plainMatches &&
                                    visualLabel == null &&
                                    (!visualIsEmoji || emojiText.isEmpty() || visual?.text == emojiText) -> plainText
                                else -> null
                            }
                            if (confirmed != null) {
                                val marker = MessageToken(
                                    TokenKind.PLACEHOLDER, "", index, line.box,
                                    TokenSource.OCR_REGION, false, frozen(regions)
                                )
                                // Raw graphemes keep their original order and value. When a new
                                // regional read corrects the first read, do not certify its raw tokens.
                                val certifyRaw = plainMatches && visualLabel == null && line.confidence >= TEXT_CONFIDENCE
                                val render = original.map { token ->
                                    MessageToken(
                                        token.kind, token.value, index, line.box,
                                        TokenSource.OCR_LINE, certifyRaw && token.kind == TokenKind.TEXT
                                    )
                                }
                                val knownVisual = exactComposition ||
                                    explicitCorrection ||
                                    visualIsEmoji &&
                                    emojiText.isNotEmpty() &&
                                    visual?.text == emojiText
                                if (leading && !knownVisual) lineTokens += marker
                                lineTokens += render
                                if (!leading && !knownVisual) lineTokens += marker
                                projection = confirmed
                                confidence = if (visual != null && (exactComposition || explicitCorrection || provenNontextCorrection)) {
                                    // Exact independent agreement can support a lower first
                                    // read; a correction needs all three high scores.
                                    if (exactComposition && line.confidence < TEXT_CONFIDENCE)
                                        minOf(plain.confidence, visual.confidence)
                                    else minOf(line.confidence, plain.confidence, visual.confidence)
                                } else plain.confidence
                                status = ProjectionStatus.PARTIAL
                            }
                        }
                    }
                }
                if (lineTokens.isEmpty()) lineTokens += MessageToken(
                    TokenKind.PLACEHOLDER, line.text, index,
                    line.box, TokenSource.OCR_LINE, false, regions
                )
            }
            if (index > 0) tokens += MessageToken(TokenKind.TEXT, "\n", index, line.box, TokenSource.OCR_LINE, false)
            tokens += lineTokens
            if (status != ProjectionStatus.COMPLETE) complete = false
            val failure = when {
                readFailed -> OcrFailure.RECOGNITION_FAILED
                projection != null -> if (status == ProjectionStatus.COMPLETE) null else OcrFailure.AMBIGUOUS
                clean && original.any { it.kind == TokenKind.PLACEHOLDER } -> OcrFailure.AMBIGUOUS
                clean -> OcrFailure.NON_TEXT
                line.confidence < TEXT_CONFIDENCE -> OcrFailure.LOW_CONFIDENCE
                else -> OcrFailure.AMBIGUOUS
            }
            evidence += OcrLineEvidence(
                index, line.box, line.confidence, frozen(regions), status, frozen(independent),
                projection, confidence, failure
            )
        }
        if (tokens.joinToString("") { it.value } != raw) return failed(OcrFailure.INVALID_RESULT)
        val text = evidence.mapNotNull { it.projectedText }.joinToString("\n").takeIf { it.isNotBlank() }
        if (text != null && text.length > MAX_TEXT) return failed(OcrFailure.INVALID_RESULT)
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
            evidence.any { it.failure == OcrFailure.LOW_CONFIDENCE } -> OcrFailure.LOW_CONFIDENCE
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
        val bounds: ScreenBounds,
        val leading: Boolean,
        val components: List<ScreenBounds>
    )

    /** Only a common horizontal band at exactly one edge may be isolated. */
    private fun edgeRegion(
        line: ScreenBounds,
        regions: List<ScreenBounds>
    ): Edge? {
        if (regions.isEmpty() ||
            regions.distinct().size != regions.size ||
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
        val union = ScreenBounds(
            ordered.first().left, ordered.minOf { it.top },
            ordered.maxOf { it.right }, ordered.maxOf { it.bottom }
        )
        val tolerance = maxOf(4, (line.bottom - line.top) / 4)
        val leading = union.left <= line.left + tolerance && union.right > line.left
        val trailing = union.right >= line.right - tolerance && union.left < line.right
        return if (leading == trailing) null else Edge(union, leading, frozen(ordered))
    }

    private fun isolate(
        p: Pixels,
        line: Line,
        edge: Edge,
        read: (ScreenBounds) -> List<OcrLineResult>?
    ): List<OcrRegionRead> {
        val region = edge.bounds
        val cut = if (edge.leading) region.right + ISOLATION_GAP else region.left - ISOLATION_GAP
        val plain = if (edge.leading) ScreenBounds(cut, 0, p.width, p.height) else ScreenBounds(0, 0, cut, p.height)
        val visual = if (edge.leading) ScreenBounds(0, 0, cut, p.height) else ScreenBounds(cut, 0, p.width, p.height)
        val full = ScreenBounds(0, 0, p.width, p.height)
        if (!contains(full, plain) ||
            !contains(full, visual) ||
            plain.right - plain.left < 8 ||
            visual.right - visual.left < 8 ||
            edge.components.any { !contains(visual, it) }
        ) return emptyList()
        val residue = detect(p.sub(plain))
        if (residue.ambiguous || residue.regions.isNotEmpty()) return emptyList()

        fun verified(
            box: ScreenBounds,
            colored: Boolean
        ): OcrRegionRead? {
            val found = read(box) ?: return null
            val recognized = lines(found, box.right - box.left, box.bottom - box.top)?.singleOrNull() ?: return null
            val tokens = tokenize(recognized.text)
            // Only interpretation of the colored region retains the existing
            // evidence threshold. Ordinary text in the isolated region is OCR output.
            if ((colored && recognized.confidence < TEXT_CONFIDENCE) ||
                tokens.isEmpty() ||
                tokens.any { it.kind == TokenKind.PLACEHOLDER } ||
                (
                    !colored &&
                        (
                            tokens.any { it.kind != TokenKind.TEXT } ||
                                regionalText(tokens) == null
                        )
                )
            ) return null
            val b = recognized.box
            val observed = ScreenBounds(b.left + box.left, b.top + box.top, b.right + box.left, b.bottom + box.top)
            val lineMargin = ScreenBounds(line.box.left - 4, line.box.top - 4, line.box.right + 4, line.box.bottom + 4)
            if (!contains(box, observed) ||
                !contains(lineMargin, observed) ||
                minOf(observed.bottom, line.box.bottom) <= maxOf(observed.top, line.box.top)
            ) return null
            if (colored &&
                (
                    overlap(observed, region) == 0L ||
                        observed.left < region.left - 4 ||
                        observed.right > region.right + 4
                )
            ) return null
            return OcrRegionRead(box, observed, recognized.confidence, recognized.text)
        }
        val plainRead = verified(plain, false) ?: return emptyList()
        val visualRead = verified(visual, true)
        return listOfNotNull(plainRead, visualRead)
    }
}
