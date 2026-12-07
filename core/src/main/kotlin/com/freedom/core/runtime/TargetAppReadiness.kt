package com.freedom.core.runtime

import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel

/**
 * Formal readiness of the target application for autonomous screen interaction.
 * This is deliberately separate from AccessibilityService connection/initialization state.
 */
enum class TargetAppReadinessStatus {
    UNKNOWN,
    STARTING,
    BLOCKED,
    READY
}

data class TargetAppPageReadiness(
    val ready: Boolean,
    val reason: String,
    val blockingReason: String? = null,
    /** A fresh inspection may be retried; this does not authorize a gesture. */
    val retryable: Boolean = false,
    /** Bound action proof for an owned subwindow with no independent Activity. */
    val transactionChildWindowConfirmed: Boolean = false,
    val inspectionErrorType: String? = null
)

data class TargetAppReadinessEvidence(
    val targetPackage: String,
    val foregroundPackage: String,
    val activityClass: String,
    val runMode: RunMode?,
    val windowId: Int,
    val pageGeneration: Long,
    val activeWindowAvailable: Boolean,
    val blockingReason: String? = null,
    val businessPageReady: Boolean = false,
    val businessPageReason: String = "",
    /** Only a fresh command-bound page inspection may set this; ordinary probes default false. */
    val transactionChildWindowConfirmed: Boolean = false,
    val inspectionErrorType: String? = null
)

data class TargetAppReadinessSnapshot(
    val status: TargetAppReadinessStatus = TargetAppReadinessStatus.UNKNOWN,
    val targetPackage: String = "",
    val foregroundPackage: String = "",
    val activityClass: String = "",
    val runMode: RunMode? = null,
    val windowId: Int = -1,
    val pageGeneration: Long = -1L,
    val observedAtUptimeMs: Long = 0L,
    val reason: String = "尚未执行目标应用就绪检查"
) {
    /** Match a freshly evaluated observation to an exact action window; never a reusable write permit. */
    fun isReadyForWindow(window: WindowRef, mode: RunMode): Boolean =
        status == TargetAppReadinessStatus.READY && runMode == mode &&
            targetPackage.isNotBlank() && targetPackage == foregroundPackage &&
            targetPackage == window.packageName &&
            activityClass.isNotBlank() && activityClass == window.activityClass &&
            windowId >= 0 && windowId == window.windowId &&
            pageGeneration >= 0L && pageGeneration == window.generation
}

/**
 * Owns the last observed readiness state. A fresh evidence evaluation is required for every
 * autonomous dispatch; this snapshot is diagnostic state, not a reusable permission token.
 */
class TargetAppReadinessController(
    private val foregroundQuietPeriodMs: Long = DEFAULT_FOREGROUND_QUIET_PERIOD_MS,
    private val onTransition: (RunDiagnosticInput) -> Unit = {}
) {
    private val lock = Any()
    private var targetForegroundSinceUptimeMs: Long? = null

    init {
        require(foregroundQuietPeriodMs >= 0L) { "foregroundQuietPeriodMs cannot be negative" }
    }

    /** Records the first confirmed active-window observation after the target enters foreground. */
    fun observeForegroundPackage(targetPackage: String, foregroundPackage: String, nowUptimeMs: Long) {
        synchronized(lock) {
            if (targetPackage.isBlank() || foregroundPackage != targetPackage) {
                targetForegroundSinceUptimeMs = null
            } else if (targetForegroundSinceUptimeMs == null) {
                targetForegroundSinceUptimeMs = nowUptimeMs
            }
        }
    }

    @Volatile
    private var snapshot = TargetAppReadinessSnapshot()

    fun current(): TargetAppReadinessSnapshot = snapshot

    /** Read-only wait hint, never an authorization to dispatch. */
    fun foregroundQuietRemainingMs(nowUptimeMs: Long): Long? = synchronized(lock) {
        targetForegroundSinceUptimeMs?.let {
            (foregroundQuietPeriodMs - (nowUptimeMs - it)).coerceAtLeast(0L)
        }
    }

    fun evaluate(evidence: TargetAppReadinessEvidence, nowUptimeMs: Long): TargetAppReadinessSnapshot {
        observeForegroundPackage(evidence.targetPackage, evidence.foregroundPackage.takeIf {
            evidence.activeWindowAvailable
        }.orEmpty(), nowUptimeMs)
        val foregroundQuietRemainingMs = if (evidence.runMode == RunMode.AI_REPLY) {
            foregroundQuietRemainingMs(nowUptimeMs)
        } else {
            0L
        }
        val (status, reason, diagnosticReason) = when {
            evidence.runMode == null ->
                Triple(TargetAppReadinessStatus.UNKNOWN, "当前没有有效运行模式；禁止自主手势", DiagnosticReason.NO_RUN_MODE)
            !evidence.activeWindowAvailable || evidence.foregroundPackage.isBlank() ->
                Triple(TargetAppReadinessStatus.STARTING, "尚未取得当前活动窗口；等待目标应用完成前台启动", DiagnosticReason.WINDOW_UNAVAILABLE)
            evidence.targetPackage.isBlank() ->
                Triple(TargetAppReadinessStatus.BLOCKED, "目标应用包名尚未配置；禁止自主手势", DiagnosticReason.TARGET_NOT_CONFIGURED)
            evidence.foregroundPackage != evidence.targetPackage ->
                Triple(TargetAppReadinessStatus.BLOCKED,
                    "目标应用不在最前台：foreground=${evidence.foregroundPackage}；target=${evidence.targetPackage}", DiagnosticReason.FOREGROUND_CHANGED)
            evidence.windowId < 0 ->
                Triple(TargetAppReadinessStatus.STARTING, "当前活动窗口身份尚未确认", DiagnosticReason.WINDOW_ID_PENDING)
            !evidence.blockingReason.isNullOrBlank() ->
                Triple(TargetAppReadinessStatus.BLOCKED, evidence.blockingReason, DiagnosticReason.OVERLAY_BLOCKED)
            evidence.activityClass.isBlank() &&
                !(evidence.businessPageReady && evidence.transactionChildWindowConfirmed) ->
                Triple(TargetAppReadinessStatus.STARTING, "当前 Activity 身份尚未确认", DiagnosticReason.ACTIVITY_PENDING)
            !evidence.businessPageReady ->
                Triple(TargetAppReadinessStatus.STARTING, evidence.businessPageReason.ifBlank {
                    "当前页面尚未达到该运行模式的可操作条件"
                }, if (evidence.inspectionErrorType != null) DiagnosticReason.PAGE_INSPECTION_FAILED else DiagnosticReason.BUSINESS_PAGE_PENDING)
            foregroundQuietRemainingMs == null || foregroundQuietRemainingMs > 0L ->
                Triple(TargetAppReadinessStatus.STARTING,
                    "目标应用已进入前台；启动保护静默观察中；剩余=${foregroundQuietRemainingMs ?: foregroundQuietPeriodMs}ms；禁止自主手势", DiagnosticReason.FOREGROUND_QUIET)
            else -> Triple(TargetAppReadinessStatus.READY,
                if (evidence.activityClass.isBlank())
                    "当前事务子窗口及本次动作已确认；无需独立 Activity"
                else "目标应用前台静默${foregroundQuietPeriodMs}ms已完成，Activity、窗口及业务页面条件均已确认",
                if (evidence.activityClass.isBlank()) DiagnosticReason.CHILD_READY else DiagnosticReason.PAGE_READY)
        }

        val next = TargetAppReadinessSnapshot(
            status = status,
            targetPackage = evidence.targetPackage,
            foregroundPackage = evidence.foregroundPackage,
            activityClass = evidence.activityClass,
            runMode = evidence.runMode,
            windowId = evidence.windowId,
            pageGeneration = evidence.pageGeneration,
            observedAtUptimeMs = nowUptimeMs,
            reason = reason
        )
        val previous = synchronized(lock) {
            val old = snapshot
            snapshot = next
            old
        }
        if (previous.status != next.status || previous.reason != next.reason ||
            previous.activityClass != next.activityClass || previous.windowId != next.windowId ||
            previous.pageGeneration != next.pageGeneration || previous.runMode != next.runMode
        ) {
            emitTransition(previous, next, diagnosticReason, evidence.inspectionErrorType)
        }
        return next
    }

    fun markStarting(runMode: RunMode, reason: String, nowUptimeMs: Long) {
        synchronized(lock) { targetForegroundSinceUptimeMs = null }
        updateWithoutEvidence(
            TargetAppReadinessSnapshot(
                status = TargetAppReadinessStatus.STARTING,
                runMode = runMode,
                observedAtUptimeMs = nowUptimeMs,
                reason = reason
            ), DiagnosticReason.START_REQUESTED
        )
    }

    fun invalidate(reason: String, nowUptimeMs: Long) {
        updateWithoutEvidence(
            TargetAppReadinessSnapshot(
                status = TargetAppReadinessStatus.UNKNOWN,
                observedAtUptimeMs = nowUptimeMs,
                reason = reason
            ), DiagnosticReason.INVALIDATED
        )
    }

    companion object {
        const val DEFAULT_FOREGROUND_QUIET_PERIOD_MS = 5_000L
    }

    // Readiness is an observation, not a failure merely because permission is absent.
    // Explicitly identify configuration faults without reading arbitrary reason text.
    private enum class DiagnosticReason(val level: RunLogLevel = RunLogLevel.INFO) {
        NO_RUN_MODE, WINDOW_UNAVAILABLE, TARGET_NOT_CONFIGURED(RunLogLevel.WARN),
        FOREGROUND_CHANGED, WINDOW_ID_PENDING, OVERLAY_BLOCKED, ACTIVITY_PENDING,
        BUSINESS_PAGE_PENDING, PAGE_INSPECTION_FAILED(RunLogLevel.ERROR), FOREGROUND_QUIET, CHILD_READY, PAGE_READY, START_REQUESTED, INVALIDATED
    }

    private fun emitTransition(previous: TargetAppReadinessSnapshot, current: TargetAppReadinessSnapshot,
                               diagnosticReason: DiagnosticReason, inspectionErrorType: String? = null) {
        runCatching {
            onTransition(RunDiagnosticInput(
                eventType = "TARGET_APP_READINESS_TRANSITION", level = diagnosticReason.level,
                category = RunLogCategory.NAVIGATION, component = "TargetAppReadinessController",
                message = "目标应用就绪状态[TRANSITION]：${previous.status}->${current.status}；" +
                    "mode=${current.runMode?.name ?: "NONE"}；package=${current.foregroundPackage.ifBlank { "UNKNOWN" }}；" +
                    "activity=${current.activityClass.ifBlank { "UNKNOWN" }}；windowId=${current.windowId}；" +
                    "pageGeneration=${current.pageGeneration}；reason=${current.reason}",
                previousState = previous.status.name, currentState = current.status.name,
                result = current.status.name, reason = diagnosticReason.name,
                errorType = inspectionErrorType.takeIf { diagnosticReason == DiagnosticReason.PAGE_INSPECTION_FAILED },
                packageName = current.foregroundPackage.takeIf(String::isNotBlank),
                activityClass = current.activityClass.takeIf(String::isNotBlank),
                windowId = current.windowId.takeIf { it >= 0 },
                pageGeneration = current.pageGeneration.takeIf { it >= 0 },
                windowGeneration = current.pageGeneration.takeIf { it >= 0 }
            ))
        }
    }

    private fun updateWithoutEvidence(next: TargetAppReadinessSnapshot, diagnosticReason: DiagnosticReason) {
        val previous = synchronized(lock) {
            val old = snapshot
            snapshot = next
            old
        }
        if (previous.status != next.status || previous.reason != next.reason ||
            previous.runMode != next.runMode
        ) {
            emitTransition(previous, next, diagnosticReason)
        }
    }
}
