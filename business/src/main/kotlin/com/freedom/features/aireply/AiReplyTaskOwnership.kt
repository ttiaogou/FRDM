package com.freedom.features.aireply

import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskExecutionController

/** Shared business yield reason; neither a lease release nor a traversal state. */
internal enum class AiReplyTaskYieldReason {
    TRAVERSAL_EXHAUSTED,
    SAFE_SESSION_BOUNDARY,
    DEFERRED_WORK;

    val hasNoImmediatelyRunnableWork: Boolean
        get() = this == TRAVERSAL_EXHAUSTED || this == DEFERRED_WORK
}

/** Run-local scheduling credit, independent of the durable contact/media ledger.
 * Only a unique confirmed send AND verified return receipt is admitted by the runtime.
 * Retrying a handoff must not consume credit; reset a slice only after actual transfer.
 */
internal class AiReplyTaskSliceQuota {
    companion object { const val LIMIT = 2 }
    private val countedReceipts = HashSet<String>()
    // Distinct participants within a slice; receipt replay is blocked for the entire run.
    private val countedParticipants = HashSet<String>()
    var completed: Int = 0
        private set
    val reached: Boolean get() = completed >= LIMIT

    fun record(receipt: String, participantKey: String = receipt): Boolean {
        if (receipt.isBlank() || participantKey.isBlank() || !countedReceipts.add(receipt)) return false
        if (reached || !countedParticipants.add(participantKey)) return false
        completed += 1
        return true
    }

    fun finishSlice() {
        completed = 0
        countedParticipants.clear()
    }
    fun resetRun() {
        finishSlice()
        countedReceipts.clear()
    }
}

/**
 * AI Reply 对通用任务执行控制器的领域适配门面。
 * 私聊与收到招呼共享同一个控制器实例，以支持原子租约转交。
 */
internal class AiReplyTaskOwnership(
    coordinator: TaskCoordinator?,
    currentRunGeneration: () -> Long,
    onLog: (String) -> Unit
) {
    // R07-G: run-local paired-task scheduling facts; the delegate alone owns leases.
    // Task-local yield and pair wake are independent facts.
    var privateToGreetingsHandoff: AiReplyTaskYieldReason? = null
        private set
    private val privateSliceQuota = AiReplyTaskSliceQuota()
    private val greetingSliceQuota = AiReplyTaskSliceQuota()
    val privateSliceCompleted: Int get() = privateSliceQuota.completed
    val privateSliceReached: Boolean get() = privateSliceQuota.reached
    val greetingSliceCompleted: Int get() = greetingSliceQuota.completed
    val greetingSliceReached: Boolean get() = greetingSliceQuota.reached
    var pendingPrivateQuotaReceipt: String? = null
        private set
    var pendingPrivateQuotaParticipantKey: String? = null
        private set
    var privateQuotaReturnReady = false
        private set
    enum class PairWakeMode { REFRESH_PRIVATE, RESUME_PRIVATE }
    class PairWake(val mode: PairWakeMode, due: Boolean, retryAttempt: Int = 0) {
        var due: Boolean = due
            private set
        var retryAttempt: Int = retryAttempt
            private set

        internal fun markDue() { due = true }
        internal fun deferObservation() {
            due = true
            retryAttempt += 1
        }
    }
    var pairWake: PairWake? = null
        private set
    // A deferred yield owes the original relocation a retry before yielding again.
    var privateRelocationRetryOwed = false
        private set
    /** Limits repeated handoff lease churn while the original private checkpoint stays pending. */
    val crossTaskGreetingsHandoffRetryGate = CrossTaskGreetingsHandoffRetryGate()
    var crossTaskGreetingsHandoffRetryTask: ScheduledTask? = null

    fun retainPrivateQuotaReceipt(sendConfirmationId: String, participantKey: String = sendConfirmationId) {
        if (sendConfirmationId.isBlank() || participantKey.isBlank() || privateQuotaReturnReady ||
            pendingPrivateQuotaReceipt == sendConfirmationId
        ) return
        pendingPrivateQuotaReceipt = sendConfirmationId
        pendingPrivateQuotaParticipantKey = participantKey
        privateQuotaReturnReady = false
    }

    fun markPrivateQuotaReturnReady(sendConfirmationId: String?) {
        if (sendConfirmationId != null && pendingPrivateQuotaReceipt == sendConfirmationId) {
            privateQuotaReturnReady = true
        }
    }

    fun discardUnreadyPrivateQuotaReceipt() {
        if (!privateQuotaReturnReady) pendingPrivateQuotaReceipt = null
        if (!privateQuotaReturnReady) pendingPrivateQuotaParticipantKey = null
    }

    fun clearPrivateQuotaReceipt() {
        pendingPrivateQuotaReceipt = null
        pendingPrivateQuotaParticipantKey = null
        privateQuotaReturnReady = false
    }

    fun recordPrivateSliceReceipt(receipt: String, participantKey: String = receipt): Boolean =
        privateSliceQuota.record(receipt, participantKey)

    fun recordGreetingSliceReceipt(receipt: String): Boolean = greetingSliceQuota.record(receipt)

    /** Ends the greeting slice only after its verified task transfer. */
    fun finishGreetingSliceTransfer(): Int {
        val completed = greetingSliceQuota.completed
        greetingSliceQuota.finishSlice()
        privateToGreetingsHandoff = null
        return completed
    }

    /** Commits the private yield and its retry obligation after greeting lease admission. */
    fun completePrivateHandoff(reason: AiReplyTaskYieldReason): Int {
        val completed = privateSliceQuota.completed
        privateToGreetingsHandoff = reason
        privateSliceQuota.finishSlice()
        if (reason == AiReplyTaskYieldReason.DEFERRED_WORK) privateRelocationRetryOwed = true
        return completed
    }

    /** Applies a verified greeting takeover to a reached private quota, if still unhanded. */
    fun completeVerifiedGreetingsTakeover(): Int? {
        if (privateToGreetingsHandoff != null || !privateSliceQuota.reached) return null
        val completed = privateSliceQuota.completed
        privateToGreetingsHandoff = AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY
        privateSliceQuota.finishSlice()
        return completed
    }

    fun markPrivateRelocationRetryCompleted() {
        privateRelocationRetryOwed = false
    }

    fun requestPairWake(mode: PairWakeMode, due: Boolean): PairWake {
        val wake = PairWake(mode, due)
        pairWake = wake
        return wake
    }

    fun clearPairWake() {
        pairWake = null
    }

    /** Marks the current wake due, optionally rejecting a stale scheduled callback. */
    fun markPairWakeDue(expected: PairWake? = null): PairWake? {
        val wake = pairWake ?: return null
        if (expected != null && wake !== expected) return null
        wake.markDue()
        return wake
    }

    /** Marks a wake due and advances its read-only observation retry interval. */
    fun deferPairWakeObservation(): PairWake? {
        val wake = pairWake ?: return null
        wake.deferObservation()
        return wake
    }

    /** Transfers a verified wake intent into the private task yield and retires the wake. */
    fun completeGreetingsTakeoverFromPairWake(): AiReplyTaskYieldReason? {
        val wake = pairWake ?: return null
        val reason = if (wake.mode == PairWakeMode.REFRESH_PRIVATE) {
            AiReplyTaskYieldReason.TRAVERSAL_EXHAUSTED
        } else AiReplyTaskYieldReason.DEFERRED_WORK
        privateToGreetingsHandoff = reason
        clearPairWake()
        return reason
    }

    fun resetPairedRun() {
        privateToGreetingsHandoff = null
        privateRelocationRetryOwed = false
        privateSliceQuota.resetRun()
        greetingSliceQuota.resetRun()
        clearPrivateQuotaReceipt()
    }

    fun resetCrossTaskGreetingsHandoffRetry() {
        crossTaskGreetingsHandoffRetryTask?.cancel()
        crossTaskGreetingsHandoffRetryTask = null
        crossTaskGreetingsHandoffRetryGate.reset()
    }

    private val delegate = TaskExecutionController(
        coordinator = coordinator,
        currentRunGeneration = currentRunGeneration,
        onLog = onLog
    )

    fun beginRun(generation: Long) = delegate.beginRun(generation)

    fun claim(taskId: String, reason: String): Boolean = delegate.claim(taskId, reason)

    fun owns(taskId: String): Boolean = delegate.owns(taskId)

    fun activeTaskId(): String? = delegate.activeTaskId()

    fun release(taskId: String, reason: String): Boolean = delegate.release(taskId, reason)

    fun releaseCurrent(reason: String) = delegate.releaseCurrent(reason)

    fun reset(reason: String) = delegate.reset(reason)
}
