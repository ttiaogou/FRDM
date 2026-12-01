package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.runtime.TargetAppReadinessController
import com.freedom.features.recovery.RecoveryScheduler

/**
 * Run-volatile gate for a deferred received-greetings profile ID swipe.
 *
 * A DEFERRED result is not a swipe. Keep the single real swipe opportunity available.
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
