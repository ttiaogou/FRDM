package com.freedom.features.aireply.domain.message

/** Completeness of an OCR-derived text projection, not a claim of ground-truth OCR accuracy. */
enum class OcrTextProjectionStatus { COMPLETE, PARTIAL }

/**
 * Evidence-backed, in-memory text extracted from independently admissible OCR lines.
 * Original message content/quality/identity are unchanged. Only a later AI admission stage
 * may decide whether to use this projection.
 */
data class OcrTextProjection(
    val text: String,
    val status: OcrTextProjectionStatus,
    val includedLineIndices: List<Int>,
    val excludedLineIndices: List<Int>
) {
    override fun toString(): String =
        "OcrTextProjection(status=$status,includedLines=${includedLineIndices.size}," +
            "excludedLines=${excludedLineIndices.size},text=[REDACTED])"

    companion object {
        const val MIN_ISOLATED_TEXT_CONFIDENCE = 0.80f
        private const val ISOLATION_GAP_PX = 2

        /** Exact recognized Unicode text-bearing enclosed characters, never inferred from pixels.
         * Use standard compatibility decomposition, and the standardized enclosed letter labels
         * that lack a compatibility decomposition. Ordinary pictograms remain unchanged here. */
        fun normalizeRecognizedTextSymbols(value: String): String = buildString(value.length) {
            var i = 0
            while (i < value.length) {
                val cp = value.codePointAt(i)
                i += Character.charCount(cp)
                val label = when (cp) {
                    0x1F170 -> "A"
                    0x1F171 -> "B"
                    0x1F17E -> "O"
                    0x1F17F -> "P"
                    0x1F18E -> "AB"
                    in 0x1F191..0x1F19A -> listOf("CL", "COOL", "FREE", "ID", "NEW",
                        "NG", "OK", "SOS", "UP", "VS")[cp - 0x1F191]
                    in 0x1F100..0x1F2FF -> {
                        val raw = String(Character.toChars(cp))
                        java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC)
                            .takeIf { it != raw && it.isNotEmpty() &&
                                it.codePoints().allMatch { point -> Character.isLetterOrDigit(point) } }
                    }
                    else -> null
                }
                if (label == null) appendCodePoint(cp)
                else {
                    append(label)
                    if (i < value.length && value.codePointAt(i) in 0xFE0E..0xFE0F) i++
                }
            }
        }

        /** The complementary crop retains the entire visual region, not just a colored pixel.
         * Its recognized glyph must later be independently geometrically verified. */
        fun visualRegionCropBounds(line: OcrContentRect, region: OcrContentRect,
            width: Int, height: Int): OcrContentRect? {
            val plain = isolatedCropBounds(line, region, width, height) ?: return null
            return if (plain.left > 0) OcrContentRect(0, 0, plain.left, height)
                else OcrContentRect(plain.right, 0, width, height)
        }

        /** Only an edge region is eligible. Middle/overlapping symbols must not split sentences. */
        fun isolatedCropBounds(
            line: OcrContentRect,
            region: OcrContentRect,
            width: Int,
            height: Int
        ): OcrContentRect? {
            val full = OcrContentRect(0, 0, width, height)
            if (!full.valid() || !full.contains(line) || !full.contains(region) ||
                !line.valid() || !region.valid() || !line.overlapsVertically(region)
            ) return null
            val tolerance = maxOf(4, (line.bottom - line.top) / 4)
            val leading = region.left <= line.left + tolerance && region.right > line.left
            val trailing = region.right >= line.right - tolerance && region.left < line.right
            if (leading == trailing) return null
            val candidate = if (leading) OcrContentRect(region.right + ISOLATION_GAP_PX, 0, width, height)
                else OcrContentRect(0, 0, region.left - ISOLATION_GAP_PX, height)
            return candidate.takeIf { it.valid() && full.contains(it) &&
                it.right - it.left >= 8 && it.bottom - it.top >= 8 }
        }

        /**
         * Group only adjacent components on a common horizontal band at exactly one line edge.
         * Keep individual rectangles so consumers can recompute the union, rather than trusting
         * an arbitrary producer-supplied bounding box. Independent text proof is still required.
         */
        fun groupedEdgeRegion(line: OcrContentRect, regions: List<OcrContentRect>): OcrContentRect? {
            if (!line.valid() || regions.size < 2 || regions.distinct().size != regions.size ||
                regions.any { !it.valid() || !line.overlapsVertically(it) }
            ) return null
            val ordered = regions.sortedBy { it.left }
            val minHeight = minOf(line.bottom - line.top, ordered.minOf { it.bottom - it.top })
            val maxGap = maxOf(4, minHeight / 4)
            val bandTop = maxOf(line.top, ordered.maxOf { it.top })
            val bandBottom = minOf(line.bottom, ordered.minOf { it.bottom })
            if (bandBottom - bandTop < maxOf(1, minHeight / 2)) return null
            var right = ordered.first().right
            for (region in ordered.drop(1)) {
                if (region.left - right > maxGap) return null
                right = maxOf(right, region.right)
            }
            val union = OcrContentRect(ordered.first().left, ordered.minOf { it.top },
                right, ordered.maxOf { it.bottom })
            val tolerance = maxOf(4, (line.bottom - line.top) / 4)
            val leading = union.left <= line.left + tolerance && union.right > line.left
            val trailing = union.right >= line.right - tolerance && union.left < line.right
            return union.takeIf { leading != trailing }
        }

        /**
         * An edge visual region (single or grouped) may also have been rendered as an unverified
         * Unicode emoji span by OCR. Only a matching isolated read can admit contiguous text.
         */
        fun isolatedTextCandidate(parts: List<OcrContentToken>): OcrContentToken? {
            val marker = parts.singleOrNull { it.kind == OcrContentKind.PLACEHOLDER } ?: return null
            val grouped = marker.visualRegions.isNotEmpty()
            // The producer inserts a literal separator after the marker. When OCR also
            // renders leading emoji, that separator is its own TEXT token, not message text.
            val separator = if (parts.size == 4 && parts.first() === marker) {
                parts[1].takeIf { it.kind == OcrContentKind.TEXT && it.text == " " }
            } else null
            val content = parts.filterNot { it === separator }
            if (content.size !in 2..3) return null
            val text = content.singleOrNull { it.kind == OcrContentKind.TEXT } ?: return null
            val line = text.lineBounds ?: return null
            val region = marker.symbolBounds ?: return null
            if (text.status != OcrTokenStatus.AMBIGUOUS || text.source != OcrTokenSource.OCR_LINE ||
                text.symbolBounds != null || text.text.isBlank() || '\n' in text.text ||
                marker.status != OcrTokenStatus.UNVERIFIED || marker.source != OcrTokenSource.VISUAL_GUARD ||
                marker.text != OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY ||
                marker.isolatedTextEvidence != null || !line.valid() || !region.valid() ||
                parts.any { it.lineIndex != text.lineIndex || it.lineBounds != line ||
                    (it !== marker && it.visualRegions.isNotEmpty()) }
            ) return null
            if (grouped && (parts.first() !== marker || groupedEdgeRegion(line, marker.visualRegions) != region))
                return null
            if (separator != null && (separator.status != OcrTokenStatus.AMBIGUOUS ||
                separator.source != OcrTokenSource.OCR_LINE || separator.symbolBounds != null ||
                separator.isolatedTextEvidence != null)
            ) return null
            val tolerance = maxOf(4, (line.bottom - line.top) / 4)
            val leading = region.left <= line.left + tolerance && region.right > line.left
            val trailing = region.right >= line.right - tolerance && region.left < line.right
            if (!line.overlapsVertically(region) || leading == trailing) return null
            if (separator != null && !leading) return null
            if (content.size == 3) {
                val emoji = content.singleOrNull { it.kind == OcrContentKind.EMOJI } ?: return null
                if (emoji.status != OcrTokenStatus.UNVERIFIED ||
                    emoji.source != OcrTokenSource.UNICODE_EMOJI ||
                    emoji.symbolBounds != null || emoji.isolatedTextEvidence != null ||
                    emoji.text.isBlank() || '\n' in emoji.text ||
                    content.indexOf(emoji) != (if (leading) content.indexOf(text) - 1 else content.indexOf(text) + 1)
                ) return null
            }
            return text
        }

        private fun hasIndependentTextEvidence(
            parts: List<OcrContentToken>,
            canonicalize: (String) -> String
        ): Boolean {
            val text = isolatedTextCandidate(parts) ?: return false
            val marker = parts.single { it.kind == OcrContentKind.PLACEHOLDER }
            val line = text.lineBounds ?: return false
            val region = marker.symbolBounds ?: return false
            val proof = text.isolatedTextEvidence ?: return false
            if (!proof.cropBounds.valid() || !proof.recognizedBounds.valid() ||
                !proof.confidence.isFinite() || proof.confidence !in MIN_ISOLATED_TEXT_CONFIDENCE..1f ||
                !proof.cropBounds.contains(proof.recognizedBounds) ||
                !line.overlapsVertically(proof.recognizedBounds) ||
                proof.recognizedBounds.left < line.left - 4 || proof.recognizedBounds.right > line.right + 4 ||
                proof.recognizedBounds.top < line.top - 4 || proof.recognizedBounds.bottom > line.bottom + 4 ||
                canonicalize(proof.recognizedText.trim()) != canonicalize(text.text.trim())
            ) return false
            val tolerance = maxOf(4, (line.bottom - line.top) / 4)
            val leading = region.left <= line.left + tolerance && region.right > line.left
            val trailing = region.right >= line.right - tolerance && region.left < line.right
            if (!line.overlapsVertically(region) || leading == trailing) return false
            return if (leading) proof.cropBounds.left >= region.right + ISOLATION_GAP_PX
                else proof.cropBounds.right <= region.left - ISOLATION_GAP_PX
        }

        /**
         * A second OCR of the colored edge and a separate clean-side OCR are the content
         * authority. The first mixed read only corroborates the edge label, not the clean
         * side's entire string. Color itself neither invents nor erases recognized text.
         * Missing, overlapping, low-confidence or uncorroborated colored reads stay blocked.
         */
        private fun regionalText(
            parts: List<OcrContentToken>, canonicalize: (String) -> String,
            verifiedLineText: (String) -> String?
        ): String? {
            val candidate = isolatedTextCandidate(parts) ?: return null
            val marker = parts.single { it.kind == OcrContentKind.PLACEHOLDER }
            val proof = marker.regionalTextEvidence ?: return null
            if (parts.any { it !== marker && it.regionalTextEvidence != null } ||
                candidate.isolatedTextEvidence != null ||
                proof.wholeLineConfidence !in MIN_ISOLATED_TEXT_CONFIDENCE..1f
            ) return null
            val line = candidate.lineBounds ?: return null
            val region = marker.symbolBounds ?: return null
            val plainCrop = isolatedCropBounds(line, region, proof.cropWidth, proof.cropHeight) ?: return null
            val visualCrop = visualRegionCropBounds(line, region, proof.cropWidth, proof.cropHeight) ?: return null
            fun validRead(read: OcrIsolatedTextEvidence, expected: OcrContentRect): Boolean =
                read.cropBounds == expected && read.recognizedBounds.valid() &&
                    read.confidence in MIN_ISOLATED_TEXT_CONFIDENCE..1f &&
                    expected.contains(read.recognizedBounds) && line.overlapsVertically(read.recognizedBounds) &&
                    read.recognizedBounds.left >= line.left - 4 && read.recognizedBounds.right <= line.right + 4 &&
                    read.recognizedBounds.top >= line.top - 4 && read.recognizedBounds.bottom <= line.bottom + 4
            val visual = proof.visualRead
            val plain = proof.plainRead
            if (!validRead(visual, visualCrop) || !validRead(plain, plainCrop) ||
                !region.overlapsVertically(visual.recognizedBounds) ||
                visual.recognizedBounds.left < region.left - 4 || visual.recognizedBounds.right > region.right + 4 ||
                visual.recognizedBounds.right <= region.left || visual.recognizedBounds.left >= region.right
            ) return null
            val leading = plainCrop.left > 0
            val initial = canonicalize(normalizeRecognizedTextSymbols(
                parts.filterNot { it === marker }.joinToString("") { it.text }.trim()))
            val visualLabel = canonicalize(normalizeRecognizedTextSymbols(visual.recognizedText.trim()))
            if (visualLabel.isBlank() || (if (leading) !initial.startsWith(visualLabel)
                    else !initial.endsWith(visualLabel))) return null
            val plainText = verifiedLineText(normalizeRecognizedTextSymbols(plain.recognizedText.trim())) ?: return null
            val visualText = verifiedLineText(visualLabel) ?: run {
                // Only an explicitly recognized emoji from the initial OCR and the visual
                // crop may be omitted. A colored region alone does not classify a pictogram.
                val emoji = parts.singleOrNull { it.kind == OcrContentKind.EMOJI } ?: return null
                if (visualLabel != canonicalize(emoji.text.trim())) return null
                ""
            }
            return verifiedLineText(if (leading) visualText + plainText else plainText + visualText)
        }

        private fun OcrContentRect.valid() = left >= 0 && top >= 0 && right > left && bottom > top
        private fun OcrContentRect.contains(other: OcrContentRect) =
            left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom
        private fun OcrContentRect.overlapsVertically(other: OcrContentRect) =
            maxOf(top, other.top) < minOf(bottom, other.bottom)

        /**
         * Single structural evidence rule for the OCR producer and independent AI consumer.
         * The caller still owns its existing normalization and text-quality policy.
         * This does not upgrade the original message or authorize AI input.
         */
        fun derive(
            rawContent: String?,
            tokens: List<OcrContentToken>,
            canonicalize: (String) -> String,
            verifiedLineText: (String) -> String?
        ): OcrTextProjection? {
            if (rawContent.isNullOrBlank() || tokens.isEmpty() ||
                tokens.any { it.lineIndex < 0 } ||
                tokens.zipWithNext().any { (a, b) -> a.lineIndex > b.lineIndex }
            ) return null
            val groups = tokens.groupBy { it.lineIndex }
            if (groups.keys.toList() != (0 until groups.size).toList()) return null
            val full = groups.values.joinToString("\n") { parts -> parts.joinToString("") { it.text } }
            if (canonicalize(full) != canonicalize(rawContent)) return null

            val included = ArrayList<Int>()
            val excluded = ArrayList<Int>()
            val textLines = ArrayList<String>()
            var omittedEmoji = false
            for ((index, parts) in groups) {
                // A producer-declared content failure is only deferral evidence, never
                // independent text evidence or an alternative route to AI input.
                if (parts.any { it.unreadableVisualEvidence != null }) {
                    excluded += index
                    continue
                }
                val bounds = parts.first().lineBounds
                val supported = bounds != null && bounds.right > bounds.left && bounds.bottom > bounds.top &&
                    parts.all { token ->
                        token.lineBounds == bounds && token.isolatedTextEvidence == null &&
                            token.regionalTextEvidence == null && token.visualRegions.isEmpty() && when (token.kind) {
                            OcrContentKind.TEXT ->
                                token.status == OcrTokenStatus.RECOGNIZED &&
                                    token.source == OcrTokenSource.OCR_LINE &&
                                    token.symbolBounds == null && '\n' !in token.text
                            OcrContentKind.EMOJI ->
                                token.status == OcrTokenStatus.UNVERIFIED &&
                                    token.source == OcrTokenSource.UNICODE_EMOJI &&
                                    token.symbolBounds == null
                            OcrContentKind.PLACEHOLDER -> false
                        }
                    }
                val originalText = parts.mapNotNull { part ->
                    when (part.kind) {
                        OcrContentKind.TEXT -> normalizeRecognizedTextSymbols(part.text)
                        OcrContentKind.EMOJI -> normalizeRecognizedTextSymbols(part.text)
                            .takeIf { it != part.text && it.codePoints().allMatch { cp ->
                                Character.isLetterOrDigit(cp)
                            } }
                        else -> null
                    }
                }.joinToString("").trim()
                val hasRegional = parts.any { it.regionalTextEvidence != null }
                val regional = if (hasRegional) regionalText(parts, canonicalize, verifiedLineText) else null
                // Legacy independent proof still requires exact matching and unchanged
                // geometry. Regional proof is a separate, stricter two-crop evidence path.
                val isolated = !supported && !hasRegional && hasIndependentTextEvidence(parts, canonicalize)
                val isolatedText = parts.filter { it.kind == OcrContentKind.TEXT }
                    .joinToString("") { normalizeRecognizedTextSymbols(it.text) }.trim()
                // The legacy plain-side proof does not establish the colored symbol's
                // semantics, even if the first read happened to contain a Unicode label.
                val clean = regional ?: when {
                    supported -> verifiedLineText(originalText)
                    isolated -> verifiedLineText(isolatedText)
                    else -> null
                }
                if (clean == null) {
                    excluded += index
                    continue
                }
                included += index
                textLines += clean
                if (isolated || regional != null || parts.any { it.kind == OcrContentKind.EMOJI }) omittedEmoji = true
            }
            if (included.isEmpty()) return null
            return OcrTextProjection(
                text = canonicalize(textLines.joinToString("\n")),
                status = if (excluded.isNotEmpty() || omittedEmoji) {
                    OcrTextProjectionStatus.PARTIAL
                } else OcrTextProjectionStatus.COMPLETE,
                includedLineIndices = included,
                excludedLineIndices = excluded
            )
        }
    }
}
