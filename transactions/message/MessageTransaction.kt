package com.freedom.transactions.message

import android.os.Looper
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.ai.api.*
import com.freedom.conversation.api.*
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.input.api.TextInput
import com.freedom.input.api.InputStatus
import com.freedom.message.api.*
import com.freedom.ocr.OcrRecognition
import com.freedom.runtime.api.*
import java.security.MessageDigest
import java.util.UUID
import com.freedom.transactions.navigation.ActionStep
import com.freedom.transactions.navigation.Navigation
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/** The authorized target supplies conversation-level arrival evidence only.
 * Local message identity and the unread suffix belong to the shared transaction/data owner. */
class ConversationProof(
    val scope: ConversationScope,
    val directChat: Boolean,
    val atLatest: Boolean
)

interface MessageTarget {
    val scope: ConversationScope

    /** The selected conversation as a safe message target, not just page structure. */
    fun matches(page: PageSnapshot): Boolean

    /** Return the slot on the actual parent page even when message/identity evidence is incomplete. */
    fun parentMatches(page: PageSnapshot): Boolean = matches(page)

    /** Implies matches(page); verified contact, direct conversation and latest position. */
    fun prove(page: PageSnapshot): ConversationProof?
}

sealed interface MessageMode {
    class Fixed(
        val text: String
    ) : MessageMode

    /** Exact count when exposed; otherwise the admitted entry's independently checkable latest preview.
     * A preview identifies one actual incoming row, never an invented unread count. */
    class Generated(
        val unreadCount: Int?,
        val includeHistory: Boolean,
        val latestIncomingPreview: String? = null
    ) : MessageMode {
        init {
            require(unreadCount == null || unreadCount > 0)
        }
    }
}

class MessageRequest(
    val taskId: String,
    val mode: MessageMode,
    val resumeOnly: Boolean = false
)

enum class MessageOutcome {
    SENT,
    ALREADY_COMPLETED,
    FAILED,
    RETRYABLE,
    CANCELLED,
    SEND_UNKNOWN,
    IN_PROGRESS,
    IDENTITY_UNAVAILABLE
}

class MessageResult(
    val outcome: MessageOutcome,
    val reason: String,
    val confirmedSegments: Int = 0,
    val returnedToParent: Boolean = false
)

class MessageFact(
    val outcome: MessageOutcome,
    val reason: String,
    val taskDigest: String,
    val generation: Long,
    val transactionId: String,
    val diagnosticScope: String
)

internal fun messageHash(text: String) =
    MessageDigest
        .getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

/** A new outgoing message must extend the verified pre-dispatch tail. Never accept an old
 * same-text row, a viewport jump, a revision change, or an ambiguous extra message. */
internal fun newOutgoing(
    baseline: SendBaseline,
    after: List<MessageEvidence>,
    expectedHash: String,
    wrapped: Map<Int, String> = emptyMap()
): MessageEvidence? {
    val latest = after.lastOrNull() ?: return null
    val id = latest.stableMessageId ?: return null
    val raw = latest.rawText ?: return null
    if (latest.direction != Direction.OUTGOING ||
        latest.kind !in setOf(Kind.TEXT, Kind.EMOJI) ||
        latest.quality != Quality.VERIFIED ||
        raw.isBlank() ||
        raw.length > 2000 ||
        (messageHash(raw) != expectedHash && wrapped[latest.rowIndex]?.let(::messageHash) != expectedHash) ||
        baseline.rows.any { it.messageId == id }
    ) return null
    val prefix = after.dropLast(1).map { BaselineRow(it.stableMessageId ?: return null, it.contentRevision) }
    if (after.map { it.stableMessageId }.distinct().size != after.size) return null
    if (baseline.rows.isEmpty()) return latest.takeIf { prefix.isEmpty() }
    if (prefix.isEmpty() || prefix.size > baseline.rows.size || baseline.rows.takeLast(prefix.size) != prefix) return null
    return latest
}

/** Only independently verified ordinary OCR lines may be joined for send equality.
 * Never remove a native newline, whitespace, unverified symbol, or an actual model character. */
internal fun verifiedWrappedText(
    raw: String?,
    projection: String?,
    evidence: MessageOcrEvidence?
): String? {
    if (raw.isNullOrBlank() ||
        raw != projection ||
        evidence == null ||
        evidence.failure != null ||
        evidence.visualRegions.isNotEmpty() ||
        evidence.lines.size < 2
    ) return null
    val lines = evidence.lines
    if (lines.map { it.index } != lines.indices.toList() ||
        lines.any {
            it.failure != null ||
                it.projectionStatus != ProjectionStatus.COMPLETE ||
                it.visualRegions.isNotEmpty() ||
                it.regionReads.isNotEmpty() ||
                it.projectedText.isNullOrBlank() ||
                it.projectedText!!.any { c ->
                    c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029'
                } ||
                it.bounds.left < 0 ||
                it.bounds.top < 0 ||
                it.bounds.left >= it.bounds.right ||
                it.bounds.top >= it.bounds.bottom
        } ||
        lines.zipWithNext().any { (a, b) -> a.bounds.bottom > b.bounds.top }
    ) return null
    if (lines.joinToString("\n") { checkNotNull(it.projectedText) } != raw) return null
    return lines.joinToString("") { checkNotNull(it.projectedText) }
}

/** Digest the exact visible qualified projection, independently from raw row revisions. */
internal fun continuationProjection(rows: List<MessageEvidence>): String =
    messageHash(
        rows.joinToString("|") {
            val text = it.qualifiedText()
            listOf(
                messageHash(it.stableMessageId.orEmpty()), it.contentRevision, it.direction.name,
                text?.let(::messageHash) ?: "-", if (text == null) "-" else it.projectionCoverage.name
            ).joinToString(":")
        }
    )

/** Map parser-owned evidence; exclude only known auxiliary/system rows.
 * A row-local unknown direction cuts off earlier history, but not a proven later suffix.
 * Whole-page truncation, stale snapshots and unproven structures are still rejected. */
internal fun bindObservation(
    observed: MessageObservation,
    proof: ConversationProof,
    scope: ConversationScope,
    batch: String,
    at: Long,
    unreadCount: Int? = null
): List<MessageEvidence>? {
    if (proof.scope != scope ||
        !proof.directChat ||
        !proof.atLatest ||
        !observed.chatCandidate ||
        observed.listBounds == null ||
        observed.status !in setOf(
            ObservationStatus.COMPLETE,
            ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED
        ) ||
        observed.ocrStatus == OcrBatchStatus.STALE
    ) return null
    val rows = observed.rows.filter { it.status != RowStatus.AUXILIARY && it.kind != MessageKind.SYSTEM }
    if (rows.any { !it.structureConfirmed && it.status != RowStatus.UNKNOWN_DIRECTION }) return null
    val uncertain = rows.indexOfLast { it.direction == MessageDirection.UNKNOWN || !it.structureConfirmed }
    val suffix = rows.drop(uncertain + 1)
    if (rows.isNotEmpty() && suffix.isEmpty()) return null
    // An uncertain historical prefix may be excluded, but never shorten the known unread range.
    if (unreadCount != null && unreadCount !in 1..suffix.size) return null
    return suffix.map { row ->
        MessageEvidence(
            batch, row.rowIndex, row.visualIdentity, row.contentRevision, null,
            Direction.valueOf(row.direction.name), row.directionEvidence.name, Kind.valueOf(row.kind.name),
            when (row.quality) {
                ContentQuality.VERIFIED -> Quality.VERIFIED
                ContentQuality.NOT_TEXT -> Quality.NOT_TEXT
                ContentQuality.AMBIGUOUS -> Quality.PARTIAL
                ContentQuality.UNEXPOSED -> Quality.UNRESOLVED
            },
            row.rawText, row.textProjection, at, null,
            ProjectionCoverage.valueOf(row.projectionStatus.name), row.projectionConfidence
        )
    }
}

/** Only an independently proven incoming unread suffix can trigger a reply.
 * Earlier unread media/unqualified text do not invalidate its latest reliable text.
 * A confirmed nontext visual tail is not a text trigger; an unresolved tail still stops. */
internal fun unreadTrigger(
    rows: List<MessageEvidence>,
    count: Int
): MessageEvidence? {
    if (count !in 1..rows.size) return null
    val suffix = rows.takeLast(count)
    if (suffix.any { it.direction != Direction.INCOMING }) return null
    for (row in suffix.asReversed()) {
        if (row.qualifiedText() != null) return row.takeIf { it.stableMessageId != null }
        if (row.kind !in setOf(Kind.IMAGE, Kind.VOICE, Kind.VIDEO, Kind.EMOJI) ||
            row.quality !in setOf(Quality.NOT_TEXT, Quality.VERIFIED)
        ) return null
    }
    return null
}

/** Unknown count is not a license to use the entire history or an arbitrary tail.
 * The admitted list preview must match the actual latest, verified incoming text. */
internal fun previewIncoming(
    rows: List<MessageEvidence>,
    preview: String?
): MessageEvidence? {
    if (preview.isNullOrBlank()) return null
    return rows.lastOrNull()?.takeIf {
        it.direction == Direction.INCOMING &&
            it.quality == Quality.VERIFIED &&
            it.projectionCoverage == ProjectionCoverage.COMPLETE &&
            it.rawText == preview &&
            it.qualifiedText() == preview
    }
}

/** Same raw revision does not imply the same independently recognized projection. */
internal fun sameVisibleProjection(
    before: List<MessageEvidence>,
    after: List<MessageEvidence>
): Boolean =
    before.size == after.size &&
        before.zip(after).all { (a, b) ->
            a.stableMessageId == b.stableMessageId &&
                a.contentRevision == b.contentRevision &&
                a.direction == b.direction &&
                a.qualifiedText() == b.qualifiedText() &&
                (a.qualifiedText() == null || a.projectionCoverage == b.projectionCoverage)
        }

/** Reuse a current snapshot, or rebind to fresh evidence of the same authorized conversation.
 * A draft still needs the existing exact message/projection checks before any input/send. */
internal fun currentConversationEvidence(
    initial: PageSnapshot,
    active: () -> Boolean,
    current: (PageSnapshot) -> Boolean,
    refresh: () -> PageSnapshot?,
    matches: (PageSnapshot) -> Boolean
): () -> Boolean {
    var evidence = initial
    return check@{
        if (!active()) return@check false
        if (current(evidence)) return@check true
        val fresh = refresh() ?: return@check false
        if (!matches(fresh) || !current(fresh) || !active()) return@check false
        evidence = fresh
        true
    }
}

/** Shared, same-page child transaction. No list navigation, main admission, scheduler or new
 * authorization. A parent creates this instance and authorizes it through PublicRuntime. */
interface MessageTransaction : RuntimeTransaction {
    fun execute(auth: ChildAuthorization, request: MessageRequest): MessageResult
    fun resultFor(auth: ChildAuthorization): MessageResult?
}

fun createMessageTransaction(
    runtime: PublicRuntime,
    capture: CaptureRuntime,
    input: TextInput,
    ai: AiReplyGenerator,
    data: ConversationReplies,
    ocr: OcrRecognition,
    target: MessageTarget,
    observe: (MessageFact) -> Unit = {}
): MessageTransaction = MessageTransactionImpl(runtime, capture, input, ai, data, ocr, target, observe)

internal class MessageTransactionImpl(
    private val runtime: PublicRuntime,
    private val capture: CaptureRuntime,
    private val input: TextInput,
    private val ai: AiReplyGenerator,
    private val data: ConversationReplies,
    private val ocr: OcrRecognition,
    private val target: MessageTarget,
    private val observe: (MessageFact) -> Unit = {}
) : MessageTransaction {
    override val id = "message-" + UUID.randomUUID()
    override val needsPageText = true
    private val scope = target.scope


    private val running = AtomicBoolean(false)

    private val nav = Navigation(runtime)

    private class Handoff(
        val auth: ChildAuthorization,
        val result: MessageResult
    )

    @Volatile private var handoff: Handoff? = null

    override fun onActionResult(receipt: RuntimeActionReceipt) = nav.receipt(receipt)

    private class Frame(
        val page: PageSnapshot,
        val rows: List<MessageEvidence>,
        val wrapped: Map<Int, String>,
        val context: List<ContextMessage>,
        val existingContact: Boolean,
        val unreadCount: Int?
    ) {
        fun baseline() = SendBaseline(rows.map { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) })

        fun confirmedText(
            row: MessageEvidence,
            hash: String
        ): String =
            checkNotNull(
                row.rawText?.takeIf { messageHash(it) == hash }
                    ?: wrapped[row.rowIndex]?.takeIf { messageHash(it) == hash }
            )
    }

    private fun active(auth: ChildAuthorization) =
        !Thread.currentThread().isInterrupted &&
            auth.owner == id &&
            target.scope == scope &&
            runtime.isCurrent(auth)

    private fun pause() {
        Thread.sleep(Random.nextLong(500, 701))
    }

    private fun aiPageValidity(auth: ChildAuthorization, initial: PageSnapshot): () -> Boolean =
        currentConversationEvidence(
            initial, { active(auth) }, { runtime.isPageCurrent(auth, it) },
            { (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value },
            target::matches
        )

    private fun frame(
        auth: ChildAuthorization,
        unreadCount: Int? = null,
        latestIncomingPreview: String? = null
    ): Frame? {
        repeat(3) { attempt ->
            if (!active(auth)) return null
            val page = (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value
            val proof = page?.let(target::prove)
            if (page != null && proof != null && runtime.isPageCurrent(auth, page)) {
                val observed = MessageParser.parse(page, capture, auth, ocr) { active(auth) }
                observed.captureFailure?.let { failure ->
                    // This is the actual failed read, not a new page-fault or recovery decision.
                    val reason = listOfNotNull("MESSAGE_CAPTURE", failure.captureStage?.name,
                        failure.reason.name, failure.screenshotErrorCode?.let { "CODE_" + it.toString().replace("-", "NEG_") })
                        .joinToString("_")
                    runCatching { runtime.reportPageFact(auth, reason, faultConfirmed = false) }
                }
                if (runtime.isPageCurrent(auth, page)) {
                    val raw = bindObservation(
                        observed, proof, scope,
                        UUID.randomUUID().toString(), System.currentTimeMillis(), unreadCount
                    )
                    val previewRow = raw?.let { previewIncoming(it, latestIncomingPreview) }
                    val evidence = if (raw != null &&
                        (latestIncomingPreview == null || previewRow != null) &&
                        runtime.isPageCurrent(auth, page)
                    ) data.reconcileLatest(scope, raw, unreadCount, previewRow?.rowIndex) else null
                    if (evidence != null && runtime.isPageCurrent(auth, page)) {
                        val wrapped = if (observed.status == ObservationStatus.COMPLETE &&
                            observed.ocrStatus == OcrBatchStatus.COMPLETE
                        ) observed.rows
                            .mapNotNull { row ->
                                if (row.direction != MessageDirection.OUTGOING ||
                                    row.kind != MessageKind.TEXT ||
                                    row.quality != ContentQuality.VERIFIED ||
                                    row.projectionStatus != ProjectionStatus.COMPLETE ||
                                    !row.structureConfirmed ||
                                    row.ocrRegion == null
                                ) null
                                else verifiedWrappedText(row.rawText, row.textProjection, row.ocrEvidence)?.let { row.rowIndex to it }
                            }.toMap() else emptyMap()
                        return Frame(page, evidence.rows, wrapped, evidence.context, evidence.existingContact, unreadCount)
                    }
                }
            }
            if (attempt < 2) pause()
        }
        return null
    }

    /** Worker-thread entry; only the exact current child capability is accepted.
     * An unknown reservation is resolved read-only before any known-undispatched remainder. */
    override fun execute(
        auth: ChildAuthorization,
        request: MessageRequest
    ): MessageResult {
        if (Looper.myLooper() == Looper.getMainLooper())
            return MessageResult(MessageOutcome.FAILED, "WORKER_REQUIRED")
        if (!active(auth)) return MessageResult(MessageOutcome.CANCELLED, "NOT_CURRENT_CHILD")
        handoff?.let { return retryHandoff(auth) }
        if (!running.compareAndSet(false, true)) return MessageResult(MessageOutcome.IN_PROGRESS, "INVOCATION_BUSY")
        var claim: String? = null
        var taskId = request.taskId
        var dispatched = false
        var confirmedCount = 0
        var result: MessageResult

        fun failKnown(
            reason: String,
            outcome: MessageOutcome = MessageOutcome.RETRYABLE
        ): MessageResult {
            val owner = claim
            if (owner != null && !dispatched) {
                data.failBeforeDispatch(scope, taskId, owner)
                claim = null
            }
            return MessageResult(outcome, reason, confirmedCount)
        }
        try {
            result = run execution@{
                handoff?.let { return@execution it.result }
                var existing = data.task(scope, taskId)
                if (existing != null && !sameRequest(existing, request.mode))
                    return@execution MessageResult(MessageOutcome.FAILED, "TASK_ID_CONFLICT")
                if (existing?.state == TaskState.SEND_UNKNOWN) {
                    val recovered = recover(auth, taskId)
                    if (recovered.reason != "RECOVERY_REMAINDER_READY") return@execution recovered
                    existing = data.task(scope, taskId)
                    if (existing == null) return@execution MessageResult(MessageOutcome.RETRYABLE, "RECOVERY_TASK_UNAVAILABLE")
                }
                val priorUnknown = data.unknownTasks(scope).firstOrNull { it.request.taskId != taskId }
                if (priorUnknown != null) {
                    val recovered = recover(auth, priorUnknown.request.taskId)
                    return@execution MessageResult(
                        if (recovered.outcome == MessageOutcome.SEND_UNKNOWN) MessageOutcome.SEND_UNKNOWN else MessageOutcome.RETRYABLE,
                        if (recovered.outcome == MessageOutcome.SEND_UNKNOWN) "PREVIOUS_SEND_UNKNOWN" else "PREVIOUS_SEND_RECHECKED"
                    )
                }
                if (existing?.state == TaskState.COMPLETED)
                    return@execution MessageResult(MessageOutcome.ALREADY_COMPLETED, "DURABLE_COMPLETION", existing.segments.size)
                if (request.resumeOnly && (existing == null || existing.state == TaskState.PENDING))
                    return@execution MessageResult(MessageOutcome.RETRYABLE, "RECOVERY_REQUIRES_ORIGINAL_TASK")
                if (existing != null && existing.state !in setOf(TaskState.PENDING, TaskState.FAILED))
                    return@execution MessageResult(MessageOutcome.RETRYABLE, "EXISTING_TASK_NOT_REPLAYED")
                val generated = (request.mode as? MessageMode.Generated)
                    ?.takeIf { existing == null || existing?.state == TaskState.PENDING }
                val unread = generated?.unreadCount
                val preview = generated?.latestIncomingPreview?.takeIf { unread == null }
                if (generated != null && unread == null && preview.isNullOrBlank())
                    return@execution MessageResult(MessageOutcome.RETRYABLE, "UNREAD_RANGE_NOT_PROVEN")
                val initial =
                    frame(auth, unread, preview) ?: return@execution MessageResult(MessageOutcome.IDENTITY_UNAVAILABLE, "LATEST_IDENTITY_NOT_PROVEN")
                if (MomoComposer.resolve(initial.page) == null)
                    return@execution MessageResult(MessageOutcome.RETRYABLE, "COMPOSER_UNAVAILABLE")
                val mode = request.mode
                val owner: String
                val segments: List<ReplySegment>
                if (existing?.state == TaskState.FAILED) {
                    val saved = checkNotNull(existing)
                    confirmedCount = saved.segments.count { it.state == SegmentState.CONFIRMED }
                    val remaining = saved.segments.filter { it.state == SegmentState.PREPARED }
                    if (remaining.isEmpty() ||
                        remaining.any { it.originalText == null } ||
                        saved.continuationBaseline?.rows != initial.baseline().rows ||
                        saved.continuationProjection != continuationProjection(initial.rows)
                    )
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "REMAINDER_CHECKPOINT_NOT_PROVEN", confirmedCount)
                    if (!active(auth)) return@execution MessageResult(MessageOutcome.CANCELLED, "AUTH_REVOKED", confirmedCount)
                    val resumed = data.resumeKnownFailure(scope, taskId, checkNotNull(saved.claimId))
                    if (!resumed.acquired) return@execution MessageResult(MessageOutcome.IN_PROGRESS, "TASK_NOT_CLAIMED", confirmedCount)
                    owner = checkNotNull(resumed.task.claimId);
                    claim = owner
                    segments = resumed.task.segments.filter { it.state == SegmentState.PREPARED }
                } else {
                    val context: List<ContextMessage>
                    val trigger: MessageEvidence?
                    when (mode) {
                        is MessageMode.Fixed -> {
                            context = emptyList();
                            trigger = null
                        }
                        is MessageMode.Generated -> {
                            val count = initial.unreadCount
                            trigger = (if (count != null) unreadTrigger(initial.rows, count)
                            else previewIncoming(initial.rows, mode.latestIncomingPreview)?.takeIf { it.stableMessageId != null })
                                ?: return@execution MessageResult(MessageOutcome.RETRYABLE, "LATEST_UNREAD_TEXT_NOT_PROVEN")
                            val unreadIds = if (count != null) initial.rows
                                .takeLast(count)
                                .mapNotNull { it.stableMessageId }
                                .toSet()
                            else setOf(checkNotNull(trigger.stableMessageId))
                            val stored = initial.context
                            context = if (mode.includeHistory && initial.existingContact) stored
                            else stored.filter { it.current && it.stableMessageId in unreadIds }
                            if (context.lastOrNull()?.stableMessageId != trigger.stableMessageId ||
                                context.lastOrNull()?.contentRevision != trigger.contentRevision
                            )
                                return@execution MessageResult(MessageOutcome.RETRYABLE, "CONTEXT_NOT_CURRENT")
                        }
                    }
                    val task = data.enqueue(ReplyRequest(scope, taskId, trigger?.stableMessageId, trigger?.contentRevision))
                    taskId = task.request.taskId
                    if (task.state == TaskState.SEND_UNKNOWN) return@execution recover(auth, taskId)
                    if (task.state == TaskState.COMPLETED)
                        return@execution MessageResult(MessageOutcome.ALREADY_COMPLETED, "DURABLE_COMPLETION", task.segments.size)
                    if (!active(auth)) return@execution MessageResult(MessageOutcome.CANCELLED, "AUTH_REVOKED")
                    val acquired = data.claim(scope, taskId)
                    if (!acquired.acquired) return@execution MessageResult(MessageOutcome.IN_PROGRESS, "TASK_NOT_CLAIMED")
                    owner = checkNotNull(acquired.task.claimId);
                    claim = owner
                    val draft = when (mode) {
                        is MessageMode.Fixed -> listOf(mode.text)
                        is MessageMode.Generated -> {
                            val aiRequest = AiRequest(
                                UUID.randomUUID().toString(), taskId,
                                context.map {
                                    AiMessage(
                                        if (it.direction ==
                                            Direction.INCOMING
                                        ) AiRole.USER else AiRole.ASSISTANT,
                                        it.text
                                    )
                                },
                                diagnosticScope = auth.diagnosticWaitScope,
                                isCurrent = aiPageValidity(auth, initial.page)
                            )
                            // Observe the caller's actual generation wait, with no invented total deadline.
                            runtime.reportWaitFact(auth, aiRequest.requestId, RuntimeFactKind.WAIT_STARTED,
                                "AI_GENERATION_REQUESTED", waitObject = "AI_GENERATION")
                            var actual: AiResult? = null
                            val decision = try {
                                ai.generate(aiRequest).also { actual = it }
                            } finally {
                                val result = actual
                                val outcome = when (result) {
                                    is AiResult.Decision -> RuntimeFactOutcome.SUCCESS
                                    is AiResult.Failure -> if (result.code == AiError.CANCELLED)
                                        RuntimeFactOutcome.CANCELLED else RuntimeFactOutcome.FAILURE
                                    null -> RuntimeFactOutcome.UNKNOWN
                                }
                                val reason = when (result) {
                                    is AiResult.Decision -> if (result.localFallback) "LOCAL_FALLBACK" else "REPLY"
                                    is AiResult.Failure -> result.code.name
                                    null -> "GENERATION_RESULT_UNCONFIRMED"
                                }
                                runtime.reportWaitFact(auth, aiRequest.requestId, RuntimeFactKind.WAIT_ENDED,
                                    reason, outcome = outcome)
                            }
                            if (decision is AiResult.Failure)
                                return@execution failKnown("AI_" + decision.code.name, MessageOutcome.FAILED)
                            decision as AiResult.Decision
                            decision.draft
                                .lines()
                                .filter { it.isNotBlank() }
                                .map { it.trim() }
                        }
                    }
                    if (draft.isEmpty() || draft.size > 30 || draft.any { it.isBlank() || it.length > 2000 })
                        return@execution failKnown("INVALID_DRAFT", MessageOutcome.FAILED)
                    segments = data
                        .prepare(
                            scope, taskId, owner, draft, initial.baseline(),
                            continuationProjection(initial.rows)
                        ).segments
                }
                var expected = initial.baseline()
                var expectedRows = initial.rows
                for (segment in segments) {
                    val index = segment.index
                    val text = checkNotNull(segment.originalText)
                    val before = frame(auth) ?: return@execution failKnown("BEFORE_INPUT_UNAVAILABLE")
                    if (before.baseline().rows != expected.rows ||
                        request.mode is MessageMode.Generated &&
                        !sameVisibleProjection(expectedRows, before.rows)
                    )
                        return@execution failKnown("CONVERSATION_CHANGED")
                    val prefix = text.take(segment.verifiedInputPrefix)
                    val verifiedPrefix = if (prefix.isEmpty()) "" else {
                        val editor = MomoComposer.resolve(before.page)?.editor
                            ?: return@execution failKnown("COMPOSER_UNAVAILABLE")
                        when {
                            input.matches(auth, before.page, editor, prefix) -> prefix
                            input.matches(auth, before.page, editor, "") -> ""
                            else -> return@execution failKnown("INPUT_CONTENT_CONFLICT")
                        }
                    }
                    val entered = input.enter(
                        auth, text, expectedPrefix = verifiedPrefix,
                        seed = segment.inputSeed, isCancelled = { !active(auth) }
                    ) { page ->
                        if (target.matches(page)) MomoComposer.resolve(page)?.editor else null
                    }
                    if (entered.confirmedUtf16Length > 0)
                        data.recordInputProgress(scope, taskId, owner, index, entered.confirmedUtf16Length)
                    if (entered.status != InputStatus.COMPLETE)
                        return@execution failKnown("INPUT_" + entered.status.name)
                    val ready = frame(auth) ?: return@execution failKnown("BEFORE_SEND_UNAVAILABLE")
                    if (ready.baseline().rows != expected.rows ||
                        request.mode is MessageMode.Generated &&
                        !sameVisibleProjection(expectedRows, ready.rows)
                    )
                        return@execution failKnown("CONVERSATION_CHANGED")
                    val controls = MomoComposer.resolve(ready.page) ?: return@execution failKnown("COMPOSER_UNAVAILABLE")
                    val button = controls.send ?: return@execution failKnown("SEND_CONTROL_UNAVAILABLE")
                    val coordinates = runtime.gestureCoordinates(auth, ready.page) ?: return@execution failKnown("COORDINATES_UNAVAILABLE")
                    val rect = ScreenRect(button.left, button.top, button.right, button.bottom)
                    val action = UUID.randomUUID().toString()
                    val intent = GestureIntentRequest(
                        action, GestureIntent.Tap(rect, rect, Random.nextLong(80, 121)),
                        GestureExecutionContext(coordinates), "message-send"
                    )
                    if (!input.matches(auth, ready.page, controls.editor, text))
                        return@execution failKnown("FINAL_INPUT_NOT_VERIFIED")
                    // Persist the pre-dispatch baseline before any platform submission.
                    dispatched = true
                    val ticket = data.reserveDispatch(scope, taskId, owner, index, text, action, expected)
                    if (!active(auth) || !input.matches(auth, ready.page, controls.editor, text)) {
                        data.confirmNotDispatched(ticket);
                        dispatched = false;
                        claim = null
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "FINAL_EVIDENCE_STALE", confirmedCount)
                    }
                    val step = ActionStep()
                    val gesture = nav.submit(auth, ready.page, intent, step)
                    if (gesture == GestureStatus.NOT_DISPATCHED) {
                        data.confirmNotDispatched(ticket)
                        dispatched = false
                        claim = null
                        val reason = step.rejection?.let { "SUBMISSION_" + it.name } ?: "NOT_DISPATCHED"
                        return@execution MessageResult(MessageOutcome.RETRYABLE, reason, confirmedCount)
                    }
                    val verified = verifySend(auth, ticket)
                        ?: return@execution MessageResult(MessageOutcome.SEND_UNKNOWN, "SEND_NOT_CONFIRMED", confirmedCount)
                    val row = verified.second
                    data.confirm(
                        ticket,
                        SendReceipt(
                            ticket.dispatchId, checkNotNull(row.stableMessageId),
                            row.contentRevision, verified.first.confirmedText(row, ticket.textHash)
                        ),
                        verified.first.baseline(), continuationProjection(verified.first.rows)
                    )
                    confirmedCount++;
                    dispatched = false
                    expected = verified.first.baseline()
                    expectedRows = verified.first.rows
                }
                claim = null
                MessageResult(MessageOutcome.SENT, "SEND_CONFIRMED", confirmedCount)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            result = try {
                if (dispatched) MessageResult(MessageOutcome.SEND_UNKNOWN, "INTERRUPTED_AFTER_RESERVATION", confirmedCount)
                else failKnown("INTERRUPTED", MessageOutcome.CANCELLED)
            } catch (
                _: Exception
            ) {
                MessageResult(MessageOutcome.RETRYABLE, "STORAGE_UNCONFIRMED")
            }
        } catch (e: Exception) {
            result = if (dispatched) MessageResult(MessageOutcome.SEND_UNKNOWN, "RESERVATION_OR_SEND_UNCERTAIN", confirmedCount)
            else try {
                failKnown(if (e is ConversationDataException) "DATA_" + e.code.name else "EXECUTION_FAILED", MessageOutcome.FAILED)
            } catch (
                _: Exception
            ) {
                MessageResult(MessageOutcome.RETRYABLE, "STORAGE_UNCONFIRMED")
            }
        }
        try {
            // Page-related results remain facts. Only the active send verification
            // contract below can declare a fault; local safety checks and recovery waits cannot.
            if (result.reason in setOf(
                    "LATEST_IDENTITY_NOT_PROVEN", "COMPOSER_UNAVAILABLE", "REMAINDER_CHECKPOINT_NOT_PROVEN",
                    "UNREAD_RANGE_NOT_PROVEN", "LATEST_UNREAD_TEXT_NOT_PROVEN", "CONTEXT_NOT_CURRENT",
                    "BEFORE_INPUT_UNAVAILABLE", "CONVERSATION_CHANGED", "INPUT_CONTENT_CONFLICT",
                    "BEFORE_SEND_UNAVAILABLE", "SEND_CONTROL_UNAVAILABLE", "COORDINATES_UNAVAILABLE",
                    "FINAL_INPUT_NOT_VERIFIED", "FINAL_EVIDENCE_STALE", "SEND_NOT_CONFIRMED",
                    "READ_ONLY_RECOVERY_UNCONFIRMED"
                ) ||
                result.reason.startsWith("INPUT_") &&
                result.reason !in setOf("INPUT_CANCELLED", "INPUT_BUSY")
            ) {
                runCatching {
                    runtime.reportPageFact(auth, result.reason,
                        faultConfirmed = result.reason == "SEND_NOT_CONFIRMED" && active(auth))
                }
            }
            // Report the actual result before the parent consumes it; handoff is a separate fact.
            runCatching { observe(MessageFact(result.outcome, result.reason, messageHash(taskId), auth.generation.value, messageHash(auth.token), auth.diagnosticScope)) }
            // Only same-page handoff. Navigation to the list belongs to the actual conversation child.
            handoff = Handoff(auth, result)
            val returned = try {
                handBack(auth, result)
            } catch (_: Exception) {
                result
            }
            return returned
        } finally {
            running.set(false)
        }
    }

    private fun verifySend(
        auth: ChildAuthorization,
        ticket: DispatchTicket
    ): Pair<Frame, MessageEvidence>? {
        val baseline = ticket.baseline ?: return null
        var prior: MessageEvidence? = null
        var priorVersion = -1L
        repeat(3) { attempt ->
            if (!active(auth)) return null
            val fresh = frame(auth)
            val controls = fresh?.let { MomoComposer.resolve(it.page) }
            val candidate = if (fresh != null &&
                controls != null &&
                input.matches(auth, fresh.page, controls.editor, "")
            )
                newOutgoing(baseline, fresh.rows, ticket.textHash, fresh.wrapped) else null
            if (candidate != null &&
                fresh != null &&
                prior?.stableMessageId == candidate.stableMessageId &&
                prior?.contentRevision == candidate.contentRevision &&
                fresh.page.version != priorVersion
            )
                return fresh to candidate
            prior = candidate;
            priorVersion = fresh?.page?.version ?: -1L
            if (attempt < 2) pause()
        }
        return null
    }

    private fun recover(
        auth: ChildAuthorization,
        taskId: String
    ): MessageResult {
        val ticket = data.unresolvedDispatch(scope, taskId)
            ?: return MessageResult(MessageOutcome.RETRYABLE, "NO_UNKNOWN_RESERVATION")
        val confirmed = verifySend(auth, ticket)
            ?: return MessageResult(MessageOutcome.SEND_UNKNOWN, "READ_ONLY_RECOVERY_UNCONFIRMED")
        val row = confirmed.second
        val task = data.confirm(
            ticket,
            SendReceipt(
                ticket.dispatchId, checkNotNull(row.stableMessageId),
                row.contentRevision, confirmed.first.confirmedText(row, ticket.textHash)
            ),
            confirmed.first.baseline(), continuationProjection(confirmed.first.rows)
        )
        val count = task.segments.count { it.state == SegmentState.CONFIRMED }
        if (task.state != TaskState.COMPLETED) {
            // Preserve confirmed prefix; reacquire only the known-undispatched remainder.
            data.failBeforeDispatch(scope, taskId, checkNotNull(task.claimId))
            return MessageResult(MessageOutcome.RETRYABLE, "RECOVERY_REMAINDER_READY", count)
        }
        return MessageResult(MessageOutcome.SENT, "RECOVERY_CONFIRMED", count)
    }

    private fun sameRequest(
        task: ReplyTask,
        mode: MessageMode
    ): Boolean =
        when (mode) {
            is MessageMode.Generated -> task.request.triggerMessageId != null
            is MessageMode.Fixed ->
                task.request.triggerMessageId == null &&
                    (task.segments.isEmpty() || task.segments.map { it.textHash } == listOf(messageHash(mode.text)))
        }

    /** Read-only outcome for the direct parent's runtime completion callback. */
    override fun resultFor(auth: ChildAuthorization): MessageResult? = handoff?.takeIf { it.auth === auth }?.result

    /** Repeat only the previously computed handoff, never a caller-supplied outcome or a send. */
    private fun retryHandoff(auth: ChildAuthorization): MessageResult {
        if (Looper.myLooper() == Looper.getMainLooper())
            return MessageResult(MessageOutcome.FAILED, "WORKER_REQUIRED")
        val saved = handoff?.takeIf { it.auth === auth }
            ?: return MessageResult(MessageOutcome.FAILED, "NO_HANDOFF")
        if (!running.compareAndSet(false, true)) return MessageResult(MessageOutcome.IN_PROGRESS, "INVOCATION_BUSY")
        return try {
            handBack(auth, saved.result)
        } catch (_: Exception) {
            saved.result
        } finally {
            running.set(false)
        }
    }

    private fun handBack(
        auth: ChildAuthorization,
        result: MessageResult
    ): MessageResult {
        if (!active(auth)) return result
        val page = try {
            (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value
        } catch (_: Exception) {
            null
        } ?: return result
        if (!target.parentMatches(page) || !runtime.isPageCurrent(auth, page)) return result
        val status = when (result.outcome) {
            MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED -> ChildResult.Status.COMPLETED
            MessageOutcome.SEND_UNKNOWN -> ChildResult.Status.UNKNOWN
            MessageOutcome.CANCELLED -> ChildResult.Status.CANCELLED
            else -> ChildResult.Status.FAILED
        }
        return MessageResult(
            result.outcome, result.reason, result.confirmedSegments,
            runtime.completeChild(auth, page.version, ChildResult(status, true, result.reason))
        )
    }
}
