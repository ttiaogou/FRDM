package com.freedom.message.api

import com.freedom.accessibility.api.ScreenBounds
import com.freedom.message.momo.MomoMessages
import com.freedom.message.momo.MessageVisualOcr
import com.freedom.ocr.OcrManager
import com.freedom.runtime.api.PublicRuntime
import com.freedom.runtime.api.OperationAuthorization
import com.freedom.runtime.api.PageSnapshot

enum class MessageDirection { INCOMING, OUTGOING, UNKNOWN }
enum class DirectionEvidence { SAME_ROOT_AVATAR, ANCESTOR, BUBBLE, BUBBLE_AND_AVATAR, AMBIGUOUS }
enum class MessageKind { TEXT, EMOJI, IMAGE, VOICE, VIDEO, CARD, DYNAMIC, INTERACTIVE, SYSTEM, UNKNOWN }
enum class ContentQuality { VERIFIED, UNEXPOSED, AMBIGUOUS, NOT_TEXT }
enum class TokenKind { TEXT, EMOJI, PLACEHOLDER }
enum class TokenSource { NODE, OCR_LINE, OCR_REGION }
enum class ProjectionStatus { COMPLETE, PARTIAL, NONE }
enum class OcrBatchStatus { NOT_REQUESTED, COMPLETE, PARTIAL, FAILED, STALE }
enum class OcrFailure { CAPTURE_UNAVAILABLE, STALE, BUDGET, RECOGNITION_FAILED, INVALID_RESULT, NO_TEXT, AMBIGUOUS }
enum class RowStatus { CONFIRMED, UNKNOWN_DIRECTION, UNRESOLVED, OCR_REQUIRED, AUXILIARY }
enum class ObservationStatus { COMPLETE, PARTIAL, OCR_REQUIRED, NOT_CHAT, NO_UNIQUE_LIST, TRUNCATED, STALE }

/** Scope identifies one detached observation, not a permanent conversation identity. */
data class MessageObservationId(
    val generation: Long, val version: Long, val connection: Long,
    val configuration: Long, val windowId: Int, val revision: Long, val capturedAtMillis: Long
)

/** Deliberately not a data class: ordinary diagnostic formatting must not dump message text. */
class MessageToken(val kind: TokenKind, val value: String,
                   val lineIndex: Int? = null, val lineBounds: ScreenBounds? = null,
                   val source: TokenSource = TokenSource.NODE,
                   val verified: Boolean = kind == TokenKind.TEXT,
                   val visualRegions: List<ScreenBounds> = emptyList())

/** Crop-local line/region evidence; no diagnostic formatting of raw chat data. */
class OcrRegionRead(val area: ScreenBounds, val observed: ScreenBounds, val confidence: Float,
                    val text: String)
class OcrLineEvidence(val index: Int, val bounds: ScreenBounds, val confidence: Float,
                      val visualRegions: List<ScreenBounds>, val projectionStatus: ProjectionStatus,
                      val regionReads: List<OcrRegionRead>)
class MessageOcrEvidence(val lines: List<OcrLineEvidence>, val visualRegions: List<ScreenBounds>,
                         val failure: OcrFailure?)

class MessageRow internal constructor(
    val rowIndex: Int,
    val rowBounds: ScreenBounds,
    val bubbleBounds: ScreenBounds?,
    val avatarBounds: ScreenBounds?,
    val direction: MessageDirection,
    val directionEvidence: DirectionEvidence,
    val kind: MessageKind,
    val status: RowStatus,
    val quality: ContentQuality,
    val rawText: String?,
    val tokens: List<MessageToken>,
    /** Only independently confirmed ordinary text; emoji remain in the ordered tokens. */
    val textProjection: String?,
    val timeLabel: String?,
    /** Provisional visual identity; must not be used as a cross-viewport message ID. */
    val visualIdentity: String,
    val contentRevision: String,
    /** Screen-space crop candidate, not an OCR result or permission to take a screenshot. */
    val ocrRegion: ScreenBounds?,
    val projectionStatus: ProjectionStatus = if (textProjection == null) ProjectionStatus.NONE else ProjectionStatus.COMPLETE,
    val ocrEvidence: MessageOcrEvidence? = null
)

class MessageObservation internal constructor(
    val id: MessageObservationId,
    val chatCandidate: Boolean,
    val status: ObservationStatus,
    val listBounds: ScreenBounds?,
    val rows: List<MessageRow>,
    val ocrStatus: OcrBatchStatus = OcrBatchStatus.NOT_REQUESTED
)

/** Read-only shared entry for the current Momo implementation.
 * Caller supplies the actual authorized runtime observation, with page text opted in when needed.
 * Does not acquire fresh platform nodes, control a transaction, identify a permanent contact,
 * decide a reply, or invoke a send. */
object MessageParser {
    fun parse(page: PageSnapshot): MessageObservation = MomoMessages.parse(page)

    /** Worker-thread read using the existing process OcrManager. Caller confirms the conversation;
     * capture is requested only for rows with proven body geometry. */
    fun parse(page: PageSnapshot, runtime: PublicRuntime, authorization: OperationAuthorization,
              ocr: OcrManager, isRequestCurrent: () -> Boolean): MessageObservation =
        MessageVisualOcr.complete(parse(page), page, runtime, authorization, ocr, isRequestCurrent)
}
