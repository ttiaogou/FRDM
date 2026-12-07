package com.freedom.features.aireply.shared.read

import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPagePort
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.MessageWorkAreaNavigationOutcome

/**
 * Feature-owned startup readiness gate for the verified Message work area.
 * It owns only startup gate state/tasks. Session traversal state remains in AiReplyObservationRuntime.
 */
internal class AiReplyStartupReadinessCoordinator(
    private val scheduler: TaskScheduler,
    private val chatPagePort: ChatPagePort,
    private val targetPackage: () -> String,
    private val isAiReplyActive: () -> Boolean,
    private val isSessionRunStarted: () -> Boolean,
    private val inspectFreshPageSnapshot: () -> ChatPageSnapshot?,
    private val isMessageViewportPositionedAgainstTab: (ChatPageSnapshot, ScreenRect, ScreenRect) -> Boolean,
    private val hasRelevantMessageStructureDelta: (ChatPageSnapshot, ChatPageSnapshot, ScreenRect, ScreenRect) -> Boolean,
    private val onConfirmed: (ChatPageSnapshot) -> Unit,
    private val onTimedOut: () -> Unit,
    private val onLog: (String) -> Unit,
    private val foregroundQuietRemainingMs: () -> Long = { 0L },
    private val onFault: (String, Int, ChatPageSnapshot?) -> Unit = { _, _, _ -> }
) {
    companion object {
        private const val MAX_STARTUP_MESSAGE_TAB_RETRIES = 75
        private const val MAX_STARTUP_MESSAGE_TAB_TAPS = 1
        private const val STARTUP_MESSAGE_TAB_RETRY_DELAY_MS = 400L
        private const val STARTUP_NAVIGATION_VERIFY_DELAY_MS = 900L
        private const val STARTUP_STABILITY_CONFIRM_DELAY_MS = 300L
        private const val REQUIRED_STARTUP_STABLE_SAMPLES = 3
    }

    private var task: ScheduledTask? = null
    private var generation = 0L
    private var taskTicket = 0L
    private var retryCount = 0
    private var suspendedForRecovery = false
    private var verificationStarted = false
    private var tapAttempts = 0
    private var tapAttemptSequence = 0L
    private var pendingTapAttemptId: Long? = null
    private var beforeTap: ChatPageSnapshot? = null
    private var stableSamples = 0
    private var lastStableSnapshot: ChatPageSnapshot? = null
    var timedOut: Boolean = false
        private set
    var workAreaConfirmed: Boolean = false
        private set
    var initializationPending: Boolean = false
        private set

    fun resetForRun(sessionStarted: Boolean) {
        cancelRecovery()
        resetState(sessionStarted)
    }

    fun resetState(sessionStarted: Boolean) {
        initializationPending = sessionStarted
        suspendedForRecovery = false
        verificationStarted = false
        workAreaConfirmed = !sessionStarted
        retryCount = 0
        tapAttempts = 0
        pendingTapAttemptId = null
        timedOut = false
    }

    fun markInitializationComplete(reason: String) {
        if (!initializationPending) return
        initializationPending = false
        workAreaConfirmed = true
        cancelRecovery()
        onLog("AI启动就绪[INITIALIZATION_COMPLETE]：$reason；后续任务由最新页面结构决定")
    }

    fun markWorkAreaConfirmed() {
        workAreaConfirmed = true
        cancelRecovery()
    }

    fun markVerifiedWorkAreaAdmitted() {
        initializationPending = false
        workAreaConfirmed = true
        cancelRecovery()
    }

    fun cancelRecovery() {
        task?.cancel()
        task = null
        generation += 1L
        pendingTapAttemptId = null
        beforeTap = null
        stableSamples = 0
        lastStableSnapshot = null
    }

    /**
     * The shared recovery owner must finish its page/lease verification before the
     * startup owner resumes. Invalidated taps never regain their real-tap allowance.
     */
    fun suspendForPageRecovery() {
        if (!initializationPending || workAreaConfirmed) return
        suspendedForRecovery = true
        cancelRecovery()
    }

    /** Resume the original startup gate without creating a second navigation allowance. */
    fun resumeAfterPageRecovery(): Boolean {
        if (!suspendedForRecovery || !initializationPending || workAreaConfirmed ||
            !isSessionRunStarted() || !isAiReplyActive()
        ) return false
        suspendedForRecovery = false
        verificationStarted = true
        timedOut = false
        retryCount = 0
        onLog("AI 启动导航[RECOVERY_REVERIFY]：原启动工作区尚未确认；重新采集三次新鲜证据，保留原点击额度")
        runProbe(generation)
        return true
    }

    /** Page-selected startup may receive repeated observations; never reset an active probe. */
    fun beginVerificationIfNeeded() {
        if (verificationStarted || suspendedForRecovery || !initializationPending || workAreaConfirmed) return
        beginVerification()
    }

    /**
     * Called only after the runtime has independently confirmed the ordinary inbox
     * and its lease, and no checkpoint or other task owns the observation.
     * An orphaned probe must not silently retain verificationStarted forever.
     * Never reset a consumed navigation allowance or borrow old stable samples.
     */
    fun continueVerificationIfIdle(snapshot: ChatPageSnapshot, expectedInitialStart: Boolean) {
        if (!initializationPending || workAreaConfirmed || !isSessionRunStarted() || !isAiReplyActive()) return
        if (resumeAfterPageRecovery() || task != null) return
        if (!verificationStarted) {
            if (!expectedInitialStart) reportFault("UNKNOWN_STARTUP_CONTINUATION_LOST", snapshot)
            beginVerificationIfNeeded()
            return
        }
        reportFault("UNKNOWN_STARTUP_CONTINUATION_LOST", snapshot)
        onLog("AI 启动导航[CONTINUATION_REARMED]：原启动验证未完成且无待执行回调；保留点击额度，重新取得新鲜证据")
        cancelRecovery()
        if (timedOut) {
            timedOut = false
            retryCount = 0
        }
        scheduleRetry(generation, "启动验证续接回调缺失；重新采集页面", snapshot)
    }

    /** Observation only; an evidence failure must not block recovery. */
    private fun reportFault(reason: String, snapshot: ChatPageSnapshot?) {
        runCatching { onFault(reason, retryCount, snapshot) }
    }

    /** A cancelled old callback must never clear its replacement's pending handle. */
    private fun scheduleProbeTask(delayMs: Long, expectedGeneration: Long, probe: () -> Unit) {
        val ticket = ++taskTicket
        task = scheduler.schedule(delayMs) {
            if (expectedGeneration != generation || ticket != taskTicket || task == null) return@schedule
            task = null
            if (!isSessionRunStarted() || !isAiReplyActive()) return@schedule
            probe()
        }
    }

    /** Starts bounded Activity readiness and Message-tab verification. */
    fun beginVerification() {
        verificationStarted = true
        retryCount = 0
        tapAttempts = 0
        timedOut = false
        workAreaConfirmed = false
        pendingTapAttemptId = null
        beforeTap = null
        stableSamples = 0
        lastStableSnapshot = null
        onLog(
            "AI 启动导航[WAITING]：进入有限次消息工作区就绪识别；" +
                "Activity未就绪时等待，识别到主界面后再验证消息标签和列表视口"
        )
        runProbe(generation)
    }

    private fun runProbe(expectedGeneration: Long) {
        if (expectedGeneration != generation || timedOut || workAreaConfirmed || suspendedForRecovery ||
            !initializationPending || !isSessionRunStarted() || !isAiReplyActive()
        ) return

        val fresh = inspectFreshPageSnapshot()
        if (fresh == null || fresh.packageName != targetPackage() ||
            !chatPagePort.supportsTargetPackage(fresh.packageName)
        ) {
            scheduleRetry(expectedGeneration, "目标应用窗口/Activity尚未就绪", fresh)
            return
        }

        val tabBounds = fresh.sessionListNavigationTarget?.bounds
        val displayBounds = fresh.screenBounds
        val anchorKey = fresh.messageTabAnchorPositionKey()
        if (tabBounds == null || tabBounds.isEmpty || displayBounds == null || displayBounds.isEmpty ||
            anchorKey == null
        ) {
            scheduleRetry(
                expectedGeneration,
                "尚未取得可验证的底部消息标签和屏幕边界；Activity=${fresh.activityClass.substringAfterLast('.') }",
                fresh
            )
            return
        }

        if (fresh.pageKind == ChatPageKind.CHAT_LIST) {
            val hasPositionProof = fresh.messageTabPositionKey() != null &&
                isMessageViewportPositionedAgainstTab(fresh, tabBounds, displayBounds)
            if (hasPositionProof) {
                onLog("AI 启动导航[INBOX_ALREADY_VISIBLE]：当前已是消息会话列表；不重复点击标签，开始新鲜视口稳定复核")
                beginListStability(fresh, expectedGeneration, stableSamples = 1)
            } else {
                scheduleRetry(expectedGeneration, "已识别消息列表，但视口尚未与底部消息标签形成有效位置关系", fresh)
            }
            return
        }

        if (fresh.pageKind != ChatPageKind.NON_CHAT) {
            scheduleRetry(expectedGeneration, "当前页面类型=${fresh.pageKind.name}；尚不能安全确认消息工作区入口", fresh)
            return
        }

        if (tapAttempts >= MAX_STARTUP_MESSAGE_TAB_TAPS) {
            scheduleRetry(expectedGeneration, "消息标签导航点击次数已达上限；等待页面自行完成切换", fresh)
            return
        }

        // The same Android foreground clock already owns the quiet period. Do not
        // consume a navigation request/preview while that known gate is closed.
        if (runCatching(foregroundQuietRemainingMs).getOrDefault(0L) > 0L) {
            scheduleRetry(expectedGeneration, "启动保护静默观察中；只读等待，不申请消息标签手势", fresh)
            return
        }

        val attemptId = ++tapAttemptSequence
        var immediateOutcome: MessageWorkAreaNavigationOutcome? = null
        var submissionReturned = false
        val submitted = runCatching {
            chatPagePort.ensureMessageWorkArea { outcome ->
                if (submissionReturned) {
                    onMessageTabGestureOutcome(expectedGeneration, attemptId, outcome)
                } else {
                    // Some gesture implementations complete synchronously during submission.
                    immediateOutcome = outcome
                }
            }
        }.getOrDefault(false)
        submissionReturned = true
        if (!submitted) {
            scheduleRetry(expectedGeneration, "主界面已出现，但消息标签目标尚未通过适配器的双快照校验", fresh)
            return
        }

        tapAttempts++
        pendingTapAttemptId = attemptId
        beforeTap = fresh
        onLog(
            "AI 启动导航[TAP_SUBMITTED]：已提交消息标签导航；" +
                "等待手势完成和新鲜页面快照；tap=$tapAttempts/$MAX_STARTUP_MESSAGE_TAB_TAPS"
        )
        scheduleProbeTask(STARTUP_NAVIGATION_VERIFY_DELAY_MS, expectedGeneration) {
            verifyAfterTap(expectedGeneration)
        }
        immediateOutcome?.let { onMessageTabGestureOutcome(expectedGeneration, attemptId, it) }
    }

    private fun onMessageTabGestureOutcome(
        expectedGeneration: Long,
        attemptId: Long,
        outcome: MessageWorkAreaNavigationOutcome
    ) {
        if (expectedGeneration != generation || pendingTapAttemptId != attemptId ||
            workAreaConfirmed || timedOut || !initializationPending ||
            !isSessionRunStarted() || !isAiReplyActive()
        ) return
        pendingTapAttemptId = null
        when (outcome) {
            MessageWorkAreaNavigationOutcome.COMPLETED -> Unit // Fresh page proof is still required.
            MessageWorkAreaNavigationOutcome.UNCONFIRMED ->
                onLog("AI 启动导航[GESTURE_UNCONFIRMED]：手势结果不确定；不退还点击额度，仅等待新快照确认")
            MessageWorkAreaNavigationOutcome.DEFERRED_NOT_DISPATCHED -> {
                // Android did not dispatch the tap. Do not consume the one allowed real tap.
                // Never reuse the old target or coordinates; start from a fresh read.
                tapAttempts = (tapAttempts - 1).coerceAtLeast(0)
                beforeTap = null
                stableSamples = 0
                lastStableSnapshot = null
                task?.cancel()
                task = null
                onLog("AI 启动导航[GESTURE_DEFERRED]：手势未派发；不消耗点击额度，重新取得页面证据")
                scheduleRetry(expectedGeneration, "消息标签手势未派发；重新采集页面确认后再决定是否导航")
            }
        }
    }

    private fun verifyAfterTap(expectedGeneration: Long) {
        if (expectedGeneration != generation || workAreaConfirmed || timedOut ||
            !isAiReplyActive() || !initializationPending
        ) return

        val before = beforeTap
        val after = inspectFreshPageSnapshot()
        if (before == null || after == null || after.packageName != targetPackage()) {
            scheduleRetry(expectedGeneration, "点击后未能取得目标应用的新鲜页面快照", after)
            return
        }

        val beforeAnchor = before.messageTabAnchorPositionKey()
        val afterAnchor = after.messageTabAnchorPositionKey()
        val sameNavigationContext = before.messageTabContextPositionKey() != null &&
            before.messageTabContextPositionKey() == after.messageTabContextPositionKey() &&
            beforeAnchor != null && beforeAnchor == afterAnchor
        val tabBounds = before.sessionListNavigationTarget?.bounds
        val displayBounds = before.screenBounds
        val positionCrossValidated = tabBounds != null && displayBounds != null &&
            isMessageViewportPositionedAgainstTab(after, tabBounds, displayBounds)
        val sameExistingInboxPosition = before.pageKind == ChatPageKind.CHAT_LIST &&
            after.pageKind == ChatPageKind.CHAT_LIST &&
            before.messageTabPositionKey() != null &&
            before.messageTabPositionKey() == after.messageTabPositionKey()
        val cleanNonChatStart = before.pageKind == ChatPageKind.NON_CHAT &&
            before.chatListViewport?.isEmpty != false && before.messageListCount == 0 &&
            before.messageListTarget == null && before.chatListCandidates.isEmpty()
        val navigatedIntoInbox = cleanNonChatStart && after.pageKind == ChatPageKind.CHAT_LIST &&
            tabBounds != null && displayBounds != null &&
            hasRelevantMessageStructureDelta(before, after, tabBounds, displayBounds)

        if (!sameNavigationContext || !positionCrossValidated ||
            !(sameExistingInboxPosition || navigatedIntoInbox)
        ) {
            onLog(
                "AI 启动导航[POST_TAP_NOT_CONFIRMED]：点击后页面尚未同时满足消息页身份、" +
                    "稳定导航锚点和列表/标签空间位置关系；page=${after.pageKind.name}；" +
                    "sameContext=$sameNavigationContext；positionCrossValidated=$positionCrossValidated；" +
                    "sameInboxPosition=$sameExistingInboxPosition；navigatedIntoInbox=$navigatedIntoInbox"
            )
            scheduleRetry(expectedGeneration, "点击后位置/结构证据尚未确认", after)
            return
        }

        onLog("AI 启动导航[POSITION_CONFIRMED]：新快照确认消息会话列表视口与底部消息标签位置一致；开始连续稳定复核")
        beforeTap = null
        beginListStability(after, expectedGeneration, stableSamples = 1)
    }

    private fun beginListStability(
        snapshot: ChatPageSnapshot,
        expectedGeneration: Long,
        stableSamples: Int
    ) {
        lastStableSnapshot = snapshot
        this.stableSamples = stableSamples
        scheduleListStabilitySample(expectedGeneration)
    }

    private fun scheduleListStabilitySample(expectedGeneration: Long) {
        if (task != null || expectedGeneration != generation) return
        scheduleProbeTask(STARTUP_STABILITY_CONFIRM_DELAY_MS, expectedGeneration) {
            verifyListStability(expectedGeneration)
        }
    }

    private fun verifyListStability(expectedGeneration: Long) {
        if (expectedGeneration != generation || workAreaConfirmed || timedOut ||
            !isAiReplyActive() || !initializationPending
        ) return

        val previous = lastStableSnapshot
        val fresh = inspectFreshPageSnapshot()
        val tabBounds = fresh?.sessionListNavigationTarget?.bounds
        val displayBounds = fresh?.screenBounds
        val freshPositionKey = fresh?.messageTabPositionKey()
        val previousPositionKey = previous?.messageTabPositionKey()
        val isStable = fresh != null && previous != null &&
            fresh.packageName == targetPackage() && fresh.pageKind == ChatPageKind.CHAT_LIST &&
            freshPositionKey != null && freshPositionKey == previousPositionKey &&
            fresh.messageTabAnchorPositionKey() == previous.messageTabAnchorPositionKey() &&
            fresh.navigationStructureKey() == previous.navigationStructureKey() &&
            tabBounds != null && displayBounds != null &&
            isMessageViewportPositionedAgainstTab(fresh, tabBounds, displayBounds)

        if (!isStable) {
            onLog(
                "AI 启动导航[STABILITY_RECHECK]：消息列表结构/位置尚未连续稳定；" +
                    "previous=${previous?.pageKind?.name ?: "NONE"}；fresh=${fresh?.pageKind?.name ?: "UNAVAILABLE"}；" +
                    "stableSamples=$stableSamples/$REQUIRED_STARTUP_STABLE_SAMPLES；" +
                    "重新以新快照建立稳定基准，不使用旧节点或旧坐标"
            )
            if (fresh != null && fresh.packageName == targetPackage() &&
                fresh.pageKind == ChatPageKind.CHAT_LIST && freshPositionKey != null &&
                tabBounds != null && displayBounds != null &&
                isMessageViewportPositionedAgainstTab(fresh, tabBounds, displayBounds)
            ) {
                // Changing but individually valid samples are still unsuccessful
                // verification attempts. Preserve the existing stability cadence,
                // but apply the same bounded attempt budget and recovery handoff.
                if (retryCount >= MAX_STARTUP_MESSAGE_TAB_RETRIES) {
                    scheduleRetry(expectedGeneration, "消息列表结构持续不稳定", fresh)
                } else {
                    retryCount++
                    beginListStability(fresh, expectedGeneration, stableSamples = 1)
                }
            } else {
                scheduleRetry(expectedGeneration, "稳定复核期间消息页面或位置证据暂时丢失", fresh)
            }
            return
        }

        val stableSnapshot = fresh ?: return
        stableSamples++
        lastStableSnapshot = stableSnapshot
        if (stableSamples >= REQUIRED_STARTUP_STABLE_SAMPLES) {
            confirmWorkArea(stableSnapshot, expectedGeneration)
        } else {
            onLog(
                "AI 启动导航[STABILITY_SAMPLE]：消息列表身份、结构和视口位置连续稳定" +
                    "$stableSamples/$REQUIRED_STARTUP_STABLE_SAMPLES"
            )
            scheduleListStabilitySample(expectedGeneration)
        }
    }

    private fun confirmWorkArea(snapshot: ChatPageSnapshot, expectedGeneration: Long) {
        if (expectedGeneration != generation || workAreaConfirmed) return
        workAreaConfirmed = true
        retryCount = 0
        tapAttempts = 0
        timedOut = false
        cancelRecovery()
        onConfirmed(snapshot)
    }

    private fun scheduleRetry(expectedGeneration: Long, reason: String, snapshot: ChatPageSnapshot? = null) {
        if (expectedGeneration != generation || task != null || workAreaConfirmed || timedOut) return
        if (retryCount >= MAX_STARTUP_MESSAGE_TAB_RETRIES) {
            timedOut = true
            reportFault("UNKNOWN_STARTUP_PROOF_EXHAUSTED", snapshot)
            onTimedOut()
            onLog(
                "AI 启动导航[TIMEOUT]：${MAX_STARTUP_MESSAGE_TAB_RETRIES} 次新鲜页面复核仍未确认消息工作区域；" +
                    "本次启动安全暂停；不执行滑动或会话点击；最后原因=$reason"
            )
            return
        }
        retryCount++
        onLog(
            "AI 启动导航[RETRY]：$reason；retry=$retryCount/$MAX_STARTUP_MESSAGE_TAB_RETRIES；" +
                "${STARTUP_MESSAGE_TAB_RETRY_DELAY_MS}ms 后重新采集页面，不复用旧快照"
        )
        scheduleProbeTask(STARTUP_MESSAGE_TAB_RETRY_DELAY_MS, expectedGeneration) {
            runProbe(expectedGeneration)
        }
    }
}
