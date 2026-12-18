package com.freedom.ocr.plugin.runtime

import com.paddle.ocr.engine.OcrInferenceDeadline
import java.util.concurrent.atomic.AtomicReference

/**
 * Independent of the engine and native cancellation locks. A phase token remains live until
 * the actual acquisition or inference AND its cleanup have returned. An escalated request
 * can never succeed; only its proven engine retirement can lift its own process quarantine.
 */
internal class OcrEngineRecoveryGuard(
    private val processFailure: AtomicReference<Failure?>,
    private val startedAtMs: Long,
    private val nowMs: () -> Long,
    private val escalate: (String) -> Unit,
    private val phase: Phase = Phase.INFERENCE,
    private val inferenceDeadline: OcrInferenceDeadline? = null,
    private val onQuarantined: (Failure) -> Unit = {},
) {
    enum class Phase { INFERENCE, COLD_LOAD }
    class Failure(val reason: String, val exitClaimed: Boolean = false)

    private val lock = Any()
    private var finished = false
    private var escalation: Failure? = null

    fun escalateIfDue(): Boolean {
        val failure = synchronized(lock) {
            if (finished || escalation != null) return false
            dueReasonLocked()?.let(::claimLocked)
        } ?: return false
        notifyFailure(failure)
        return true
    }

    fun escalateReleaseFailure(): Boolean = escalateOnce("ENGINE_RELEASE_FAILED")

    fun escalateWatchdogFailure(reason: String): Boolean = escalateOnce(reason)

    private fun dueReasonLocked(): String? {
        val deadline = inferenceDeadline
        if (phase == Phase.INFERENCE && deadline != null) {
            if (!deadline.isHardExitDue()) return null
            return "EXIT_GRACE_EXPIRED"
        }
        val budgetMs = if (phase == Phase.COLD_LOAD) COLD_LOAD_BUDGET_MS else HARD_EXIT_BUDGET_MS
        if (nowMs() - startedAtMs < budgetMs) return null
        return if (phase == Phase.COLD_LOAD) "COLD_LOAD_DEADLINE_EXPIRED" else "EXIT_GRACE_EXPIRED"
    }

    private fun escalateOnce(reason: String): Boolean {
        val failure = synchronized(lock) {
            if (finished || escalation != null) return false
            claimLocked(reason)
        }
        notifyFailure(failure)
        return true
    }

    // Called only under lock: publish the existing process quarantine before the
    // service worker can finish and release its physical request slot. No I/O here.
    private fun claimLocked(reason: String): Failure {
        val failure = Failure(reason)
        escalation = failure
        processFailure.compareAndSet(null, failure)
        return failure
    }

    // Schedule only the actual current fault, outside the guard lock, before reporting it.
    private fun notifyFailure(failure: Failure) {
        try {
            if (processFailure.get() === failure) onQuarantined(failure)
        } finally {
            escalate(failure.reason)
        }
    }

    fun failureReason(): String? = synchronized(lock) { escalation?.reason }

    /** Only the physical owner under engineLock may finish after the native call returned.
     * The optional proof retires the old engine (or confirms its completed retirement).
     * Keep quarantine throughout that work; an old token cannot clear a newer failure.
     */
    fun finish(retireAfterHardExit: (() -> Boolean)? = null): Boolean {
        var newlyClaimed: Failure? = null
        val failure = synchronized(lock) {
            if (finished) return escalation == null
            if (escalation == null) newlyClaimed = dueReasonLocked()?.let(::claimLocked)
            finished = true
            escalation
        }
        // A delayed watchdog cannot authorize late success; keep the same one-shot claim.
        newlyClaimed?.let(::notifyFailure)
        if (failure == null) return true
        if ((failure.reason == "EXIT_GRACE_EXPIRED" || failure.reason == "COLD_LOAD_DEADLINE_EXPIRED") &&
            processFailure.get() === failure && retireAfterHardExit?.invoke() == true
        ) {
            processFailure.compareAndSet(failure, null)
        }
        return false
    }

    companion object {
        const val PROCESS_EXIT_GRACE_MS = 10_000L

        /** Called only after the additional grace on the existing recovery executor.
         * Reserve the cross-process budget first; CAS arbitrates against safe retirement.
         * Once exit wins, the original fault token can no longer clear quarantine.
         */
        fun claimProcessExit(
            processFailure: AtomicReference<Failure?>,
            fault: Failure,
            releaseUnusedExit: () -> Unit,
            reserveExit: () -> Boolean,
        ): Boolean {
            if (fault.exitClaimed || processFailure.get() !== fault || !reserveExit()) return false
            if (processFailure.compareAndSet(fault, Failure(fault.reason, exitClaimed = true))) return true
            // Safe retirement won while the durable reservation was being acquired.
            // Only our newly acquired reservation can be returned; never clear another fault's budget.
            releaseUnusedExit()
            return false
        }

        // Model preparation (including bundled asset install/hash) and native engine
        // acquisition share this separate hard limit; they have no RunOptions to cancel.
        const val COLD_LOAD_BUDGET_MS = 30_000L
        const val EXIT_GRACE_MS = 2_000L
        const val HARD_EXIT_BUDGET_MS = OcrInferenceDeadline.HOT_INFERENCE_BUDGET_MS + EXIT_GRACE_MS
    }
}
