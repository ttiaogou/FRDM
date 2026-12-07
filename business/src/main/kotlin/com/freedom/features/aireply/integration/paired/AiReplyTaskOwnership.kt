package com.freedom.features.aireply.integration.paired

import com.freedom.core.runtime.ScheduledTask
import com.freedom.features.recovery.RecoveryContext
import com.freedom.features.aireply.shared.task.AiReplyTaskYieldReason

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
 * Owns state for the private-messages/received-greetings paired workflow.
 * Task leases remain owned by the shared AiReplyTaskLeaseOwner.
 */
internal class AiReplyTaskOwnership {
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
    var suspendedPrivateRecovery: RecoveryContext.Snapshot? = null
        private set
    var greetingsPageProbePending = false
    var greetingsOwnershipRecheckPending = false
    var greetingsProbeOrdinaryInboxConfirmed = false
    var greetingsProbePrivateRouteWon = false

    fun retainSuspendedPrivateRecovery(snapshot: RecoveryContext.Snapshot) {
        suspendedPrivateRecovery = snapshot
    }

    fun clearSuspendedPrivateRecovery() {
        suspendedPrivateRecovery = null
    }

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

    /** Applies paired yield facts to the existing wake/continuation ports. */
    fun schedulePairedContinuation(
        privateYield: AiReplyTaskYieldReason?,
        greetingYield: AiReplyTaskYieldReason?,
        visibleWork: Boolean,
        enterIdle: (PairWakeMode) -> Unit,
        requestWake: (PairWakeMode, Boolean) -> Unit,
        scheduleFullInspection: (Long) -> Unit,
        onLog: (String) -> Unit
    ) {
        val refreshPrivate = privateYield == AiReplyTaskYieldReason.TRAVERSAL_EXHAUSTED
        val privateNoRunnable = privateYield?.hasNoImmediatelyRunnableWork == true
        val greetingNoRunnable = greetingYield?.hasNoImmediatelyRunnableWork == true
        onLog("跨任务循环[CONTINUATION]：private=$privateYield；greetings=$greetingYield；visibleWork=$visibleWork")
        if (privateNoRunnable && greetingNoRunnable && !visibleWork) {
            enterIdle(if (refreshPrivate) PairWakeMode.REFRESH_PRIVATE else PairWakeMode.RESUME_PRIVATE)
        } else if (refreshPrivate) {
            requestWake(PairWakeMode.REFRESH_PRIVATE, true)
            scheduleFullInspection(0L)
        } else {
            requestWake(PairWakeMode.RESUME_PRIVATE, true)
            scheduleFullInspection(0L)
        }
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

}
