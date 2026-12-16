package com.freedom.transactions.message

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.os.Looper
import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import com.freedom.transactions.page.MOMO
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
    fun matches(page: AccessibilityNodeInfo): Boolean

    /** Return the slot on the actual parent page even when message/identity evidence is incomplete. */
    fun parentMatches(page: AccessibilityNodeInfo): Boolean = matches(page)

    /** Implies matches(page); verified contact and direct conversation, with actual latest-position evidence. */
    fun prove(page: AccessibilityNodeInfo): ConversationProof?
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
    val returnedToParent: Boolean = false,
    val finished: Boolean = returnedToParent || outcome == MessageOutcome.CANCELLED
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
    val rowIndex: Int? = null,
    val nature: String? = null,
    val waitId: String? = null,
    val waitStarted: Boolean? = null,
    val waitOutcome: String? = null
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
 * Geometry is not identity. A fresh observation can extend a unique native tail,
 * but cannot substitute opaque evidence for a retained target or outgoing row. */
internal fun sendBoundaryCurrent(
    ready: MessageObservation,
    fresh: MessageObservation,
    targetRows: Set<Int>
): Boolean {
    fun usable(sample: MessageObservation) = sample.ocrStatus != OcrBatchStatus.STALE &&
        sample.chatCandidate && sample.listBounds != null &&
        sample.status in setOf(ObservationStatus.COMPLETE, ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED) &&
        (sample.rows.isEmpty() || sample.structurallyProvenSuffix.isNotEmpty())
    if (!usable(ready) || !usable(fresh)) return false
    val old = ready.structurallyProvenSuffix
    val current = fresh.structurallyProvenSuffix
    fun facts(row: MessageRow) = listOf(row.direction, row.directionEvidence, row.kind,
        row.contentRevision, row.rawText, row.status, row.quality, row.structureConfirmed,
        row.ocrRegion != null, row.projectionStatus, row.textProjection)
    fun nativeVerified(row: MessageRow) = row.quality == ContentQuality.VERIFIED &&
        row.ocrRegion == null && !row.rawText.isNullOrBlank()
    fun proved(a: MessageRow, b: MessageRow) =
        nativeVerified(a) && nativeVerified(b) ||
            a.quality == ContentQuality.VERIFIED && b.quality == ContentQuality.VERIFIED &&
            !a.rawText.isNullOrBlank() && MessageParser.sameVerifiedCrop(a, b)
    fun same(a: MessageRow, b: MessageRow) =
        facts(a) == facts(b) && (a.ocrRegion == null && b.ocrRegion == null ||
            MessageParser.sameVerifiedCrop(a, b))
    val oldFacts = old.map(::facts)
    val currentFacts = current.map(::facts)
    if (ready.listBounds == fresh.listBounds && ready.status == fresh.status &&
        oldFacts == currentFacts && old.zip(current).all { (a, b) -> proved(a, b) }) return true
    if (old.isEmpty()) return current.isEmpty()
    val tail = oldFacts.last()
    if (oldFacts.count { it == tail } != 1 || currentFacts.count { it == tail } != 1) return false
    val count = currentFacts.indexOf(tail) + 1
    if (count > old.size) return false
    val retained = old.takeLast(count)
    val observed = current.take(count)
    if (!proved(old.last(), observed.last())) return false
    fun exact(i: Int) = same(retained[i], observed[i])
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
    return retained.indices.none { i ->
        val row = retained[i]
        (row.direction == MessageDirection.OUTGOING || row.rowIndex in targetRows) &&
            !proved(row, observed[i])
    } && targetRows.all { index -> retained.any { it.rowIndex == index } }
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

/** Same-page visit. The direct caller supplies a task and its actual stop condition. */
interface MessageTransaction {
    fun execute(live: () -> Boolean, request: MessageRequest, entryFact: AccessibilityNodeInfo?): MessageResult
}

fun createMessageTransaction(
    sessionGeneration: Long,
    service: AccessibilityService,
    gestureTool: GestureApi,
    input: TextInput,
    ai: AiReplyGenerator,
    data: ConversationReplies,
    ocr: OcrRecognition,
    target: MessageTarget,
    uiSink: ((MessageFact) -> Unit)? = null,
    observation: Observation? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    diagnosticRoundScope: String? = null
): MessageTransaction = MessageTransactionImpl(sessionGeneration, service, gestureTool, input, ai, data, ocr, target, uiSink, observation = observation, observeAction = observeAction, diagnosticRoundScope = diagnosticRoundScope)

internal class MessageTransactionImpl(
    private val sessionGeneration: Long,
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val input: TextInput,
    private val ai: AiReplyGenerator,
    private val data: ConversationReplies,
    private val ocr: OcrRecognition,
    private val target: MessageTarget,
    private val uiSink: ((MessageFact) -> Unit)? = null,
    private val samplingPause: (Long) -> Unit = { Thread.sleep(it) },
    private val observation: Observation? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    diagnosticRoundScope: String? = null
) : MessageTransaction {
    val id = "message-" + UUID.randomUUID()
    private val diagnosticScope = diagnosticRoundScope?.let { "$it/${messageHash(id)}" }
        ?: "transaction/$sessionGeneration/${messageHash(id)}"
    private val scope = target.scope


    private val running = AtomicBoolean(false)

    private val actionConsumer = TransactionAction(service, gestureTool, origin = { messageHash(id) }, observeAction = observeAction,
        observation = observation, observationOrigin = parseRoundScope(diagnosticScope))

    // Keep the computed outcome while the caller supplies valid parent-page evidence; never send again.
    @Volatile private var completed: MessageResult? = null

    private class Frame(
        val page: AccessibilityNodeInfo,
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

    private fun active(live: () -> Boolean) =
        !Thread.currentThread().isInterrupted && live() && target.scope == scope

    // Only the current synchronous decision owns a root. Older Frame values
    // contribute detached alignment and OCR evidence, never another node read.
    private var currentRoot: AccessibilityNodeInfo? = null

    @Suppress("DEPRECATION")
    private fun releaseRoot() {
        val root = currentRoot
        currentRoot = null
        root?.recycle()
    }

    @Suppress("DEPRECATION")
    private fun readRoot(live: () -> Boolean): AccessibilityNodeInfo? {
        releaseRoot()
        if (!active(live)) return null
        val root = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            if (!pageCurrent(live, root)) return null
            currentRoot = root
            retained = true
            return root
        } finally { if (!retained) root.recycle() }
    }

    @Suppress("DEPRECATION")
    private fun activeBounds(page: AccessibilityNodeInfo): Rect? {
        if (page.packageName?.toString() != MOMO) return null
        val window = page.window ?: return null
        return try {
            if (window.id != page.windowId || !window.isActive) null
            else Rect().also { window.getBoundsInScreen(it) }.takeUnless { it.isEmpty }
        } finally { window.recycle() }
    }

    private fun pageCurrent(live: () -> Boolean, page: AccessibilityNodeInfo) =
        active(live) && activeBounds(page) != null

    @Suppress("DEPRECATION")
    private fun targetCurrent(live: () -> Boolean, windowId: Int): Boolean {
        if (!active(live)) return false
        val root = service.rootInActiveWindow ?: return false
        return try { root.windowId == windowId && pageCurrent(live, root) && target.matches(root) }
        finally { root.recycle() }
    }

    private fun composerPresent(page: AccessibilityNodeInfo) =
        MomoComposer.resolve(page)?.use { true } == true

    /** The task obtains actual pixels only for a proved OCR requirement.
     * Match the relevant native message evidence across capture, not a page revision. */
    @Suppress("DEPRECATION")
    private fun observeMessages(
        live: () -> Boolean, page: AccessibilityNodeInfo, previous: MessageObservation?,
        onRecognition: ((Int, String) -> Unit)?, reuseIncomingOnly: Boolean,
        receiptBoundary: MessageObservation?,
        reuseOnly: Boolean = false
    ): MessageObservation? {
        val native = MessageParser.parse(page)
        if (native.structurallyProvenSuffix.none { it.status == RowStatus.OCR_REQUIRED && it.ocrRegion != null } ||
            native.status !in setOf(ObservationStatus.COMPLETE, ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED))
            return native
        val windowBounds = activeBounds(page) ?: return null
        val windowId = page.windowId
        fun current() = active(live) && activeBounds(page) == windowBounds
        fun sameContent(): Boolean {
            if (!current()) return false
            val fresh = service.rootInActiveWindow ?: return false
            return try {
                val proof = target.prove(fresh)
                if (fresh.windowId != windowId || activeBounds(fresh) != windowBounds ||
                    proof == null || proof.scope != scope || !proof.directChat || !proof.atLatest) false
                else {
                    val actual = MessageParser.parse(fresh)
                    fun facts(o: MessageObservation) = o.rows.map {
                        listOf(it.rowIndex, it.rowBounds, it.bubbleBounds, it.avatarBounds, it.direction,
                            it.kind, it.status, it.quality, it.contentRevision, it.rawText, it.ocrRegion, it.structureConfirmed)
                    }
                    actual.status == native.status && actual.listBounds == native.listBounds &&
                        facts(actual) == facts(native)
                }
            } finally { fresh.recycle() }
        }
        fun complete(image: Bitmap?, source: Rect, isolated: Boolean) =
            MessageParser.complete(native, image, source, isolated, ocr, this, { diagnosticScope },
                previous, onRecognition, reuseIncomingOnly, receiptBoundary, reuseOnly, ::current)
        if (Build.VERSION.SDK_INT < 30) return complete(null, windowBounds, false)
        if (!sameContent()) return null
        val isolated = Build.VERSION.SDK_INT >= 34
        val display = if (isolated) null else
            service.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
                ?.let { DisplayMetrics().also(it::getRealMetrics) }
        if (!isolated && display == null) return complete(null, windowBounds, false)
        val future = CompletableFuture<AccessibilityService.ScreenshotResult>()
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                if (!future.complete(result)) result.hardwareBuffer.close()
            }
            override fun onFailure(errorCode: Int) {
                future.completeExceptionally(IllegalStateException("SCREENSHOT_" + errorCode))
            }
        }
        val requestedAt = SystemClock.uptimeMillis()
        val shot = try {
            if (!current()) return null
            if (isolated) service.takeScreenshotOfWindow(windowId, Executor { it.run() }, callback)
            else service.takeScreenshot(Display.DEFAULT_DISPLAY, Executor { it.run() }, callback)
            future.get(2_000L, TimeUnit.MILLISECONDS)
        } catch (failure: Exception) {
            if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
            if (failure is InterruptedException) { Thread.currentThread().interrupt(); return null }
            return if (current()) complete(null, windowBounds, isolated) else null
        }
        val buffer = shot.hardwareBuffer
        try {
            if (!current() || shot.timestamp < requestedAt || shot.timestamp > SystemClock.uptimeMillis() ||
                buffer.width !in 8..12000 || buffer.height !in 8..12000 ||
                buffer.width.toLong() * buffer.height > 16_777_216L || !sameContent()) return null
            val source = if (isolated) windowBounds else {
                val metrics = display ?: return null
                if (metrics.widthPixels != buffer.width || metrics.heightPixels != buffer.height) return null
                Rect(0, 0, buffer.width, buffer.height)
            }
            val bitmap = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)
                ?: return complete(null, source, isolated)
            try {
                // The recognition tool reads actual pixels; a hardware bitmap cannot supply getPixels.
                val pixels = if (bitmap.config == Bitmap.Config.HARDWARE)
                    bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null else bitmap
                try {
                    val observed = complete(pixels, source, isolated)
                    return observed.takeIf { sameContent() }
                } finally { if (pixels !== bitmap) pixels.recycle() }
            } finally { bitmap.recycle() }
        } finally { buffer.close() }
    }

    private fun pause() {
        samplingPause(Random.nextLong(500, 701))
    }

    /** The admitted, stored message context no longer needs a live page for generation.
     * Actual authorization loss still cancels; fresh page evidence gates input and send. */
    internal fun generationRequest(
        live: () -> Boolean,
        taskId: String,
        messages: List<AiMessage>,
        replyTargetIndices: Set<Int>
    ): AiRequest = AiRequest(
        UUID.randomUUID().toString(), taskId, messages, replyTargetIndices,
        diagnosticScope = { diagnosticScope },
        isCurrent = { active(live) }
    )

    private fun publishFact(outcome: MessageOutcome?, reason: String, create: () -> MessageFact) {
        val visual = uiSink.takeIf { messageProgressEvidence(outcome, reason) }
        if (visual == null && observation == null) return
        val fact = create()
        visual?.let { runCatching { it(fact) } }
        recordFact(fact)
    }

    private fun recordFact(fact: MessageFact) {
        observation?.let { archive -> runCatching {
            val origin = parseRoundScope(fact.diagnosticScope, fact.generation, fact.transactionId)
            archive.submit(
                ObservationRecord.fromMessage(
                    outcome = fact.outcome?.name, reason = fact.reason,
                    correlation = ObservationCorrelation(
                        runId = "run-" + fact.generation, generation = fact.generation, taskId = fact.taskDigest,
                        transactionId = fact.transactionId, pageIdentity = fact.pageVersion?.let { "page-" + it },
                        windowIdentity = fact.windowId?.let { "window-" + it }
                    ),
                    framePhase = fact.framePhase, frameAttempt = fact.frameAttempt,
                    receiptSample = fact.receiptSample, rowIndex = fact.rowIndex,
                    normalProgressEvidence = fact.normalProgressEvidence
                ).withRoundOrigin(origin).let { record ->
                    val fault = fact.nature == "FAULT"
                    val wait = if (fact.waitId == null || fact.waitStarted == null) emptyMap() else
                        if (fact.waitStarted == true) mapOf("wait_phase" to "STARTED", "wait_object" to "AI_GENERATION",
                            "wait_reason" to fact.reason)
                        else mapOf("wait_phase" to "ENDED", "wait_end_reason" to (fact.waitOutcome ?: fact.reason))
                    record.copy(correlation = record.correlation.copy(requestId = fact.waitId),
                        attributes = record.attributes + wait,
                        faultClass = ObservationFailureClass.UNKNOWN.takeIf { fault },
                        nonFaultNature = ObservationNature.NORMAL.takeUnless { fault })
                }, occurredAtNanos = System.nanoTime()
            )
        } }
    }

    /** Read-only facts emitted by this transaction; the optional observer cannot decide execution. */
    private fun reportFact(taskId: String, reason: String, nature: String? = null,
                           waitId: String? = null, waitStarted: Boolean? = null, waitOutcome: String? = null) {
        if (observation != null) recordFact(MessageFact(null, reason, messageHash(taskId), sessionGeneration,
            messageHash(id), diagnosticScope, nature = nature, waitId = waitId, waitStarted = waitStarted,
            waitOutcome = waitOutcome))
    }

    private fun frame(
        live: () -> Boolean,
        taskId: String,
        phase: String,
        freshIntake: Boolean = false,
        replyRequested: Boolean = false,
        previous: Frame? = null,
        receiptSample: Int? = null,
        receiptBoundary: MessageObservation? = null
    ): Frame? {
        val fact = if (uiSink != null || observation != null) {
            val taskDigest = messageHash(taskId)
            val transactionId = messageHash(id)
            fun report(reason: String, attempt: Int, page: AccessibilityNodeInfo?, rowIndex: Int?) {
                runCatching {
                    publishFact(null, reason) {
                        MessageFact(null, reason, taskDigest, sessionGeneration,
                            transactionId, diagnosticScope,
                            framePhase = phase.takeIf { observation != null },
                            frameAttempt = attempt.takeIf { observation != null },
                            receiptSample = receiptSample.takeIf { observation != null },
                            windowId = if (observation != null) page?.windowId else null,
                            rowIndex = rowIndex.takeIf { observation != null })
                    }
                }
            }
            ::report
        } else null
        // Each actual input/send/receipt boundary consumes fresh native evidence.
        // Reuse only detached recognition/alignment results, never stale node references.
        var recognitionSource = previous?.observation
        var admitted = previous?.latest.takeIf { receiptSample == null }
        repeat(3) { attempt ->
            val number = attempt + 1
            if (!active(live)) {
                fact?.invoke("FRAME_AUTH_NOT_CURRENT", number, null, null)
                return null
            }
            var page: AccessibilityNodeInfo? = null
            val rejection = run attemptResult@{
                val current = readRoot(live) ?: return@attemptResult "FRAME_READ_UNAVAILABLE"
                page = current
                val proof = target.prove(current) ?: return@attemptResult "FRAME_TARGET_UNPROVEN"
                if (!proof.atLatest) return@attemptResult "FRAME_NOT_LATEST"
                if (proof.scope != scope) return@attemptResult "BIND_SCOPE_MISMATCH"
                if (!proof.directChat) return@attemptResult "BIND_NOT_DIRECT_CHAT"
                if (!pageCurrent(live, current)) return@attemptResult "FRAME_STALE_BEFORE_PARSE"
                val observed = observeMessages(live, current, recognitionSource,
                    fact?.let { report -> { row: Int, reason: String -> report(reason, number, current, row) } },
                    receiptSample != null, receiptBoundary) ?: return@attemptResult "FRAME_STALE_AFTER_PARSE"
                if (observed.ocrStatus !in setOf(OcrBatchStatus.STALE, OcrBatchStatus.FAILED) &&
                    observed.status in setOf(ObservationStatus.COMPLETE, ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED)
                ) {
                    recognitionSource = observed
                }
                if (!pageCurrent(live, current)) return@attemptResult "FRAME_STALE_AFTER_PARSE"
                var bindRejection = "FRAME_BIND_REJECTED"
                val raw = bindObservation(
                    observed, proof, scope,
                    UUID.randomUUID().toString(), System.currentTimeMillis()
                ) { bindRejection = it } ?: return@attemptResult bindRejection
                val currentRange = if (freshIntake) currentReplyRange(raw,
                    proof.structure?.atStart == true && raw.size == observed.rows.size) else null
                if (!pageCurrent(live, current)) return@attemptResult "FRAME_STALE_BEFORE_ALIGN"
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
                if (!pageCurrent(live, current)) return@attemptResult "FRAME_STALE_AFTER_ALIGN"
                fact?.invoke("FRAME_READY", number, current, null)
                return Frame(current, evidence, observed, currentRange)
            }
            fact?.invoke(rejection, number, page, null)
            releaseRoot()
            if (attempt < 2) pause()
        }
        return null
    }

    /** Worker-thread entry; this instance owns its local visit.
     * An unknown reservation is resolved read-only before any known-undispatched remainder. */
    override fun execute(
        live: () -> Boolean,
        request: MessageRequest,
        entryFact: AccessibilityNodeInfo?
    ): MessageResult {
        if (Looper.myLooper() == Looper.getMainLooper())
            return MessageResult(MessageOutcome.FAILED, "WORKER_REQUIRED")
        return executeWorker(live, request, entryFact)
    }

    private fun executeWorker(live: () -> Boolean, request: MessageRequest, entryFact: AccessibilityNodeInfo?): MessageResult {
        if (!running.compareAndSet(false, true)) return MessageResult(MessageOutcome.IN_PROGRESS, "INVOCATION_BUSY")
        completed?.let { saved ->
            return try { confirmReturn(live, saved, entryFact).also { completed = it } }
            finally { releaseRoot(); running.set(false) }
        }
        if (!active(live)) {
            runCatching {
                publishFact(MessageOutcome.CANCELLED, "NOT_CURRENT_CHILD") {
                    MessageFact(MessageOutcome.CANCELLED, "NOT_CURRENT_CHILD", messageHash(request.taskId),
                        sessionGeneration, messageHash(id), diagnosticScope)
                }
            }
            running.set(false)
            return MessageResult(MessageOutcome.CANCELLED, "NOT_CURRENT_CHILD").also { completed = it }
        }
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
                var existing = data.task(scope, taskId)
                if (request.readOnlyRecovery) {
                    if (existing?.state != TaskState.SEND_UNKNOWN)
                        return@execution MessageResult(MessageOutcome.NO_REPLY, "NO_UNKNOWN_RESERVATION")
                    val recovered = recover(live, taskId)
                    return@execution if (recovered.reason == "RECOVERY_REMAINDER_READY")
                        MessageResult(MessageOutcome.NO_REPLY, "INTERCEPTED_REMAINDER", recovered.confirmedSegments)
                    else recovered
                }
                if (existing != null && !sameRequest(existing, request.mode))
                    return@execution MessageResult(MessageOutcome.FAILED, "TASK_ID_CONFLICT")
                if (existing?.state == TaskState.INTERCEPTED)
                    return@execution MessageResult(MessageOutcome.NO_REPLY, "DURABLE_INTERCEPTION_TERMINATION")
                if (existing?.state == TaskState.SEND_UNKNOWN) {
                    val recovered = recover(live, taskId)
                    if (recovered.reason != "RECOVERY_REMAINDER_READY") return@execution recovered
                    existing = data.task(scope, taskId)
                    if (existing == null) return@execution MessageResult(MessageOutcome.RETRYABLE, "RECOVERY_TASK_UNAVAILABLE")
                }
                val priorUnknown = data.unknownTasks(scope).firstOrNull { it.request.taskId != taskId }
                if (priorUnknown != null) {
                    val recovered = recover(live, priorUnknown.request.taskId)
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
                val initial = frame(live, taskId,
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
                    if (!active(live) || !pageCurrent(live, initial.page))
                        return@execution MessageResult(MessageOutcome.CANCELLED, "AUTH_REVOKED")
                    return@execution MessageResult(MessageOutcome.NO_REPLY,
                        if (initial.replySettled) "REPLY_RANGE_SETTLED" else "CURRENT_RANGE_NO_TEXT")
                }
                val mode = request.mode
                // A new fixed reply retains its original composer gate. Saved
                // drafts are checked at the actual continuation boundary below.
                if (generated == null && existing?.state != TaskState.FAILED && !composerPresent(initial.page))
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
                if (task.state == TaskState.SEND_UNKNOWN) return@execution recover(live, taskId)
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
                    fun draftRecovery(reason: String, checkpointState: String, outcome: String, result: ObservationResult) {
                        observation?.let { archive -> runCatching {
                            val transaction = messageHash(id)
                            archive.submit(ObservationRecord(
                                ObservationLevel.INFO, "message.transaction", "RECOVERY_RESULT", result,
                                reason = reason, stage = "DRAFT_RECOVERY",
                                correlation = ObservationCorrelation(runId = "run-$sessionGeneration",
                                    generation = sessionGeneration, taskId = messageHash(taskId), transactionId = transaction),
                                attributes = mapOf("original_stage" to "DRAFT_PREPARED", "recovery_target" to "REMAINING_SEGMENTS",
                                    "checkpoint_state" to checkpointState, "recovery_outcome" to outcome,
                                    "confirmed_segments" to confirmedCount.toString()),
                                nonSensitiveContentConfirmed = true
                            ).withRoundOrigin(parseRoundScope(diagnosticScope, sessionGeneration, transaction)).copy(cycle = null),
                                occurredAtNanos = System.nanoTime())
                        } }
                    }
                    val checkpoint = task.continuationBaseline
                    if (remaining.isEmpty() || remaining.any { it.originalText == null } ||
                        checkpoint == null || task.continuationProjection == null) {
                        draftRecovery("REMAINDER_CHECKPOINT_NOT_PROVEN", "UNPROVEN", "DEFERRED", ObservationResult.UNKNOWN)
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "REMAINDER_CHECKPOINT_NOT_PROVEN", confirmedCount)
                    }
                    draftProjection = data.draftBasis(scope, taskId, checkpoint) ?: run {
                        draftRecovery("REMAINDER_CHECKPOINT_NOT_PROVEN", "BASIS_UNCONFIRMED", "DEFERRED", ObservationResult.UNKNOWN)
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "REMAINDER_CHECKPOINT_NOT_PROVEN", confirmedCount)
                    }
                    if (!active(live)) {
                        draftRecovery("AUTH_REVOKED", "BASIS_CONFIRMED", "CANCELLED", ObservationResult.CANCELLED)
                        return@execution MessageResult(MessageOutcome.CANCELLED, "AUTH_REVOKED", confirmedCount)
                    }
                    if (!composerPresent(initial.page)) {
                        draftRecovery("COMPOSER_UNAVAILABLE", "BASIS_CONFIRMED", "DEFERRED", ObservationResult.UNKNOWN)
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "COMPOSER_UNAVAILABLE", confirmedCount)
                    }
                    val resumed = data.resumeKnownFailure(scope, taskId, checkNotNull(task.claimId))
                    if (!resumed.acquired) {
                        draftRecovery("TASK_NOT_CLAIMED", "CLAIM_NOT_ACQUIRED", "DEFERRED", ObservationResult.UNKNOWN)
                        return@execution MessageResult(MessageOutcome.IN_PROGRESS, "TASK_NOT_CLAIMED", confirmedCount)
                    }
                    owner = checkNotNull(resumed.task.claimId)
                    claim = owner
                    segments = resumed.task.segments.filter { it.state == SegmentState.PREPARED }
                    draftRecovery("REMAINDER_CLAIM_ACQUIRED", "CLAIM_ACQUIRED", "READY_FOR_INPUT", ObservationResult.SUCCESS)
                } else {
                    // A PENDING alias must refer to the same frozen target versions.
                    if (mode is MessageMode.Generated && replyTargetIndices.map { index ->
                            val selected = context[index]
                            BaselineRow(checkNotNull(selected.stableMessageId), selected.contentRevision)
                        }.toSet() != task.request.replyTargets.toSet()
                    ) return@execution MessageResult(MessageOutcome.RETRYABLE, "CONTEXT_NOT_CURRENT")
                    if (!active(live)) return@execution MessageResult(MessageOutcome.CANCELLED, "AUTH_REVOKED")
                    val acquired = data.claim(scope, taskId)
                    if (!acquired.acquired) return@execution MessageResult(MessageOutcome.IN_PROGRESS, "TASK_NOT_CLAIMED")
                    owner = checkNotNull(acquired.task.claimId)
                    claim = owner
                    draftProjection = data.draftBasis(scope, taskId, initial.baseline)
                        ?: return@execution failKnown("CONTEXT_NOT_CURRENT")
                    // Generation consumes only detached conversation context.
                    releaseRoot()
                    var generation: ReplyTask.Generation? = null
                    val draft = when (mode) {
                        is MessageMode.Fixed -> listOf(mode.text)
                        is MessageMode.Generated -> {
                            val aiRequest = generationRequest(
                                live, taskId, context.map {
                                    AiMessage(
                                        if (it.direction ==
                                            Direction.INCOMING
                                        ) AiRole.USER else AiRole.ASSISTANT,
                                        it.text, it.precedingText
                                    )
                                }, replyTargetIndices
                            )
                            // Observe the caller's actual generation wait, with no invented total deadline.
                            reportFact(taskId, "AI_GENERATION_REQUESTED", waitId = aiRequest.requestId,
                                waitStarted = true, waitOutcome = "UNKNOWN")
                            var actual: AiResult? = null
                            val decision = try {
                                ai.generate(aiRequest).also { actual = it }
                            } finally {
                                run {
                                    val result = actual
                                    val outcome = when (result) {
                                        is AiResult.Decision -> "SUCCESS"
                                        is AiResult.Failure -> if (result.code == AiError.CANCELLED)
                                            "CANCELLED" else "FAILURE"
                                        null -> "UNKNOWN"
                                    }
                                    val reason = when (result) {
                                        is AiResult.Decision -> if (result.localFallback) "LOCAL_FALLBACK" else "REPLY"
                                        is AiResult.Failure -> result.code.name
                                        null -> "GENERATION_RESULT_UNCONFIRMED"
                                    }
                                    reportFact(taskId, reason, waitId = aiRequest.requestId,
                                        waitStarted = false, waitOutcome = outcome)
                                }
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
                    // A confirmed send may still await physical drain. Do not edit the
                    // next segment until that request is released; the confirmed prefix
                    // remains durable and only the known-undispatched remainder is deferred.
                    if (!actionConsumer.isDrained()) return@execution failKnown("ACTION_DRAIN_PENDING")
                    val index = segment.index
                    val text = checkNotNull(segment.originalText)
                    val before = frame(live, taskId, "BEFORE_INPUT", previous = expected) ?: return@execution failKnown("BEFORE_INPUT_UNAVAILABLE")
                    if (data.draftBasis(scope, taskId, expected.baseline) != draftProjection)
                        return@execution failKnown("CONVERSATION_CHANGED")
                    val entered = MomoComposer.resolve(before.page)?.use { controls ->
                        val editor = controls.editor
                        val prefix = text.take(segment.verifiedInputPrefix)
                        val cancelled = { !targetCurrent(live, before.page.windowId) }
                        val verifiedPrefix = if (prefix.isEmpty()) "" else when {
                            input.matches(editor, prefix, cancelled) -> prefix
                            input.matches(editor, "", cancelled) -> ""
                            else -> return@execution failKnown("INPUT_CONTENT_CONFLICT")
                        }
                        input.enter(editor, text, expectedPrefix = verifiedPrefix,
                            seed = segment.inputSeed, diagnosticScope = diagnosticScope, isCancelled = cancelled)
                    } ?: return@execution failKnown("COMPOSER_UNAVAILABLE")
                    if (entered.confirmedUtf16Length > 0)
                        data.recordInputProgress(scope, taskId, owner, index, entered.confirmedUtf16Length)
                    if (entered.status != InputStatus.COMPLETE)
                        return@execution failKnown("INPUT_" + entered.status.name)
                    val ready = frame(live, taskId, "BEFORE_SEND", previous = before) ?: return@execution failKnown("BEFORE_SEND_UNAVAILABLE")
                    if (data.draftBasis(scope, taskId, before.baseline) != draftProjection)
                        return@execution failKnown("CONVERSATION_CHANGED")
                    val button = MomoComposer.resolve(ready.page)?.use { controls ->
                        if (!input.matches(controls.editor, text) { !targetCurrent(live, ready.page.windowId) })
                            return@execution failKnown("FINAL_INPUT_NOT_VERIFIED")
                        controls.send?.let { Rect(it) }
                    } ?: return@execution failKnown("SEND_CONTROL_UNAVAILABLE")
                    val coordinates = gestureTool.coordinates() ?: return@execution failKnown("COORDINATES_UNAVAILABLE")
                    val rect = ScreenRect(button.left, button.top, button.right, button.bottom)
                    val action = UUID.randomUUID().toString()
                    val intent = GestureIntentRequest(
                        action, GestureIntent.Tap(rect, rect, Random.nextLong(80, 121)),
                        GestureExecutionContext(coordinates), "message-send"
                    )
                    // Final locator re-proves the occurrence boundary and editor/button.
                    // No recognition or persistence inside the action guard. Reuse only
                    // exact current pixels of the already recognized rows when necessary.
                    val boundary = ready.observation
                    val targetIds = task.request.replyTargets.mapTo(HashSet()) { it.messageId }
                    val targetRows = ready.rows.filter { it.stableMessageId in targetIds }.mapTo(HashSet()) { it.rowIndex }
                    // Persist the pre-dispatch baseline before any platform submission.
                    dispatched = true
                    val ticket = data.reserveDispatch(scope, taskId, owner, index, text, action, ready.baseline)
                    if (!targetCurrent(live, ready.page.windowId)) {
                        data.confirmNotDispatched(ticket);
                        dispatched = false;
                        claim = null
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "FINAL_EVIDENCE_STALE", confirmedCount)
                    }
                    val step = ActionStep()
                    val gesture = try {
                        actionConsumer.submit({ active(live) }, ready.page, intent, step,
                            verifyDraft = { fresh -> MomoComposer.resolve(fresh)?.use {
                                input.matches(it.editor, text) { !targetCurrent(live, fresh.windowId) }
                            } == true }
                        ) { fresh ->
                            val proof = target.prove(fresh)
                            if (proof == null || proof.scope != scope || !proof.directChat || !proof.atLatest) null
                            else {
                                val sample = if (boundary.nativeObservation.structurallyProvenSuffix.any {
                                        it.status == RowStatus.OCR_REQUIRED && it.ocrRegion != null
                                    }) observeMessages(live, fresh, boundary, null, false, null, reuseOnly = true)
                                    else MessageParser.parse(fresh)
                                if (sample == null || !sendBoundaryCurrent(boundary, sample, targetRows)) null
                                else MomoComposer.resolve(fresh)?.use { it.send }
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
                    val verified = verifySend(live, ticket, "AFTER_SEND", ready)
                    if (verified == null) {
                        // The actual receipt-verification boundary owns the failure fact.
                        // Preserve cancellation as an unknown outcome rather than declaring a new fault.
                        runCatching {
                            reportFact(taskId, "SEND_NOT_CONFIRMED",
                                if (active(live)) "FAULT" else "NORMAL")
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
                    reportFact(taskId, "MESSAGE_EXECUTION_EXCEPTION", "FAULT")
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
                "COORDINATES_UNAVAILABLE", "FINAL_EVIDENCE_STALE", "CURRENT_REPLY_RANGE_UNPROVEN" -> "NORMAL"
                "LATEST_IDENTITY_NOT_PROVEN", "REMAINDER_CHECKPOINT_NOT_PROVEN",
                "CURRENT_TEXT_NOT_PROVEN", "CONTEXT_NOT_CURRENT", "INPUT_CONTENT_CONFLICT",
                "READ_ONLY_RECOVERY_UNCONFIRMED" -> "NORMAL"
                "COMPOSER_UNAVAILABLE", "SEND_CONTROL_UNAVAILABLE", "FINAL_INPUT_NOT_VERIFIED" ->
                    if (active(live)) "FAULT" else "NORMAL"
                else -> null
            }
            if (pageNature != null) {
                reportFact(taskId, result.reason, pageNature)
            }
            // Report the actual result before the parent consumes it; handoff is a separate fact.
            runCatching {
                publishFact(result.outcome, result.reason) {
                    MessageFact(result.outcome, result.reason, messageHash(taskId),
                        sessionGeneration, messageHash(id), diagnosticScope)
                }
            }
            completed = result
            return confirmReturn(live, result, entryFact).also { completed = it }
        } finally {
            releaseRoot()
            running.set(false)
        }
    }

    private fun verifySend(
        live: () -> Boolean,
        ticket: DispatchTicket,
        phase: String,
        previous: Frame? = null
    ): Pair<Frame, SendReceipt>? {
        val baseline = ticket.baseline ?: return null
        val oldIds = baseline.rows.mapTo(HashSet()) { it.messageId }
        var prior: MessageEvidence? = null
        var recognition = previous
        repeat(3) { attempt ->
            if (!active(live)) return null
            // The fixed pre-dispatch boundary, never the preceding receipt
            // sample, delimits old rows eligible for exact-pixel reuse.
            val fresh = frame(live, ticket.taskId, phase, previous = recognition, receiptSample = attempt + 1,
                receiptBoundary = previous?.observation)
            val possible = fresh?.rows?.filter { it.direction == Direction.OUTGOING && it.stableMessageId !in oldIds }
                ?.singleOrNull()
            val wrapped = if (possible != null && possible.rawText?.let(::messageHash) != ticket.textHash)
                fresh?.wrappedText(possible)?.let { mapOf(possible.rowIndex to it) }.orEmpty() else emptyMap()
            val emptyEditor = fresh?.let { sample ->
                MomoComposer.resolve(sample.page)?.use { controls ->
                    input.matches(controls.editor, "") { !targetCurrent(live, sample.page.windowId) }
                }
            } == true
            val candidate = if (fresh != null && possible != null && emptyEditor &&
                fresh.independentlyObserved(possible)
            ) newOutgoing(baseline, fresh.rows, ticket.textHash, wrapped) else null
            if (candidate != null && fresh != null &&
                prior?.stableMessageId == candidate.stableMessageId &&
                prior?.contentRevision == candidate.contentRevision
            ) {
                val text = candidate.rawText?.takeIf { messageHash(it) == ticket.textHash }
                    ?: checkNotNull(wrapped[candidate.rowIndex])
                return fresh to SendReceipt(ticket.dispatchId, checkNotNull(candidate.stableMessageId),
                    candidate.contentRevision, text)
            }
            prior = candidate
            recognition = fresh ?: recognition
            if (attempt < 2) pause()
        }
        return null
    }

    private fun recover(
        live: () -> Boolean,
        taskId: String
    ): MessageResult {
        // The actual recovery owner reports its own target/result before the caller can replace it.
        fun report(result: MessageResult, checkpoint: String, dispatchId: String? = null): MessageResult {
            observation?.let { archive -> runCatching {
                val transaction = messageHash(id)
                archive.submit(ObservationRecord(
                    level = ObservationLevel.INFO,
                    component = "message.transaction", eventType = "RECOVERY_RESULT",
                    result = if (result.outcome == MessageOutcome.SENT) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                    reason = result.reason, stage = "UNKNOWN_SEND_RECOVERY",
                    correlation = ObservationCorrelation(runId = "run-$sessionGeneration",
                        generation = sessionGeneration, taskId = messageHash(taskId),
                        transactionId = transaction, actionId = dispatchId?.let(::messageHash)),
                    attributes = mapOf("original_stage" to "SEND_CONFIRMATION", "recovery_target" to "SEND_RECEIPT",
                        "checkpoint_state" to checkpoint, "recovery_outcome" to result.outcome.name,
                        "confirmed_segments" to result.confirmedSegments.toString()),
                    nonSensitiveContentConfirmed = true
                ).withRoundOrigin(parseRoundScope(diagnosticScope, sessionGeneration, transaction)).copy(cycle = null),
                    occurredAtNanos = System.nanoTime())
            } }
            return result
        }
        val ticket = data.unresolvedDispatch(scope, taskId)
            ?: return report(MessageResult(MessageOutcome.RETRYABLE, "NO_UNKNOWN_RESERVATION"), "NO_RESERVATION")
        val confirmed = verifySend(live, ticket, "UNKNOWN_SEND_RECOVERY")
            ?: return report(MessageResult(MessageOutcome.SEND_UNKNOWN, "READ_ONLY_RECOVERY_UNCONFIRMED"),
                "RESERVATION_UNCONFIRMED", ticket.dispatchId)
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
            return report(MessageResult(MessageOutcome.RETRYABLE, "RECOVERY_REMAINDER_READY", count),
                "CONFIRMED_PREFIX", ticket.dispatchId)
        }
        return report(MessageResult(MessageOutcome.SENT, "RECOVERY_CONFIRMED", count),
            "COMPLETED", ticket.dispatchId)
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

    /** A result is returned directly. Same-page evidence, not a central acceptance, confirms return. */
    private fun confirmReturn(live: () -> Boolean, result: MessageResult, entryFact: AccessibilityNodeInfo?): MessageResult {
        if (result.finished || !active(live) || !actionConsumer.isDrained()) return result
        val page = readRoot(live)
        // An unproved destination is not a successful or final handoff.
        if (page == null || !target.parentMatches(page)) {
            if (active(live)) observation?.let { archive -> runCatching {
                archive.submit(ObservationRecord.fromTransaction("transactions.message",
                    parseRoundScope(diagnosticScope, sessionGeneration, messageHash(id)), messageHash(id),
                    "MESSAGE_RETURN_UNCONFIRMED", true), occurredAtNanos = System.nanoTime())
            } }
            return result
        }
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.message",
                parseRoundScope(diagnosticScope, sessionGeneration, messageHash(id)), messageHash(id),
                "MESSAGE_RETURN_CONFIRMED", false, result = ObservationResult.SUCCESS)
                .copy(attributes = mapOf("message_outcome" to result.outcome.name)),
                occurredAtNanos = System.nanoTime())
        } }
        return MessageResult(result.outcome, result.reason, result.confirmedSegments, true)
    }
}
