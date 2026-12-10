package com.freedom.conversation.api

import java.security.MessageDigest
import java.util.Collections

/** The production direct-chat entry uses the verified peer ID in one local data partition.
 * The existing four-field storage key is retained to read older snapshots without merging
 * unrelated legacy partitions. No active login identity is collected or inferred. */
class ConversationScope(
    val platform: String,
    val accountId: String,
    val contactId: String,
    val conversationId: String
) {
    constructor(platform: String, contactId: String) :
        this(platform, LOCAL_PARTITION, contactId, contactId)

    internal companion object {
        const val LOCAL_PARTITION = "frdm-local-single-account"
    }

    init {
        listOf(platform, accountId, contactId, conversationId).forEach(::requireId)
    }

    override fun equals(other: Any?) =
        other is ConversationScope &&
            platform == other.platform &&
            accountId == other.accountId &&
            contactId == other.contactId &&
            conversationId == other.conversationId

    override fun hashCode() = listOf(platform, accountId, contactId, conversationId).hashCode()
}

internal fun requireId(value: String) {
    require(value.isNotBlank() && value.length <= 256 && value.none { Character.isISOControl(it) })
}

internal fun hashText(value: String) =
    MessageDigest
        .getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

internal fun requireHash(value: String) {
    require(Regex("[a-f0-9]{64}").matches(value))
}

internal fun <T> immutable(items: List<T>): List<T> = Collections.unmodifiableList(ArrayList(items))

/** A visible unread marker is independent of its optional exact message count. */
enum class Unread { READ, UNREAD, UNKNOWN }

data class Badge(
    val status: Unread,
    val count: Int? = null
) {
    init {
        require(count == null || when (status) {
            Unread.READ -> count == 0
            Unread.UNREAD -> count > 0
            Unread.UNKNOWN -> false
        })
    }
}

/** A caller-owned visit intent, stored in the same encrypted snapshot as its message task.
 * The row/name keys are transient lookup hints, never a verified platform identity. */
data class VisitCheckpoint(
    val owner: String,
    val platform: String,
    val taskId: String,
    val nameKey: String,
    val rowKey: String,
    val unreadCount: Int?,
    val contactId: String? = null,
    val replyTaskId: String? = null
) {
    init {
        listOf(owner, platform, taskId).forEach(::requireId)
        requireHash(nameKey);
        requireHash(rowKey)
        require(unreadCount == null || unreadCount > 0)
        contactId?.let(::requireId)
        replyTaskId?.let(::requireId)
        require(replyTaskId == null || contactId != null)
    }

    internal fun sameKey(other: VisitCheckpoint) =
        owner == other.owner &&
            platform == other.platform &&
            taskId == other.taskId
}

/** Opaque caller-owned round progress. Only its owner interprets the encrypted payload. */
data class VisitRoundCheckpoint(
    val owner: String,
    val platform: String,
    val roundId: String,
    val payload: String
) {
    init {
        listOf(owner, platform, roundId).forEach(::requireId)
        require(payload.isNotEmpty() && payload.toByteArray(Charsets.UTF_8).size <= 512 * 1024)
    }

    internal fun sameScope(other: VisitRoundCheckpoint) =
        owner == other.owner && platform == other.platform
}

enum class Direction { INCOMING, OUTGOING, UNKNOWN }

enum class Kind { TEXT, EMOJI, IMAGE, VOICE, VIDEO, CARD, DYNAMIC, INTERACTIVE, SYSTEM, UNKNOWN }

enum class Quality { VERIFIED, PARTIAL, UNRESOLVED, NOT_TEXT }

/** Coverage of parser-admitted text, persisted separately from the original message quality. */
enum class ProjectionCoverage { COMPLETE, PARTIAL, NONE }

/** observationId is unique for this observation across process restarts.
 * stableMessageId is optional and requires independent identity evidence.
 * contentRevision is content evidence, NOT a durable message ID. */
class MessageEvidence(
    val observationId: String,
    val rowIndex: Int,
    val visualIdentity: String,
    val contentRevision: String,
    val stableMessageId: String?,
    val direction: Direction,
    val directionEvidence: String,
    val kind: Kind,
    val quality: Quality,
    val rawText: String?,
    val textProjection: String?,
    val observedAtMillis: Long,
    val messageAtMillis: Long? = null,
    val projectionCoverage: ProjectionCoverage = if (quality == Quality.VERIFIED && textProjection != null)
        ProjectionCoverage.COMPLETE else ProjectionCoverage.NONE,
    val projectionConfidence: Float? = null
) {
    init {
        requireId(observationId);
        requireId(visualIdentity);
        requireHash(contentRevision)
        stableMessageId?.let(::requireId)
        requireId(directionEvidence)
        require(rowIndex in 0..511 && observedAtMillis > 0 && (messageAtMillis == null || messageAtMillis > 0))
        require(rawText == null || rawText.length <= 4000)
        require(textProjection == null || textProjection.length <= 4000)
        require(projectionConfidence == null || projectionConfidence.isFinite() && projectionConfidence in 0f..1f)
        require(projectionCoverage == ProjectionCoverage.NONE || !textProjection.isNullOrBlank())
        require(projectionCoverage != ProjectionCoverage.NONE || projectionConfidence == null)
    }

    internal fun withLocalIdentity(id: String) =
        MessageEvidence(
            observationId, rowIndex, visualIdentity,
            contentRevision, id, direction, directionEvidence, kind, quality, rawText, textProjection,
            observedAtMillis, messageAtMillis, projectionCoverage, projectionConfidence
        )

    /** Consume the parser's explicit projection, including punctuation-only text.
     * Keep the stored-data validity/legacy admission checks; do not infer whether
     * ordinary words are meaningful from their character categories. Reserved marker
     * strings protect the existing historical format, not a second OCR classifier. */
    fun qualifiedText(): String? =
        textProjection
            ?.takeIf {
                projectionCoverage != ProjectionCoverage.NONE &&
                    (
                        quality == Quality.VERIFIED ||
                            quality == Quality.PARTIAL &&
                            projectionCoverage == ProjectionCoverage.PARTIAL &&
                            projectionConfidence != null
                    ) &&
                    kind == Kind.TEXT &&
                    direction != Direction.UNKNOWN &&
                    it.isNotBlank() &&
                    it.none { c -> Character.isISOControl(c) && c != '\n' && c != '\t' } &&
                    it.codePoints().noneMatch { cp ->
                        cp == 0xFFFC ||
                            cp == 0xFFFD ||
                            cp in 0xD800..0xDFFF ||
                            Character.getType(cp) in setOf(Character.PRIVATE_USE.toInt(), Character.FORMAT.toInt()) ||
                            cp in 0xFE0E..0xFE0F ||
                            cp == 0x20E3
                    } &&
                    listOf("[表情/图形未识别]", "[标点/符号待确认]", "[图形/符号内容待确认]").none(it::contains)
            }?.take(2000)
            ?.let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
            ?.takeIf { it.isNotBlank() }
}

/** One actual latest-window reconciliation; identity and context share the same data snapshot. */
class LatestObservation internal constructor(
    rows: List<MessageEvidence>,
    context: List<ContextMessage>,
    val existingContact: Boolean,
    replyRows: List<MessageEvidence> = emptyList()
) {
    val rows = immutable(rows)
    val context = immutable(context)
    /** The data owner's identified incoming candidates, not a guessed contiguous suffix. */
    val replyRows = immutable(replyRows)
}

class ContextMessage internal constructor(
    val direction: Direction,
    val text: String,
    val stableMessageId: String?,
    val contentRevision: String,
    val current: Boolean
)

enum class TaskState { PENDING, EXECUTING, COMPLETED, FAILED, SEND_UNKNOWN }

enum class SegmentState { PREPARED, SEND_UNKNOWN, CONFIRMED }

enum class DataError { CAPACITY, STORAGE_FAILED, INVALID_EVIDENCE, CONFLICT, INVALID_STATE, COOLDOWN, NOT_FOUND }

class ConversationDataException(
    val code: DataError
) : IllegalStateException(code.name)

/** For a fixed message, triggerMessageId and triggerRevision are both null.
 * Otherwise the caller must supply a verified stable message identity, not the screen row key. */
class ReplyRequest(
    val scope: ConversationScope,
    val taskId: String,
    val triggerMessageId: String?,
    val triggerRevision: String?
) {
    init {
        requireId(taskId)
        require((triggerMessageId == null) == (triggerRevision == null))
        triggerMessageId?.let(::requireId);
        triggerRevision?.let(::requireHash)
    }
}

/** Before-dispatch ordered stable message evidence, never screen geometry or raw text. */
data class BaselineRow(
    val messageId: String,
    val revision: String
) {
    init {
        requireId(messageId);
        requireHash(revision)
    }
}

class SendBaseline(
    rows: List<BaselineRow>
) {
    val rows = immutable(rows)

    init {
        require(rows.size <= 48 && rows.map { it.messageId }.distinct().size == rows.size)
    }
}

class ReplySegment internal constructor(
    val index: Int,
    val textHash: String,
    val state: SegmentState,
    val dispatchId: String? = null,
    val receiptId: String? = null,
    val confirmedMessageId: String? = null,
    val confirmedRevision: String? = null,
    val baseline: SendBaseline? = null,
    /** Only unconfirmed segments retain original text in the encrypted snapshot. */
    val originalText: String? = null,
    val inputSeed: Long? = null,
    val verifiedInputPrefix: Int = 0
)

class ReplyTask internal constructor(
    val request: ReplyRequest,
    val state: TaskState,
    val claimId: String?,
    val attempt: Int,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val cooldownUntilMillis: Long,
    segments: List<ReplySegment>,
    val continuationBaseline: SendBaseline? = null,
    val continuationProjection: String? = null
) {
    val segments = immutable(segments)
}

class ClaimResult internal constructor(
    val task: ReplyTask,
    val acquired: Boolean
)

/** Durable write-ahead ticket; does not authorize a platform action. */
class DispatchTicket internal constructor(
    val scope: ConversationScope,
    val taskId: String,
    val claimId: String,
    val index: Int,
    val textHash: String,
    val dispatchId: String,
    val baseline: SendBaseline? = null
)

/** Evidence from the authorized sending transaction, not a gesture callback. The observedMessageId
 * is a proven durable message identity, never a temporary screen fingerprint. */
class SendReceipt(
    val receiptId: String,
    val observedMessageId: String,
    val observedRevision: String,
    val confirmedText: String
) {
    init {
        requireId(receiptId);
        requireId(observedMessageId);
        requireHash(observedRevision)
        require(confirmedText.isNotBlank() && confirmedText.length <= 2000)
    }
}

enum class DataFactKind {
    OBSERVATION_SAVED,
    TASK_CLAIMED,
    DISPATCH_RESERVED,
    SEND_CONFIRMED,
    TASK_FAILED,
    TASK_COMPLETED,
    STORAGE_FAILED,
    CAPACITY_REACHED,
    HISTORY_EXPIRED
}

class DataFact internal constructor(
    val kind: DataFactKind,
    val taskDigest: String? = null,
    val dispatchDigest: String? = null
) {
    /** Actual storage failure, not a task result or a configured capacity limit. */
    val faultConfirmed: Boolean get() = kind == DataFactKind.STORAGE_FAILED
}
