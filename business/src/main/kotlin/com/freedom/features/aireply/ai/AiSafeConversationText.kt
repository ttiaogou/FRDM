package com.freedom.features.aireply.ai

import com.freedom.features.aireply.domain.message.*

/**
 * A single fail-closed AI text boundary for visible OCR projections, legacy history and egress.
 * Message IDs, directions, OCR trust classifications and stored evidence remain unchanged.
 */
internal object AiSafeConversationText {
    private val whitespace = Regex("[\\t ]+")
    private val newlineSpacing = Regex(" *\\n *")

    /** Old history has no OCR geometry: reject any unresolved visual marker, never strip it. */
    fun legacy(content: String?): String? {
        if (content.isNullOrBlank()) return null
        if (OcrUncertaintyMarkers.all.any(content::contains)) return null
        val recognized = OcrTextProjection.normalizeRecognizedTextSymbols(content)
        val clean = StringBuilder()
        var offset = 0
        while (offset < recognized.length) {
            val cp = recognized.codePointAt(offset)
            val next = offset + Character.charCount(cp)
            val keycapEnd = keycapEnd(recognized, cp, next)
            if (keycapEnd != null) {
                offset = keycapEnd
                continue
            }
            if (isEmojiBase(cp)) {
                offset = consumeEmoji(recognized, next) ?: return null
                continue
            }
            // Stray emoji joiners/variants cannot be explained without source evidence.
            if (cp == 0x200D || cp == 0x20E3 || cp == 0xFE0F || cp == 0xFE0E ||
                cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F
            ) return null
            if (Character.isISOControl(cp) && cp != '\n'.code && cp != '\t'.code) return null
            clean.appendCodePoint(cp)
            offset = next
        }
        val result = normalize(clean.toString()).takeIf(String::isNotBlank) ?: return null
        if (OcrUncertaintyMarkers.all.any(result::contains)) return null
        if (result.codePoints().noneMatch { Character.isLetterOrDigit(it) }) return null
        return result
    }

    /** Only genuine OCR row evidence may upgrade AMBIGUOUS content to a safe partial projection. */
    fun visible(batch: ChatMessageBatch, message: ChatMessage): String? {
        if (!batch.hasConfirmedChatRow(message) || message.type != ChatMessageType.TEXT ||
            message.direction == ChatMessageDirection.UNKNOWN ||
            message.directionEvidence == DirectionEvidence.AMBIGUOUS ||
            message.contentQuality !in setOf(MessageContentQuality.VERIFIED, MessageContentQuality.AMBIGUOUS)
        ) return null

        val row = message.observationRowIndex
        if (requiresOcrProjection(batch, message)) {
            // A row index not tied to this batch's OCR evidence must never silently fall back
            // to the raw VERIFIED string. This also rejects missing/stale projections.
            if (row == null) return null
            val tokens = batch.ocrTokensByRowIndex[row] ?: return null
            val projection = batch.ocrTextProjectionsByRowIndex[row] ?: return null
            return validateProjection(message.content, tokens, projection)
        }
        return if (message.contentQuality == MessageContentQuality.VERIFIED) legacy(message.content) else null
    }

    /** OCR proof is row-local. A direct, positively classified formal TEXT row may coexist
     * with OCR for another row; a sampled/targeted row cannot use that exception to escape
     * missing projection evidence. Legacy unclassified batches retain their old behavior.
     */
    private fun requiresOcrProjection(batch: ChatMessageBatch, message: ChatMessage): Boolean {
        val row = message.observationRowIndex
        val batchHasProjection = batch.ocrTokensByRowIndex.isNotEmpty() ||
            batch.ocrTextProjectionsByRowIndex.isNotEmpty()
        if (row == null || batch.rowClassifications.isEmpty()) return batchHasProjection
        if (row in batch.ocrTokensByRowIndex || row in batch.ocrTextProjectionsByRowIndex ||
            row in batch.ocrSampleTextByRowIndex || batch.ocrTargets.any { it.rowIndex == row }
        ) return true
        val direct = batch.rowClassifications.singleOrNull { it.rowIndex == row } ?: return batchHasProjection
        if (direct.reason == ChatMessageRowReason.OCR_SUPPLEMENTAL_TEXT_BODY) return true
        return batchHasProjection && !(direct.reason == ChatMessageRowReason.FORMAL_MESSAGE_BODY &&
            direct.kind == ChatMessageRowKind.CHAT_MESSAGE && direct.contentType == ChatMessageType.TEXT &&
            direct.rowBounds == message.bounds)
    }

    /** Diagnostic explanation only, called after visible() has rejected the row. */
    fun diagnosticRejectionReason(batch: ChatMessageBatch, message: ChatMessage): String {
        if (!batch.hasConfirmedChatRow(message)) return "MESSAGE_ROW_OWNERSHIP_UNCONFIRMED"
        if (message.type != ChatMessageType.TEXT) return "UNSUPPORTED_MESSAGE_TYPE"
        if (message.direction == ChatMessageDirection.UNKNOWN ||
            message.directionEvidence == DirectionEvidence.AMBIGUOUS) return "DIRECTION_UNVERIFIED"
        if (message.contentQuality !in setOf(MessageContentQuality.VERIFIED, MessageContentQuality.AMBIGUOUS))
            return "CONTENT_QUALITY_UNVERIFIED"
        if (requiresOcrProjection(batch, message)) {
            val row = message.observationRowIndex ?: return "OCR_ROW_MISSING"
            if (row !in batch.ocrTokensByRowIndex) return "OCR_TOKENS_MISSING"
            if (row !in batch.ocrTextProjectionsByRowIndex) return "OCR_PROJECTION_MISSING"
            return "OCR_PROJECTION_REJECTED"
        }
        return if (message.contentQuality != MessageContentQuality.VERIFIED)
            "CONTENT_QUALITY_UNVERIFIED" else "LEGACY_TEXT_REJECTED"
    }

    /** Last defense before any remote model request, including manually assembled contexts. */
    fun outbound(messages: List<AiModelMessage>): List<AiModelMessage> =
        messages.mapNotNull { message ->
            legacy(message.content)?.let { message.copy(content = it) }
        }

    private fun validateProjection(
        rawContent: String?,
        tokens: List<OcrContentToken>,
        projection: OcrTextProjection
    ): String? {
        val expected = OcrTextProjection.derive(
            rawContent,
            tokens,
            canonicalize = ::normalize,
            verifiedLineText = { originalText ->
                // Retain the stricter model boundary: a hidden emoji in TEXT is not a valid token.
                legacy(originalText)?.takeIf { it == normalize(originalText) }
            }
        ) ?: return null
        if (projection.includedLineIndices != expected.includedLineIndices ||
            projection.excludedLineIndices != expected.excludedLineIndices ||
            projection.status != expected.status ||
            normalize(projection.text) != expected.text
        ) return null
        return expected.text
    }

    private fun normalize(value: String): String = value.replace('\u00A0', ' ')
        .replace(whitespace, " ").replace(newlineSpacing, "\n").trim()

    private fun keycapEnd(text: String, cp: Int, next: Int): Int? {
        if (cp !in '0'.code..'9'.code && cp != '#'.code && cp != '*'.code) return null
        var end = next
        if (end < text.length && text.codePointAt(end) == 0xFE0F) end++
        return if (end < text.length && text.codePointAt(end) == 0x20E3) end + 1 else null
    }

    private fun consumeEmoji(text: String, initial: Int): Int? {
        var end = initial
        while (end < text.length) {
            val cp = text.codePointAt(end)
            if (cp == 0xFE0F || cp == 0xFE0E || cp in 0x1F3FB..0x1F3FF ||
                cp in 0xE0020..0xE007F
            ) {
                end += Character.charCount(cp)
                continue
            }
            if (cp == 0x200D) {
                val joinedStart = end + 1
                if (joinedStart >= text.length) return null
                val joined = text.codePointAt(joinedStart)
                if (!isEmojiBase(joined)) return null
                end = joinedStart + Character.charCount(joined)
                continue
            }
            break
        }
        return end
    }

    private fun isEmojiBase(cp: Int): Boolean =
        cp in 0x1F000..0x1FAFF || cp in 0x2300..0x23FF ||
            cp in 0x2600..0x27BF || cp == 0x00A9 || cp == 0x00AE ||
            cp == 0x203C || cp == 0x2049 || cp == 0x2122 || cp == 0x2139 ||
            cp in 0x2934..0x2935 || cp in 0x2B05..0x2B07 ||
            cp == 0x2B1B || cp == 0x2B1C || cp == 0x2B50 || cp == 0x2B55
}
