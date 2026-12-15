package com.freedom.transactions.message

import android.os.Looper
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.ai.api.*
import com.freedom.conversation.api.*
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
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
 * Current message scope belongs to the message transaction; durable identities belong to the data owner. */
class ConversationProof(
    val scope: ConversationScope,
    val directChat: Boolean,
    val atLatest: Boolean,
    internal val structure: ChatPageStructure? = null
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

    class Generated(val includeHistory: Boolean) : MessageMode
}

class MessageRequest(
    val taskId: String,
    val mode: MessageMode,
    val resumeOnly: Boolean = false,
    val readOnlyRecovery: Boolean = false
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

/** A unique new outgoing occurrence must extend the admitted old tail.
 * Positively identified incoming occurrences may precede or follow it. */
internal fun newOutgoing(
    baseline: SendBaseline,
    after: List<MessageEvidence>,
    expectedHash: String,
    wrapped: Map<Int, String> = emptyMap()
): MessageEvidence? {
    val ids = after.map { it.stableMessageId ?: return null }
    if (ids.distinct().size != ids.size || after.any { it.direction == Direction.UNKNOWN }) return null
    val oldIds = baseline.rows.mapTo(HashSet()) { it.messageId }
    val count = after.takeWhile { it.stableMessageId in oldIds }.size
    val prefix = after.take(count)
    val added = after.drop(count)
    if (baseline.rows.isEmpty()) {
        if (after.size != 1) return null
    } else {
        if (prefix.isEmpty() || prefix.size > baseline.rows.size) return null
        val old = baseline.rows.takeLast(prefix.size)
        // Stable occurrence identity comes from the conversation data owner.
        // Preserve the exact tail and every old outgoing revision. A positively
        // admitted correction to an interior incoming occurrence must not hide
        // a later, independently proved physical send.
        if (prefix.zip(old).any { (fresh, prior) -> fresh.stableMessageId != prior.messageId }) return null
        fun exact(i: Int) = prefix[i].contentRevision == old[i].revision
        if (prefix.indices.any { i ->
                !exact(i) && !(i > 0 && i < prefix.lastIndex &&
                    prefix[i].direction == Direction.INCOMING && prefix[i].kind == Kind.TEXT &&
                    prefix[i].quality == Quality.VERIFIED && prefix[i].qualifiedText() != null &&
                    exact(i - 1) && exact(i + 1))
            }) return null
    }
    if (added.any { it.stableMessageId in oldIds }) return null
    val sent = added.filter { it.direction == Direction.OUTGOING }.singleOrNull() ?: return null
    if (added.any { it !== sent && it.direction != Direction.INCOMING }) return null
    val raw = sent.rawText ?: return null
    if (sent.kind !in setOf(Kind.TEXT, Kind.EMOJI) ||
        sent.quality != Quality.VERIFIED ||
        sent.projectionConfidence?.let { it < 0.80f } == true ||
        raw.isBlank() || raw.length > 2000 ||
        (messageHash(raw) != expectedHash && wrapped[sent.rowIndex]?.let(::messageHash) != expectedHash)
    ) return null
    return sent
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

/** Re-prove the old occurrence boundary at the final detached platform sample.
 * Geometry is not identity. A changed revision can extend a unique native tail,
 * but cannot substitute opaque evidence for a retained target or outgoing row. */
internal fun sendBoundaryCurrent(
    ready: MessageObservation,
    fresh: MessageObservation,
    targetRows: Set<Int>,
    sameRevision: Boolean
): Boolean {
    fun usable(sample: MessageObservation) = sample.chatCandidate && sample.listBounds != null &&
        sample.status in setOf(ObservationStatus.COMPLETE, ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED) &&
        (sample.rows.isEmpty() || sample.structurallyProvenSuffix.isNotEmpty())
    if (!usable(ready) || !usable(fresh)) return false
    val old = ready.structurallyProvenSuffix
    val current = fresh.structurallyProvenSuffix
    fun facts(row: MessageRow) = listOf(row.direction, row.directionEvidence, row.kind,
        row.contentRevision, row.rawText, row.status, row.quality, row.structureConfirmed, row.ocrRegion != null)
    fun nativeVerified(row: MessageRow) = row.quality == ContentQuality.VERIFIED &&
        row.ocrRegion == null && !row.rawText.isNullOrBlank()
    val oldFacts = old.map(::facts)
    val currentFacts = current.map(::facts)
    if (sameRevision && ready.listBounds == fresh.listBounds && ready.status == fresh.status &&
        oldFacts == currentFacts && old.zip(current).all { (a, b) ->
            nativeVerified(a) || a.visualIdentity == b.visualIdentity && a.ocrRegion == b.ocrRegion
        }) return true
    if (old.isEmpty()) return current.isEmpty()
    if (!nativeVerified(old.last())) return false
    val tail = oldFacts.last()
    if (oldFacts.count { it == tail } != 1 || currentFacts.count { it == tail } != 1) return false
    val count = currentFacts.indexOf(tail) + 1
    if (count > old.size) return false
    val retained = old.takeLast(count)
    val observed = current.take(count)
    val retainedFacts = oldFacts.takeLast(count)
    fun exact(i: Int) = retainedFacts[i] == currentFacts[i]
    fun nativeAnchor(i: Int) = exact(i) && nativeVerified(retained[i]) && nativeVerified(observed[i])
    // Only a positively bracketed, native, unrelated incoming text correction
    // can differ inside the necessary tail. Never treat a target revision,
    // opaque body, an old outgoing change or missing occurrence as harmless.
    if (retained.indices.any { i ->
            val a = retained[i]
            val b = observed[i]
            !exact(i) && !(i > 0 && i < retained.lastIndex &&
                a.direction == MessageDirection.INCOMING && b.direction == MessageDirection.INCOMING &&
                a.directionEvidence == b.directionEvidence && a.rowIndex !in targetRows &&
                a.kind == MessageKind.TEXT && b.kind == MessageKind.TEXT &&
                nativeVerified(a) && nativeVerified(b) && nativeAnchor(i - 1) && nativeAnchor(i + 1))
        }) return false
    if (current.drop(count).any { it.direction != MessageDirection.INCOMING }) return false
    return retained.none {
        (it.direction == MessageDirection.OUTGOING || it.rowIndex in targetRows) && !nativeVerified(it)
    }
}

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

/** The current ordered formal-message suffix is the only fresh reply range.
 * Without an outgoing boundary, use the entire suffix only if the conversation starts here.
 * Null means unproved; an empty proved range means no fresh candidates. */
internal fun currentReplyRange(
    rows: List<MessageEvidence>,
    atStart: Boolean
): List<MessageEvidence>? {
    val boundary = rows.indexOfLast { it.direction == Direction.OUTGOING }
    if (boundary < 0 && !atStart) return null
    return rows.drop(boundary + 1).takeIf { tail -> tail.all { it.direction == Direction.INCOMING } }
}

/** Shared, same-page child transaction. No list navigation, main admission, scheduler or new
 * authorization. A parent creates this instance and authorizes it through PublicRuntime. */
interface MessageTransaction : RuntimeTransaction {
    fun execute(auth: ChildAuthorization, request: MessageRequest): MessageResult
    fun resultFor(auth: ChildAuthorization): MessageResult?
}

fun createMessageTransaction(
    runtime: PublicRuntime,
    accessibility: AccessibilityClient,
    gestureTool: GestureApi,
    input: TextInput,
    ai: AiReplyGenerator,
    data: ConversationReplies,
    ocr: OcrRecognition,
    target: MessageTarget,
    uiSink: ((MessageFact) -> Unit)? = null,
    observe: ((MessageFact) -> Unit)? = null
): MessageTransaction = MessageTransactionImpl(runtime, accessibility, gestureTool, input, ai, data, ocr, target, uiSink, observe = observe)

internal class MessageTransactionImpl(
    private val runtime: PublicRuntime,
    private val accessibility: AccessibilityClient,
    private val gestureTool: GestureApi,
    private val input: TextInput,
    private val ai: AiReplyGenerator,
    private val data: ConversationReplies,
    private val ocr: OcrRecognition,
    private val target: MessageTarget,
    private val uiSink: ((MessageFact) -> Unit)? = null,
    private val samplingPause: (Long) -> Unit = { Thread.sleep(it) },
    private val observe: ((MessageFact) -> Unit)? = null
) : MessageTransaction {
    override val id = "message-" + UUID.randomUUID()
    override val needsPageText = true
    private val scope = target.scope


    private val running = AtomicBoolean(false)

    private val actionConsumer = TransactionAction(accessibility, gestureTool)

    private class Handoff(
        val auth: ChildAuthorization,
        val result: MessageResult
    )

    @Volatile private var handoff: Handoff? = null

    override fun confirmsScopedPage(page: PageSnapshot): Boolean =
        if (handoff == null) target.matches(page) else target.parentMatches(page)

    private class Frame(
        val page: PageSnapshot,
        val latest: LatestObservation,
        val observation: MessageObservation,
        val currentRange: List<MessageEvidence>?
    ) {
        val rows get() = latest.rows
        val context get() = latest.context
        val existingContact get() = latest.existingContact
        val replyRows get() = latest.replyRows
        val replySettled get() = latest.replySettled
        val baseline by lazy { SendBaseline(rows.map { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) }) }
        /** Only the actual new outgoing receipt row needs wrapped-text reconstruction. */
        fun independentlyObserved(row: MessageEvidence): Boolean =
            observation.rows.singleOrNull { it.rowIndex == row.rowIndex }?.let {
                it.direction == MessageDirection.OUTGOING && !it.recognitionReused
            } == true

        fun wrappedText(row: MessageEvidence): String? {
            val actual = observation.rows.singleOrNull { it.rowIndex == row.rowIndex } ?: return null
            if (actual.direction != MessageDirection.OUTGOING || actual.kind != MessageKind.TEXT ||
                actual.quality != ContentQuality.VERIFIED || actual.projectionStatus != ProjectionStatus.COMPLETE ||
                !actual.structureConfirmed || actual.ocrRegion == null) return null
            return verifiedWrappedText(actual.rawText, actual.textProjection, actual.ocrEvidence)
        }
    }

    private fun active(auth: ChildAuthorization) =
        !Thread.currentThread().isInterrupted &&
            auth.owner == id &&
            target.scope == scope &&
            runtime.isCurrent(auth)

    private fun pageCurrent(auth: ChildAuthorization, page: PageSnapshot) =
        active(auth) && page.isCurrent(accessibility.status())

    private fun pause() {
        samplingPause(Random.nextLong(500, 701))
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
        freshIntake: Boolean = false,
        replyRequested: Boolean = false,
        previous: Frame? = null,
        receiptSample: Int? = null,
        receiptBoundary: MessageObservation? = null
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
        // Reuse the actual frame only while its platform facts and this task remain current.
        if (receiptSample == null && previous != null && active(auth) && pageCurrent(auth, previous.page)) {
            fact?.invoke("FRAME_REUSED", 0, previous.page, null)
            return previous
        }
        // Detached recognition evidence belongs to this one bounded frame call.
        // The newest completed observation may supply pixels-based reuse even if
        // the page was invalidated before binding/alignment. It never grants write
        // authority. Independent receipt samples reuse only positively matched incoming pixels.
        var recognitionSource = previous?.observation
        var admitted = previous?.latest.takeIf { receiptSample == null }
        var lastSampleVersion = previous?.page?.version.takeIf { receiptSample != null }
        repeat(3) { attempt ->
            val number = attempt + 1
            if (!active(auth)) {
                fact?.invoke("FRAME_AUTH_NOT_CURRENT", number, null, null)
                return null
            }
            var page: PageSnapshot? = null
            val rejection = run attemptResult@{
                val read = accessibility.readPage(includeText = true)
                val current = when (read) {
                    is AccessibilityReadResult.Success -> read.value
                    is AccessibilityReadResult.Partial -> read.value.takeIf { pageCurrent(auth, it) }
                        ?: return@attemptResult "FRAME_PARTIAL_" + read.reason.name
                    is AccessibilityReadResult.Rejected -> return@attemptResult "FRAME_READ_" + read.reason.name
                }
                page = current
                val independent = lastSampleVersion?.let { current.version > it } ?: true
                if (independent) lastSampleVersion = current.version
                val proof = target.prove(current) ?: return@attemptResult "FRAME_TARGET_UNPROVEN"
                if (!proof.atLatest) return@attemptResult "FRAME_NOT_LATEST"
                if (proof.scope != scope) return@attemptResult "BIND_SCOPE_MISMATCH"
                if (!proof.directChat) return@attemptResult "BIND_NOT_DIRECT_CHAT"
                if (!independent || !pageCurrent(auth, current)) return@attemptResult "FRAME_STALE_BEFORE_PARSE"
                val observed = MessageParser.parse(current, accessibility, ocr, recognitionScope = auth,
                    diagnosticScope = { auth.diagnosticWaitScope }, previous = recognitionSource,
                    onRecognition = fact?.let { report -> { row: Int, reason: String -> report(reason, number, current, row) } },
                    reuseIncomingOnly = receiptSample != null, receiptBoundary = receiptBoundary,
                    structure = proof.structure) { active(auth) }
                if (observed.ocrStatus !in setOf(OcrBatchStatus.STALE, OcrBatchStatus.FAILED) &&
                    observed.status in setOf(ObservationStatus.COMPLETE, ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED)
                ) {
                    recognitionSource = observed
                }
                if (!pageCurrent(auth, current)) return@attemptResult "FRAME_STALE_AFTER_PARSE"
                var bindRejection = "FRAME_BIND_REJECTED"
                val raw = bindObservation(
                    observed, proof, scope,
                    UUID.randomUUID().toString(), System.currentTimeMillis()
                ) { bindRejection = it } ?: return@attemptResult bindRejection
                val currentRange = if (freshIntake) currentReplyRange(raw,
                    proof.structure?.atStart == true && raw.size == observed.rows.size) else null
                if (!pageCurrent(auth, current)) return@attemptResult "FRAME_STALE_BEFORE_ALIGN"
                // Initial intake and independent receipt samples have no admitted
                // continuation. Pre-input and pre-send may instead consume the
                // original data owner's positively revalidated result.
                val evidence = data.reconcileLatest(scope, raw,
                    replyRowIndices = currentRange?.mapTo(HashSet()) { it.rowIndex },
                    replyRequested = replyRequested, admitted = admitted,
                    replyTaskId = taskId.takeIf { replyRequested })
                    ?: return@attemptResult "FRAME_ALIGNMENT_REJECTED"
                // A saved result remains data even when its page is subsequently
                // invalidated. Do not reuse reply selection or receipt evidence
                // as an independent confirmation of another sample.
                if (!replyRequested && receiptSample == null) admitted = evidence
                fact?.invoke(when {
                    evidence.reused -> "FRAME_MESSAGES_REUSED"
                    evidence.rows.any { it.stableMessageId == null } || evidence.rows.isEmpty() -> "FRAME_CURRENT_ONLY"
                    else -> "FRAME_MESSAGES_ALIGNED"
                }, number, current, null)
                if (!pageCurrent(auth, current)) return@attemptResult "FRAME_STALE_AFTER_ALIGN"
                fact?.invoke("FRAME_READY", number, current, null)
                return Frame(current, evidence, observed, currentRange)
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
                if (request.readOnlyRecovery) {
                    if (existing?.state != TaskState.SEND_UNKNOWN)
                        return@execution MessageResult(MessageOutcome.NO_REPLY, "NO_UNKNOWN_RESERVATION")
                    val recovered = recover(auth, taskId)
                    return@execution if (recovered.reason == "RECOVERY_REMAINDER_READY")
                        MessageResult(MessageOutcome.NO_REPLY, "INTERCEPTED_REMAINDER", recovered.confirmedSegments)
                    else recovered
                }
                if (existing != null && !sameRequest(existing, request.mode))
                    return@execution MessageResult(MessageOutcome.FAILED, "TASK_ID_CONFLICT")
                if (existing?.state == TaskState.INTERCEPTED)
                    return@execution MessageResult(MessageOutcome.NO_REPLY, "DURABLE_INTERCEPTION_TERMINATION")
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
                val freshIntake = generated != null && existing == null && continuedTaskId == null && !request.resumeOnly
                val initial = frame(auth, taskId,
                    if (existing?.state == TaskState.FAILED) "DRAFT_RECOVERY" else "INITIAL",
                    freshIntake = freshIntake, replyRequested = generated != null)
                    ?: return@execution MessageResult(MessageOutcome.IDENTITY_UNAVAILABLE, "LATEST_IDENTITY_NOT_PROVEN")
                // A proved empty/nontext current range is normal, not missing unread text.
                // Existing obligations keep their original recovery/settlement path.
                if (generated != null && existing == null &&
                    (initial.replySettled && replyTargets(initial.replyRows).isEmpty() ||
                        freshIntake && initial.currentRange?.all { it.nonReplyMedia } == true &&
                        initial.replyRows.all { it.nonReplyMedia } && !data.hasPendingReply(scope, taskId))
                ) {
                    if (!active(auth) || !pageCurrent(auth, initial.page))
                        return@execution MessageResult(MessageOutcome.CANCELLED, "AUTH_REVOKED")
                    return@execution MessageResult(MessageOutcome.NO_REPLY,
                        if (initial.replySettled) "REPLY_RANGE_SETTLED" else "CURRENT_RANGE_NO_TEXT")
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
                            if (selected.isEmpty() &&
                                initial.currentRange?.any { it.qualifiedText() != null } == true &&
                                initial.rows.any { it.stableMessageId == null })
                                return@execution MessageResult(MessageOutcome.IDENTITY_UNAVAILABLE, "LATEST_IDENTITY_NOT_PROVEN")
                            if (selected.isEmpty())
                                return@execution MessageResult(MessageOutcome.RETRYABLE, when {
                                    freshIntake && initial.currentRange == null -> "CURRENT_REPLY_RANGE_UNPROVEN"
                                    initial.currentRange?.any { it.qualifiedText() != null } == true -> "CONTEXT_NOT_CURRENT"
                                    else -> "CURRENT_TEXT_NOT_PROVEN"
                                })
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
                if (task.state == TaskState.INTERCEPTED)
                    return@execution MessageResult(MessageOutcome.NO_REPLY, "DURABLE_INTERCEPTION_TERMINATION")
                if (task.safetyTerminal) return@execution MessageResult(MessageOutcome.NO_REPLY, "DURABLE_SAFETY_REJECTION")
                if (task.state == TaskState.COMPLETED)
                    return@execution MessageResult(MessageOutcome.ALREADY_COMPLETED, "DURABLE_COMPLETION", task.segments.size)
                val owner: String
                val segments: List<ReplySegment>
                val draftProjection: String
                if (task.state == TaskState.FAILED) {
                    confirmedCount = task.segments.count { it.state == SegmentState.CONFIRMED }
                    val remaining = task.segments.filter { it.state == SegmentState.PREPARED }
                    val checkpoint = task.continuationBaseline
                    if (remaining.isEmpty() || remaining.any { it.originalText == null } ||
                        checkpoint == null || task.continuationProjection == null)
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "REMAINDER_CHECKPOINT_NOT_PROVEN", confirmedCount)
                    draftProjection = data.draftBasis(scope, taskId, checkpoint)
                        ?: return@execution MessageResult(MessageOutcome.RETRYABLE, "REMAINDER_CHECKPOINT_NOT_PROVEN", confirmedCount)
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
                    draftProjection = data.draftBasis(scope, taskId, initial.baseline)
                        ?: return@execution failKnown("CONTEXT_NOT_CURRENT")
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
                            scope, taskId, owner, draft, initial.baseline, draftProjection, generation
                        ).segments
                }
                var expected = initial
                for (segment in segments) {
                    val index = segment.index
                    val text = checkNotNull(segment.originalText)
                    val before = frame(auth, taskId, "BEFORE_INPUT", previous = expected) ?: return@execution failKnown("BEFORE_INPUT_UNAVAILABLE")
                    if (data.draftBasis(scope, taskId, expected.baseline) != draftProjection)
                        return@execution failKnown("CONVERSATION_CHANGED")
                    val editor = MomoComposer.resolve(before.page)?.editor
                        ?: return@execution failKnown("COMPOSER_UNAVAILABLE")
                    val prefix = text.take(segment.verifiedInputPrefix)
                    val verifiedPrefix = if (prefix.isEmpty()) "" else {
                        when {
                            input.matches(before.page, editor, prefix) { !active(auth) } -> prefix
                            input.matches(before.page, editor, "") { !active(auth) } -> ""
                            else -> return@execution failKnown("INPUT_CONTENT_CONFLICT")
                        }
                    }
                    val entered = input.enter(
                        text, expectedPrefix = verifiedPrefix,
                        seed = segment.inputSeed, diagnosticScope = auth.diagnosticWaitScope,
                        isCancelled = { !active(auth) }
                    ) { page ->
                        if (target.matches(page)) MomoComposer.resolve(page)?.editor else null
                    }
                    if (entered.confirmedUtf16Length > 0)
                        data.recordInputProgress(scope, taskId, owner, index, entered.confirmedUtf16Length)
                    if (entered.status != InputStatus.COMPLETE)
                        return@execution failKnown("INPUT_" + entered.status.name)
                    val ready = frame(auth, taskId, "BEFORE_SEND", previous = before) ?: return@execution failKnown("BEFORE_SEND_UNAVAILABLE")
                    if (data.draftBasis(scope, taskId, before.baseline) != draftProjection)
                        return@execution failKnown("CONVERSATION_CHANGED")
                    val controls = MomoComposer.resolve(ready.page) ?: return@execution failKnown("COMPOSER_UNAVAILABLE")
                    val button = controls.send ?: return@execution failKnown("SEND_CONTROL_UNAVAILABLE")
                    val coordinates = gestureTool.coordinates() ?: return@execution failKnown("COORDINATES_UNAVAILABLE")
                    val rect = ScreenRect(button.left, button.top, button.right, button.bottom)
                    val action = UUID.randomUUID().toString()
                    val intent = GestureIntentRequest(
                        action, GestureIntent.Tap(rect, rect, Random.nextLong(80, 121)),
                        GestureExecutionContext(coordinates), "message-send"
                    )
                    // Final locator re-proves the occurrence boundary and editor/button.
                    // No OCR or persistence inside the actual request's action guard.
                    val raw = ready.observation.nativeObservation
                    val targetIds = task.request.replyTargets.mapTo(HashSet()) { it.messageId }
                    val targetRows = ready.rows.filter { it.stableMessageId in targetIds }.mapTo(HashSet()) { it.rowIndex }
                    if (!input.matches(ready.page, controls.editor, text, isCancelled = { !active(auth) }))
                        return@execution failKnown("FINAL_INPUT_NOT_VERIFIED")
                    // Persist the pre-dispatch baseline before any platform submission.
                    dispatched = true
                    val ticket = data.reserveDispatch(scope, taskId, owner, index, text, action, ready.baseline)
                    if (!active(auth) || !input.matches(ready.page, controls.editor, text, isCancelled = { !active(auth) })) {
                        data.confirmNotDispatched(ticket);
                        dispatched = false;
                        claim = null
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "FINAL_EVIDENCE_STALE", confirmedCount)
                    }
                    val step = ActionStep()
                    val gesture = try {
                        actionConsumer.submit({ active(auth) }, ready.page, intent, step,
                            verifyDraft = { fresh -> input.matches(fresh, controls.editor, text, isCancelled = { !active(auth) }) }
                        ) { fresh ->
                            val proof = target.prove(fresh)
                            if (proof == null || proof.scope != scope || !proof.directChat || !proof.atLatest) null
                            else {
                                val current = MomoComposer.resolve(fresh)
                                if (current != null && current.editor == controls.editor &&
                                    (fresh === ready.page || sendBoundaryCurrent(raw, MessageParser.parse(fresh), targetRows,
                                        fresh.sampledStatus.windowRevision == ready.page.sampledStatus.windowRevision))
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
                        val reason = when (step.rejection) {
                            ActionStep.Reason.SUBMISSION_REJECTED -> "SUBMISSION_REJECTED"
                            null -> "NOT_DISPATCHED"
                            else -> "SUBMISSION_" + step.rejection!!.name
                        }
                        return@execution MessageResult(MessageOutcome.RETRYABLE, reason, confirmedCount)
                    }
                    val verified = verifySend(auth, ticket, "AFTER_SEND", ready)
                    if (verified == null) {
                        // The actual receipt-verification boundary owns the failure fact.
                        // Preserve cancellation as an unknown outcome rather than declaring a new fault.
                        runCatching {
                            runtime.reportPageFact(auth, "SEND_NOT_CONFIRMED",
                                if (active(auth)) RuntimeFactNature.FAULT else RuntimeFactNature.ANOMALY)
                        }
                        return@execution MessageResult(MessageOutcome.SEND_UNKNOWN, "SEND_NOT_CONFIRMED", confirmedCount)
                    }
                    data.confirm(ticket, verified.second, verified.first.baseline, draftProjection)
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
                "COORDINATES_UNAVAILABLE", "FINAL_EVIDENCE_STALE", "CURRENT_REPLY_RANGE_UNPROVEN" -> RuntimeFactNature.NORMAL
                "LATEST_IDENTITY_NOT_PROVEN", "COMPOSER_UNAVAILABLE", "REMAINDER_CHECKPOINT_NOT_PROVEN",
                "CURRENT_TEXT_NOT_PROVEN", "CONTEXT_NOT_CURRENT", "INPUT_CONTENT_CONFLICT",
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
        phase: String,
        previous: Frame? = null
    ): Pair<Frame, SendReceipt>? {
        val baseline = ticket.baseline ?: return null
        val oldIds = baseline.rows.mapTo(HashSet()) { it.messageId }
        var prior: MessageEvidence? = null
        var priorVersion = -1L
        var recognition = previous
        repeat(3) { attempt ->
            if (!active(auth)) return null
            // The fixed pre-dispatch boundary, never the preceding receipt
            // sample, delimits old rows eligible for exact-pixel reuse.
            val fresh = frame(auth, ticket.taskId, phase, previous = recognition, receiptSample = attempt + 1,
                receiptBoundary = previous?.observation)
            val controls = fresh?.let { MomoComposer.resolve(it.page) }
            val possible = fresh?.rows?.filter { it.direction == Direction.OUTGOING && it.stableMessageId !in oldIds }
                ?.singleOrNull()
            val wrapped = if (possible != null && possible.rawText?.let(::messageHash) != ticket.textHash)
                fresh?.wrappedText(possible)?.let { mapOf(possible.rowIndex to it) }.orEmpty() else emptyMap()
            val candidate = if (fresh != null && controls != null && possible != null &&
                fresh.independentlyObserved(possible) && input.matches(fresh.page, controls.editor, "", isCancelled = { !active(auth) })
            ) newOutgoing(baseline, fresh.rows, ticket.textHash, wrapped) else null
            if (candidate != null && fresh != null &&
                prior?.stableMessageId == candidate.stableMessageId &&
                prior?.contentRevision == candidate.contentRevision &&
                fresh.page.version != priorVersion
            ) {
                val text = candidate.rawText?.takeIf { messageHash(it) == ticket.textHash }
                    ?: checkNotNull(wrapped[candidate.rowIndex])
                return fresh to SendReceipt(ticket.dispatchId, checkNotNull(candidate.stableMessageId),
                    candidate.contentRevision, text)
            }
            prior = candidate
            priorVersion = fresh?.page?.version ?: -1L
            recognition = fresh ?: recognition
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
        // Resolve the receipt even if the original draft basis is now invalid.
        // Never replace an invalid saved basis with the current projection.
        val original = data.task(scope, taskId)?.continuationProjection
        val basis = if (original == null) null
            else data.draftBasis(scope, taskId, confirmed.first.baseline) ?: original
        val task = data.confirm(ticket, confirmed.second,
            confirmed.first.baseline.takeIf { basis != null }, basis)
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
            when (val read = accessibility.readPage(includeText = true)) {
                is AccessibilityReadResult.Success -> read.value
                is AccessibilityReadResult.Partial -> read.value
                is AccessibilityReadResult.Rejected -> null
            }
        } catch (_: Exception) {
            null
        } ?: return result
        if (!target.parentMatches(page) || !pageCurrent(auth, page)) return result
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
