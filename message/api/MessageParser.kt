package com.freedom.message.api

import android.graphics.Rect
import android.graphics.Bitmap
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.message.momo.MomoMessages
import com.freedom.message.momo.MessageVisualOcr
import com.freedom.ocr.OcrRecognition

enum class MessageDirection { INCOMING, OUTGOING, UNKNOWN }

enum class DirectionEvidence { SAME_ROOT_AVATAR, AMBIGUOUS }

enum class MessageKind { TEXT, EMOJI, IMAGE, VOICE, VIDEO, UNKNOWN }

enum class ContentQuality { VERIFIED, UNEXPOSED, AMBIGUOUS, NOT_TEXT }

enum class TokenKind { TEXT, EMOJI, UNKNOWN }

enum class TokenSource { NODE, OCR_LINE, OCR_REGION }

/** Coverage of the original content, not an accuracy guarantee. PARTIAL contains
 * text with other semantic content isolated. */
enum class ProjectionStatus { COMPLETE, PARTIAL, NONE }

enum class OcrBatchStatus { NOT_REQUESTED, COMPLETE, PARTIAL, FAILED, STALE }

enum class OcrFailure {
    CAPTURE_UNAVAILABLE,
    STALE,
    BUDGET,
    RECOGNITION_FAILED,
    INVALID_RESULT,
    NO_TEXT,
    AMBIGUOUS,
    LOW_CONFIDENCE,
    NON_TEXT
}

/** Only positively admitted message structures have a row status. */
enum class RowStatus { CONFIRMED, UNKNOWN_DIRECTION, UNRESOLVED, OCR_REQUIRED }

enum class ObservationStatus { COMPLETE, PARTIAL, OCR_REQUIRED, NOT_CHAT, TRUNCATED }

/** Scope identifies one detached observation, not a permanent conversation identity. */
data class MessageObservationId(val windowId: Int, val capturedAtMillis: Long)

/** Deliberately not a data class: ordinary diagnostic formatting must not dump message text. */
class MessageToken(
    val kind: TokenKind,
    val value: String,
    val lineIndex: Int? = null,
    val lineBounds: Rect? = null,
    val source: TokenSource = TokenSource.NODE,
    val verified: Boolean = kind == TokenKind.TEXT,
    val visualRegions: List<Rect> = emptyList()
)

/** Crop-local line/region evidence; no diagnostic formatting of raw chat data. */
class OcrRegionRead(
    val area: Rect,
    val observed: Rect,
    val confidence: Float,
    val text: String
)

class OcrLineEvidence(
    val index: Int,
    val bounds: Rect,
    val confidence: Float,
    val visualRegions: List<Rect>,
    val projectionStatus: ProjectionStatus,
    val regionReads: List<OcrRegionRead>,
    /** Only text admitted from this line or independently verified regions. */
    val projectedText: String? = null,
    /** Minimum supporting OCR score, not the mean and not a probability of correctness. */
    val projectionConfidence: Float? = null,
    val failure: OcrFailure? = null
)

class MessageOcrEvidence(
    val lines: List<OcrLineEvidence>,
    val visualRegions: List<Rect>,
    val failure: OcrFailure?
) {
    val projectionConfidence: Float? get() = lines.mapNotNull { it.projectionConfidence }.minOrNull()

    /** Empty, ambiguous and low-confidence content are not OCR execution failures. */
    val executionFailure: OcrFailure? get() = (listOfNotNull(failure) + lines.mapNotNull { it.failure })
        .firstOrNull {
            it in setOf(
                OcrFailure.CAPTURE_UNAVAILABLE, OcrFailure.STALE, OcrFailure.BUDGET,
                OcrFailure.RECOGNITION_FAILED, OcrFailure.INVALID_RESULT
            )
        }
}

class MessageRow internal constructor(
    val rowBounds: Rect,
    val bubbleBounds: Rect?,
    val avatarBounds: Rect?,
    val direction: MessageDirection,
    val directionEvidence: DirectionEvidence,
    val kind: MessageKind,
    val status: RowStatus,
    val quality: ContentQuality,
    val rawText: String?,
    val tokens: List<MessageToken>,
    /** Ordinary text and text-bearing labels; other content remains in ordered tokens. */
    val textProjection: String?,
    /** Provisional visual identity; must not be used as a cross-viewport message ID. */
    val visualIdentity: String,
    val contentRevision: String,
    /** Screen-space crop candidate, not an OCR result or permission to take a screenshot. */
    val ocrRegion: Rect?,
    val projectionStatus: ProjectionStatus = if (textProjection == null) ProjectionStatus.NONE else ProjectionStatus.COMPLETE,
    val ocrEvidence: MessageOcrEvidence? = null,
    /** Proven row structure/ownership, independent of whether its body text can be read. */
    val structureConfirmed: Boolean = status in setOf(RowStatus.CONFIRMED, RowStatus.OCR_REQUIRED)
) {
    /** Native node evidence has no OCR score; do not invent a value of 1.0. */
    val projectionConfidence: Float? get() = if (textProjection == null) null else ocrEvidence?.projectionConfidence
}

class MessageObservation internal constructor(
    val id: MessageObservationId,
    val status: ObservationStatus,
    val listBounds: Rect?,
    val rows: List<MessageRow>,
    val ocrStatus: OcrBatchStatus = OcrBatchStatus.NOT_REQUESTED,
    /** Native collection tail fact; null means that the latest end could not be observed. */
    val atLatest: Boolean? = null
)

/** The task supplies the actual native root or authorized image.
 * Caller owns the root and bitmap; this tool only interprets message evidence. */
object MessageParser {
    fun nativeSendFailed(icon: AccessibilityNodeInfo, hasStatusAnimation: Boolean): Boolean =
        hasStatusAnimation && icon.isClickable && icon.isFocusable &&
            icon.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }

    enum class SendStatus { SUCCESS, FAILED, UNKNOWN }
    fun messageRowCount(root: AccessibilityNodeInfo): Int? = MomoMessages.messageRowCount(root)
    /** Native send result and the same read's newly appended message facts.
     * Null rows mean content acquisition failed, not that the send failed. */
    class SendEvidence(val status: SendStatus, val rows: List<MessageRow>? = null)
    fun outgoingSendEvidence(root: AccessibilityNodeInfo, before: Int?): SendEvidence =
        MomoMessages.outgoingSendEvidence(root, before)

    fun parse(root: AccessibilityNodeInfo): MessageObservation = MomoMessages.parse(root)

    /** Source bounds describe the supplied bitmap in screen coordinates. */
    fun complete(
        native: MessageObservation, candidates: List<MessageRow>, image: Bitmap?, sourceBounds: Rect,
        ocr: OcrRecognition, precedingTextBefore: Int?
    ): MessageObservation = MessageVisualOcr.complete(native, candidates, image, sourceBounds, ocr, precedingTextBefore)

    enum class ImageStatus { SUCCESS, FAILED, UNKNOWN }
    fun imageStatus(image: Bitmap, sourceBounds: Rect, region: Rect, clickable: Boolean): ImageStatus =
        MessageVisualOcr.imageStatus(image, sourceBounds, region, clickable)
}
