package com.freedom.ocr.plugin.runtime

import com.paddle.ocr.engine.OcrInferenceDeadline

/**
 * Independent of the engine and native cancellation locks. A phase token remains live until
 * the actual acquisition or inference AND its cleanup have returned. Escalation is irreversible.
 */
internal class OcrEngineRecoveryGuard(
    private val startedAtMs: Long,
    private val nowMs: () -> Long,
    private val escalate: (String) -> Unit,
    private val phase: Phase = Phase.INFERENCE,
    private var inferenceDeadline: OcrInferenceDeadline? = null,
) {
    enum class Phase { INFERENCE, COLD_LOAD }

    private val lock = Any()
    private var finished = false
    private var escalated = false
    private var escalationReason: String? = null

    fun escalateIfDue(): Boolean {
        val reason = synchronized(lock) {
            if (finished || escalated) return false
            dueReasonLocked()?.also {
                escalated = true;
                escalationReason = it
            }
        } ?: return false
        // Process isolation is an external side effect: never run it under the guard lock.
        escalate(reason)
        return true
    }

    fun observeInferenceDeadline(deadline: OcrInferenceDeadline) =
        synchronized(lock) {
            check(phase == Phase.INFERENCE && inferenceDeadline == null)
            inferenceDeadline = deadline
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
        val claimed = synchronized(lock) {
            if (finished || escalated) false else {
                escalated = true
                escalationReason = reason
                true
            }
        }
        if (!claimed) return false
        // Claim first, then invoke outside the lock; competing callers cannot duplicate it.
        escalate(reason)
        return true
    }

    fun failureReason(): String? = synchronized(lock) { escalationReason }

    /** Only the actual service worker may finish this guard, after cleanup. */
    fun finish(): Boolean {
        var reason: String? = null
        val safeExit = synchronized(lock) {
            if (!finished && !escalated) {
                reason = dueReasonLocked()
                if (reason != null) {
                    escalated = true
                    escalationReason = reason
                }
            }
            finished = true
            !escalated
        }
        // A delayed watchdog cannot authorize late success; keep the same one-shot claim.
        reason?.let(escalate)
        return safeExit
    }

    companion object {
        // Model preparation (including bundled asset install/hash) and native engine
        // acquisition share this separate hard limit; they have no RunOptions to cancel.
        const val COLD_LOAD_BUDGET_MS = 30_000L
        const val EXIT_GRACE_MS = 2_000L
        const val HARD_EXIT_BUDGET_MS = OcrInferenceDeadline.HOT_INFERENCE_BUDGET_MS + EXIT_GRACE_MS
    }
}
