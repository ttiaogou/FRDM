package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.runtime.TargetAppReadinessController
import com.freedom.features.recovery.RecoveryScheduler

/** Shared interpretation, not a second transaction owner or a gesture permit. */
internal enum class ProfileScrollOutcome {
    COMPLETED,
    RETRYABLE_NOT_EXECUTED,
    UNKNOWN
}

/**
 * Run-volatile gate for a deferred or rejected profile ID swipe in either AI task.
 *
 * A definite non-execution is not a swipe. Keep the single real swipe opportunity available.
 * Repeated distinct deferrals on the same window use bounded recovery backoff; the
 * next fresh, complete and current profile observation may probe again without a
 * window-generation change. Callers still own action admission and the actual swipe budget.
 * No durable cursor, identity cache or gesture trajectory is altered.
 */
internal class MomoSayHiProfileDeferredRetryGate(
    private val sameWindowProbeDelayMs: Long =
        TargetAppReadinessController.DEFAULT_FOREGROUND_QUIET_PERIOD_MS
) {
    private var deferredWindowKey: String? = null
    private var deferredAtUptimeMs = 0L
    private var consecutiveDeferrals = 0
    private var lastDeferredRequestId: String? = null

    init { require(sameWindowProbeDelayMs >= 0L) }

    @Synchronized
    fun onDeferred(requestId: String, window: WindowRef, nowUptimeMs: Long) {
        if (requestId == lastDeferredRequestId) return
        val key = windowIdentity(window)
        if (key != deferredWindowKey) {
            deferredWindowKey = key
            consecutiveDeferrals = 0
        }
        consecutiveDeferrals = (consecutiveDeferrals + 1).coerceAtMost(RecoveryScheduler.fastRetryCount + 1)
        deferredAtUptimeMs = nowUptimeMs
        lastDeferredRequestId = requestId
    }

    /** The caller owns request identity, terminal arbitration and the actual swipe budget. */
    fun settle(
        outcome: ProfileScrollOutcome, requestId: String, window: WindowRef, nowUptimeMs: Long
    ): ProfileScrollOutcome {
        when (outcome) {
            ProfileScrollOutcome.COMPLETED -> reset()
            ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED -> onDeferred(requestId, window, nowUptimeMs)
            ProfileScrollOutcome.UNKNOWN -> Unit
        }
        return outcome
    }

    companion object {
        fun classifyResult(status: GestureExecutionStatus): ProfileScrollOutcome = when (status) {
            GestureExecutionStatus.COMPLETED -> ProfileScrollOutcome.COMPLETED
            GestureExecutionStatus.DEFERRED, GestureExecutionStatus.REJECTED -> ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED
            GestureExecutionStatus.CANCELLED, GestureExecutionStatus.FAILED -> ProfileScrollOutcome.UNKNOWN
        }

        /** Without a terminal callback, a rejection at the dispatch boundary is ambiguous:
         * the coordinator can also return REJECTED after a platform exception.
         */
        fun classifySubmission(submission: GestureSubmission, dispatchObserved: Boolean): ProfileScrollOutcome? =
            when (submission) {
                GestureSubmission.ACCEPTED -> null
                GestureSubmission.DEFERRED_NOT_READY -> ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED
                GestureSubmission.REJECTED -> if (dispatchObserved) ProfileScrollOutcome.UNKNOWN
                    else ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED
            }
    }

    /** Call only after a new complete profile snapshot and current-window verification. */
    @Synchronized
    fun mayAttempt(window: WindowRef, nowUptimeMs: Long): Boolean {
        val blockedKey = deferredWindowKey ?: return true
        if (windowIdentity(window) != blockedKey) {
            reset()
            return true
        }
        val delay = maxOf(sameWindowProbeDelayMs, RecoveryScheduler.readOnlyRetryDelayMs(consecutiveDeferrals))
        return nowUptimeMs >= deferredAtUptimeMs &&
            nowUptimeMs - deferredAtUptimeMs >= delay
    }

    @Synchronized
    fun reset() {
        deferredWindowKey = null
        deferredAtUptimeMs = 0L
        consecutiveDeferrals = 0
        lastDeferredRequestId = null
    }

    private fun windowIdentity(window: WindowRef): String =
        window.packageName + "|" + window.windowId + "|" +
            window.generation + "|" + window.activityClass
}
