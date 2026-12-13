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
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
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

    /** Implies matches(page); verified contact and direct conversation, with actual latest-position evidence. */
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
    NO_REPLY,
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

private val MESSAGE_FRAME_PROGRESS_EVIDENCE = setOf(
    "FRAME_READY", "FRAME_REUSED", "FRAME_MESSAGES_REUSED", "FRAME_MESSAGES_ALIGNED",
    "OCR_REUSED", "OCR_REUSED_PARTIAL"
)

private fun messageProgressEvidence(outcome: MessageOutcome?, reason: String): Boolean =
    if (outcome == null) reason in MESSAGE_FRAME_PROGRESS_EVIDENCE
    else outcome == MessageOutcome.SENT || outcome == MessageOutcome.ALREADY_COMPLETED

class MessageFact(
    val outcome: MessageOutcome?,
    val reason: String,
    val taskDigest: String,
    val generation: Long,
    val transactionId: String,
    val diagnosticScope: String,
    val framePhase: String? = null,
    val frameAttempt: Int? = null,
    val receiptSample: Int? = null,
    val pageVersion: Long? = null,
    val windowId: Int? = null,
    val rowIndex: Int? = null
) {
    val normalProgressEvidence: Boolean
        get() = messageProgressEvidence(outcome, reason)
}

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
        latest.projectionConfidence?.let { it < 0.80f } == true ||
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
                it.confidence < 0.80f ||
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

/** Map the parser's positively admitted message rows.
 * A row-local unknown direction cuts off earlier history, but not a proven later suffix.
 * Whole-page truncation, stale snapshots and unproven structures are still rejected. */
internal fun bindObservation(
    observed: MessageObservation,
    proof: ConversationProof,
    scope: ConversationScope,
    batch: String,
    at: Long,
    onRejection: (String) -> Unit = {}
): List<MessageEvidence>? {
    val rejection = when {
        proof.scope != scope -> "BIND_SCOPE_MISMATCH"
        !proof.directChat -> "BIND_NOT_DIRECT_CHAT"
        !proof.atLatest -> "BIND_NOT_LATEST"
        !observed.chatCandidate -> "BIND_NOT_CHAT"
        observed.listBounds == null -> "BIND_NO_LIST"
        observed.status !in setOf(
            ObservationStatus.COMPLETE,
            ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED
        ) -> "BIND_" + observed.status.name
        observed.ocrStatus == OcrBatchStatus.STALE -> "BIND_OCR_STALE"
        else -> null
    }
    if (rejection != null) {
        onRejection(rejection)
        return null
    }
    val suffix = observed.structurallyProvenSuffix
    if (observed.rows.isNotEmpty() && suffix.isEmpty()) {
        onRejection("BIND_UNPROVEN_SUFFIX")
        return null
    }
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

/** Select the latest available text within the data owner's incoming range.
 * Nontext and content execution failures do not invalidate earlier available text.
 * Direction and stable identity are still required. */
internal fun replyTargets(rows: List<MessageEvidence>): List<MessageEvidence> {
    if (rows.any { it.direction != Direction.INCOMING }) return emptyList()
    return rows.filter { it.qualifiedText() != null && it.stableMessageId != null }
}

/** No text is a normal terminal only for an identified, wholly nontext unread range.
 * An empty range or unsuccessful OCR must not be invented as nontext. */
internal fun allUnreadNonText(rows: List<MessageEvidence>, unreadCount: Int?): Boolean =
    rows.isNotEmpty() &&
        (unreadCount == null || rows.size >= unreadCount) &&
        rows.all { it.nonReplyMedia }

/** Unknown count is not a license to use the entire history or an arbitrary tail.
 * The admitted list preview must match the actual latest incoming content. */
internal fun previewIncoming(
    rows: List<MessageEvidence>,
    preview: String?
): MessageEvidence? {
    if (preview.isNullOrBlank()) return null
    return rows.lastOrNull()?.takeIf {
        it.direction == Direction.INCOMING &&
            it.rawText == preview &&
            (it.qualifiedText() != null || it.kind == Kind.EMOJI)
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
    uiSink: ((MessageFact) -> Unit)? = null,
    observe: ((MessageFact) -> Unit)? = null
): MessageTransaction = MessageTransactionImpl(runtime, capture, input, ai, data, ocr, target, uiSink, observe)

internal class MessageTransactionImpl(
    private val runtime: PublicRuntime,
    private val capture: CaptureRuntime,
    private val input: TextInput,
    private val ai: AiReplyGenerator,
    private val data: ConversationReplies,
    private val ocr: OcrRecognition,
    private val target: MessageTarget,
    private val uiSink: ((MessageFact) -> Unit)? = null,
    private val observe: ((MessageFact) -> Unit)? = null
) : MessageTransaction {
    override val id = "message-" + UUID.randomUUID()
    override val needsPageText = true
    private val scope = target.scope


    private val running = AtomicBoolean(false)

    private val actionConsumer = TransactionAction(runtime)

    private class Handoff(
        val auth: ChildAuthorization,
        val result: MessageResult
    )

    @Volatile private var handoff: Handoff? = null

    override fun onActionResult(receipt: RuntimeActionReceipt) = actionConsumer.receipt(receipt)

    override fun confirmsScopedPage(page: PageSnapshot): Boolean =
        if (handoff == null) target.matches(page) else target.parentMatches(page)

    private class Frame(
        val page: PageSnapshot,
        val latest: LatestObservation,
        val wrapped: Map<Int, String>,
        val observation: MessageObservation
    ) {
        val rows get() = latest.rows
        val context get() = latest.context
        val existingContact get() = latest.existingContact
        val replyRows get() = latest.replyRows
        val replySettled get() = latest.replySettled
        val baseline by lazy { SendBaseline(rows.map { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) }) }
        val projection by lazy { continuationProjection(rows) }

        fun matches(expected: Frame, generated: Boolean): Boolean =
            if (generated) projection == expected.projection else baseline.rows == expected.baseline.rows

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

    /** The admitted, stored message context no longer needs a live page for generation.
     * Actual authorization loss still cancels; fresh page evidence gates input and send. */
    internal fun generationRequest(
        auth: ChildAuthorization,
        taskId: String,
        messages: List<AiMessage>,
        replyTargetIndices: Set<Int>
    ): AiRequest = AiRequest(
        UUID.randomUUID().toString(), taskId, messages, replyTargetIndices,
        diagnosticScope = { auth.diagnosticWaitScope },
        isCurrent = { active(auth) }
    )

    private fun publishFact(outcome: MessageOutcome?, reason: String, create: () -> MessageFact) {
        val visual = uiSink.takeIf { messageProgressEvidence(outcome, reason) }
        if (visual == null && observe == null) return
        val fact = create()
        visual?.let { runCatching { it(fact) } }
        observe?.let { runCatching { it(fact) } }
    }

    private fun frame(
        auth: ChildAuthorization,
        taskId: String,
        phase: String,
        unreadCount: Int? = null,
        latestIncomingPreview: String? = null,
        replyRequested: Boolean = false,
        previous: Frame? = null,
        receiptSample: Int? = null
    ): Frame? {
        val fact = if (uiSink != null || observe != null) {
            val taskDigest = messageHash(taskId)
            val transactionId = messageHash(auth.token)
            val diagnosticScope = auth.diagnosticScope
            fun report(reason: String, attempt: Int, page: PageSnapshot?, rowIndex: Int?) {
                runCatching {
                    publishFact(null, reason) {
                        MessageFact(null, reason, taskDigest, auth.generation.value,
                            transactionId, diagnosticScope,
                            framePhase = phase.takeIf { observe != null },
                            frameAttempt = attempt.takeIf { observe != null },
                            receiptSample = receiptSample.takeIf { observe != null },
                            pageVersion = if (observe != null) page?.version else null,
                            windowId = if (observe != null) page?.window?.windowId else null,
                            rowIndex = rowIndex.takeIf { observe != null })
                    }
                }
            }
            ::report
        } else null
        // Reuse the actual frame only while the runtime still owns that exact snapshot.
        if (previous != null && active(auth) && runtime.isPageCurrent(auth, previous.page)) {
            fact?.invoke("FRAME_REUSED", 0, previous.page, null)
            return previous
        }
        // Detached recognition evidence belongs to this one bounded frame call.
        // The newest completed observation may supply pixels-based reuse even if
        // the page was invalidated before binding/alignment. It never grants write
        // authority. Each independent receipt sample starts with no prior frame.
        var recognitionSource = previous?.observation
        var admitted = previous?.latest
        repeat(3) { attempt ->
            val number = attempt + 1
            if (!active(auth)) {
                fact?.invoke("FRAME_AUTH_NOT_CURRENT", number, null, null)
                return null
            }
            var page: PageSnapshot? = null
            val rejection = run attemptResult@{
                val read = runtime.refreshPage()
                val current = when (read) {
                    is AccessibilityReadResult.Success -> read.value
                    is AccessibilityReadResult.Partial -> read.value.takeIf { runtime.isPageCurrent(auth, it) }
                        ?: return@attemptResult "FRAME_PARTIAL_" + read.reason.name
                    is AccessibilityReadResult.Rejected -> return@attemptResult "FRAME_READ_" + read.reason.name
                }
                page = current
                val proof = target.prove(current) ?: return@attemptResult "FRAME_TARGET_UNPROVEN"
                if (!proof.atLatest) return@attemptResult "FRAME_NOT_LATEST"
                if (proof.scope != scope) return@attemptResult "BIND_SCOPE_MISMATCH"
                if (!proof.directChat) return@attemptResult "BIND_NOT_DIRECT_CHAT"
                if (!runtime.isPageCurrent(auth, current)) return@attemptResult "FRAME_STALE_BEFORE_PARSE"
                val observed = MessageParser.parse(current, capture, auth, ocr, recognitionSource,
                    onRecognition = fact?.let { report -> { row: Int, reason: String -> report(reason, number, current, row) } }) { active(auth) }
                if (observed.ocrStatus !in setOf(OcrBatchStatus.STALE, OcrBatchStatus.FAILED) &&
                    observed.status in setOf(ObservationStatus.COMPLETE, ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED)
                ) {
                    recognitionSource = observed
                }
                if (!runtime.isPageCurrent(auth, current)) return@attemptResult "FRAME_STALE_AFTER_PARSE"
                var bindRejection = "FRAME_BIND_REJECTED"
                val raw = bindObservation(
                    observed, proof, scope,
                    UUID.randomUUID().toString(), System.currentTimeMillis()
                ) { bindRejection = it } ?: return@attemptResult bindRejection
                val previewRow = previewIncoming(raw, latestIncomingPreview)
                if (!runtime.isPageCurrent(auth, current)) return@attemptResult "FRAME_STALE_BEFORE_ALIGN"
                // Initial intake and independent receipt samples have no admitted
                // continuation. Pre-input and pre-send may instead consume the
                // original data owner's positively revalidated result.
                val evidence = data.reconcileLatest(scope, raw, unreadCount, previewRow?.rowIndex,
                    replyRequested, admitted, taskId.takeIf { replyRequested })
                    ?: return@attemptResult "FRAME_ALIGNMENT_REJECTED"
                // A saved result remains data even when its page is subsequently
                // invalidated. Do not reuse unread selection or receipt evidence
                // as an independent confirmation of another sample.
                if (!replyRequested && receiptSample == null) admitted = evidence
                fact?.invoke(if (evidence.reused) "FRAME_MESSAGES_REUSED" else "FRAME_MESSAGES_ALIGNED", number, current, null)
                if (!runtime.isPageCurrent(auth, current)) return@attemptResult "FRAME_STALE_AFTER_ALIGN"
                // Wrapped outgoing confirmation is exclusively a receipt concern.
                // Do not reconstruct or grade outgoing OCR on intake or pre-write frames.
                val wrapped = if (receiptSample != null && observed.status == ObservationStatus.COMPLETE &&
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
                fact?.invoke("FRAME_READY", number, current, null)
                return Frame(current, evidence, wrapped, observed)
            }
            fact?.invoke(rejection, number, page, null)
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
        return executeWorker(auth, request)
    }

    private fun executeWorker(auth: ChildAuthorization, request: MessageRequest): MessageResult {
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
                var continuedTaskId: String? = null
                if (existing?.state == TaskState.COMPLETED || existing?.safetyTerminal == true) {
                    val terminal = checkNotNull(existing)
                    if (request.mode is MessageMode.Generated && data.hasPendingReply(scope, taskId)) {
                        continuedTaskId = taskId
                        taskId = UUID.randomUUID().toString()
                        existing = null
                    } else return@execution if (terminal.safetyTerminal)
                        MessageResult(MessageOutcome.NO_REPLY, "DURABLE_SAFETY_REJECTION")
                    else MessageResult(MessageOutcome.ALREADY_COMPLETED, "DURABLE_COMPLETION", terminal.segments.size)
                }
                if (request.resumeOnly && existing == null && continuedTaskId == null &&
                    (request.mode !is MessageMode.Generated || !data.hasPendingReply(scope, taskId)))
                    return@execution MessageResult(MessageOutcome.RETRYABLE, "RECOVERY_REQUIRES_ORIGINAL_TASK")
                if (existing != null && existing.state !in setOf(TaskState.PENDING, TaskState.FAILED))
                    return@execution MessageResult(MessageOutcome.RETRYABLE, "EXISTING_TASK_NOT_REPLAYED")
                // A failed model or draft write with no saved remainder cannot be
                // recovered by reading the chat again or issuing another model request.
                if (existing?.state == TaskState.FAILED && existing.segments.none { it.state == SegmentState.PREPARED })
                    return@execution MessageResult(MessageOutcome.RETRYABLE, "REMAINDER_CHECKPOINT_NOT_PROVEN",
                        existing.segments.count { it.state == SegmentState.CONFIRMED })
                val generated = (request.mode as? MessageMode.Generated)
                    ?.takeIf { existing == null || existing?.state == TaskState.PENDING }
                val freshIntake = existing == null && continuedTaskId == null && !request.resumeOnly
                val unread = generated?.unreadCount?.takeIf { freshIntake }
                val preview = generated?.latestIncomingPreview?.takeIf { freshIntake && unread == null }
                val initial = frame(auth, taskId,
                    if (existing?.state == TaskState.FAILED) "DRAFT_RECOVERY" else "INITIAL",
                    unread, preview, replyRequested = generated != null)
                    ?: return@execution MessageResult(MessageOutcome.IDENTITY_UNAVAILABLE, "LATEST_IDENTITY_NOT_PROVEN")
                // A positively classified nontext-only visit needs neither composer nor AI.
                if (generated != null && existing == null &&
                    (allUnreadNonText(initial.replyRows, unread) || initial.replySettled && replyTargets(initial.replyRows).isEmpty())
                ) {
                    if (!active(auth) || !runtime.isPageCurrent(auth, initial.page))
                        return@execution MessageResult(MessageOutcome.CANCELLED, "AUTH_REVOKED")
                    return@execution MessageResult(MessageOutcome.NO_REPLY,
                        if (initial.replySettled) "REPLY_RANGE_SETTLED" else "UNREAD_NON_TEXT_ONLY")
                }
                val mode = request.mode
                // A new fixed reply retains its original composer gate. Saved
                // drafts are checked at the actual continuation boundary below.
                if (generated == null && existing?.state != TaskState.FAILED && MomoComposer.resolve(initial.page) == null)
                    return@execution MessageResult(MessageOutcome.RETRYABLE, "COMPOSER_UNAVAILABLE")
                var context: List<ContextMessage> = emptyList()
                var replyTargetIndices: Set<Int> = emptySet()
                if (existing?.state != TaskState.FAILED) {
                    val targets = when (mode) {
                        is MessageMode.Fixed -> emptyList()
                        is MessageMode.Generated -> {
                            val selected = replyTargets(initial.replyRows)
                            if (selected.isEmpty())
                                return@execution MessageResult(MessageOutcome.RETRYABLE, "LATEST_UNREAD_TEXT_NOT_PROVEN")
                            val selectedTargets = selected.map {
                                BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision)
                            }
                            val ids = selectedTargets.mapTo(HashSet()) { it.messageId }
                            val stored = initial.context
                            context = if (mode.includeHistory && initial.existingContact) stored
                            else stored.filter { it.stableMessageId in ids }
                            replyTargetIndices = context.indices.filterTo(HashSet()) { index ->
                                val message = context[index]
                                message.direction == Direction.INCOMING &&
                                    selectedTargets.any {
                                        it.messageId == message.stableMessageId && it.revision == message.contentRevision
                                    }
                            }
                            if (replyTargetIndices.size != selectedTargets.size)
                                return@execution MessageResult(MessageOutcome.RETRYABLE, "CONTEXT_NOT_CURRENT")
                            selectedTargets
                        }
                    }
                    if (existing?.state == TaskState.PENDING && existing.request.replyTargets.toSet() != targets.toSet())
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "CONTEXT_NOT_CURRENT")
                    existing = data.enqueue(ReplyRequest(scope, taskId, targets), continuedTaskId)
                    taskId = checkNotNull(existing).request.taskId
                }
                // enqueue may bind this visit to an earlier canonical FAILED task.
                // Both direct historical entry and that alias use the SAME saved
                // checkpoint and resume path, never a second model request.
                val task = checkNotNull(existing)
                if (task.state == TaskState.SEND_UNKNOWN) return@execution recover(auth, taskId)
                if (task.safetyTerminal) return@execution MessageResult(MessageOutcome.NO_REPLY, "DURABLE_SAFETY_REJECTION")
                if (task.state == TaskState.COMPLETED)
                    return@execution MessageResult(MessageOutcome.ALREADY_COMPLETED, "DURABLE_COMPLETION", task.segments.size)
                val owner: String
                val segments: List<ReplySegment>
                if (task.state == TaskState.FAILED) {
                    confirmedCount = task.segments.count { it.state == SegmentState.CONFIRMED }
                    val remaining = task.segments.filter { it.state == SegmentState.PREPARED }
                    if (remaining.isEmpty() ||
                        remaining.any { it.originalText == null } ||
                        task.continuationBaseline?.rows != initial.baseline.rows ||
                        task.continuationProjection != initial.projection
                    )
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "REMAINDER_CHECKPOINT_NOT_PROVEN", confirmedCount)
                    if (!active(auth)) return@execution MessageResult(MessageOutcome.CANCELLED, "AUTH_REVOKED", confirmedCount)
                    if (MomoComposer.resolve(initial.page) == null)
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "COMPOSER_UNAVAILABLE", confirmedCount)
                    val resumed = data.resumeKnownFailure(scope, taskId, checkNotNull(task.claimId))
                    if (!resumed.acquired) return@execution MessageResult(MessageOutcome.IN_PROGRESS, "TASK_NOT_CLAIMED", confirmedCount)
                    owner = checkNotNull(resumed.task.claimId)
                    claim = owner
                    segments = resumed.task.segments.filter { it.state == SegmentState.PREPARED }
                } else {
                    // A PENDING alias must refer to the same frozen target versions.
                    if (mode is MessageMode.Generated && replyTargetIndices.map { index ->
                            val selected = context[index]
                            BaselineRow(checkNotNull(selected.stableMessageId), selected.contentRevision)
                        }.toSet() != task.request.replyTargets.toSet()
                    ) return@execution MessageResult(MessageOutcome.RETRYABLE, "CONTEXT_NOT_CURRENT")
                    if (!active(auth)) return@execution MessageResult(MessageOutcome.CANCELLED, "AUTH_REVOKED")
                    val acquired = data.claim(scope, taskId)
                    if (!acquired.acquired) return@execution MessageResult(MessageOutcome.IN_PROGRESS, "TASK_NOT_CLAIMED")
                    owner = checkNotNull(acquired.task.claimId)
                    claim = owner
                    var generation: ReplyTask.Generation? = null
                    val draft = when (mode) {
                        is MessageMode.Fixed -> listOf(mode.text)
                        is MessageMode.Generated -> {
                            val aiRequest = generationRequest(
                                auth, taskId, context.map {
                                    AiMessage(
                                        if (it.direction ==
                                            Direction.INCOMING
                                        ) AiRole.USER else AiRole.ASSISTANT,
                                        it.text, it.precedingText
                                    )
                                }, replyTargetIndices
                            )
                            // Observe the caller's actual generation wait, with no invented total deadline.
                            val waitId = { aiRequest.requestId }
                            runtime.reportWaitFact(auth, waitId, RuntimeFactKind.WAIT_STARTED,
                                { "AI_GENERATION_REQUESTED" to RuntimeFactOutcome.UNKNOWN }, waitObject = "AI_GENERATION")
                            var actual: AiResult? = null
                            val decision = try {
                                ai.generate(aiRequest).also { actual = it }
                            } finally {
                                runtime.reportWaitFact(auth, waitId, RuntimeFactKind.WAIT_ENDED, {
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
                                    reason to outcome
                                })
                            }
                            if (decision is AiResult.Failure) {
                                if (decision.code == AiError.SAFETY_BLOCKED &&
                                    (decision.blockedTargetIndices.isNotEmpty() || decision.attempts > 0)) {
                                    val inputRejected = decision.blockedTargetIndices.isNotEmpty()
                                    if (inputRejected && !replyTargetIndices.containsAll(decision.blockedTargetIndices))
                                        return@execution failKnown("AI_INVALID_TARGET_EVIDENCE", MessageOutcome.FAILED)
                                    val rejected = if (inputRejected) context.indices
                                        .filter { it in decision.blockedTargetIndices }
                                        .map { checkNotNull(context[it].stableMessageId) }
                                    else task.request.replyTargets.map { it.messageId }
                                    data.rejectGeneration(scope, taskId, owner,
                                        if (inputRejected) ReplyTask.Generation.INPUT_REJECTED
                                        else ReplyTask.Generation.SAFETY_REJECTED, rejected)
                                    claim = null
                                    return@execution MessageResult(MessageOutcome.NO_REPLY, "AI_SAFETY_REJECTED")
                                }
                                return@execution failKnown("AI_" + decision.code.name, MessageOutcome.FAILED)
                            }
                            decision as AiResult.Decision
                            generation = if (decision.localFallback) ReplyTask.Generation.LOCAL_FALLBACK
                                else ReplyTask.Generation.REMOTE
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
                            scope, taskId, owner, draft, initial.baseline, initial.projection, generation
                        ).segments
                }
                var expected = initial
                val generatedReply = request.mode is MessageMode.Generated
                for (segment in segments) {
                    val index = segment.index
                    val text = checkNotNull(segment.originalText)
                    val before = frame(auth, taskId, "BEFORE_INPUT", previous = expected) ?: return@execution failKnown("BEFORE_INPUT_UNAVAILABLE")
                    if (!before.matches(expected, generatedReply))
                        return@execution failKnown("CONVERSATION_CHANGED")
                    val editor = MomoComposer.resolve(before.page)?.editor
                        ?: return@execution failKnown("COMPOSER_UNAVAILABLE")
                    val prefix = text.take(segment.verifiedInputPrefix)
                    val verifiedPrefix = if (prefix.isEmpty()) "" else {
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
                    val ready = frame(auth, taskId, "BEFORE_SEND", previous = before) ?: return@execution failKnown("BEFORE_SEND_UNAVAILABLE")
                    if (!ready.matches(expected, generatedReply))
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
                    // Use the existing parser's detached native row facts, not another
                    // alignment, OCR request or durable side effect inside the guard.
                    val raw = MessageParser.parse(ready.page)
                    fun rowFacts(observed: MessageObservation) = observed.rows.map {
                        listOf(it.visualIdentity, it.contentRevision, it.direction, it.kind,
                            it.status, it.structureConfirmed, it.ocrRegion)
                    }
                    val baseline = rowFacts(raw)
                    // Native verified rows can be re-proven after unrelated content changes.
                    // Opaque content and admitted OCR pixels have no equivalent detached
                    // node proof: retain the prior revision restriction for that baseline.
                    val requiresOriginalRevision = raw.rows.any {
                        it.quality != ContentQuality.VERIFIED || it.ocrRegion != null
                    } || ready.observation.rows.any { it.ocrEvidence != null }
                    if (!input.matches(auth, ready.page, controls.editor, text))
                        return@execution failKnown("FINAL_INPUT_NOT_VERIFIED")
                    // Persist the pre-dispatch baseline before any platform submission.
                    dispatched = true
                    val ticket = data.reserveDispatch(scope, taskId, owner, index, text, action, ready.baseline)
                    if (!active(auth) || !input.matches(auth, ready.page, controls.editor, text)) {
                        data.confirmNotDispatched(ticket);
                        dispatched = false;
                        claim = null
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "FINAL_EVIDENCE_STALE", confirmedCount)
                    }
                    val step = ActionStep()
                    val gesture = try {
                        actionConsumer.submit(auth, ready.page, intent, step, controls.editor to text) { fresh ->
                            val proof = target.prove(fresh)
                            if (proof == null || proof.scope != scope || !proof.directChat || !proof.atLatest ||
                                requiresOriginalRevision && fresh.windowRevision != ready.page.windowRevision
                            ) null
                            else {
                                val current = MomoComposer.resolve(fresh)
                                val observed = MessageParser.parse(fresh)
                                if (current != null && current.editor == controls.editor &&
                                    observed.chatCandidate == raw.chatCandidate &&
                                    observed.status == raw.status && observed.listBounds == raw.listBounds &&
                                    rowFacts(observed) == baseline
                                ) current.send else null
                            }
                        }
                    } finally {
                        // The durable ticket and independent readback own subsequent send recovery.
                        actionConsumer.retire(step)
                    }
                    if (gesture == GestureStatus.NOT_DISPATCHED) {
                        data.confirmNotDispatched(ticket)
                        dispatched = false
                        claim = null
                        val reason = step.rejection?.let { "SUBMISSION_" + it.name } ?: "NOT_DISPATCHED"
                        return@execution MessageResult(MessageOutcome.RETRYABLE, reason, confirmedCount)
                    }
                    val verified = verifySend(auth, ticket, "AFTER_SEND")
                    if (verified == null) {
                        // The actual receipt-verification boundary owns the failure fact.
                        // Preserve cancellation as an unknown outcome rather than declaring a new fault.
                        runCatching {
                            runtime.reportPageFact(auth, "SEND_NOT_CONFIRMED",
                                if (active(auth)) RuntimeFactNature.FAULT else RuntimeFactNature.ANOMALY)
                        }
                        return@execution MessageResult(MessageOutcome.SEND_UNKNOWN, "SEND_NOT_CONFIRMED", confirmedCount)
                    }
                    val row = verified.second
                    data.confirm(
                        ticket,
                        SendReceipt(
                            ticket.dispatchId, checkNotNull(row.stableMessageId),
                            row.contentRevision, verified.first.confirmedText(row, ticket.textHash)
                        ),
                        verified.first.baseline, verified.first.projection
                    )
                    confirmedCount++;
                    dispatched = false
                    expected = verified.first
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
            // Storage owns its own failure declaration. Unexpected transaction execution
            // exceptions are reported here, before task cleanup or handoff.
            if (e !is ConversationDataException) {
                runCatching {
                    runtime.reportPageFact(auth, "MESSAGE_EXECUTION_EXCEPTION", RuntimeFactNature.FAULT)
                }
            }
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
            // Local safety refusals and recovery waits are not new faults. Input execution
            // owns its result and fault declaration; send verification reports at its boundary.
            val pageNature = when (result.reason) {
                "BEFORE_INPUT_UNAVAILABLE", "CONVERSATION_CHANGED", "BEFORE_SEND_UNAVAILABLE",
                "COORDINATES_UNAVAILABLE", "FINAL_EVIDENCE_STALE" -> RuntimeFactNature.NORMAL
                "LATEST_IDENTITY_NOT_PROVEN", "COMPOSER_UNAVAILABLE", "REMAINDER_CHECKPOINT_NOT_PROVEN",
                "LATEST_UNREAD_TEXT_NOT_PROVEN", "CONTEXT_NOT_CURRENT", "INPUT_CONTENT_CONFLICT",
                "SEND_CONTROL_UNAVAILABLE", "FINAL_INPUT_NOT_VERIFIED",
                "READ_ONLY_RECOVERY_UNCONFIRMED" -> RuntimeFactNature.ANOMALY
                else -> null
            }
            if (pageNature != null) {
                runCatching { runtime.reportPageFact(auth, result.reason, pageNature) }
            }
            // Report the actual result before the parent consumes it; handoff is a separate fact.
            runCatching {
                publishFact(result.outcome, result.reason) {
                    MessageFact(result.outcome, result.reason, messageHash(taskId),
                        auth.generation.value, messageHash(auth.token), auth.diagnosticScope)
                }
            }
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
        ticket: DispatchTicket,
        phase: String
    ): Pair<Frame, MessageEvidence>? {
        val baseline = ticket.baseline ?: return null
        var prior: MessageEvidence? = null
        var priorVersion = -1L
        repeat(3) { attempt ->
            if (!active(auth)) return null
            // Each receipt sample requires its own fresh observation and OCR.
            val fresh = frame(auth, ticket.taskId, phase, receiptSample = attempt + 1)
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
        val confirmed = verifySend(auth, ticket, "UNKNOWN_SEND_RECOVERY")
            ?: return MessageResult(MessageOutcome.SEND_UNKNOWN, "READ_ONLY_RECOVERY_UNCONFIRMED")
        val row = confirmed.second
        val task = data.confirm(
            ticket,
            SendReceipt(
                ticket.dispatchId, checkNotNull(row.stableMessageId),
                row.contentRevision, confirmed.first.confirmedText(row, ticket.textHash)
            ),
            confirmed.first.baseline, confirmed.first.projection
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
            is MessageMode.Generated -> task.request.replyTargets.isNotEmpty()
            is MessageMode.Fixed ->
                task.request.replyTargets.isEmpty() &&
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
            when (val read = runtime.refreshPage()) {
                is AccessibilityReadResult.Success -> read.value
                is AccessibilityReadResult.Partial -> read.value
                is AccessibilityReadResult.Rejected -> null
            }
        } catch (_: Exception) {
            null
        } ?: return result
        if (!target.parentMatches(page) || !runtime.isPageCurrent(auth, page)) return result
        val status = when (result.outcome) {
            MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED, MessageOutcome.NO_REPLY -> ChildResult.Status.COMPLETED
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
