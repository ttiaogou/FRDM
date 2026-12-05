package com.freedom.features.aireply

import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.features.aireply.ai.VisibleDraftContext
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.features.aireply.ports.ChatMessagePort
import com.freedom.features.aireply.ports.ChatPageSnapshot
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Owns the asynchronous lifecycle of one bounded visible-message read.
 *
 * This coordinator handles callback arbitration, timeout invalidation, latest-snapshot coalescing,
 * callback-thread handoff and active-page result validation. It does not interpret message content,
 * persist samples, update task counters or decide whether a result belongs to a private-message or
 * received-greetings workflow; the owning runtime supplies those decisions through callbacks.
 */
internal class ChatMessageReadCoordinator(
    private val scheduler: TaskScheduler,
    private val messagePort: ChatMessagePort,
    private val isReadRequestAllowed: () -> Boolean,
    private val inspectActivePage: () -> ChatPageSnapshot?,
    private val isResultCurrent: (
        requestedSnapshot: ChatPageSnapshot,
        batch: ChatMessageBatch,
        activeSnapshot: ChatPageSnapshot
    ) -> Boolean,
    private val shouldDrainPendingSnapshot: () -> Boolean,
    private val onValidatedResult: (
        requestedSnapshot: ChatPageSnapshot,
        batch: ChatMessageBatch,
        activeSnapshot: ChatPageSnapshot
    ) -> Unit,
    private val onTimeout: (timeoutMs: Long) -> Unit,
    private val onAdapterFailure: () -> Unit,
    private val timeoutMs: Long = DEFAULT_CALLBACK_TIMEOUT_MS,
    private val messageLimit: Int = DEFAULT_MESSAGE_LIMIT,
    private val onRejectedResult: () -> Boolean = { false },
    private val createTrace: (String, Long) -> (String, String) -> Unit = { _, _ -> { _, _ -> } }
) {
    companion object {
        const val DEFAULT_CALLBACK_TIMEOUT_MS = 65_000L
        const val DEFAULT_MESSAGE_LIMIT = 20
    }

    /** One isolated model-failure retry lifecycle; business admission remains in the runtime. */
    private class ModelFailureRetryLane {
        var failure: com.freedom.features.aireply.ai.AiReplyPreSendModelFailure? = null
        var task: ScheduledTask? = null
        var generation = 0L
        var awaitingDraft = false
    }

    private val greetingModelFailureLane = ModelFailureRetryLane()
    private val privateModelFailureLane = ModelFailureRetryLane()

    // The adapter worker may only read this generation, not scheduler-owned runtime state.
    @Volatile private var requestGeneration = 0L
    private var requestInFlight = false
    private var ocrInFlight = false
    private var timeoutTask: ScheduledTask? = null
    private var pendingSnapshot: ChatPageSnapshot? = null

    // R07-E: scheduler-owned visit evidence and retry lifetime. Worker admission still uses
    // requestGeneration only. Runtime continues to supply task, lease and send-proof policy.
    var messageReadRetryTask: ScheduledTask? = null
    var messageReadRetryGeneration = 0L
    var messageReadRetryCount = 0
    /** Read-only send-proof admission failures use the existing unbounded recovery backoff. */
    var deferredSendProofRetryAttempt = 0
    var lastMessageFingerprint = ""
    /** Latest verified greeting-detail message observation used to build a pre-send diff baseline. */
    var latestGreetingMessageBatch: ChatMessageBatch? = null
    /** Latest verified private-detail message observation used to build a pre-send diff baseline. */
    var latestPrivateMessageBatch: ChatMessageBatch? = null

    val greetingModelFailureRecovery: com.freedom.features.aireply.ai.AiReplyPreSendModelFailure?
        get() = greetingModelFailureLane.failure
    val greetingModelFailureRecoveryTask: ScheduledTask?
        get() = greetingModelFailureLane.task


    private data class StableVisualReadFailure(
        val visit: String, val key: List<String>, val observationId: String,
        val capturedAtMillis: Long, val count: Int
    )
    private var stableVisualReadFailure: StableVisualReadFailure? = null
    var deferredPrivateReadReturnVisit: String? = null

    var ocrAdmissionRetryTask: ScheduledTask? = null
    var ocrAdmissionRetryAttempt = 0
    var ocrAdmissionRetryGeneration = 0L

    var draftVisitToken = java.util.UUID.randomUUID().toString()
        private set
    var draftReadRetries = 0
    var draftRetryTask: ScheduledTask? = null
    var draftRetryGeneration = 0L
    var draftRetryTrace: ((String, String) -> Unit)? = null
    var messageReadRetryTrace: ((String, String) -> Unit)? = null
    private var activeReadTrace: ((String, String) -> Unit)? = null

    fun diagnosticState(): String =
        "readInFlight=$requestInFlight;ocrInFlight=$ocrInFlight;readGeneration=$requestGeneration;" +
            "queuedSnapshot=${pendingSnapshot != null};draftRetry=${draftRetryTask != null}:$draftRetryGeneration;" +
            "listRetry=${messageReadRetryTask != null}:$messageReadRetryGeneration;" +
            "ocrRetry=${ocrAdmissionRetryTask != null}:$ocrAdmissionRetryGeneration;" +
            "privateModelRetry=${privateModelFailureRecoveryTask != null};greetingModelRetry=${greetingModelFailureRecoveryTask != null}"

    fun recordDraftRetryCancellation(reason: String) {
        if (draftRetryTask != null) draftRetryTrace?.invoke("CANCELLED", reason)
        draftRetryTrace = null
    }
    /** Private retry state never grants UI permission or counts as a send receipt. */
    var privateOcrRecoveryAttempt = 0
    val privateModelFailureRecovery: com.freedom.features.aireply.ai.AiReplyPreSendModelFailure?
        get() = privateModelFailureLane.failure
    val privateModelFailureRecoveryTask: ScheduledTask?
        get() = privateModelFailureLane.task
    val privateModelRetryAwaitingDraft: Boolean
        get() = privateModelFailureLane.awaitingDraft

    fun recordGreetingModelFailure(
        failure: com.freedom.features.aireply.ai.AiReplyPreSendModelFailure
    ) {
        greetingModelFailureLane.failure = failure
    }

    fun scheduleGreetingModelFailureRetry(delayMs: Long, onRetry: (
        com.freedom.features.aireply.ai.AiReplyPreSendModelFailure
    ) -> Unit): Boolean = scheduleModelFailureRetry(greetingModelFailureLane, delayMs, onRetry)

    fun completeGreetingModelFailureRetry(
        failure: com.freedom.features.aireply.ai.AiReplyPreSendModelFailure
    ): Boolean = completeModelFailureRetry(greetingModelFailureLane, failure)

    fun recordPrivateModelFailure(
        failure: com.freedom.features.aireply.ai.AiReplyPreSendModelFailure
    ) {
        privateModelFailureLane.failure = failure
        privateModelFailureLane.awaitingDraft = false
    }

    fun schedulePrivateModelFailureRetry(delayMs: Long, onRetry: (
        com.freedom.features.aireply.ai.AiReplyPreSendModelFailure
    ) -> Unit): Boolean = scheduleModelFailureRetry(privateModelFailureLane, delayMs, onRetry)

    fun completePrivateModelFailureRetry(
        failure: com.freedom.features.aireply.ai.AiReplyPreSendModelFailure,
        awaitingDraft: Boolean = false
    ): Boolean = completeModelFailureRetry(privateModelFailureLane, failure, awaitingDraft)

    fun finishPrivateModelRetryDraftAdmission() {
        privateModelFailureLane.awaitingDraft = false
    }

    private fun scheduleModelFailureRetry(
        lane: ModelFailureRetryLane,
        delayMs: Long,
        onRetry: (com.freedom.features.aireply.ai.AiReplyPreSendModelFailure) -> Unit
    ): Boolean {
        val failure = lane.failure ?: return false
        lane.task?.cancel()
        lane.task = null
        val generation = ++lane.generation
        lane.task = scheduler.schedule(delayMs) {
            if (generation != lane.generation) return@schedule
            lane.task = null
            if (lane.failure !== failure) return@schedule
            onRetry(failure)
        }
        return true
    }

    private fun completeModelFailureRetry(
        lane: ModelFailureRetryLane,
        failure: com.freedom.features.aireply.ai.AiReplyPreSendModelFailure,
        awaitingDraft: Boolean = false
    ): Boolean {
        if (lane.failure !== failure) return false
        lane.generation++
        lane.task?.cancel()
        lane.task = null
        lane.failure = null
        lane.awaitingDraft = awaitingDraft
        return true
    }


    fun clearGreetingModelFailureRetry() {
        val lane = greetingModelFailureLane
        lane.generation++
        lane.task?.cancel()
        lane.task = null
        lane.failure = null
        lane.awaitingDraft = false
    }

    fun renewVisit() {
        draftVisitToken = java.util.UUID.randomUUID().toString()
        stableVisualReadFailure = null
        deferredPrivateReadReturnVisit = null
    }

    fun clearPrivateReadAndModelRetry() {
        draftRetryGeneration++
        privateModelFailureLane.generation++
        draftReadRetries = 0
        recordDraftRetryCancellation("VISIT_OR_RUNTIME_RETIRED")
        draftRetryTask?.cancel()
        draftRetryTask = null
        privateOcrRecoveryAttempt = 0
        privateModelFailureLane.task?.cancel()
        privateModelFailureLane.task = null
        privateModelFailureLane.failure = null
        privateModelFailureLane.awaitingDraft = false
    }

    fun clearStableVisualReadFailure() {
        stableVisualReadFailure = null
    }

    fun observeStableVisualReadFailure(
        batch: ChatMessageBatch, admission: VisibleDraftContext.Admission
    ): Boolean {
        val key = VisibleDraftContext.stableVisualDeferralKey(batch, admission)
        if (key == null) {
            stableVisualReadFailure = null
            return false
        }
        val old = stableVisualReadFailure
        val same = old != null && old.visit == draftVisitToken && old.key == key
        if (old != null && old.visit == draftVisitToken &&
            (old.observationId == batch.effectiveObservationBatchId ||
                batch.capturedAtMillis <= old.capturedAtMillis)) return false
        // Keep the existing two-observation pure-media contract. Unreadable OCR
        // requires the initial read and both existing quick rechecks, all fresh.
        val required = if (admission.recoveryAction ==
            VisibleDraftContext.RecoveryAction.VERIFY_STABLE_UNREADABLE_OCR) 3 else 2
        val count = if (same && old != null) (old.count + 1).coerceAtMost(required) else 1
        stableVisualReadFailure = StableVisualReadFailure(draftVisitToken, key,
            batch.effectiveObservationBatchId, batch.capturedAtMillis, count)
        return count >= required
    }

    fun invalidateMessageReadTransaction() {
        ocrAdmissionRetryGeneration++
        ocrAdmissionRetryTask?.cancel()
        ocrAdmissionRetryTask = null
        ocrAdmissionRetryAttempt = 0
        invalidatePending()
    }

    fun cancelMessageReadRetry(reason: String = "OWNER_CANCELLED") {
        if (messageReadRetryTask != null) messageReadRetryTrace?.invoke("CANCELLED", reason)
        messageReadRetryTrace = null
        messageReadRetryGeneration++
        messageReadRetryTask?.cancel()
        messageReadRetryTask = null
        messageReadRetryCount = 0
    }

    init {
        require(timeoutMs > 0L) { "timeoutMs must be positive" }
        require(messageLimit > 0) { "messageLimit must be positive" }
    }

    val isInFlight: Boolean
        get() = requestInFlight

    /**
     * Coalesces structural reads while structure is in flight. During OCR, page events remain
     * observations, but no queued snapshot is replayed into a second OCR transaction.
     */
    fun request(snapshot: ChatPageSnapshot) = request(snapshot, null)

    fun request(snapshot: ChatPageSnapshot, onRecoveryEvidence: ((String) -> Unit)?) {
        if (!isReadRequestAllowed()) {
            createTrace("STRUCTURE_READ_ADMISSION", requestGeneration)("GATE_REJECTED", "READ_NOT_ALLOWED")
            runCatching { onRecoveryEvidence?.invoke("STRUCTURE_READ_DEFERRED_NOT_ALLOWED") }
            return
        }
        if (requestInFlight) {
            runCatching { onRecoveryEvidence?.invoke("STRUCTURE_READ_DEFERRED_IN_FLIGHT") }
            // The OCR stage owns the whole read until its result is delivered.
            // Never replay a queued structural snapshot after OCR; it can contain
            // transient overlay/layout changes and stale message geometry.
            if (!ocrInFlight) {
                activeReadTrace?.invoke(if (pendingSnapshot == null) "SNAPSHOT_QUEUED" else "SNAPSHOT_REPLACED",
                    "STRUCTURE_READ_IN_FLIGHT")
                pendingSnapshot = snapshot
            } else activeReadTrace?.invoke("SNAPSHOT_NOT_QUEUED", "OCR_READ_IN_FLIGHT")
            return
        }
        pendingSnapshot = null
        runCatching { onRecoveryEvidence?.invoke("STRUCTURE_READ_STARTED") }
        startRead(
            read = { _, callback -> messagePort.readRecentMessagesStructureAsync(snapshot, messageLimit, callback) },
            forceScheduledDelivery = false,
            timedOut = onTimeout,
            failed = onAdapterFailure
        ) { batch, revalidate, generation ->
            completeRequest(snapshot, batch, generation, revalidate, onRecoveryEvidence)
        }
    }

    /** A synchronous, bounded, structure-only recheck before a search gesture.
     * The same read owner validates the live window and never starts OCR or delivers a draft.
     * Do not race an in-flight structural/OCR request or reuse its queued snapshot.
     */
    fun readFreshStructureForSearch(
        snapshot: ChatPageSnapshot,
        validateSearchResult: (ChatPageSnapshot, ChatMessageBatch, ChatPageSnapshot) -> Boolean = isResultCurrent
    ): ChatMessageBatch? {
        if (!isReadRequestAllowed() || requestInFlight) return null
        val generation = requestGeneration
        val batch = runCatching { messagePort.readRecentMessages(snapshot, messageLimit) }.getOrNull()
            ?: return null
        val active = runCatching { inspectActivePage() }.getOrNull() ?: return null
        if (generation != requestGeneration || requestInFlight || !isReadRequestAllowed() ||
            !validateSearchResult(snapshot, batch, active)
        ) return null
        return batch
    }

    /** Continuation after identity or send-proof admission. Shares the structural single-flight. */
    fun requestOcr(
        snapshot: ChatPageSnapshot,
        limit: Int,
        forceScheduledDelivery: Boolean = false,
        onTimeout: (Long) -> Unit,
        onFailure: () -> Unit,
        sendConfirmation: Boolean = false,
        confirmedBaselineObservationId: String? = null,
        onResult: (ChatMessageBatch, Boolean) -> Unit
    ): Boolean {
        if (!isReadRequestAllowed() || requestInFlight) return false.also {
            // Diagnostics must not change the admission result, even if the sink fails.
            runCatching {
                createTrace("OCR_READ_ADMISSION", requestGeneration)("GATE_REJECTED",
                    if (requestInFlight) "READ_ALREADY_IN_FLIGHT" else "READ_NOT_ALLOWED")
            }
        }
        pendingSnapshot = null
        ocrInFlight = true
        return startRead(
            read = { isCurrent, callback ->
                if (sendConfirmation) messagePort.readRecentMessagesForSendConfirmationAsync(
                    snapshot, limit, isCurrent, confirmedBaselineObservationId, callback
                ) else messagePort.readRecentMessagesAsync(snapshot, limit, isCurrent, callback)
            },
            forceScheduledDelivery = forceScheduledDelivery,
            timedOut = onTimeout,
            failed = onFailure
        ) { batch, revalidate, generation ->
            if (generation == requestGeneration && requestInFlight) {
                activeReadTrace?.invoke("BATCH_DELIVERED_FOR_VALIDATION", batch.status.name)
                activeReadTrace = null
                closeRead()
                // The owning runtime applies the existing draft/send-specific page,
                // identity and lease checks before accepting the batch.
                onResult(batch, revalidate || batch.status == MessageReadStatus.WINDOW_STALE)
            }
        }
    }

    private fun closeRead() {
        timeoutTask?.cancel()
        timeoutTask = null
        requestInFlight = false
        ocrInFlight = false
    }

    private fun startRead(
        read: (() -> Boolean, (ChatMessageBatch) -> Unit) -> Unit,
        forceScheduledDelivery: Boolean,
        timedOut: (Long) -> Unit,
        failed: () -> Unit,
        deliverResult: (ChatMessageBatch, Boolean, Long) -> Unit
    ): Boolean {
        requestInFlight = true
        val expectedGeneration = ++requestGeneration
        val trace = createTrace(if (ocrInFlight) "OCR_READ" else "STRUCTURE_READ", expectedGeneration)
        activeReadTrace = trace
        trace("STARTED", "ADAPTER_REQUEST")
        timeoutTask?.cancel()

        // The adapter callback may run on a worker thread. The gate arbitrates callback, timeout
        // and adapter exception. The timeout handle is local so callback receipt can cancel it
        // before scheduler delivery is queued.
        val callbackGate = Any()
        var callbackReceived = false
        var requestClosedWithoutCallback = false
        val timeoutTaskRef = AtomicReference<ScheduledTask?>()
        val scheduledTimeout = try {
            scheduler.schedule(timeoutMs) {
            val shouldHandleTimeout = synchronized(callbackGate) {
                if (callbackReceived || requestClosedWithoutCallback) {
                    false
                } else {
                    requestClosedWithoutCallback = true
                    true
                }
            }
            if (!shouldHandleTimeout || expectedGeneration != requestGeneration || !requestInFlight) {
                return@schedule
            }

            // Invalidate before reopening the in-flight gate; any late adapter callback becomes stale.
            trace("TIMED_OUT", "ADAPTER_CALLBACK_TIMEOUT")
            activeReadTrace = null
            requestGeneration += 1L
            closeRead()
            pendingSnapshot = null
            messagePort.invalidateOcrRecognitionReuse()
            timedOut(timeoutMs)
            }
        } catch (_: Throwable) {
            if (expectedGeneration == requestGeneration) {
                trace("SCHEDULE_REJECTED", "READ_TIMEOUT_NOT_ARMED")
                activeReadTrace = null
                requestGeneration += 1L
                closeRead()
                pendingSnapshot = null
                messagePort.invalidateOcrRecognitionReuse()
                runCatching { failed() }
            }
            return false
        }
        timeoutTask = scheduledTimeout
        timeoutTaskRef.set(scheduledTimeout)

        val callThread = Thread.currentThread()
        val callReturned = AtomicBoolean(false)
        try {
            read({ expectedGeneration == requestGeneration }) { batch ->
                val shouldDeliver = synchronized(callbackGate) {
                    if (callbackReceived) {
                        false
                    } else {
                        callbackReceived = true
                        if (!requestClosedWithoutCallback) timeoutTaskRef.get()?.cancel()
                        true
                    }
                }
                if (shouldDeliver) {
                    // Keep the original runtime contract: an inline callback on the invoking
                    // thread reuses the requested snapshot, while asynchronous or cross-thread
                    // callbacks must re-inspect the active page before accepting the result.
                    val shouldRevalidateActivePage =
                        forceScheduledDelivery || callReturned.get() || Thread.currentThread() != callThread
                    val deliver = {
                        trace(if (expectedGeneration == requestGeneration && requestInFlight) "CALLBACK_ENTERED"
                            else "INVALIDATED", if (shouldRevalidateActivePage) "ASYNC_DELIVERY" else "INLINE_DELIVERY")
                        deliverResult(batch, shouldRevalidateActivePage, expectedGeneration)
                        trace("CALLBACK_RETURNED", batch.status.name)
                    }
                    if (!shouldRevalidateActivePage) {
                        // Preserve synchronous adapter semantics. OCR/screenshot callbacks that
                        // cross a thread boundary are delivered through the injected scheduler.
                        deliver()
                    } else {
                        try {
                            scheduler.schedule(0L, deliver)
                        } catch (_: Throwable) {
                            if (expectedGeneration == requestGeneration && requestInFlight) {
                                trace("SCHEDULE_REJECTED", "CALLBACK_DELIVERY_NOT_QUEUED")
                                activeReadTrace = null
                                requestGeneration += 1L
                                closeRead()
                                pendingSnapshot = null
                                messagePort.invalidateOcrRecognitionReuse()
                                runCatching { failed() }
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            val shouldHandleException = synchronized(callbackGate) {
                if (callbackReceived || requestClosedWithoutCallback) {
                    false
                } else {
                    requestClosedWithoutCallback = true
                    true
                }
            }
            if (shouldHandleException && expectedGeneration == requestGeneration) {
                trace("ADAPTER_FAILED", "ADAPTER_EXCEPTION")
                activeReadTrace = null
                requestGeneration += 1L
                timeoutTaskRef.get()?.cancel()
                closeRead()
                pendingSnapshot = null
                messagePort.invalidateOcrRecognitionReuse()
                failed()
            }
        } finally {
            callReturned.set(true)
        }
        return true
    }

    /** Invalidates the active callback and drops any queued snapshot at a task/runtime boundary. */
    fun invalidatePending() {
        if (requestInFlight) activeReadTrace?.invoke("CANCELLED", "READ_TRANSACTION_INVALIDATED")
        activeReadTrace = null
        requestGeneration += 1L
        closeRead()
        pendingSnapshot = null
        messagePort.invalidateOcrRecognitionReuse()
    }

    private fun completeRequest(
        requestedSnapshot: ChatPageSnapshot,
        batch: ChatMessageBatch,
        expectedGeneration: Long,
        revalidateActivePage: Boolean,
        onRecoveryEvidence: ((String) -> Unit)?
    ) {
        if (expectedGeneration != requestGeneration || !requestInFlight) return

        val trace = activeReadTrace
        activeReadTrace = null
        closeRead()
        val mayDrainPending = shouldDrainPendingSnapshot()

        if (isReadRequestAllowed()) {
            val activeSnapshot = if (revalidateActivePage) {
                runCatching { inspectActivePage() }.getOrNull()
            } else {
                requestedSnapshot
            }
            if (activeSnapshot != null && isResultCurrent(requestedSnapshot, batch, activeSnapshot)) {
                trace?.invoke("CHECKPOINT_VERIFIED", batch.status.name)
                onValidatedResult(requestedSnapshot, batch, activeSnapshot)
                // The current structural callback passed the real window/task gate.
                // This is not OCR success, a send receipt or a completed business visit.
                runCatching { onRecoveryEvidence?.invoke("STRUCTURE_READ_VALIDATED_${batch.status.name}") }
            } else if (onRejectedResult()) {
                trace?.invoke("CHECKPOINT_REJECTED", "OWNER_REQUESTED_FRESH_OBSERVATION")
                // The owner requested an independent fresh observation. Never replay a
                // queued snapshot into that recovery transaction.
                pendingSnapshot = null
                return
            } else trace?.invoke("CHECKPOINT_REJECTED", "NO_OWNER_RECHECK_ACCEPTED")
        } else trace?.invoke("RESULT_REJECTED", "READ_NOT_ALLOWED")

        // The validated structural callback may synchronously start OCR or a
        // replacement structure read. Do not drain stale snapshots into that transaction.
        if (expectedGeneration != requestGeneration || requestInFlight) return
        val pending = pendingSnapshot
        pendingSnapshot = null
        if (mayDrainPending && pending != null && pending.stableKey() != requestedSnapshot.stableKey()) {
            request(pending)
        }
    }
}
