package com.freedom.adapters.social.momo.receivedgreetings

import android.os.SystemClock
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskLease

/**
 * Owns delayed fresh-snapshot recovery for the received-greetings list.
 *
 * 本协调器只管理延迟调度与恢复门禁，不缓存无障碍根节点或行定位器；每次执行都要求 Adapter 重新读取快照。
 * Every scheduled pass reacquires a fresh snapshot after navigation, gesture, and settle guards pass.
 */
internal class MomoSayHiListSnapshotCoordinator(
    private val recoveryPolicy: MomoSayHiListSnapshotRecoveryPolicy,
    private val isNavigationRelevant: () -> Boolean,
    private val isGestureBusy: () -> Boolean,
    private val beforeFreshInspection: () -> Unit,
    private val inspectFreshSnapshot: () -> Unit,
    private val onLog: (String) -> Unit,
    private val scheduleReadOnlyObservation: (Long, () -> Unit) -> ScheduledTask,
    private val currentGeneration: () -> Long,
    private val currentLease: () -> TaskLease?,
    private val elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime
) {
    private class Inspection(val generation: Long, val lease: TaskLease?) {
        var scheduled: ScheduledTask? = null
    }

    @Volatile private var pending: Inspection? = null

    private fun isCurrent(inspection: Inspection): Boolean =
        inspection.generation == currentGeneration() && inspection.lease == currentLease()

    /** The fallback bit selects a fresh full Momo window scan instead of the retained list subtree. */
    @Volatile
    var forceFullListSnapshot: Boolean = false
        private set

    val isPending: Boolean get() = pending?.let(::isCurrent) == true

    fun requestFullListFallback() {
        forceFullListSnapshot = true
    }

    fun markListSnapshotComplete() {
        forceFullListSnapshot = false
    }

    fun reset() {
        cancelPending()
        forceFullListSnapshot = false
        recoveryPolicy.reset()
    }

    private fun cancelPending() {
        val previous = pending
        pending = null
        previous?.scheduled?.cancel()
    }

    fun scheduleInspection(delayMs: Long, reason: String, retry: Boolean) {
        if (!isNavigationRelevant()) return
        if (isPending) return
        cancelPending()
        val inspection = Inspection(currentGeneration(), currentLease())
        pending = inspection
        inspection.scheduled = scheduleReadOnlyObservation(delayMs) observe@{
            if (pending !== inspection) return@observe
            pending = null
            if (!isCurrent(inspection) || !isNavigationRelevant()) return@observe
            if (isGestureBusy() || recoveryPolicy.isGestureInFlight()) {
                scheduleInspection(
                    delayMs = 250L,
                    reason = "GESTURE_STILL_IN_FLIGHT",
                    retry = retry
                )
                return@observe
            }
            val settleRemainingMs = recoveryPolicy.remainingSettleMs(elapsedRealtimeMs())
            if (settleRemainingMs > 0L) {
                scheduleInspection(
                    delayMs = settleRemainingMs,
                    reason = "POST_GESTURE_SETTLE_WINDOW",
                    retry = retry
                )
                return@observe
            }
            // Every scheduled pass reacquires a fresh root. Event-owned node data is never reused.
            beforeFreshInspection()
            onLog("收到招呼列表快照恢复：执行新鲜只读快照复核；来源=$reason；retry=$retry；延迟=${delayMs}ms")
            inspectFreshSnapshot()
        }
    }

    fun handleIncompleteSnapshot(
        windowKey: String,
        stopReason: String,
        visitedNodes: Int,
        targetedSubtree: Boolean
    ) {
        val failedScopeLabel = when {
            targetedSubtree -> "LISTVIEW_SUBTREE"
            forceFullListSnapshot -> "ACTIVE_WINDOW_FALLBACK"
            else -> "ACTIVE_WINDOW"
        }
        val decision = recoveryPolicy.onSnapshotIncomplete(windowKey)
        if (!targetedSubtree && stopReason == "ACTIVE_WINDOW_ROOT_UNAVAILABLE") {
            // Switch the next attempt to all visible Momo windows rather than repeating
            // the same active/focused root lookup.
            forceFullListSnapshot = true
        }
        if (targetedSubtree && decision.attempt >= 2) {
            // After two targeted failures, reacquire a full Activity root for fresh
            // diagnostics and locator refresh instead of retaining a stale list path.
            forceFullListSnapshot = true
        }
        onLog(
            "收到招呼列表快照[RETRY]：stopReason=$stopReason；visited=$visitedNodes；" +
                "scope=$failedScopeLabel；" +
                "attempt=${decision.attempt}/${decision.maximumAttempts}；" +
                "nextScope=${if (forceFullListSnapshot) "ACTIVE_WINDOW_FALLBACK" else "SAME_SCOPE"}；" +
                "delay=${decision.delayMs}ms；等待新快照，不派发滚动手势"
        )
        scheduleInspection(
            delayMs = decision.delayMs,
            reason = stopReason,
            retry = true
        )
    }
}
