package com.freedom.message.api

import com.freedom.accessibility.api.ScreenBounds
import com.freedom.message.momo.MomoMessages
import com.freedom.runtime.api.PageSnapshot

enum class MessageDirection { INCOMING, OUTGOING, UNKNOWN }
enum class DirectionEvidence { SAME_ROOT_AVATAR, ANCESTOR, BUBBLE, BUBBLE_AND_AVATAR, AMBIGUOUS }
enum class MessageKind { TEXT, EMOJI, IMAGE, VOICE, VIDEO, CARD, DYNAMIC, INTERACTIVE, SYSTEM, UNKNOWN }
enum class ContentQuality { VERIFIED, UNEXPOSED, AMBIGUOUS, NOT_TEXT }
enum class TokenKind { TEXT, EMOJI, PLACEHOLDER }
enum class RowStatus { CONFIRMED, UNKNOWN_DIRECTION, UNRESOLVED, OCR_REQUIRED, AUXILIARY }
enum class ObservationStatus { COMPLETE, PARTIAL, OCR_REQUIRED, NOT_CHAT, NO_UNIQUE_LIST, TRUNCATED }

/** Scope identifies one detached observation, not a permanent conversation identity. */
data class MessageObservationId(
    val generation: Long, val version: Long, val connection: Long,
    val configuration: Long, val windowId: Int, val revision: Long, val capturedAtMillis: Long
)

/** Deliberately not a data class: ordinary diagnostic formatting must not dump message text. */
class MessageToken(val kind: TokenKind, val value: String)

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
    val ocrRegion: ScreenBounds?
)

class MessageObservation internal constructor(
    val id: MessageObservationId,
    val chatCandidate: Boolean,
    val status: ObservationStatus,
    val listBounds: ScreenBounds?,
    val rows: List<MessageRow>
)

/** Read-only shared entry for the current Momo implementation.
 * Caller supplies the actual authorized runtime observation, with page text opted in when needed.
 * Does not acquire fresh platform nodes, control a transaction, identify a permanent contact,
 * decide a reply, or invoke a send. */
object MessageParser {
    fun parse(page: PageSnapshot): MessageObservation = MomoMessages.parse(page)
}
