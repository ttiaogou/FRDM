package com.freedom.features.aireply.domain.message

/** Platform-neutral, crop-local OCR evidence; tokens never authorize model input themselves. */
enum class OcrContentKind { TEXT, EMOJI, PLACEHOLDER }
enum class OcrTokenStatus { RECOGNIZED, UNVERIFIED, AMBIGUOUS }
enum class OcrTokenSource { OCR_LINE, UNICODE_EMOJI, VISUAL_GUARD, OCR_SYMBOL }

data class OcrContentRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** Independent second OCR read from the same immutable message crop; all bounds are crop-local. */
data class OcrIsolatedTextEvidence(
    val cropBounds: OcrContentRect,
    val recognizedBounds: OcrContentRect,
    val recognizedText: String,
    val confidence: Float
) {
    override fun toString(): String =
        "OcrIsolatedTextEvidence(cropBounds=$cropBounds,recognizedBounds=$recognizedBounds,text=[REDACTED])"
}

/** Two spatially disjoint OCR reads of one original line. Color only selects the
 * regions; it does not classify either read. The original mixed OCR remains evidence. */
data class OcrRegionalTextEvidence(
    val cropWidth: Int,
    val cropHeight: Int,
    val wholeLineConfidence: Float,
    val visualRead: OcrIsolatedTextEvidence,
    val plainRead: OcrIsolatedTextEvidence
) {
    override fun toString(): String = "OcrRegionalTextEvidence([REDACTED])"
}

/** Content failure after a live OCR read, never an engine/transport failure or send permit. */
enum class OcrVisualReadFailure {
    REGION_SEPARATION_UNCONFIRMED, OCR_CONTENT_UNCONFIRMED, OCR_CONFIDENCE_UNVERIFIED,
    OCR_GEOMETRY_UNVERIFIED, OCR_TEXT_CONFLICT, OCR_PROJECTION_CONFLICT
}

/** In-memory identity of the actual captured crop; no raw message or bitmap is retained. */
data class OcrUnreadableVisualEvidence(val cropDigest: String, val failure: OcrVisualReadFailure) {
    override fun toString(): String = "OcrUnreadableVisualEvidence(failure=$failure,digest=[REDACTED])"
}

/**
 * Ordered OCR content piece. lineBounds is the whole OCR-line rectangle, NOT the piece bounds.
 * symbolBounds is null when no character/visual-region coordinates exist.
 * RECOGNIZED means text was observed, not independently proved correct.
 * Raw content stays local; never print it through toString().
 */
data class OcrContentToken(
    val kind: OcrContentKind,
    val status: OcrTokenStatus,
    val text: String,
    val source: OcrTokenSource,
    val lineIndex: Int,
    val lineBounds: OcrContentRect? = null,
    val symbolBounds: OcrContentRect? = null,
    val isolatedTextEvidence: OcrIsolatedTextEvidence? = null,
    /** Original components of a grouped edge marker; empty for the legacy single region. */
    val visualRegions: List<OcrContentRect> = emptyList(),
    /** Only the visual marker may carry the OCR regional proof; not a color classification. */
    val regionalTextEvidence: OcrRegionalTextEvidence? = null,
    /** Only an unresolved marker from a completed OCR content attempt may carry this. */
    val unreadableVisualEvidence: OcrUnreadableVisualEvidence? = null
) {
    override fun toString(): String =
        "OcrContentToken(kind=$kind,status=$status,source=$source,lineIndex=$lineIndex," +
            "lineBounds=$lineBounds,symbolBounds=$symbolBounds,isolatedEvidence=${isolatedTextEvidence != null},text=[REDACTED])"
}
