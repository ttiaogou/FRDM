package com.freedom.adapters.accessibility.android

import com.freedom.adapters.social.momo.MomoNavigationController
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.logging.BusinessCycleBoundary
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.gesture.api.GestureApi
import android.view.accessibility.AccessibilityEvent
import com.freedom.core.accessibility.api.AccessibilityGateway
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.api.GestureFeedbackIntent
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.features.accountbrowse.BrowseAttempt
import com.freedom.core.accessibility.gesture.GestureTerminalReceipt
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.gesture.GestureExecutionListener
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.toGestureCoordinateContext
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.overlay.OverlayPort
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.PageFingerprint
import com.freedom.features.accountbrowse.DynamicFeedRecoveryRouteAdapter
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager
import com.freedom.core.runtime.PageObservationSubscription
import com.freedom.features.accountbrowse.AccountBrowseActionKind
import com.freedom.features.accountbrowse.AccountBrowseInteractionContext
import com.freedom.features.accountbrowse.AccountBrowseInteractionEventClassifier
import com.freedom.features.accountbrowse.AccountBrowseInteractionEvidence
import com.freedom.features.accountbrowse.AccountBrowseInteractionEvidenceClassifier
import com.freedom.features.accountbrowse.AccountBrowsePhase
import com.freedom.features.accountbrowse.AccountBrowseRuntime
import com.freedom.features.accountbrowse.AccountBrowseTask
import com.freedom.features.accountbrowse.DetailReadingStep
import com.freedom.features.accountbrowse.ports.AccountBrowseCheckpointRepository
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.accountbrowse.AccountBrowseSessionStatePort
import com.freedom.features.accountbrowse.FeedRefreshVerificationPolicy
import com.freedom.features.accountbrowse.FeedReturnVerificationPolicy
import com.freedom.features.accountbrowse.ImagePagingProgress
import com.freedom.features.accountbrowse.ImageCommentReadingProgress
import com.freedom.features.accountbrowse.ImageCommentReadinessScope
import com.freedom.features.accountbrowse.ImageCommentReadingStage
import com.freedom.features.accountbrowse.ports.*

/**
 * Android execution adapter for AccountBrowse.
 *
 * The workflow owns orchestration and retry/state decisions, while SocialBrowsePort supplies
 * Momo-specific semantic evidence and verified screen bounds for real close controls.
 * AccessibilityGateway is used for inspection; all screen
 * taps and movement go through the shared, visualized Gesture Policy Pipeline. Raw Android nodes never
 * cross into this class.
 */
internal class AndroidAccountBrowseWorkflow(
    private val accessibilityGateway: AccessibilityGateway,
    private val gesturePolicy: GestureApi,
    private val taskScheduler: TaskScheduler,
    private val isBrowseModeActive: () -> Boolean,
    private val socialBrowsePort: SocialBrowsePort,
    private val overlayPort: OverlayPort,
    private val isMonitoringRunning: () -> Boolean,
    private val targetPackage: () -> String,
    private val monitorPageContext: () -> String,
    private val onLog: (String) -> Unit,
    private val pageObservationCoordinator: PageObservationCoordinator,
    private val accountBrowseCheckpointRepository: AccountBrowseCheckpointRepository? = null,
    private val recoveryScheduleRepository: RecoveryScheduleRepository? = null,
    private val recoveryTransactionManager: UnifiedRecoveryTransactionManager? = null,
    private val currentRunGeneration: () -> Long = { 0L },
    private val isGlobalTouchActive: () -> Boolean = { false },
    private val onDiagnosticLog: (com.freedom.core.logging.RunDiagnosticInput) -> Unit = {},
    private val captureCycleOrigin: (String?, Long?) -> BusinessCycleOrigin? = { _, _ -> null },
    private val onCycleDiagnostic: (RunDiagnosticInput) -> Unit = { onLog(it.message) },
    private val readingClockMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val findReturnTarget: (MomoNavigationController.ReturnSource, WindowRef) -> MomoNavigationController.ReturnTarget? =
        { _, _ -> null },
    private val submitPageReturn: (
        MomoNavigationController.ReturnTarget, String, () -> Boolean, () -> Boolean, (ActionDispatchFact) -> Unit
    ) -> GestureSubmission = { _, _, _, _, terminal ->
        terminal(ActionDispatchFact.NOT_DISPATCHED)
        GestureSubmission.DEFERRED_NOT_READY
    }
) {
    private val displayMetrics get() = accessibilityGateway.displayMetrics()
    private val navigationExecutor = AccountBrowseNavigationExecutor(gesturePolicy) { displayMetrics }
    private val scrollExecutor = AccountBrowseScrollExecutor()
    private val popupExecutor = AccountBrowsePopupExecutor()
    private val recoveryExecutor = AccountBrowseRecoveryExecutor()

    // Injected once by the application composition root; no local fallback.
    private val observationCoordinator = pageObservationCoordinator
    private val dynamicFeedRecoveryRoute = DynamicFeedRecoveryRouteAdapter(targetPackage) {
        accountBrowseRuntime.saveRecoveryCheckpoint()
    }
    private val pageObservationChannel: PageObservationSubscription by lazy(LazyThreadSafetyMode.NONE) {
        observationCoordinator.registerChannel(
            channelId = ACCOUNT_BROWSE_PAGE_OBSERVATION_CHANNEL,
            quietPeriodMs = PAGE_OBSERVATION_QUIET_PERIOD_MS,
            maxWaitMs = PAGE_OBSERVATION_MAX_WAIT_MS,
            eventTypes = setOf(
                AccessibilityEventType.WINDOW_STATE_CHANGED,
                AccessibilityEventType.WINDOWS_CHANGED,
                AccessibilityEventType.WINDOW_CONTENT_CHANGED,
                AccessibilityEventType.VIEW_CLICKED,
                AccessibilityEventType.VIEW_SELECTED,
                AccessibilityEventType.VIEW_SCROLLED
            ),
            onObservationRequested = ::onCoalescedPageObservationRequested,
            isEnabled = { isMonitoringRunning() && isBrowseModeActive() }
        )
    }

    init {
        observationCoordinator.registerRecoveryAdapter(dynamicFeedRecoveryRoute)
    }

    internal var phase: AccountBrowsePhase
        get() = accountBrowseRuntime.phase
        private set(value) {
            if (value == AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB &&
                accountBrowseRuntime.phase != AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
            ) {
                session.dynamicTabWaitStartedAt = System.currentTimeMillis()
            }
            accountBrowseRuntime.transitionTo(value)
        }

    private val session: AccountBrowseSessionStatePort
        get() = accountBrowseRuntime.session

    internal fun startIfIdle() {
        if (accountBrowseTask.start()) {
            // Re-read current touch state; never inherit the departed run's latch.
            accountBrowseSession.touchActive = isGlobalTouchActive()
        }
        if (accountBrowsePhase == AccountBrowsePhase.IDLE) {
            startAccountBrowseIfNeeded()
        } else if (accountBrowseRuntime.hasPendingCheckpointVerification()) {
            startRestoredCheckpointVerification()
        }
    }

    internal fun suspendRecoveryForServiceDisconnect() =
        accountBrowseRuntime.suspendRecoveryObservation()

    internal fun restoreRecoveryAfterServiceReconnect(): Boolean {
        if (!isMonitoringRunning() || !isBrowseModeActive()) return false
        val restored = accountBrowseRuntime.restoreAfterServiceReconnect()
        if (restored) {
            addLog("自动浏览服务重连：恢复只读观察调度，等待新页面双快照验证，不重放旧手势")
        }
        return restored
    }

    private fun matchDynamicFeedRoute(page: BrowsePageEvidence): Boolean =
        observationCoordinator.matchRecoveryAdapter(
            PageFingerprint(
                packageName = page.packageName,
                activityClass = page.activityClass,
                semanticPage = page.pageKind.name,
                adapterFingerprint = page.fingerprint
            ),
            allowedTaskIds = setOf(dynamicFeedRecoveryRoute.taskId)
        )?.routeId == DynamicFeedRecoveryRouteAdapter.ROUTE_ID

    private fun startRestoredCheckpointVerification() {
        if (!isMonitoringRunning() || !isBrowseModeActive()) return
        if (!accountBrowseRuntime.beginCheckpointVerification()) return
        addLog("动态浏览已读取持久化检查点；进入只读页面复核，连续两次稳定指纹确认前不会恢复滑动、点击或导航")
        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
    }

    internal fun isGestureBusyForCalibration(): Boolean =
        accountBrowseSession.gestureInFlight || accountBrowseSession.overlayPassthroughActive

    /** Final dispatch veto is derived from the existing business recovery state. */
    internal fun isRecoveryWriteBlocked(): Boolean = accountBrowseRuntime.isRecoveryWriteBlocked()

    internal fun onSelfNavigationAttached(transition: SelfNavigationTransition) =
        accountBrowseRuntime.attachCardNavigation(transition)

    internal fun isLocationRecoveryWindow(windowId: Int): Boolean {
        val window = accessibilityGateway.currentGestureWindow() ?: return false
        return window.windowId == windowId && accountBrowseRuntime.isLocationRecoveryWindow(window)
    }

    /** Read-only owner projection. An action also has to match the existing pending slot. */
    internal fun ownsObservedBrowsePage(page: BrowsePageEvidence, commandId: String?): Boolean {
        val window = page.observedWindow ?: return false
        if (!isMonitoringRunning() || !accessibilityGateway.isWindowCurrent(window)) return false
        val returnedFromMedia = socialBrowsePort.isImageBrowserActivity(accountBrowseSession.detailActivityClass) ||
            socialBrowsePort.isVideoViewerActivity(accountBrowseSession.detailActivityClass)
        if (!accountBrowseRuntime.ownsObservedBrowsePage(page, returnedFromMedia)) return false
        if (commandId == null) return true
        if (activeBrowseGestureRequestId != commandId || accountBrowseRuntime.isRecoveryWriteBlocked() ||
            isGlobalTouchActive() || !accountBrowseSession.gestureInFlight
        ) return false
        return if (page.pageKind == BrowsePageKind.LOCATION_FEED)
            accountBrowseRuntime.isLocationRecoveryWindow(window)
        else page.pageKind.isDynamicContent && (accountBrowseSession.detailFingerprint == page.fingerprint ||
            accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB)
    }

    internal fun currentActivityForInteractionLog(): String =
        accountBrowseSession.currentActivityClass.ifBlank { "未知" }

    internal fun currentPhaseForInteractionLog(): String = accountBrowsePhase.name

    private var accountBrowsePhase: AccountBrowsePhase
        get() = phase
        set(value) { phase = value }

    private val accountBrowseSession: AccountBrowseSessionStatePort
        get() = session

    private val accountBrowseRuntime by lazy(LazyThreadSafetyMode.NONE) {
        AccountBrowseRuntime(
            scheduler = taskScheduler,
            canScheduleStep = {
                isMonitoringRunning() && isBrowseModeActive() &&
                    !accountBrowseSession.touchActive &&
                    accountBrowsePhase != AccountBrowsePhase.PAUSED &&
                    accountBrowsePhase != AccountBrowsePhase.IDLE
            },
            isSessionEnabled = { isMonitoringRunning() && isBrowseModeActive() },
            isTouchActive = { accountBrowseSession.touchActive },
            targetPackage = targetPackage,
            checkpointRepository = accountBrowseCheckpointRepository,
            recoveryScheduleRepository = recoveryScheduleRepository,
            recoveryTransactionManager = recoveryTransactionManager,
            currentRunGeneration = currentRunGeneration,
            pageSelectedStartup = true,
            onResetSession = ::resetAccountBrowseSession,
            onReadOnlyRecoveryObservation = ::observeAccountBrowseRecoveryReadOnly,
            onDiagnosticLog = onDiagnosticLog,
            captureCycleOrigin = captureCycleOrigin,
            readingClockMs = readingClockMs,
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = ::waitForMomoDynamicTab,
                verifyNavigationAction = ::verifyNavigationAction,
                refreshDynamicFeed = ::refreshDynamicFeed,
                verifyDynamicFeedRefresh = ::verifyDynamicFeedRefresh,
                waitForFeedStable = ::waitForMomoFeedStable,
                runFirstSwipeCountdown = ::runFirstSwipeCountdown,
                performFeedScroll = ::performFeedScroll,
                verifyInitialSwipe = ::verifyInitialSwipe,
                openVisibleFeedCard = ::openVisibleFeedCard,
                checkDetailPageLoaded = ::checkDetailPageLoaded,
                returnFromDetailPage = ::returnFromDetailPage,
                waitForImageBrowserReturn = ::waitForImageBrowserReturn,
                waitForDetailRestabilize = ::waitForDetailRestabilize,
                checkFeedListReturned = ::checkFeedListReturned
            )
        )
    }

    private val accountBrowseTask by lazy(LazyThreadSafetyMode.NONE) {
        AccountBrowseTask(accountBrowseRuntime)
    }

    private val interactionEventClassifier = AccountBrowseInteractionEventClassifier()
    private val interactionEvidenceClassifier = AccountBrowseInteractionEvidenceClassifier(interactionEventClassifier)
    private var gestureDispatchSyncTask: ScheduledTask? = null
    private var overlayPassthroughWatchdogTask: ScheduledTask? = null
    private var browseCallbackEpoch = 0L
    private var activeBrowseGestureRequestId: String? = null
    // Evidence attached to the existing active gesture slot, not another lease or task owner.
    private var pendingPopupClose: Pair<String, () -> Boolean>? = null

    internal fun inspectBoundSafetyClose(commandId: String): Boolean? {
        val pending = pendingPopupClose?.takeIf { it.first == commandId } ?: return null
        return runCatching(pending.second).getOrDefault(false)
    }

    private fun isCurrentBrowseCallback(generation: Long, epoch: Long): Boolean =
        generation == currentRunGeneration() && epoch == browseCallbackEpoch &&
            isMonitoringRunning() && isBrowseModeActive()

    private fun beginBrowseGesture(commandId: String): GestureTerminalReceipt {
        val generation = currentRunGeneration()
        val epoch = browseCallbackEpoch
        activeBrowseGestureRequestId = commandId
        return GestureTerminalReceipt(commandId) {
            isCurrentBrowseCallback(generation, epoch) && activeBrowseGestureRequestId == commandId
        }
    }

    private fun invalidateBrowseCallbacks() {
        browseCallbackEpoch++
        val requestId = activeBrowseGestureRequestId
        activeBrowseGestureRequestId = null
        pendingPopupClose = null
        gestureDispatchSyncTask?.cancel()
        gestureDispatchSyncTask = null
        cancelOverlayPassthroughWatchdog()
        cancelScheduledStep()
        pageObservationChannel.cancel()
        if (requestId != null) gesturePolicy.cancelActive(requestId, "account_browse_page_exit")
    }

    internal fun saveCheckpointBeforePageExit() = accountBrowseRuntime.saveCheckpointBeforePageExit()

    internal fun suspendForPageExit() {
        invalidateBrowseCallbacks()
        accountBrowseRuntime.suspendRecoveryObservation()
        // A failed touchability restoration is a real safety failure: keep STOPPING.
        check(restoreMonitorOverlayTouchPassthrough()) { "AccountBrowse overlay restoration failed" }
        hideFirstSwipeCountdown()
        accountBrowseTask.suspendForPageExit()
        // A non-interactive gesture trail is presentation only, not a reason to retain ownership.
        runCatching { overlayPort.clearGestureTrail() }.onFailure {
            runCatching { addLog("动态浏览暂停：轨迹清理失败；业务已隔离；type=${it.javaClass.simpleName}") }
        }
    }

    private fun addLog(message: String) = onLog(message)

    /** Explicit facts from the existing browse phase; the captured origin never follows a new visit. */
    private fun cycleDiagnostic(origin: BusinessCycleOrigin?, type: String, level: RunLogLevel,
                                category: RunLogCategory, result: String, message: String,
                                window: WindowRef?, actionId: String?) {
        runCatching { onCycleDiagnostic(RunDiagnosticInput(
            eventType = type, level = level, category = category, component = "AndroidAccountBrowseWorkflow",
            message = message, taskId = "ACCOUNT_BROWSE", requestGeneration = origin?.runGeneration,
            result = result, actionId = actionId, traceId = actionId, requestId = actionId,
            packageName = window?.packageName, activityClass = window?.activityClass,
            windowId = window?.windowId, pageGeneration = window?.generation,
            windowGeneration = window?.generation, cycleOrigin = origin
        )) }
    }

    private fun scheduleOverlayPassthroughWatchdog(delayMs: Long) {
        overlayPassthroughWatchdogTask?.cancel()
        val generation = currentRunGeneration()
        val epoch = browseCallbackEpoch
        overlayPassthroughWatchdogTask = taskScheduler.schedule(delayMs) {
            if (!isCurrentBrowseCallback(generation, epoch)) return@schedule
            overlayPassthroughWatchdogTask = null
            if (accountBrowseSession.overlayPassthroughActive) {
                restoreMonitorOverlayTouchPassthrough()
                if (accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE) {
                    pauseAccountBrowse("滑动回调超时；已恢复浮动按钮触摸状态")
                }
            }
        }
    }

    private fun cancelOverlayPassthroughWatchdog() {
        overlayPassthroughWatchdogTask?.cancel()
        overlayPassthroughWatchdogTask = null
    }

    internal fun cancelScheduledStep() = accountBrowseRuntime.cancelScheduledStep()

    /** Cancels only the shared page-observation request owned by AccountBrowse. */
    internal fun cancelPageObservation() = pageObservationChannel.cancel()
    internal fun restoreOverlayTouchPassthrough(
        actionDescription: String = "首次滑动检查结束"
    ): Boolean = restoreMonitorOverlayTouchPassthrough(actionDescription)
    internal fun cleanup() {
        invalidateBrowseCallbacks()
        overlayPort.clearGestureTrail()
        restoreMonitorOverlayTouchPassthrough()
        cancelScheduledStep()
        pageObservationChannel.cancel()
        cancelOverlayPassthroughWatchdog()
        gestureDispatchSyncTask?.cancel()
        gestureDispatchSyncTask = null
        hideFirstSwipeCountdown()
    }
    private fun restoreMonitorOverlayTouchPassthrough(
        actionDescription: String = "首次滑动检查结束"
    ): Boolean = restoreMonitorOverlayTouchPassthroughImpl(actionDescription)

    /** 统一处理触摸开始/结束：暂停危险操作，并通知通用恢复调度器继续只读观察。 */
    internal fun handleGlobalTouchEvent(eventType: Int, eventPackage: String) {
        when (eventType) {
            AccessibilityEvent.TYPE_TOUCH_INTERACTION_START -> {
                accountBrowseSession.lastGlobalTouchEventAt = System.currentTimeMillis()
                accountBrowseSession.lastGlobalTouchEventName = "TYPE_TOUCH_INTERACTION_START"
                accountBrowseSession.lastGlobalTouchDuringGesture = accountBrowseSession.gestureInFlight
                if (accountBrowseSession.gestureInFlight) {
                    accountBrowseSession.touchStartedDuringGesture = true
                    addLog(
                        "收到系统触摸开始事件；发生在 Freedom 自动滑动执行期间，归类为自动手势期间的触摸/中断候选；" +
                            "Activity=${accountBrowseSession.currentActivityClass.ifBlank { "未知" }}；阶段=${accountBrowsePhase.name}；" +
                            "${currentMonitorPageContext()}；系统未提供该事件的手指坐标"
                    )
                    return
                }
                addLog(
                    "收到全局触摸开始：TYPE_TOUCH_INTERACTION_START；触摸主体来源未知；" +
                        "来源应用=${eventPackage.ifBlank { "系统未提供来源应用" }}；" +
                        "Activity=${accountBrowseSession.currentActivityClass.ifBlank { "未知" }}；" +
                        "自动浏览阶段=${accountBrowsePhase.name}；${currentMonitorPageContext()}；系统未提供手指坐标"
                )
                if (!accountBrowseSession.touchActive) {
                    accountBrowseRuntime.clearCardEntryEvidence()
                    accountBrowseSession.touchActive = true
                    accountBrowseRuntime.cancelScheduledStep()
                    pauseAccountBrowse("检测到全局触摸开始，来源未知；停止危险操作并持续只读观察")
                    // The first touch may create the recovery plan. Notify it only
                    // after that plan exists, never infer touch end from a scroll.
                    accountBrowseRuntime.onUserInteractionStarted()
                }
            }

            AccessibilityEvent.TYPE_TOUCH_INTERACTION_END -> {
                accountBrowseSession.lastGlobalTouchEventAt = System.currentTimeMillis()
                accountBrowseSession.lastGlobalTouchEventName = "TYPE_TOUCH_INTERACTION_END"
                accountBrowseSession.lastGlobalTouchDuringGesture = accountBrowseSession.gestureInFlight
                if (accountBrowseSession.gestureInFlight) {
                    accountBrowseSession.touchEndedDuringGesture = true
                    addLog(
                        "收到系统触摸结束事件；发生在 Freedom 自动滑动执行期间，归类为自动手势期间的触摸/中断候选；" +
                            "Activity=${accountBrowseSession.currentActivityClass.ifBlank { "未知" }}；阶段=${accountBrowsePhase.name}；" +
                            "${currentMonitorPageContext()}；系统未提供该事件的手指坐标"
                    )
                    return
                }
                addLog(
                    "收到全局触摸结束：TYPE_TOUCH_INTERACTION_END；触摸主体来源未知；" +
                        "来源应用=${eventPackage.ifBlank { "系统未提供来源应用" }}；" +
                        "Activity=${accountBrowseSession.currentActivityClass.ifBlank { "未知" }}；" +
                        "自动浏览阶段=${accountBrowsePhase.name}；${currentMonitorPageContext()}；系统未提供手指坐标"
                )
                if (accountBrowseSession.touchActive) {
                    accountBrowseSession.touchActive = false
                    accountBrowseRuntime.onUserInteractionEnded()
                    if (accountBrowseRuntime.recoveryState() ==
                        com.freedom.features.recovery.RecoveryTransactionState.ACTIVE
                    ) {
                        // A new run may have entered while a touch was already active.
                        // In that case no prior touch-start recovery transaction exists.
                        startIfIdle()
                        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                    }
                    addLog("已确认匹配的全局触摸结束；统一恢复调度器已回到快速只读观察，无需人工恢复")
                } else {
                    addLog("收到 TYPE_TOUCH_INTERACTION_END，但当前没有匹配的触摸开始状态；未推断用户是否完成了实际操作")
                }
            }
        }
    }

    /** Apply browse-only event evidence before log de-duplication, as the legacy Service did. */
    internal fun onTargetAppEvent(eventType: Int, now: Long) {
        if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE
        ) {
            accountBrowseSession.lastScrollEventAt = now
            accountBrowseSession.scrollEventCount++
            if (!accountBrowseSession.scrollEventSeen) {
                accountBrowseSession.scrollEventSeen = true
                addLog("第 ${accountBrowseSession.swipeCount + 1} 轮滑动期间检测到目标应用列表滚动事件")
            }
        }
        if (accountBrowsePhase == AccountBrowsePhase.IDLE) startAccountBrowseIfNeeded()
    }

    internal fun onRefreshVerificationEvent(eventType: Int, className: String, now: Long) {
        if (accountBrowsePhase == AccountBrowsePhase.VERIFY_DYNAMIC_FEED_REFRESH &&
            accountBrowseSession.feedRefreshRecoveryActive &&
            eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            isRecyclerViewClass(className) &&
            now >= accountBrowseSession.feedRefreshActionAt
        ) {
            accountBrowseSession.feedRefreshRecyclerContentChangeEvents++
            if (accountBrowseSession.feedRefreshRecyclerContentChangeEvents <= 3) {
                addLog(
                    "首页双击后的动态列表内容更新事件：" +
                        "RecyclerView，第 ${accountBrowseSession.feedRefreshRecyclerContentChangeEvents} 次"
                )
            }
        }
    }

    /**
     * Shared page observation only wakes the existing read-only verification phases. The
     * AccountBrowseScheduler keeps ownership of phase timing and does not replace an already
     * pending step, so event bursts cannot skip countdown, dwell, or gesture phases.
     */
    /** A recovered route is a wake signal for the existing read-only recovery verifier,
     * not a request to start a new visit or replace a pending dwell/gesture timer. */
    internal fun pendingObservationDiagnostics(): String = accountBrowseRuntime.pendingObservationDiagnostics()

    internal fun requestPageRecoveryObservation(isCurrent: () -> Boolean): Boolean {
        if (!isCurrent() || !isMonitoringRunning() || !isBrowseModeActive()) return false
        observeAccountBrowseRecoveryReadOnly()
        return true
    }

    /** Scheduler callback: inspect fresh evidence only; never click, navigate or scroll here. */
    private fun observeAccountBrowseRecoveryReadOnly() {
        if (!isMonitoringRunning() || !isBrowseModeActive()) return
        val page = socialBrowsePort.inspectPage()
        accountBrowseRuntime.observeRecoveryPage(page)
        val verifiedRoute = page.pageKind == BrowsePageKind.DYNAMIC_FEED &&
            matchDynamicFeedRoute(page)
        val inspection = if (verifiedRoute && !isRetainedObstructionEvidence(page) &&
            socialBrowsePort.inspectPopup() == null
        ) socialBrowsePort.inspectFeed() else null
        // Read-only observation must also invalidate a previous sample when the
        // current route/feed cannot be proved. Never call handleMomoPopup here:
        // that method can dispatch an action.
        val detailPhase = accountBrowsePhase in setOf(
            AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD, AccountBrowsePhase.DETAIL_DWELL,
            AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE,
            AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN, AccountBrowsePhase.WAIT_FOR_LIST_RETURN
        ) && !accountBrowseRuntime.hasPendingCheckpointVerification()
        val recovered = if (detailPhase && page.pageKind == BrowsePageKind.LOCATION_FEED) {
            accountBrowseRuntime.observeDetailFingerprintReadOnly(page,
                socialBrowsePort.inspectPopup() == null &&
                    page.locationWindow?.let(accountBrowseRuntime::isLocationRecoveryWindow) == true,
                NAVIGATION_ACTION_VERIFY_TIMEOUT_MS)
        } else if (detailPhase && page.pageKind.isDynamicContent) {
            val confirmed = currentObservedContentWindow(page) != null && socialBrowsePort.inspectPopup() == null
            accountBrowseRuntime.observeDetailFingerprintReadOnly(
                page, confirmed, NAVIGATION_ACTION_VERIFY_TIMEOUT_MS
            ).also { completed ->
                val samples = if (completed) REQUIRED_STABLE_PAGE_SAMPLES else accountBrowseRuntime.recoveryStableSamples()
                addLog("动态详情只读复核：稳定计数=$samples/$REQUIRED_STABLE_PAGE_SAMPLES；事务状态=${accountBrowseRuntime.recoveryState().name}；不执行 BACK")
                if (completed && accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD) {
                    // Start the original load check with fresh samples and its original timeout.
                    accountBrowseSession.lastStableFingerprint = ""
                    accountBrowseSession.stableSamples = 0
                    accountBrowseSession.deadlineAt = System.currentTimeMillis() + DETAIL_LOAD_TIMEOUT_MS
                }
            }
        } else {
            accountBrowseRuntime.observeDynamicFeedFingerprintReadOnly(
                inspection?.takeIf { it.ready && it.fingerprint.isNotBlank() }?.fingerprint.orEmpty(),
                page = page,
                routeVerified = verifiedRoute
            )
        }
        accountBrowseRuntime.recordRecoveryObservation(page.pageKind.name, recovered)
        // Completing recovery is not enough: the phase must agree with the live page.
        // A feed return still has to pass the existing position/stability verifier.
        if (recovered && resumeFeedReturnIfConfirmed(page)) return
        if (recovered && accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_LIST_RETURN &&
            accountBrowseSession.deadlineAt == 0L
        ) accountBrowseSession.deadlineAt = System.currentTimeMillis() + LIST_RETURN_TIMEOUT_MS
        // Recovery clears the interrupted phase deadline. Re-arm the existing bounded
        // preparation window, not the refresh attempt counter or source-list evidence.
        if (recovered && accountBrowsePhase == AccountBrowsePhase.REFRESH_DYNAMIC_FEED &&
            accountBrowseSession.feedRefreshRecoveryActive && accountBrowseSession.deadlineAt == 0L
        ) accountBrowseSession.deadlineAt = System.currentTimeMillis() + INITIAL_DYNAMIC_TAB_WAIT_TIMEOUT_MS
        if (recovered && accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE) {
            accountBrowseSession.lastStableFingerprint = ""
            accountBrowseSession.stableSamples = 0
            accountBrowseSession.deadlineAt = System.currentTimeMillis() + DETAIL_RESTABILIZE_TIMEOUT_MS
        }
        if (accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_FEED_STABLE) {
            val samples = if (recovered) REQUIRED_STABLE_FEED_SAMPLES else accountBrowseRuntime.recoveryStableSamples()
            addLog("动态列表只读复核：稳定计数=$samples/$REQUIRED_STABLE_FEED_SAMPLES；事务状态=${accountBrowseRuntime.recoveryState().name}；不执行手势")
        }
        if (accountBrowseRuntime.recoveryState() == com.freedom.features.recovery.RecoveryTransactionState.ACTIVE &&
            !accountBrowseSession.touchActive && accountBrowsePhase != AccountBrowsePhase.IDLE
        ) {
            // Recovery must not shorten the already chosen detail dwell interval.
            val delay = if (accountBrowsePhase == AccountBrowsePhase.DETAIL_DWELL) {
                maxOf(PAGE_STATE_POLL_MS, accountBrowseSession.detailDwellDueAt - System.currentTimeMillis())
            } else PAGE_STATE_POLL_MS
            accountBrowseRuntime.scheduleStep(delay)
        }
    }

    private fun onCoalescedPageObservationRequested() {
        // The observation channel only requests a wake-up. Runtime owns the phase,
        // user-interaction and task-step decision.
        accountBrowseRuntime.onCoalescedPageObservation(
            PAGE_OBSERVATION_PHASES,
            PAGE_STATE_POLL_MS
        )
    }

    private fun isRecyclerViewClass(className: String): Boolean =
        className.substringAfterLast('.') == "RecyclerView"

    internal fun startAccountBrowseIfNeeded() {
        if (!isMonitoringRunning() || !isBrowseModeActive()) return
        accountBrowseTask.start()
        if (accountBrowsePhase != AccountBrowsePhase.IDLE) return
        if (!socialBrowsePort.supportsTargetPackage(targetPackage())) {
            pauseAccountBrowse("当前阶段仅支持陌陌动态列表；其他应用暂未接入浏览适配")
            return
        }
        val page = socialBrowsePort.inspectPage()
        accountBrowseRuntime.observeRecoveryPage(page)
        if (page.pageKind == BrowsePageKind.DYNAMIC_FEED && matchDynamicFeedRoute(page)) {
            addLog("动态浏览页面路由已匹配统一页面指纹：进入动态列表恢复/稳定性复核链路")
        }
        if (page.packageName.isBlank()) {
            if (!accountBrowseSession.rootUnavailableLogged) {
                addLog("恢复检查暂时无法读取当前前台页面；等待后续页面事件再次触发检查")
                accountBrowseSession.rootUnavailableLogged = true
            }
            return
        }
        if (!socialBrowsePort.supportsTargetPackage(page.packageName)) {
            if (!accountBrowseSession.notTargetForegroundLogged) {
                addLog("恢复检查发现当前前台不是陌陌；不会执行自动操作，等待进入陌陌后重新识别")
                accountBrowseSession.notTargetForegroundLogged = true
            }
            return
        }
        accountBrowseSession.notTargetForegroundLogged = false
        accountBrowseSession.rootUnavailableLogged = false

        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
        accountBrowseSession.deadlineAt = System.currentTimeMillis() + INITIAL_DYNAMIC_TAB_WAIT_TIMEOUT_MS
        accountBrowseSession.lastDynamicTabWaitReason = ""
        accountBrowseSession.lastStableFingerprint = ""
        accountBrowseSession.stableSamples = 0
        addLog("已检测到陌陌进入前台；开始识别页面层级并定位首页顶部‘动态’标签（最多 ${INITIAL_DYNAMIC_TAB_WAIT_TIMEOUT_MS / 1_000} 秒），进入后再验证列表稳定性")
        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
    }

    internal fun scheduleAccountBrowseStep(delayMs: Long) {
        accountBrowseRuntime.scheduleStep(delayMs)
    }

    internal fun resetAccountBrowseSession() {
        accountBrowseTask.stop(
            beforeReset = {
                invalidateBrowseCallbacks()
                check(restoreMonitorOverlayTouchPassthrough()) { "AccountBrowse overlay restoration failed" }
            },
            afterReset = ::hideFirstSwipeCountdown
        )
    }

    /** 所有暂停请求均转入统一恢复事务，不再接受旧人工恢复参数。 */
    internal fun pauseAccountBrowse(reason: String) {
        pauseAccountBrowse(reason, observationHint = false)
    }

    private fun pauseAccountBrowse(reason: String, observationHint: Boolean) {
        accountBrowseRuntime.requestRecovery(
            reason = reason,
            beforePause = {
                restoreMonitorOverlayTouchPassthrough()
                pageObservationChannel.cancel()
                accountBrowseRuntime.cancelScheduledStep()
            },
            hideCountdown = ::hideFirstSwipeCountdown,
            onPauseReasonChanged = { changedReason ->
                addLog("动态浏览已进入统一恢复观察：$changedReason")
            },
            observationHint = observationHint
        )
        // The shared executor owns cancellation and every result still requires fresh evidence.
        activeBrowseGestureRequestId?.takeIf {
            it.startsWith("accountbrowse-image-") || it.startsWith("accountbrowse-detail-")
        }?.let {
            gesturePolicy.cancelActive(it, "account_browse_detail_recovery")
        }
    }

    internal fun performAccountBrowseStep() {
        accountBrowseTask.performStep()
    }

    /**
     * Inspect an exposed dialog/popup before navigation or browsing. Only an explicit,
     * non-consequential close action is automated. Permission, account, payment, deletion,
     * agreement and confirmation prompts remain for the user to handle.
     */
    private fun handleMomoPopup(): Boolean {
        val popup = socialBrowsePort.inspectPopup()
        val now = System.currentTimeMillis()

        if (accountBrowseSession.popupDismissPending) {
            if (popup == null) {
                accountBrowseSession.popupDismissPending = false
                accountBrowseSession.popupDismissDeadlineAt = 0L
                accountBrowseSession.popupNextAttemptAt = 0L
                accountBrowseSession.popupActionAttempts = 0
                accountBrowseSession.popupExhaustedLogged = false
                accountBrowseSession.popupOutcomeUnknown = false
                accountBrowseSession.lastPopupSignature = ""
                addLog("弹窗关闭已验证：重新扫描后未发现原弹窗；继续当前页面导航/浏览步骤")
                return false
            }
            if (now < accountBrowseSession.popupDismissDeadlineAt) {
                scheduleAccountBrowseStep(POPUP_VERIFY_POLL_MS)
                return true
            }
            accountBrowseSession.popupDismissPending = false
            accountBrowseSession.popupDismissDeadlineAt = 0L
            accountBrowseSession.popupNextAttemptAt = now + POPUP_RETRY_DELAY_MS
            addLog("弹窗关闭动作已提交，但页面仍报告弹窗存在；等待重新分析关闭方式，不执行页面点击或滑动")
            scheduleAccountBrowseStep(POPUP_RETRY_DELAY_MS)
            return true
        }

        if (popup == null) {
            if (accountBrowseSession.lastPopupSignature.isNotBlank()) {
                accountBrowseSession.lastPopupSignature = ""
                accountBrowseSession.popupActionAttempts = 0
                accountBrowseSession.popupExhaustedLogged = false
                accountBrowseSession.popupOutcomeUnknown = false
                accountBrowseSession.popupNextAttemptAt = 0L
            }
            return false
        }

        val isNewPopup = popup.signature != accountBrowseSession.lastPopupSignature
        if (isNewPopup) {
            accountBrowseSession.lastPopupSignature = popup.signature
            accountBrowseSession.popupActionAttempts = 0
            accountBrowseSession.popupExhaustedLogged = false
            accountBrowseSession.popupOutcomeUnknown = false
            accountBrowseSession.popupNextAttemptAt = 0L
        }

        if (accountBrowseSession.popupOutcomeUnknown) {
            scheduleAccountBrowseStep(POPUP_BLOCKED_RECHECK_MS)
            return true
        }

        val popupDecision = popupExecutor.decide(
            popup = popup,
            nowEpochMs = now,
            nextAttemptAtEpochMs = accountBrowseSession.popupNextAttemptAt,
            actionAttempts = accountBrowseSession.popupActionAttempts,
            maxAttempts = MAX_POPUP_DISMISS_ATTEMPTS,
            minimumPollMs = POPUP_VERIFY_POLL_MS
        )
        when (popupDecision) {
            AccountBrowsePopupExecutor.Decision.Critical -> {
                if (isNewPopup) {
                    addLog("识别到需要用户决定的弹窗：${popup.description}；检测到权限/账号/支付/删除/协议等重要内容，不自动确认或关闭")
                }
                scheduleAccountBrowseStep(POPUP_BLOCKED_RECHECK_MS)
                return true
            }
            is AccountBrowsePopupExecutor.Decision.Wait -> {
                scheduleAccountBrowseStep(popupDecision.delayMs)
                return true
            }
            AccountBrowsePopupExecutor.Decision.NoSafeAction -> {
                if (!accountBrowseSession.popupExhaustedLogged) {
                    addLog("弹窗已识别，但没有暴露可确认的安全关闭方式；保持等待用户处理，不使用屏幕外部点击或盲目返回")
                    accountBrowseSession.popupExhaustedLogged = true
                }
                scheduleAccountBrowseStep(POPUP_BLOCKED_RECHECK_MS)
                return true
            }
            AccountBrowsePopupExecutor.Decision.AttemptsExhausted -> {
                if (!accountBrowseSession.popupExhaustedLogged) {
                    addLog("已识别弹窗，但两次安全关闭尝试后仍无法确认关闭；交由用户处理，不执行动态导航或滑动")
                    accountBrowseSession.popupExhaustedLogged = true
                }
                scheduleAccountBrowseStep(POPUP_BLOCKED_RECHECK_MS)
                return true
            }
            is AccountBrowsePopupExecutor.Decision.CoordinateTap -> Unit
        }
        // A close is the only operation allowed here. Reacquire the same component
        // before compilation; any change defers without consuming an attempt.
        val freshPopup = socialBrowsePort.inspectPopup()
        if (freshPopup == null || !popup.matchesSafePhysicalClose(freshPopup) ||
            activeBrowseGestureRequestId != null || accountBrowseSession.gestureInFlight
        ) {
            accountBrowseSession.popupNextAttemptAt = now + POPUP_RETRY_DELAY_MS
            scheduleAccountBrowseStep(POPUP_BLOCKED_RECHECK_MS)
            return true
        }
        val physical = popupDecision as AccountBrowsePopupExecutor.Decision.CoordinateTap
        val closeBounds = physical.preferredBounds
        val closeTargetBounds = physical.targetBounds
        val closeWindow = requireNotNull(popup.targetWindow)
        val closeGeneration = currentRunGeneration()
        val closeEpoch = browseCallbackEpoch
        val closePhase = accountBrowsePhase
        val tap = navigationExecutor.createCoordinateTap(
            preferredBounds = closeBounds,
            clickableBounds = closeTargetBounds,
            description = "陌陌弹窗关闭",
            expectedWindow = closeWindow
        )
        if (tap == null) {
            accountBrowseSession.popupNextAttemptAt = now + POPUP_RETRY_DELAY_MS
            addLog("弹窗识别：${popup.description}；关闭控件边界无效或坐标越界，拒绝执行节点级点击")
            scheduleAccountBrowseStep(POPUP_BLOCKED_RECHECK_MS)
            return true
        }

        accountBrowseSession.popupActionAttempts++
        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.TAP, "Freedom COORDINATE_TAP 弹窗关闭")
        accountBrowseSession.ignoreManualEventsUntil = now + POPUP_DISMISS_VERIFY_TIMEOUT_MS
        accountBrowseSession.gestureInFlight = true
        fun deferBeforeDispatch() {
            accountBrowseSession.gestureInFlight = false
            accountBrowseSession.refundUndispatchedAttempt(BrowseAttempt.POPUP)
            accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
            accountBrowseSession.ignoreManualEventsUntil = 0L
            accountBrowseSession.popupNextAttemptAt = System.currentTimeMillis() + POPUP_RETRY_DELAY_MS
            addLog("弹窗关闭手势因页面/窗口暂时不可操作而延期；未派发动作、不消耗关闭尝试次数，等待遮挡变化后重新扫描")
            scheduleAccountBrowseStep(POPUP_BLOCKED_RECHECK_MS)
        }
        val receipt = beginBrowseGesture(tap.request.id)
        pendingPopupClose = tap.request.id to {
            isCurrentBrowseCallback(closeGeneration, closeEpoch) &&
                activeBrowseGestureRequestId == tap.request.id && accountBrowsePhase == closePhase &&
                accountBrowseSession.gestureInFlight && !accountBrowseSession.touchActive && !isGlobalTouchActive() &&
                !accountBrowseRuntime.isRecoveryWriteBlocked() &&
                accessibilityGateway.currentGestureWindow() == closeWindow &&
                accessibilityGateway.isWindowCurrent(closeWindow) &&
                socialBrowsePort.isSafePopupCloseCurrent(popup)
        }
        val submission = runCatching {
            gesturePolicy.execute(tap.request, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean =
                    inspectBoundSafetyClose(commandId) == true

                override fun onResult(result: GestureExecutionResult) {
                    if (!receipt.claimResult(result)) return
                    pendingPopupClose = null
                    activeBrowseGestureRequestId = null
                    accountBrowseSession.gestureInFlight = false
                    if (!isMonitoringRunning()) return
                    if (result.dispatchFact == ActionDispatchFact.NOT_DISPATCHED) {
                        deferBeforeDispatch()
                    } else if (result.dispatchFact == ActionDispatchFact.COMPLETED ||
                        result.dispatchFact == ActionDispatchFact.PLATFORM_ACCEPTED
                    ) {
                        accountBrowseSession.popupDismissPending = true
                        accountBrowseSession.popupDismissDeadlineAt = System.currentTimeMillis() + POPUP_DISMISS_VERIFY_TIMEOUT_MS
                        addLog("弹窗关闭坐标手势已完成；目标边界=${(tap.request.intent as GestureIntent.Tap).targetBounds.toShortString()}；等待重新扫描验证关闭结果")
                        scheduleAccountBrowseStep(POPUP_VERIFY_POLL_MS)
                    } else {
                        accountBrowseSession.popupOutcomeUnknown = true
                        accountBrowseSession.popupNextAttemptAt = System.currentTimeMillis() + POPUP_RETRY_DELAY_MS
                        addLog("弹窗关闭坐标手势结果未知（${result.status}）；不重放动作，等待只读页面重检")
                        scheduleAccountBrowseStep(POPUP_BLOCKED_RECHECK_MS)
                    }
                }
            })
        }.getOrDefault(GestureSubmission.REJECTED)
        if (submission != GestureSubmission.ACCEPTED) {
            if (!receipt.claimSubmission(submission)) return true
            pendingPopupClose = null
            activeBrowseGestureRequestId = null
        }

        if (submission == GestureSubmission.DEFERRED_NOT_READY) {
            deferBeforeDispatch()
        } else if (submission != GestureSubmission.ACCEPTED) {
            accountBrowseSession.gestureInFlight = false
            accountBrowseSession.popupOutcomeUnknown = true
            accountBrowseSession.popupNextAttemptAt = now + POPUP_RETRY_DELAY_MS
            addLog("弹窗关闭坐标手势提交结果未知；不重放动作，等待只读页面重检")
            scheduleAccountBrowseStep(POPUP_BLOCKED_RECHECK_MS)
        } else {
            addLog("已提交陌陌弹窗关闭坐标点击；最终坐标由统一策略编译并可视化；等待系统完成回调")
        }
        return true

    }

    private fun acceptConfirmedDynamicFeed(reason: String, viaFallback: Boolean) {
        accountBrowseSession.imageBrowserActive = false
        accountBrowseSession.imageBrowserReturnActivityClass = ""
        accountBrowseSession.detailActivityClass = ""
        accountBrowseSession.detailFingerprint = ""
        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
        accountBrowseRuntime.clearDetailReading()
        accountBrowseSession.detailDwellDueAt = 0L
        accountBrowseSession.detailDwellStartedAt = 0L
        accountBrowseSession.detailDwellRemainingMs = 0L
        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE
        accountBrowseSession.deadlineAt = System.currentTimeMillis() + INITIAL_FEED_STABILITY_TIMEOUT_MS
        accountBrowseSession.lastDynamicTabWaitReason = ""
        accountBrowseSession.lastStableFingerprint = ""
        accountBrowseSession.stableSamples = 0
        addLog(
            "动态列表页面身份已确认；识别路径=${if (viaFallback) "同页备用指纹" else "动态标签主指纹"}；" +
                "现在独立等待列表稳定（最多 ${INITIAL_FEED_STABILITY_TIMEOUT_MS / 1_000} 秒）。$reason"
        )
        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
    }

    private fun isRetainedObstructionEvidence(page: BrowsePageEvidence): Boolean =
        recoveryExecutor.isRetainedObstructionEvidence(page)

    private fun waitForMomoDynamicTab() {
        val page = socialBrowsePort.inspectPage()
        var reason = if (!page.windowAvailable) "暂时无法读取当前页面" else page.reason
        if (!socialBrowsePort.supportsTargetPackage(page.packageName)) {
            val externalPopup = socialBrowsePort.inspectExternalPopup()
            if (externalPopup != null) {
                reason = "当前前台为外部系统窗口/弹窗：${externalPopup.description}；需要用户处理，不对其他应用执行关闭或点击"
            } else if (!page.windowAvailable) {
                reason = "暂时无法读取当前页面"
            } else {
                reason = "陌陌当前不在前台；保留导航上下文，不对其他应用执行操作"
            }
        } else if (handleMomoPopup()) {
            return
        } else if (isRetainedObstructionEvidence(page)) {
            if (reason != accountBrowseSession.lastDynamicTabWaitReason) {
                accountBrowseSession.lastDynamicTabWaitReason = reason
                addLog("动态页面身份仍在同一窗口代次内有效，但当前被遮挡；不重复点击导航、不终止任务，等待遮挡消失后重新识别")
            }
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        } else {
            if (recoveryExecutor.isConfirmedDetailPage(page) &&
                (page.fingerprint == accountBrowseSession.detailFingerprint ||
                    page.fingerprint == accountBrowseSession.navigationBeforeFingerprint)
            ) {
                if (accountBrowseSession.recoveryBackAttempts >= MAX_RECOVERY_BACK_STEPS) {
                    pauseAccountBrowse("页面组件返回次数已达上限；等待恢复")
                } else submitNavigationBack(page)
                return
            }
            val startupWaitReason = if (
                accountBrowseSession.feedRefreshRecoveryActive &&
                !accountBrowseSession.feedRefreshStartupReady
            ) {
                dynamicFeedRecoveryStartupWaitReason()
            } else {
                null
            }
            if (startupWaitReason != null) {
                reason = startupWaitReason
            } else {
                accountBrowseSession.notTargetForegroundLogged = false
                accountBrowseSession.rootUnavailableLogged = false

                val tabEvidence = socialBrowsePort.inspectDynamicTab()
                val structuralFeed = if (page.pageKind == BrowsePageKind.DYNAMIC_FEED &&
                    page.confidence >= 80 && !isRetainedObstructionEvidence(page)
                ) {
                    socialBrowsePort.inspectFeed()
                } else null
                if (structuralFeed?.ready == true) {
                    // The adapter's page-local alternate route (Home appbar publish entry + Home
                    // shell) is sufficient when the Dynamic tab label is currently covered.
                    // Feed/list readiness is still required; no gesture bypass is granted here.
                    if (accountBrowseSession.feedRefreshRecoveryActive) {
                        accountBrowsePhase = AccountBrowsePhase.REFRESH_DYNAMIC_FEED
                        accountBrowseSession.feedRefreshWaitReason = ""
                        addLog("动态列表备用指纹确认成功：顶部标签当前不可见；保留页面身份并进入刷新验证")
                        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                    } else {
                        acceptConfirmedDynamicFeed(structuralFeed.reason, viaFallback = true)
                    }
                    return
                }
                if (tabEvidence.bounds != null) {
                    if (tabEvidence.selectionKnown && !tabEvidence.selected) {
                        val dynamicTargetBounds = tabEvidence.targetBounds
                        if (dynamicTargetBounds != null) {
                            submitNavigationClick(
                                tapBounds = tabEvidence.bounds,
                                targetBounds = dynamicTargetBounds,
                                beforeFingerprint = page.fingerprint,
                                actionKey = NAV_ACTION_DYNAMIC_TAB,
                                actionDescription = "首页顶部‘动态’标签",
                                expectedWindow = tabEvidence.targetWindow
                            )
                            return
                        }
                        reason = "已确认首页顶部动态导航行，但没有找到可安全点击的‘动态’控件"
                    } else {
                        val feed = socialBrowsePort.inspectFeed()
                        val shouldVerifyUnknownSelectionByClick =
                            !tabEvidence.selectionKnown &&
                                !accountBrowseSession.dynamicTabClickConfirmed &&
                                accountBrowseSession.recoveryDynamicClickAttempts < MAX_RECOVERY_TAB_CLICK_ATTEMPTS
                        if (shouldVerifyUnknownSelectionByClick) {
                            val dynamicTargetBounds = tabEvidence.targetBounds
                            if (dynamicTargetBounds != null) {
                                addLog("动态标签选中状态未被系统明确暴露；为确保进入目标页，主动点击已由同排导航结构确认的‘动态’并验证结果")
                                submitNavigationClick(
                                    tapBounds = tabEvidence.bounds,
                                    targetBounds = dynamicTargetBounds,
                                    beforeFingerprint = page.fingerprint,
                                    actionKey = NAV_ACTION_DYNAMIC_TAB,
                                    actionDescription = "首页顶部‘动态’标签",
                                    expectedWindow = tabEvidence.targetWindow
                                )
                                return
                            }
                            reason = "已找到首页顶部动态导航行，但动态标签没有安全可点击的节点；不把当前列表直接认定为目标页"
                        }
                        if (feed.ready &&
                            (tabEvidence.selectionKnown || accountBrowseSession.dynamicTabClickConfirmed)
                        ) {
                            if (accountBrowseSession.feedRefreshRecoveryActive) {
                                accountBrowsePhase = AccountBrowsePhase.REFRESH_DYNAMIC_FEED
                                accountBrowseSession.feedRefreshWaitReason = ""
                                addLog(
                                    "已通过动态标签主指纹确认列表；进入首页连续双击刷新验证，不使用旧列表位置继续滑动"
                                )
                                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                                return
                            }
                            acceptConfirmedDynamicFeed(feed.reason, viaFallback = false)
                            return
                        }
                        if (!shouldVerifyUnknownSelectionByClick || accountBrowseSession.dynamicTabClickConfirmed) {
                            reason = feed.reason
                        }
                    }
                } else if (tabEvidence.homeTabBounds != null) {
                    val homeTargetBounds = tabEvidence.homeTabTargetBounds
                    if (homeTargetBounds != null) {
                        if (tabEvidence.homeSelectionKnown && tabEvidence.homeSelected) {
                            reason = "已确认底部‘首页’处于选中状态，但首页顶部动态导航行尚未出现；等待页面内容加载"
                        } else {
                            submitNavigationClick(
                                tapBounds = tabEvidence.homeTabBounds,
                                targetBounds = homeTargetBounds,
                                beforeFingerprint = page.fingerprint,
                                actionKey = NAV_ACTION_HOME_TAB,
                                actionDescription = "陌陌底部‘首页’标签",
                                expectedWindow = tabEvidence.targetWindow
                            )
                            return
                        }
                    } else {
                        reason = "识别到陌陌底部‘首页’导航，但没有找到可安全点击的控件"
                    }
                } else {
                    reason = when {
                        socialBrowsePort.isMainActivity(accountBrowseSession.currentActivityClass) ->
                            "当前位于陌陌主 Activity，但无障碍节点暂未暴露可验证的首页/动态导航控件"
                        accountBrowseSession.currentActivityClass.isBlank() ->
                            "尚未取得可靠的陌陌 Activity 信息，也没有识别到动态导航行或底部首页导航"
                        else ->
                            "当前页面层级无法确认；不执行猜测性返回或点击"
                    }
                }
            }
        }

        if (reason.isNotBlank() && reason != accountBrowseSession.lastDynamicTabWaitReason) {
            accountBrowseSession.lastDynamicTabWaitReason = reason
            addLog("动态标签定位等待：$reason")
        }
        if (System.currentTimeMillis() >= accountBrowseSession.deadlineAt) {
            // A failed fingerprint is not proof that navigation occurred. Keep the business
            // phase and wait for a fresh snapshot; do not guess-click, BACK, or terminate.
            accountBrowseSession.deadlineAt =
                System.currentTimeMillis() + INITIAL_DYNAMIC_TAB_WAIT_TIMEOUT_MS
            if (reason != accountBrowseSession.lastDynamicTabWaitReason) {
                addLog("动态页所有识别路径暂时未匹配；这不代表页面已切换。保留当前业务状态，继续重试新鲜快照，不执行猜测性点击/BACK，也不终止任务")
            }
        }
        scheduleAccountBrowseStep(maxOf(PAGE_STATE_POLL_MS, 750L))
    }

    private fun submitNavigationClick(
        tapBounds: ScreenRect?,
        targetBounds: ScreenRect?,
        beforeFingerprint: String,
        actionKey: String,
        actionDescription: String,
        expectedWindow: WindowRef?
    ) {
        val tap = navigationExecutor.createCoordinateTap(
            preferredBounds = tapBounds,
            clickableBounds = targetBounds,
            description = actionDescription,
            expectedWindow = expectedWindow
        )
        if (tap == null) {
            accountBrowseSession.navigationActionKey = ""
            accountBrowseSession.navigationBeforeActivity = ""
            accountBrowseSession.navigationBeforeFingerprint = ""
            accountBrowseSession.navigationActionDeadlineAt = 0L
            accountBrowseSession.navigationActionAttempts = 0
            accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
            accountBrowsePhase = if (accountBrowseSession.feedRefreshRecoveryActive) {
                AccountBrowsePhase.REFRESH_DYNAMIC_FEED
            } else {
                AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
            }
            addLog("导航控件‘$actionDescription’的安全坐标/窗口上下文暂时不可用；未执行点击、不消耗导航次数，重新获取快照后再尝试")
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }

        val beforeActivity = accountBrowseSession.currentActivityClass
        val attempt = when (actionKey) {
            NAV_ACTION_DYNAMIC_TAB -> ++accountBrowseSession.recoveryDynamicClickAttempts
            NAV_ACTION_HOME_TAB -> ++accountBrowseSession.recoveryHomeClickAttempts
            else -> 1
        }
        val maxAttempts = if (actionKey == NAV_ACTION_DYNAMIC_TAB) {
            MAX_RECOVERY_TAB_CLICK_ATTEMPTS
        } else {
            MAX_RECOVERY_HOME_CLICK_ATTEMPTS
        }
        if (attempt > maxAttempts) {
            pauseAccountBrowse("导航控件‘$actionDescription’连续 $maxAttempts 次未能验证进入；已停止重复点击")
            return
        }

        val actionAt = System.currentTimeMillis()
        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.TAP, "Freedom COORDINATE_TAP $actionDescription")
        accountBrowseSession.ignoreManualEventsUntil = actionAt + NAVIGATION_ACTION_EVENT_WINDOW_MS
        accountBrowseSession.navigationActionKey = actionKey
        accountBrowseSession.navigationBeforeActivity = beforeActivity
        accountBrowseSession.navigationBeforeFingerprint = beforeFingerprint
        accountBrowseSession.navigationActionAttempts = attempt
        accountBrowseSession.navigationActionDeadlineAt = actionAt + NAVIGATION_ACTION_VERIFY_TIMEOUT_MS
        accountBrowseSession.gestureInFlight = true
        accountBrowsePhase = AccountBrowsePhase.VERIFY_NAVIGATION_ACTION

        fun deferBeforeDispatch() {
            accountBrowseSession.gestureInFlight = false
            when (actionKey) {
                NAV_ACTION_DYNAMIC_TAB -> accountBrowseSession.refundUndispatchedAttempt(BrowseAttempt.DYNAMIC_TAB)
                NAV_ACTION_HOME_TAB -> accountBrowseSession.refundUndispatchedAttempt(BrowseAttempt.HOME_TAB)
            }
            accountBrowseSession.navigationActionKey = ""
            accountBrowseSession.navigationBeforeActivity = ""
            accountBrowseSession.navigationBeforeFingerprint = ""
            accountBrowseSession.navigationActionDeadlineAt = 0L
            accountBrowseSession.navigationActionAttempts = 0
            accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
            accountBrowseSession.ignoreManualEventsUntil = 0L
            accountBrowsePhase = if (accountBrowseSession.feedRefreshRecoveryActive) {
                AccountBrowsePhase.REFRESH_DYNAMIC_FEED
            } else {
                AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
            }
            addLog("‘$actionDescription’因页面暂时被遮挡/尚未就绪而延期；没有派发点击、没有消耗重试次数，稍后重新识别同一业务页面")
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
        }
        val receipt = beginBrowseGesture(tap.request.id)
        val submission = runCatching {
            gesturePolicy.execute(tap.request) { result ->
                if (!receipt.claimResult(result)) return@execute
                activeBrowseGestureRequestId = null
                accountBrowseSession.gestureInFlight = false
                if (accountBrowsePhase != AccountBrowsePhase.VERIFY_NAVIGATION_ACTION || !isMonitoringRunning()) {
                    return@execute
                }
                if (result.status == GestureExecutionStatus.DEFERRED) {
                    deferBeforeDispatch()
                    return@execute
                }
                if (result.status != GestureExecutionStatus.COMPLETED) {
                    pauseAccountBrowse(
                        "‘$actionDescription’坐标手势被系统或用户操作中断；停止本次自动导航"
                    )
                    return@execute
                }
                accountBrowseSession.touchStartedDuringGesture = false
                accountBrowseSession.touchEndedDuringGesture = false
                addLog("Android 已完成‘$actionDescription’的可视化坐标点击；目标边界=${(tap.request.intent as GestureIntent.Tap).targetBounds.toShortString()}；等待重新扫描页面验证导航结果")
                scheduleAccountBrowseStep(NAVIGATION_ACTION_VERIFY_POLL_MS)
            }
        }.getOrDefault(GestureSubmission.REJECTED)
        if (submission != GestureSubmission.ACCEPTED) {
            if (!receipt.claimSubmission(submission)) return
            activeBrowseGestureRequestId = null
        }

        if (submission == GestureSubmission.DEFERRED_NOT_READY) {
            deferBeforeDispatch()
            return
        }
        if (submission != GestureSubmission.ACCEPTED) {
            accountBrowseSession.gestureInFlight = false
            pauseAccountBrowse("Android 拒绝了‘$actionDescription’的可视化坐标点击；没有继续尝试其他控件")
            return
        }

        addLog(
            "已提交‘$actionDescription’的坐标点击（第 $attempt/$maxAttempts 次）；" +
                "最终点击坐标由统一策略编译，目标边界=${(tap.request.intent as GestureIntent.Tap).targetBounds.toShortString()}，" +
                "目标可点击范围=${targetBounds?.toShortString() ?: "系统未提供"}；" +
                "手势轨迹已显示，等待系统完成回调和页面导航验证"
        )
    }

    private fun submitNavigationBack(page: BrowsePageEvidence) {
        val window = currentObservedContentWindow(page) ?: run {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        val beforeActivity = page.activityClass
        dispatchBrowseReturn(page, window) { fact ->
            finishNavigationBack(page.fingerprint, beforeActivity, fact)
        }
    }

    private fun finishNavigationBack(beforeFingerprint: String, beforeActivity: String, fact: ActionDispatchFact) {
        if (fact == ActionDispatchFact.NOT_DISPATCHED) return // Shared return entry schedules the recheck.
        accountBrowseSession.recoveryBackAttempts++

        accountBrowseSession.navigationActionKey = NAV_ACTION_BACK
        accountBrowseSession.navigationBeforeActivity = beforeActivity
        accountBrowseSession.navigationBeforeFingerprint = beforeFingerprint
        accountBrowseSession.navigationActionAttempts = accountBrowseSession.recoveryBackAttempts
        accountBrowseSession.navigationActionDeadlineAt = System.currentTimeMillis() + NAVIGATION_ACTION_VERIFY_TIMEOUT_MS
        accountBrowsePhase = AccountBrowsePhase.VERIFY_NAVIGATION_ACTION
        addLog(
            "当前页面识别为陌陌子页面（Activity=${beforeActivity.ifBlank { "未知" }}）；" +
                "已提交第 ${accountBrowseSession.recoveryBackAttempts}/$MAX_RECOVERY_BACK_STEPS 次返回；" +
                "等待验证返回后的页面层级"
        )
        scheduleAccountBrowseStep(NAVIGATION_ACTION_VERIFY_POLL_MS)
    }

    private fun verifyNavigationAction() {
        val page = socialBrowsePort.inspectPage()
        if (!socialBrowsePort.supportsTargetPackage(page.packageName)) {
            if (System.currentTimeMillis() >= accountBrowseSession.navigationActionDeadlineAt) {
                accountBrowseSession.navigationActionKey = ""
                accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
            }
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        if (handleMomoPopup()) return

        val currentActivity = page.activityClass.ifBlank { accountBrowseSession.currentActivityClass }
        val currentFingerprint = page.fingerprint
        val actionKey = accountBrowseSession.navigationActionKey
        val tabEvidence = if (actionKey == NAV_ACTION_DYNAMIC_TAB) {
            socialBrowsePort.inspectDynamicTab()
        } else null
        val feedConfirmed = if (actionKey == NAV_ACTION_DYNAMIC_TAB || actionKey == NAV_ACTION_HOME_TAB) {
            socialBrowsePort.inspectFeed().ready
        } else false

        val structureChanged = currentFingerprint.isNotBlank() &&
            currentFingerprint != accountBrowseSession.navigationBeforeFingerprint
        val backPageEvidence = if (actionKey == NAV_ACTION_BACK) {
            val tabs = socialBrowsePort.inspectDynamicTab()
            page.confidence >= 80 && !isRetainedObstructionEvidence(page) &&
                (page.pageKind == BrowsePageKind.HOME || page.pageKind == BrowsePageKind.DYNAMIC_FEED ||
                    (tabs.bounds != null && structureChanged))
        } else false
        val confirmed = when (actionKey) {
            NAV_ACTION_DYNAMIC_TAB -> feedConfirmed ||
                (tabEvidence?.let { it.selectionKnown && it.selected } == true) ||
                (tabEvidence?.bounds != null && structureChanged)
            NAV_ACTION_HOME_TAB -> feedConfirmed ||
                (page.pageKind == BrowsePageKind.HOME && page.confidence >= 80 &&
                    !isRetainedObstructionEvidence(page) && tabEvidence?.bounds != null) ||
                (tabEvidence?.bounds != null && structureChanged)
            NAV_ACTION_BACK -> backPageEvidence
            else -> false
        }

        if (confirmed) {
            if (actionKey == NAV_ACTION_DYNAMIC_TAB) {
                accountBrowseSession.dynamicTabClickConfirmed = true
            }
            addLog("导航结果已验证：动作=$actionKey；Activity=${currentActivity.ifBlank { "未知" }}；页面结构已重新识别")
            accountBrowseSession.navigationActionKey = ""
            accountBrowseSession.navigationBeforeActivity = ""
            accountBrowseSession.navigationBeforeFingerprint = ""
            accountBrowseSession.navigationActionDeadlineAt = 0L
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
            accountBrowseSession.lastDynamicTabWaitReason = ""
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }

        if (System.currentTimeMillis() >= accountBrowseSession.navigationActionDeadlineAt) {
            val attempts = accountBrowseSession.navigationActionAttempts
            val maxAttempts = when (actionKey) {
                NAV_ACTION_BACK -> MAX_RECOVERY_BACK_STEPS
                NAV_ACTION_HOME_TAB -> MAX_RECOVERY_HOME_CLICK_ATTEMPTS
                NAV_ACTION_DYNAMIC_TAB -> MAX_RECOVERY_TAB_CLICK_ATTEMPTS
                else -> 1
            }
            addLog("导航结果未得到确认：动作=$actionKey；页面仍未出现可验证变化（$attempts/$maxAttempts 次）；重新分析当前页面后再决定下一步")
            accountBrowseSession.navigationActionKey = ""
            accountBrowseSession.navigationBeforeActivity = ""
            accountBrowseSession.navigationBeforeFingerprint = ""
            accountBrowseSession.navigationActionDeadlineAt = 0L
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
            if (attempts >= maxAttempts && actionKey != NAV_ACTION_BACK) {
                pauseAccountBrowse("导航动作 $actionKey 连续 $maxAttempts 次未验证成功；已停止重复点击")
                return
            }
            if (actionKey == NAV_ACTION_BACK && accountBrowseSession.recoveryBackAttempts >= MAX_RECOVERY_BACK_STEPS) {
                pauseAccountBrowse("连续返回 $MAX_RECOVERY_BACK_STEPS 次后仍未能确认页面层级；已停止自动导航")
                return
            }
            scheduleAccountBrowseStep(NAVIGATION_ACTION_RETRY_DELAY_MS)
            return
        }

        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
    }

    /** The recovery path waits for the known Momo main Activity and a visible nav row. */
    private fun dynamicFeedRecoveryStartupWaitReason(): String? {
        val page = socialBrowsePort.inspectPage()
        if (!socialBrowsePort.supportsTargetPackage(page.packageName)) {
            return "Debug 恢复启动等待：当前无障碍根节点不属于陌陌（${page.packageName.ifBlank { "未提供" }}）"
        }
        val pageKind = page.pageKind
        if (pageKind != BrowsePageKind.HOME && pageKind != BrowsePageKind.DYNAMIC_FEED) {
            return "Debug 恢复启动等待：尚未通过首页/动态页结构指纹确认；当前 Activity=${page.activityClass.ifBlank { "尚未报告" }}；pageKind=$pageKind"
        }

        if (page.confidence < 80 || isRetainedObstructionEvidence(page)) {
            return "已确认页面身份仅为短期上下文，当前页面仍被遮挡；等待新鲜指纹，不授权刷新或导航"
        }
        val feedReady = pageKind == BrowsePageKind.DYNAMIC_FEED && socialBrowsePort.inspectFeed().ready
        val tabEvidence = socialBrowsePort.inspectDynamicTab()
        if (!feedReady && tabEvidence.bounds == null && tabEvidence.homeTabBounds == null) {
            return "Debug 恢复启动等待：首页/动态页备用指纹尚未确认，且导航节点暂不可见；继续重新扫描"
        }

        accountBrowseSession.feedRefreshStartupReady = true
        addLog(
            "恢复启动检查通过：已确认陌陌首页/动态页结构指纹、当前无障碍根节点和导航结构；" +
                "继续定位顶部‘动态’并验证可见列表，列表未就绪前不会执行首页双击"
        )
        return null
    }

    private fun waitForMomoFeedStable() {
        val page = socialBrowsePort.inspectPage()
        if (!socialBrowsePort.supportsTargetPackage(page.packageName)) {
            accountBrowseSession.lastStableFingerprint = ""
            accountBrowseSession.stableSamples = 0
            scheduleOrTimeoutFeedStability()
            return
        }
        if (handleMomoPopup()) return
        if (isRetainedObstructionEvidence(page)) {
            addLog("动态页已由先前成功指纹确认；当前识别锚点被遮挡，保留任务并等待遮挡消失，不执行滑动")
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }

        if (page.pageKind == BrowsePageKind.DYNAMIC_FEED && !matchDynamicFeedRoute(page)) {
            accountBrowseRuntime.observeRecoveryPage(
                page.copy(reason = "DYNAMIC_FEED_ROUTE_NOT_MATCHED")
            )
            addLog("动态列表页面指纹未匹配统一路由；保持暂停并等待新页面快照")
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }

        val inspection = socialBrowsePort.inspectFeed()
        val fingerprint = inspection.fingerprint.takeIf { inspection.ready && it.isNotBlank() }
        if (fingerprint == null) {
            accountBrowseSession.lastStableFingerprint = ""
            accountBrowseSession.stableSamples = 0
            accountBrowseRuntime.observeDynamicFeedFingerprint(
                "",
                page = page,
                routeVerified = page.pageKind == BrowsePageKind.DYNAMIC_FEED && matchDynamicFeedRoute(page)
            )
            addLog("动态列表尚不具备操作条件：${inspection.reason}")
        } else {
            val recovered = accountBrowseRuntime.observeDynamicFeedFingerprint(
                fingerprint,
                page = page,
                routeVerified = page.pageKind == BrowsePageKind.DYNAMIC_FEED && matchDynamicFeedRoute(page)
            )
            accountBrowseSession.lastStableFingerprint = fingerprint
            accountBrowseSession.stableSamples =
                if (recovered) REQUIRED_STABLE_FEED_SAMPLES else accountBrowseRuntime.recoveryStableSamples()
            addLog("动态列表采样：可见项目=${inspection.visibleCardCount}，稳定计数=${accountBrowseSession.stableSamples}/$REQUIRED_STABLE_FEED_SAMPLES；事务状态=${accountBrowseRuntime.recoveryState().name}；${inspection.reason}")
        }

        if (accountBrowseRuntime.recoveryState() == com.freedom.features.recovery.RecoveryTransactionState.ACTIVE &&
            accountBrowseSession.stableSamples >= REQUIRED_STABLE_FEED_SAMPLES
        ) {
            accountBrowseSession.swipeCount = 0
            addLog("动态浏览恢复验证完成：已确认动态列表连续稳定 ${REQUIRED_STABLE_FEED_SAMPLES} 次；恢复自主浏览")
            accountBrowsePhase = AccountBrowsePhase.FIRST_SWIPE_COUNTDOWN
            accountBrowseSession.countdownRemaining = FIRST_SWIPE_COUNTDOWN_SECONDS
            addLog(
                "已连续确认陌陌动态列表稳定 ${REQUIRED_STABLE_FEED_SAMPLES} 次；" +
                    "即将开始持续滑动循环，现在开始首次滑动倒计时"
            )
            if (!showFirstSwipeCountdown(accountBrowseSession.countdownRemaining)) {
                pauseAccountBrowse("无法显示首次滑动倒计时提示；为避免无提示操作，已暂停")
                return
            }
            addLog("首次滑动倒计时：${accountBrowseSession.countdownRemaining} 秒")
            scheduleAccountBrowseStep(FIRST_SWIPE_COUNTDOWN_STEP_MS)
            return
        }
        scheduleOrTimeoutFeedStability()
    }

    private fun scheduleOrTimeoutFeedStability() {
        if (System.currentTimeMillis() >= accountBrowseSession.deadlineAt) {
            accountBrowseSession.deadlineAt =
                System.currentTimeMillis() + INITIAL_FEED_STABILITY_TIMEOUT_MS
            addLog("动态列表尚未取得可操作快照；超时仅用于诊断，不终止任务。继续等待遮挡消失/列表加载并重新识别")
        }
        scheduleAccountBrowseStep(maxOf(PAGE_STATE_POLL_MS, 750L))
    }

    /**
     * A mismatched return snapshot is not treated as a permanent stop. Re-identify
     * Home -> Dynamic, then use Momo's own Home-tab reselect refresh and verify it.
     */
    private fun beginDynamicFeedRefreshRecovery(reason: String) {
        accountBrowseRuntime.cancelScheduledStep()
        overlayPort.clearGestureTrail()
        restoreMonitorOverlayTouchPassthrough("动态页面刷新恢复准备")
        accountBrowseSession.feedRefreshRecoveryActive = true
        accountBrowseSession.feedRefreshStartupReady = false
        accountBrowseSession.feedRefreshAttempts = 0
        accountBrowseSession.feedRefreshBeforeSnapshot = ""
        accountBrowseSession.feedRefreshLastSnapshot = ""
        accountBrowseSession.feedRefreshStableSamples = 0
        accountBrowseSession.feedRefreshRecyclerContentChangeEvents = 0
        accountBrowseSession.feedRefreshActionAt = 0L
        accountBrowseSession.feedRefreshVerificationDeadlineAt = 0L
        accountBrowseSession.feedRefreshWaitReason = ""
        accountBrowseSession.navigationActionKey = ""
        accountBrowseSession.navigationBeforeActivity = ""
        accountBrowseSession.navigationBeforeFingerprint = ""
        accountBrowseSession.navigationActionDeadlineAt = 0L
        accountBrowseSession.navigationActionAttempts = 0
        accountBrowseSession.recoveryBackAttempts = 0
        accountBrowseSession.recoveryHomeClickAttempts = 0
        accountBrowseSession.recoveryDynamicClickAttempts = 0
        accountBrowseSession.dynamicTabClickConfirmed = false
        accountBrowseSession.lastDynamicTabWaitReason = ""
        accountBrowseSession.deadlineAt = System.currentTimeMillis() + INITIAL_DYNAMIC_TAB_WAIT_TIMEOUT_MS
        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
        addLog(
            "$reason；启动主动恢复等待：先确认陌陌主 Activity、无障碍根节点和导航结构，" +
                "再验证顶部‘动态’列表可用，最后才执行首页连续双击刷新"
        )
        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
    }

    /** Submit two actual tap strokes at the verified bottom Home tab. */
    private fun refreshDynamicFeed() {
        if (!accountBrowseSession.feedRefreshRecoveryActive) {
            pauseAccountBrowse("动态刷新恢复状态丢失；没有执行滑动")
            return
        }
        if (accountBrowseSession.feedRefreshAttempts >= MAX_DYNAMIC_FEED_REFRESH_ATTEMPTS) {
            accountBrowseSession.feedRefreshRecoveryActive = false
            pauseAccountBrowse("首页连续双击刷新已达到最大尝试次数；没有确认动态列表重新加载，因此未继续滑动")
            return
        }

        val page = socialBrowsePort.inspectPage()
        if (!socialBrowsePort.supportsTargetPackage(page.packageName)) {
            scheduleDynamicFeedRefreshNavigationWait("当前前台不是陌陌")
            return
        }
        if (handleMomoPopup()) return

        val tabEvidence = socialBrowsePort.inspectDynamicTab()
        val readiness = socialBrowsePort.inspectFeed()
        val dynamicTabConfirmed = (tabEvidence.bounds != null && (
            (tabEvidence.selectionKnown && tabEvidence.selected) ||
                (!tabEvidence.selectionKnown && accountBrowseSession.dynamicTabClickConfirmed)
            )) || (page.pageKind == BrowsePageKind.DYNAMIC_FEED && page.confidence >= 80 &&
            !isRetainedObstructionEvidence(page) && readiness.ready)
        if (!readiness.ready || !dynamicTabConfirmed) {
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }

        val homeBounds = tabEvidence.homeTabBounds
        val homeTargetBounds = tabEvidence.homeTabTargetBounds
        if (homeBounds == null) {
            scheduleDynamicFeedRefreshNavigationWait("没有识别到底部‘首页’导航控件")
            return
        }
        if (tabEvidence.homeSelectionKnown && !tabEvidence.homeSelected) {
            if (homeTargetBounds == null) {
                scheduleDynamicFeedRefreshNavigationWait("底部‘首页’未选中，但没有找到可安全点击的首页控件范围")
                return
            }
            addLog("已确认底部当前不是‘首页’；先单击底部‘首页’并验证导航，再执行连续双击刷新")
            submitNavigationClick(
                tapBounds = homeBounds,
                targetBounds = homeTargetBounds,
                beforeFingerprint = page.fingerprint,
                actionKey = NAV_ACTION_HOME_TAB,
                actionDescription = "陌陌底部‘首页’标签",
                expectedWindow = tabEvidence.targetWindow
            )
            return
        }
        if (homeTargetBounds == null) {
            scheduleDynamicFeedRefreshNavigationWait("已识别底部‘首页’，但没有找到可点击的首页控件范围")
            return
        }

        val targetBounds = homeTargetBounds
        val metrics = displayMetrics
        val displayBounds = ScreenRect(0, 0, metrics.widthPixels, metrics.heightPixels)
        if (targetBounds == null || targetBounds.isEmpty) {
            scheduleDynamicFeedRefreshNavigationWait("首页文字位置不在可点击控件范围内；拒绝盲目点击")
            return
        }
        if (readiness.scrollBounds == null) {
            scheduleDynamicFeedRefreshNavigationWait("动态列表容器尚未出现")
            return
        }
        val beforeSnapshot = socialBrowsePort.captureVisibleFeedSnapshot(listOnly = true)
        if (beforeSnapshot.isBlank()) {
            scheduleDynamicFeedRefreshNavigationWait("当前动态列表没有可读取的可见内容；暂不执行刷新点击")
            return
        }
        if (!enableMonitorOverlayTouchPassthrough("首页连续双击刷新")) {
            accountBrowseSession.feedRefreshRecoveryActive = false
            pauseAccountBrowse("浮动按钮无法启用触摸穿透；首页双击刷新未执行")
            return
        }


        accountBrowseSession.feedRefreshAttempts++
        accountBrowseSession.feedRefreshBeforeSnapshot = beforeSnapshot
        accountBrowseSession.feedRefreshLastSnapshot = ""
        accountBrowseSession.feedRefreshStableSamples = 0
        accountBrowseSession.feedRefreshRecyclerContentChangeEvents = 0
        accountBrowseSession.feedRefreshActionAt = System.currentTimeMillis()
        accountBrowseSession.feedRefreshVerificationDeadlineAt = accountBrowseSession.feedRefreshActionAt + DYNAMIC_FEED_REFRESH_VERIFY_TIMEOUT_MS
        accountBrowseSession.feedRefreshWaitReason = ""
        accountBrowsePhase = AccountBrowsePhase.VERIFY_DYNAMIC_FEED_REFRESH
        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.DOUBLE_TAP, "Freedom COORDINATE_DOUBLE_TAP 首页刷新动态")
        accountBrowseSession.ignoreManualEventsUntil = accountBrowseSession.feedRefreshActionAt + HOME_REFRESH_PROGRAMMATIC_EVENT_WINDOW_MS
        accountBrowseSession.gestureInFlight = true
        accountBrowseSession.touchStartedDuringGesture = false
        accountBrowseSession.touchEndedDuringGesture = false
        addLog(
            "已确认陌陌首页内顶部‘动态’页面；底部导航证据=${tabEvidence.reason}；" +
                "对底部‘首页’执行第 ${accountBrowseSession.feedRefreshAttempts}/$MAX_DYNAMIC_FEED_REFRESH_ATTEMPTS 次连续双击，" +
                "目标控件边界=${targetBounds.toShortString()}，两次点击间隔=${HOME_REFRESH_TAP_INTERVAL_MS - HOME_REFRESH_TAP_DURATION_MS} 毫秒；" +
                "开始等待动态列表重新加载证据"
        )
        val executionContext = tabEvidence.targetWindow?.let { sourceWindow ->
            gesturePolicy.captureContext(
                expectedWindow = sourceWindow,
                expectedCoordinates = metrics.toGestureCoordinateContext()
            )
        } ?: run {
            accountBrowseSession.gestureInFlight = false
            accountBrowseSession.touchStartedDuringGesture = false
            accountBrowseSession.touchEndedDuringGesture = false
            accountBrowseSession.refundUndispatchedAttempt(BrowseAttempt.REFRESH)
            accountBrowseSession.feedRefreshBeforeSnapshot = ""
            accountBrowseSession.feedRefreshVerificationDeadlineAt = 0L
            accountBrowseSession.feedRefreshWaitReason = ""
            accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
            restoreMonitorOverlayTouchPassthrough("首页双击刷新上下文暂时失效")
            accountBrowsePhase = AccountBrowsePhase.REFRESH_DYNAMIC_FEED
            addLog("首页双击刷新窗口/显示上下文在派发前发生变化；未消耗刷新次数、拒绝旧坐标，等待新快照后重新确认")
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        val gestureRequest = GestureIntentRequest(
            id = "accountbrowse-refresh-${accountBrowseSession.feedRefreshAttempts}-${System.nanoTime()}",
            intent = GestureIntent.DoubleTap(
                preferredBounds = homeBounds,
                targetBounds = targetBounds,
                durationMs = HOME_REFRESH_TAP_DURATION_MS,
                intervalMs = HOME_REFRESH_TAP_INTERVAL_MS,
                displayBounds = displayBounds
            ),
            description = "陌陌首页动态刷新",
            executionContext = executionContext
        )
        fun deferBeforeDispatch() {
            accountBrowseSession.gestureInFlight = false
            accountBrowseSession.refundUndispatchedAttempt(BrowseAttempt.REFRESH)
            accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
            accountBrowseSession.feedRefreshVerificationDeadlineAt = 0L
            restoreMonitorOverlayTouchPassthrough("首页刷新因页面遮挡而延期")
            accountBrowsePhase = AccountBrowsePhase.REFRESH_DYNAMIC_FEED
            addLog("首页刷新手势因页面暂时不可操作而延期；没有派发手势或消耗刷新次数，等待遮挡消失后重新识别")
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
        }
        val receipt = beginBrowseGesture(gestureRequest.id)
        val submission = runCatching {
            gesturePolicy.execute(gestureRequest) { result ->
                if (!receipt.claimResult(result)) return@execute
                activeBrowseGestureRequestId = null
                if (result.status == GestureExecutionStatus.DEFERRED) {
                    deferBeforeDispatch()
                } else if (result.status == GestureExecutionStatus.COMPLETED) {
                    accountBrowseSession.gestureInFlight = false
                    accountBrowseSession.touchStartedDuringGesture = false
                    accountBrowseSession.touchEndedDuringGesture = false
                    restoreMonitorOverlayTouchPassthrough("首页连续双击刷新手势完成")
                    if (accountBrowsePhase != AccountBrowsePhase.VERIFY_DYNAMIC_FEED_REFRESH ||
                        !isMonitoringRunning()
                    ) return@execute
                    addLog("Android 已完成首页连续双击手势；正在检查动态列表是否确实重新加载")
                    scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                } else {
                    val touchStarted = accountBrowseSession.touchStartedDuringGesture
                    val touchEnded = accountBrowseSession.touchEndedDuringGesture
                    accountBrowseSession.gestureInFlight = false
                    accountBrowseSession.touchStartedDuringGesture = false
                    accountBrowseSession.touchEndedDuringGesture = false
                    restoreMonitorOverlayTouchPassthrough("首页连续双击刷新手势取消")
                    if (accountBrowsePhase != AccountBrowsePhase.VERIFY_DYNAMIC_FEED_REFRESH) return@execute
                    val interruptedByTouch = touchStarted || touchEnded
                    if (interruptedByTouch) {
                        pauseAccountBrowse("首页连续双击刷新被屏幕触摸中断；等待用户操作结束后重新识别页面")
                        if (touchEnded) {
                            accountBrowseSession.touchActive = false
                            accountBrowseRuntime.onUserInteractionEnded()
                        } else {
                            accountBrowseSession.touchActive = true
                        }
                    } else {
                        accountBrowseSession.feedRefreshRecoveryActive = false
                        pauseAccountBrowse("Android 取消了首页连续双击刷新手势；未确认动态列表已重新加载")
                    }
                }
            }
        }.getOrDefault(GestureSubmission.REJECTED)
        if (submission != GestureSubmission.ACCEPTED) {
            if (!receipt.claimSubmission(submission)) return
            activeBrowseGestureRequestId = null
        }
        if (submission == GestureSubmission.DEFERRED_NOT_READY) {
            deferBeforeDispatch()
            return
        }
        if (submission != GestureSubmission.ACCEPTED) {
            accountBrowseSession.gestureInFlight = false
            restoreMonitorOverlayTouchPassthrough("首页连续双击刷新手势提交失败")
            accountBrowseSession.feedRefreshRecoveryActive = false
            pauseAccountBrowse("Android 拒绝首页连续双击刷新手势；没有执行后续滑动")
        }
    }

    /** Verify a real RecyclerView reload signal and a stable, recognizable Dynamic feed. */
    private fun verifyDynamicFeedRefresh() {
        if (!accountBrowseSession.feedRefreshRecoveryActive) {
            pauseAccountBrowse("动态刷新验证状态丢失；没有执行滑动")
            return
        }
        val page = socialBrowsePort.inspectPage()
        if (!socialBrowsePort.supportsTargetPackage(page.packageName)) {
            scheduleOrRetryDynamicFeedRefresh("刷新期间陌陌不在前台")
            return
        }
        if (handleMomoPopup()) return

        val readiness = socialBrowsePort.inspectFeed()
        var readinessReason = readiness.reason
        val tabEvidence = socialBrowsePort.inspectDynamicTab()
        val dynamicTabConfirmed = (tabEvidence.bounds != null && (
            (tabEvidence.selectionKnown && tabEvidence.selected) ||
                (!tabEvidence.selectionKnown && accountBrowseSession.dynamicTabClickConfirmed)
            )) || (page.pageKind == BrowsePageKind.DYNAMIC_FEED && page.confidence >= 80 &&
            !isRetainedObstructionEvidence(page) && readiness.ready)
        val homeConfirmed = (tabEvidence.homeTabBounds != null && (
            (tabEvidence.homeSelectionKnown && tabEvidence.homeSelected) ||
                (!tabEvidence.homeSelectionKnown && dynamicTabConfirmed)
            )) || (page.pageKind == BrowsePageKind.DYNAMIC_FEED && page.confidence >= 80 &&
            !isRetainedObstructionEvidence(page) && readiness.ready)
        val currentSnapshot = if (readiness.ready && dynamicTabConfirmed && homeConfirmed &&
            readiness.scrollBounds != null
        ) socialBrowsePort.captureVisibleFeedSnapshot(listOnly = true) else ""
        val isDynamicFeedReady = currentSnapshot.isNotBlank()
        if (readiness.ready && !dynamicTabConfirmed) {
            readinessReason = "动态页面主/备用指纹尚未形成稳定的可操作列表证据"
        } else if (readiness.ready && !homeConfirmed) {
            readinessReason = "顶部动态列表存在，但底部首页选中状态未能确认"
        }

        if (!isDynamicFeedReady) {
            accountBrowseSession.feedRefreshStableSamples = 0
            accountBrowseSession.feedRefreshLastSnapshot = ""
            if (readinessReason != accountBrowseSession.feedRefreshWaitReason) {
                accountBrowseSession.feedRefreshWaitReason = readinessReason
                addLog("首页双击刷新验证等待：$readinessReason")
            }
        } else {
            accountBrowseSession.feedRefreshWaitReason = ""
            accountBrowseSession.feedRefreshStableSamples = if (currentSnapshot == accountBrowseSession.feedRefreshLastSnapshot) {
                accountBrowseSession.feedRefreshStableSamples + 1
            } else {
                1
            }
            accountBrowseSession.feedRefreshLastSnapshot = currentSnapshot
        }

        val snapshotChanged = accountBrowseSession.feedRefreshBeforeSnapshot.isNotBlank() &&
            currentSnapshot.isNotBlank() && currentSnapshot != accountBrowseSession.feedRefreshBeforeSnapshot
        val reloadEvidence = FeedRefreshVerificationPolicy.hasReloadEvidence(
            snapshotChanged = snapshotChanged,
            recyclerContentChangeEvents = accountBrowseSession.feedRefreshRecyclerContentChangeEvents
        )
        if (isDynamicFeedReady) {
            addLog(
                "刷新验证采样：动态页面=已确认；" +
                    "列表内容变化=${if (snapshotChanged) "是" else "否"}；" +
                    "RecyclerView 内容更新事件=${accountBrowseSession.feedRefreshRecyclerContentChangeEvents}；" +
                    "列表稳定=${accountBrowseSession.feedRefreshStableSamples}/$REQUIRED_DYNAMIC_REFRESH_STABLE_SAMPLES；" +
                    "刷新证据=${if (reloadEvidence) "已取得" else "不足"}"
            )
        }
        if (isDynamicFeedReady && reloadEvidence &&
            accountBrowseSession.feedRefreshStableSamples >= REQUIRED_DYNAMIC_REFRESH_STABLE_SAMPLES
        ) {
            completeDynamicFeedRefreshRecovery(snapshotChanged)
            return
        }
        if (System.currentTimeMillis() >= accountBrowseSession.feedRefreshVerificationDeadlineAt) {
            scheduleOrRetryDynamicFeedRefresh("首页连续双击后未取得足够的动态列表刷新证据")
        } else {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
        }
    }

    private fun scheduleDynamicFeedRefreshNavigationWait(reason: String) {
        if (reason != accountBrowseSession.feedRefreshWaitReason) {
            accountBrowseSession.feedRefreshWaitReason = reason
            if (reason == "已识别底部‘首页’，但没有找到可点击的首页控件范围" ||
                reason == "底部‘首页’未选中，但没有找到可安全点击的首页控件范围" ||
                reason == "首页文字位置不在可点击控件范围内；拒绝盲目点击"
            ) {
                onDiagnosticLog(com.freedom.core.logging.RunDiagnosticInput(
                    eventType = "BROWSE_HOME_REFRESH_TARGET_UNAVAILABLE",
                    level = com.freedom.core.logging.RunLogLevel.WARN,
                    category = com.freedom.core.logging.RunLogCategory.NAVIGATION,
                    component = "AccountBrowse",
                    message = "首页刷新目标未取得安全点击范围；未派发动作",
                    taskId = "ACCOUNT_BROWSE",
                    requestGeneration = currentRunGeneration(),
                    previousState = accountBrowsePhase.name,
                    result = "NOT_DISPATCHED", reason = "HOME_REFRESH_TARGET_UNAVAILABLE"
                ))
            }
            addLog("首页双击刷新准备等待：$reason")
        }
        if (System.currentTimeMillis() >= accountBrowseSession.deadlineAt) {
            accountBrowseSession.feedRefreshRecoveryActive = false
            pauseAccountBrowse("无法确认陌陌底部‘首页’和顶部‘动态’导航控件；主动刷新恢复超时")
        } else {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
        }
    }

    private fun scheduleOrRetryDynamicFeedRefresh(reason: String) {
        if (System.currentTimeMillis() < accountBrowseSession.feedRefreshVerificationDeadlineAt) {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }

        when (
            FeedRefreshVerificationPolicy.timeoutAction(
                completedAttempts = accountBrowseSession.feedRefreshAttempts,
                maxAttempts = MAX_DYNAMIC_FEED_REFRESH_ATTEMPTS
            )
        ) {
            FeedRefreshVerificationPolicy.TimeoutAction.RETRY -> {
                addLog(
                    "$reason；第 ${accountBrowseSession.feedRefreshAttempts} 次首页连续双击未能完成验证；" +
                        "重新识别首页/动态标签后再进行最后一次刷新尝试"
                )
                accountBrowseSession.feedRefreshLastSnapshot = ""
                accountBrowseSession.feedRefreshStableSamples = 0
                accountBrowseSession.feedRefreshRecyclerContentChangeEvents = 0
                accountBrowseSession.feedRefreshWaitReason = ""
                accountBrowseSession.recoveryBackAttempts = 0
                accountBrowseSession.recoveryHomeClickAttempts = 0
                accountBrowseSession.recoveryDynamicClickAttempts = 0
                accountBrowseSession.dynamicTabClickConfirmed = false
                accountBrowseSession.lastDynamicTabWaitReason = ""
                accountBrowseSession.deadlineAt = System.currentTimeMillis() + INITIAL_DYNAMIC_TAB_WAIT_TIMEOUT_MS
                accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            }

            FeedRefreshVerificationPolicy.TimeoutAction.SAFE_PAUSE -> {
                accountBrowseSession.feedRefreshRecoveryActive = false
                pauseAccountBrowse(
                    "已尝试 $MAX_DYNAMIC_FEED_REFRESH_ATTEMPTS 次首页连续双击，但仍无法确认动态列表重新加载并稳定；" +
                        "为避免在未知页面滑动，已安全暂停"
                )
            }
        }
    }

    private fun completeDynamicFeedRefreshRecovery(snapshotChanged: Boolean) {
        val attempts = accountBrowseSession.feedRefreshAttempts
        val events = accountBrowseSession.feedRefreshRecyclerContentChangeEvents
        accountBrowseSession.feedRefreshRecoveryActive = false
        accountBrowseSession.detailActivityClass = ""
        accountBrowseSession.detailFingerprint = ""
        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
        accountBrowseRuntime.clearDetailReading()
        accountBrowseSession.detailDwellDueAt = 0L
        accountBrowseSession.detailDwellStartedAt = 0L
        accountBrowseSession.detailDwellRemainingMs = 0L
        accountBrowseSession.imageBrowserActive = false
        accountBrowseSession.imageBrowserReturnActivityClass = ""
        accountBrowseSession.sourceSnapshot = ""
        accountBrowseSession.lastReturnedSnapshot = ""
        accountBrowseSession.returnedStableSamples = 0
        accountBrowseSession.returnMismatchLogged = false
        accountBrowseSession.swipeCount = 0
        accountBrowseSession.lastStableFingerprint = ""
        accountBrowseSession.stableSamples = 0
        accountBrowseSession.deadlineAt = System.currentTimeMillis() + INITIAL_FEED_STABILITY_TIMEOUT_MS
        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE
        addLog(
            "首页连续双击刷新已验证成功（尝试次数=$attempts；" +
                "列表内容变化=${if (snapshotChanged) "是" else "否"}；RecyclerView 内容更新事件=$events；" +
                "列表连续稳定 $REQUIRED_DYNAMIC_REFRESH_STABLE_SAMPLES 次）；" +
                "不再沿用旧位置，已建立刷新后的新动态列表基准，准备恢复浏览"
        )
        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
    }

    /** Keep the user informed for three seconds, and re-check the feed before dispatch. */
    private fun runFirstSwipeCountdown() {
        val page = obtainTargetPageOrPause() ?: return
        if (!socialBrowsePort.supportsTargetPackage(page.packageName)) {
            pauseAccountBrowse("倒计时期间陌陌已不在前台；已取消首次滑动")
            return
        }
        if (!socialBrowsePort.inspectFeed().ready) {
            accountBrowseSession.lastStableFingerprint = ""
            accountBrowseSession.stableSamples = 0
            accountBrowseSession.deadlineAt = System.currentTimeMillis() + INITIAL_FEED_STABILITY_TIMEOUT_MS
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE
            addLog("倒计时期间动态列表暂时不可操作；取消本次滑动倒计时，等待重新确认页面和可见列表")
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }

        if (accountBrowseSession.countdownRemaining > 1) {
            accountBrowseSession.countdownRemaining--
            if (!showFirstSwipeCountdown(accountBrowseSession.countdownRemaining)) {
                pauseAccountBrowse("首次滑动倒计时提示中断；已取消首次滑动")
                return
            }
            addLog("首次滑动倒计时：${accountBrowseSession.countdownRemaining} 秒")
            scheduleAccountBrowseStep(FIRST_SWIPE_COUNTDOWN_STEP_MS)
            return
        }

        accountBrowseSession.countdownRemaining = 0
        hideFirstSwipeCountdown()
        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL
        performFeedScroll()
    }

    /** Use the dedicated overlay component so countdown WindowManager state is not workflow state. */
    private fun showFirstSwipeCountdown(seconds: Int): Boolean =
        overlayPort.showFirstSwipeCountdown(
            secondsRemaining = seconds,
            message = "首次滑动倒计时\n$seconds\n请观察动态列表是否移动"
        )

    private fun hideFirstSwipeCountdown() = overlayPort.hideFirstSwipeCountdown()

    private fun obtainTargetPageOrPause(pauseWhenUnavailable: Boolean = true): BrowsePageEvidence? {
        val page = socialBrowsePort.inspectPage()
        if (!page.windowAvailable) {
            if (pauseWhenUnavailable) {
                addLog("当前活动窗口/无障碍根节点暂时不可读取；保留业务阶段和待执行目标，稍后重新获取新快照")
                pauseAccountBrowse("当前窗口不可读取；保存检查点并交由统一只读恢复观察")
            }
            return null
        }
        if (!socialBrowsePort.supportsTargetPackage(page.packageName)) {
            val externalPopup = socialBrowsePort.inspectExternalPopup()
            if (externalPopup != null) {
                addLog("检测到陌陌以外的系统窗口/弹窗：${externalPopup.description}；不对系统或其他应用执行点击，等待用户处理后重新定位动态")
                beginDynamicNavigationRecovery("检测到陌陌外部系统窗口，需要用户先处理")
                return null
            }
            pauseAccountBrowse("当前没有打开陌陌；自动浏览已暂停")
            return null
        }
        if (handleMomoPopup()) return null
        val publishedRunGeneration = currentRunGeneration()
        if (publishedRunGeneration != currentRunGeneration() || !isBrowseModeActive()) return null
        return page
    }

    /** Temporarily remove the live monitor window from the touch path for the swipe. */
    private fun enableMonitorOverlayTouchPassthrough(
        actionDescription: String = "首次滑动"
    ): Boolean {
        if (!overlayPort.isMonitorAttached()) {
            accountBrowseSession.overlayPassthroughActive = false
            addLog("浮动按钮当前未附加（配置中“浮动按钮”已关闭）；$actionDescription 不经过悬浮窗")
            return true
        }
        val before = overlayPort.touchStateDescription()
        val enabled = overlayPort.setMonitorTouchPassthrough(true, MONITOR_OVERLAY_PASSTHROUGH_WATCHDOG_MS)
        if (!enabled) {
            addLog("无法暂时关闭浮动按钮的触摸拦截；未发送首次滑动。$before")
            return false
        }
        accountBrowseSession.overlayPassthroughActive = true
        scheduleOverlayPassthroughWatchdog(MONITOR_OVERLAY_PASSTHROUGH_WATCHDOG_MS)
        addLog(
            "$actionDescription 前已临时隐藏浮动按钮并启用触摸穿透。" +
                "$before；切换后=${overlayPort.touchStateDescription()}"
        )
        return true
    }

    private fun restoreMonitorOverlayTouchPassthroughImpl(
        actionDescription: String = "首次滑动检查结束"
    ): Boolean {
        if (!accountBrowseSession.overlayPassthroughActive) return true
        val restored = overlayPort.setMonitorTouchPassthrough(false)
        if (restored) {
            accountBrowseSession.overlayPassthroughActive = false
            cancelOverlayPassthroughWatchdog()
            runCatching { addLog("$actionDescription：浮动按钮已恢复显示和触摸操作") }
            return true
        }
        runCatching { addLog("警告：浮动按钮触摸状态恢复失败；悬浮窗可能仍处于隐藏/穿透状态") }
        return false
    }

    /**
     * First-stage verification: dispatch the adapter's existing Momo gesture plan through the
     * generic gateway. The adapter owns target resolution; Gesture Policy Pipeline compiles the physical path.
     */
    private fun performFeedScroll() {
        if (obtainTargetPageOrPause() == null) return
        if (!socialBrowsePort.inspectFeed().ready) {
            accountBrowseSession.lastStableFingerprint = ""
            accountBrowseSession.stableSamples = 0
            accountBrowseSession.deadlineAt = System.currentTimeMillis() + INITIAL_FEED_STABILITY_TIMEOUT_MS
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE
            addLog("动态页面身份尚未丢失，但列表暂时不可操作；本轮不发送滑动，等待重新确认可见列表")
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        accountBrowseRuntime.recordBusinessBoundary(BusinessCycleBoundary.BROWSE_STARTED, "FEED_SCROLL_SOURCE_READY")
        val cycleOrigin = runCatching {
            captureCycleOrigin("ACCOUNT_BROWSE", currentRunGeneration())
        }.getOrNull()
        fun log(type: String, level: RunLogLevel, category: RunLogCategory, result: String,
                message: String, window: WindowRef? = null, actionId: String? = null) {
            cycleDiagnostic(cycleOrigin, type, level, category, result, message, window, actionId)
        }
        accountBrowseSession.sourceSnapshot = socialBrowsePort.captureVisibleFeedSnapshot(listOnly = false)
        log("BROWSE_FEED_SNAPSHOT", RunLogLevel.INFO, RunLogCategory.COLLECTION, if (accountBrowseSession.sourceSnapshot.isBlank()) "UNAVAILABLE" else "OBSERVED",
                "第 ${accountBrowseSession.swipeCount + 1} 轮滑动前可见节点快照：${accountBrowseSession.sourceSnapshot.ifBlank { "未提取到可见文字节点" }}")
        val profile = socialBrowsePort.loadFeedGestureProfile()
        val gesturePlan = socialBrowsePort.planFeedGesture(profile) ?: run {
            pauseAccountBrowse("动态列表有效区域不足以生成安全滑动路径；本轮未发送滑动")
            return
        }
        if (!enableMonitorOverlayTouchPassthrough()) {
            pauseAccountBrowse("浮动按钮无法切换为触摸穿透；本轮滑动未执行")
            return
        }

        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE
        accountBrowseSession.scrollEventSeen = false
        accountBrowseSession.scrollEventCount = 0
        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.SWIPE, "Freedom dispatchGesture 自动坐标滑动")
        accountBrowseSession.lastProgrammaticScrollAt = System.currentTimeMillis()
        accountBrowseSession.lastProgrammaticScrollLabel = accountBrowseSession.programmaticActionLabel
        accountBrowseSession.ignoreManualEventsUntil = System.currentTimeMillis() + profile.durationMillis + 2_000L
        accountBrowseSession.lastScrollEventAt = 0L
        accountBrowseSession.fallbackScrollAttempted = false
        accountBrowseSession.gestureInFlight = false
        accountBrowseSession.touchStartedDuringGesture = false
        accountBrowseSession.touchEndedDuringGesture = false
        log("BROWSE_SCROLL_INTENT", RunLogLevel.INFO, RunLogCategory.GESTURE, "PREPARED",
                "第 ${accountBrowseSession.swipeCount + 1} 轮列表滑动意图已准备：容器=${gesturePlan.className}，" +
                "边界=${gesturePlan.bounds.toShortString()}，最终轨迹由统一策略编译，持续 ${profile.durationMillis} 毫秒", window = gesturePlan.targetWindow)

        gestureDispatchSyncTask?.cancel()
        val scheduledRunGeneration = currentRunGeneration()
        val scheduledEpoch = browseCallbackEpoch
        gestureDispatchSyncTask = taskScheduler.schedule(SWIPE_WINDOW_SYNC_DELAY_MS) {
            if (!isCurrentBrowseCallback(scheduledRunGeneration, scheduledEpoch)) return@schedule
            gestureDispatchSyncTask = null
            if (accountBrowsePhase != AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE ||
                accountBrowseSession.touchActive || !isMonitoringRunning() ||
                scheduledRunGeneration != currentRunGeneration() ||
                !accountBrowseRuntime.canExecuteAutomaticStep()
            ) {
                accountBrowseSession.gestureInFlight = false
                accountBrowseSession.lastProgrammaticScrollAt = 0L
                accountBrowseSession.lastProgrammaticScrollLabel = ""
                restoreMonitorOverlayTouchPassthrough()
                return@schedule
            }
            accountBrowseSession.gestureInFlight = true
            val executionContext = gesturePolicy.captureContext(gesturePlan.targetWindow) ?: run {
                accountBrowseSession.gestureInFlight = false
                accountBrowseSession.lastProgrammaticScrollAt = 0L
                accountBrowseSession.lastProgrammaticScrollLabel = ""
                accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
                accountBrowseSession.scrollEventSeen = false
                accountBrowseSession.scrollEventCount = 0
                restoreMonitorOverlayTouchPassthrough("列表滑动窗口或显示上下文暂时失效")
                accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL
                log("BROWSE_SCROLL_DEFERRED", RunLogLevel.INFO, RunLogCategory.GESTURE, "CONTEXT_CHANGED",
                "列表滑动的窗口/显示上下文在派发前发生变化；拒绝旧轨迹，保留滑动阶段并等待新快照重新规划", window = gesturePlan.targetWindow)
                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                return@schedule
            }
            val gestureRequest = GestureIntentRequest(
                id = "accountbrowse-scroll-${accountBrowseSession.swipeCount + 1}-${System.nanoTime()}",
                intent = scrollExecutor.feedSwipeIntent(gesturePlan.bounds, profile),
                description = "陌陌动态列表滑动",
                executionContext = executionContext
            )
            val receipt = beginBrowseGesture(gestureRequest.id)
            val submission = runCatching {
                gesturePolicy.execute(gestureRequest) { result ->
                    if (!receipt.claimResult(result)) return@execute
                    activeBrowseGestureRequestId = null
                    if (result.status == GestureExecutionStatus.DEFERRED) {
                        accountBrowseSession.gestureInFlight = false
                        accountBrowseSession.lastProgrammaticScrollAt = 0L
                        accountBrowseSession.lastProgrammaticScrollLabel = ""
                        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
                        accountBrowseSession.scrollEventSeen = false
                        accountBrowseSession.scrollEventCount = 0
                        restoreMonitorOverlayTouchPassthrough("动态列表滑动在平台派发前延期")
                        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL
                        log("BROWSE_SCROLL_DEFERRED", RunLogLevel.INFO, RunLogCategory.GESTURE, result.dispatchFact.name,
                "动态列表滑动在平台派发前延期；不计入失败次数，重新确认视口后再规划", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
                        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                    } else if (result.status == GestureExecutionStatus.COMPLETED) {
                        accountBrowseSession.gestureInFlight = false
                        accountBrowseSession.touchStartedDuringGesture = false
                        accountBrowseSession.touchEndedDuringGesture = false
                        if (accountBrowsePhase != AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE || !isMonitoringRunning()) return@execute
                        log("BROWSE_SCROLL_RECEIPT", RunLogLevel.INFO, RunLogCategory.GESTURE, result.dispatchFact.name,
                "Android 已完成第 ${accountBrowseSession.swipeCount + 1} 轮屏幕滑动手势；正在检查真实列表滚动", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
                        scheduleAccountBrowseStep(SCROLL_SETTLE_MS)
                    } else {
                        val touchStarted = accountBrowseSession.touchStartedDuringGesture
                        val touchEnded = accountBrowseSession.touchEndedDuringGesture
                        accountBrowseSession.gestureInFlight = false
                        accountBrowseSession.touchStartedDuringGesture = false
                        accountBrowseSession.touchEndedDuringGesture = false
                        if (accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE) {
                            val interruptedByTouch = touchStarted || touchEnded
                            pauseAccountBrowse(
                                "第 ${accountBrowseSession.swipeCount + 1} 轮屏幕滑动被系统或用户操作中断"
                            )
                            if (interruptedByTouch) {
                                if (touchEnded) {
                                    accountBrowseSession.touchActive = false
                                    log("BROWSE_SCROLL_TOUCH_INTERRUPTED", RunLogLevel.INFO, RunLogCategory.INPUT, "TOUCH_ENDED",
                "检测到手动触摸中断了自动滑动，且触摸已经结束；统一恢复调度器继续只读观察", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
                                    accountBrowseRuntime.onUserInteractionEnded()
                                } else {
                                    accountBrowseSession.touchActive = true
                                    log("BROWSE_SCROLL_TOUCH_INTERRUPTED", RunLogLevel.INFO, RunLogCategory.INPUT, "TOUCH_ACTIVE",
                "检测到手动触摸中断了自动滑动；等待用户松开屏幕后由统一恢复调度器继续只读观察", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
                                }
                            }
                        }
                    }
                }
            }.getOrDefault(GestureSubmission.REJECTED)
            if (submission != GestureSubmission.ACCEPTED) {
                if (!receipt.claimSubmission(submission)) return@schedule
                activeBrowseGestureRequestId = null
            }
            log("BROWSE_SCROLL_SUBMISSION", RunLogLevel.INFO, RunLogCategory.GESTURE, submission.name,
                "dispatchGesture 返回：accepted=${submission == GestureSubmission.ACCEPTED}", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
            if (submission == GestureSubmission.DEFERRED_NOT_READY) {
                accountBrowseSession.gestureInFlight = false
                accountBrowseSession.lastProgrammaticScrollAt = 0L
                accountBrowseSession.lastProgrammaticScrollLabel = ""
                accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
                accountBrowseSession.scrollEventSeen = false
                accountBrowseSession.scrollEventCount = 0
                restoreMonitorOverlayTouchPassthrough("动态列表滑动因遮挡而延期")
                accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL
                log("BROWSE_SCROLL_DEFERRED", RunLogLevel.INFO, RunLogCategory.GESTURE, submission.dispatchFact.name,
                "动态列表滑动因当前窗口/操作区暂时不可用而延期；未发送手势、未计入滑动次数，稍后重新确认并尝试", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                return@schedule
            }
            if (submission != GestureSubmission.ACCEPTED) {
                accountBrowseSession.gestureInFlight = false
                accountBrowseSession.lastProgrammaticScrollAt = 0L
                accountBrowseSession.lastProgrammaticScrollLabel = ""
                pauseAccountBrowse("Android 拒绝第 ${accountBrowseSession.swipeCount + 1} 轮屏幕滑动手势；已停止本轮浏览")
                return@schedule
            }
            log("BROWSE_SCROLL_SUBMISSION", RunLogLevel.INFO, RunLogCategory.GESTURE, submission.name,
                "第 ${accountBrowseSession.swipeCount + 1} 轮列表区域滑动手势已提交；统一执行器已在触摸前显示实际坐标轨迹，等待系统完成回调", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
        }
    }

    private fun verifyInitialSwipe() {
        val cycleOrigin = runCatching {
            captureCycleOrigin("ACCOUNT_BROWSE", currentRunGeneration())
        }.getOrNull()
        fun log(type: String, level: RunLogLevel, category: RunLogCategory, result: String,
                message: String, window: WindowRef? = null, actionId: String? = null) {
            cycleDiagnostic(cycleOrigin, type, level, category, result, message, window, actionId)
        }
        if (accountBrowsePhase != AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE) return
        if (accountBrowseSession.gestureInFlight) {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        if (accountBrowseSession.scrollEventSeen) {
            val quietForMs = System.currentTimeMillis() - accountBrowseSession.lastScrollEventAt
            if (quietForMs < SCROLL_SETTLE_MS) {
                scheduleAccountBrowseStep((SCROLL_SETTLE_MS - quietForMs).coerceAtLeast(100L))
                return
            }
        }
        if (!restoreMonitorOverlayTouchPassthrough()) {
            pauseAccountBrowse("第 ${accountBrowseSession.swipeCount + 1} 轮滑动后无法恢复浮动按钮；已停止后续操作")
            return
        }
        if (obtainTargetPageOrPause() == null) return
        val afterFeedReadiness = socialBrowsePort.inspectFeed()
        val afterSnapshot = if (afterFeedReadiness.ready) {
            socialBrowsePort.captureVisibleFeedSnapshot(listOnly = false)
        } else ""
        val afterPage = socialBrowsePort.inspectPage()
        val obstructionRetained = isRetainedObstructionEvidence(afterPage)
        log("BROWSE_FEED_SNAPSHOT", RunLogLevel.INFO, RunLogCategory.COLLECTION, if (afterSnapshot.isBlank()) "UNAVAILABLE" else "OBSERVED",
                "第 ${accountBrowseSession.swipeCount + 1} 轮滑动后可见节点快照：${afterSnapshot.ifBlank { "动态列表快照不可用" }}", window = afterPage.observedWindow)
        // Check for an observed obstruction before treating a missing scroll event as gesture
        // failure. A foreground banner/modal may intercept the swipe while the underlying feed
        // remains the same page; preserve the pending verification and retry after a fresh tree.
        if (obstructionRetained && (afterSnapshot.isBlank() || !accountBrowseSession.scrollEventSeen)) {
            log("BROWSE_SCROLL_OBSERVATION", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "OBSTRUCTED",
                "滑动后动态列表被临时遮挡；保留本轮滚动上下文，不将缺失滚动事件判为任务失败，等待遮挡消失后重新读取快照", window = afterPage.observedWindow)
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        if (!accountBrowseSession.scrollEventSeen) {
            // The primary gesture was submitted but no list event arrived. Keep the workflow
            // alive and let openVisibleFeedCard() perform its one safe fallback scroll after
            // revalidating the current page, rather than terminating on a missing event alone.
            log("BROWSE_SCROLL_OBSERVATION", RunLogLevel.INFO, RunLogCategory.GESTURE, "NO_SCROLL_FEEDBACK",
                "常规滑动未收到目标列表滚动事件；未计入成功轮数，转入重新识别并尝试受控备用滑动", window = afterPage.observedWindow)
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_CARD_OPEN
            scheduleAccountBrowseStep(CARD_OPEN_SETTLE_MS)
            return
        }
        if (afterSnapshot.isBlank()) {
            pauseAccountBrowse("第 ${accountBrowseSession.swipeCount + 1} 轮收到滚动事件，但列表快照仍不可用；为避免误选动态，保留安全暂停")
            return
        }
        val snapshotsDiffer = accountBrowseSession.sourceSnapshot.isNotBlank() && accountBrowseSession.sourceSnapshot != afterSnapshot
        accountBrowseSession.swipeCount++
        log("BROWSE_SCROLL_OBSERVATION", RunLogLevel.INFO, RunLogCategory.GESTURE, "VERIFIED",
                "第 ${accountBrowseSession.swipeCount} 轮真实滑动已确认；" +
                "TYPE_VIEW_SCROLLED 事件数=${accountBrowseSession.scrollEventCount}；" +
                "前后节点快照${if (snapshotsDiffer) "发生变化" else "未显示明显差异"}", window = afterPage.observedWindow)
        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_CARD_OPEN
        log("BROWSE_FEED_SETTLED", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "VERIFIED_SCROLL_SETTLED",
                "动态列表已停止滚动；累计已确认滑动=${accountBrowseSession.swipeCount} 轮，等待列表稳定后识别并打开一条普通动态", window = afterPage.observedWindow)
        scheduleAccountBrowseStep(CARD_OPEN_SETTLE_MS)
    }

    private fun openVisibleFeedCard() {
        val cycleOrigin = runCatching {
            captureCycleOrigin("ACCOUNT_BROWSE", currentRunGeneration())
        }.getOrNull()
        fun log(type: String, level: RunLogLevel, category: RunLogCategory, result: String,
                message: String, window: WindowRef? = null, actionId: String? = null) {
            cycleDiagnostic(cycleOrigin, type, level, category, result, message, window, actionId)
        }
        if (!accountBrowseSession.scrollEventSeen && !accountBrowseSession.fallbackScrollAttempted) {
            if (obtainTargetPageOrPause() == null) return
            val feed = socialBrowsePort.inspectFeed()
            if (!feed.ready) {
                log("BROWSE_FALLBACK_PRECHECK", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "FEED_NOT_READY",
                "备用滑动前动态列表暂时不可识别或被遮挡；不消耗备用滑动次数，等待新快照后重新确认")
                accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL
                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                return
            }
            val scrollBounds = feed.scrollBounds
            if (scrollBounds == null || scrollBounds.isEmpty) {
                log("BROWSE_FALLBACK_PRECHECK", RunLogLevel.INFO, RunLogCategory.GESTURE, "SAFE_REGION_UNAVAILABLE",
                "备用滑动区域暂时不可用；保留当前动态浏览阶段并重新获取页面指纹，不执行坐标猜测")
                accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB
                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                return
            }
            val profile = socialBrowsePort.loadFeedGestureProfile()
            val gesturePlan = socialBrowsePort.planFeedGesture(profile)
            if (gesturePlan == null) {
                pauseAccountBrowse("常规滑动未触发列表滚动，且无法生成备用坐标滑动路径；已停止，不使用节点级滚动")
                return
            }
            if (!enableMonitorOverlayTouchPassthrough("备用坐标滑动")) {
                pauseAccountBrowse("浮动按钮无法切换为触摸穿透；备用坐标滑动未执行")
                return
            }

            accountBrowseSession.fallbackScrollAttempted = true
            accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.SWIPE, "Freedom COORDINATE_SWIPE 备用滚动")
            accountBrowseSession.lastProgrammaticScrollAt = System.currentTimeMillis()
            accountBrowseSession.lastProgrammaticScrollLabel = accountBrowseSession.programmaticActionLabel
            accountBrowseSession.ignoreManualEventsUntil =
                System.currentTimeMillis() + profile.durationMillis + 2_000L
            accountBrowseSession.gestureInFlight = false
            log("BROWSE_FALLBACK_INTENT", RunLogLevel.INFO, RunLogCategory.GESTURE, "PREPARED",
                "常规滑动未触发列表滚动；准备执行一次备用手势意图：" +
                    "边界=${gesturePlan.bounds.toShortString()}，最终轨迹由统一策略编译，" +
                    "时长=${profile.durationMillis} 毫秒", window = gesturePlan.targetWindow)

            gestureDispatchSyncTask?.cancel()
            val scheduledRunGeneration = currentRunGeneration()
            val scheduledEpoch = browseCallbackEpoch
            gestureDispatchSyncTask = taskScheduler.schedule(SWIPE_WINDOW_SYNC_DELAY_MS) {
                if (!isCurrentBrowseCallback(scheduledRunGeneration, scheduledEpoch)) return@schedule
                gestureDispatchSyncTask = null
                if (accountBrowseSession.touchActive || !isMonitoringRunning() || !isBrowseModeActive() ||
                    scheduledRunGeneration != currentRunGeneration() ||
                    !accountBrowseRuntime.canExecuteAutomaticStep()
                ) {
                    accountBrowseSession.lastProgrammaticScrollAt = 0L
                    accountBrowseSession.lastProgrammaticScrollLabel = ""
                    restoreMonitorOverlayTouchPassthrough("备用坐标滑动未执行")
                    return@schedule
                }
                val executionContext = gesturePolicy.captureContext(gesturePlan.targetWindow) ?: run {
                    accountBrowseSession.gestureInFlight = false
                    accountBrowseSession.lastProgrammaticScrollAt = 0L
                    accountBrowseSession.lastProgrammaticScrollLabel = ""
                    accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
                    accountBrowseSession.fallbackScrollAttempted = false
                    restoreMonitorOverlayTouchPassthrough("备用滑动窗口或显示上下文暂时失效")
                    accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL
                    log("BROWSE_FALLBACK_DEFERRED", RunLogLevel.INFO, RunLogCategory.GESTURE, "CONTEXT_CHANGED",
                "备用滑动窗口/显示上下文已变化；丢弃旧轨迹和旧坐标，不计入备用次数，等待新快照重新规划", window = gesturePlan.targetWindow)
                    scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                    return@schedule
                }
                val gestureRequest = GestureIntentRequest(
                    id = "accountbrowse-fallback-scroll-${System.nanoTime()}",
                    intent = scrollExecutor.feedSwipeIntent(gesturePlan.bounds, profile),
                    description = "陌陌动态列表备用坐标滑动",
                    executionContext = executionContext
                )
                accountBrowseSession.gestureInFlight = true
                val receipt = beginBrowseGesture(gestureRequest.id)
                val submission = runCatching {
                    gesturePolicy.execute(gestureRequest) { result ->
                        if (!receipt.claimResult(result)) return@execute
                        activeBrowseGestureRequestId = null
                        accountBrowseSession.gestureInFlight = false
                        accountBrowseSession.touchStartedDuringGesture = false
                        accountBrowseSession.touchEndedDuringGesture = false
                        restoreMonitorOverlayTouchPassthrough("备用坐标滑动完成")
                        if (!isMonitoringRunning() || !isBrowseModeActive()) return@execute
                        if (result.status == GestureExecutionStatus.DEFERRED) {
                            accountBrowseSession.gestureInFlight = false
                            accountBrowseSession.lastProgrammaticScrollAt = 0L
                            accountBrowseSession.lastProgrammaticScrollLabel = ""
                            accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
                            accountBrowseSession.fallbackScrollAttempted = false
                            restoreMonitorOverlayTouchPassthrough("备用坐标滑动在平台派发前延期")
                            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL
                            log("BROWSE_FALLBACK_DEFERRED", RunLogLevel.INFO, RunLogCategory.GESTURE, result.dispatchFact.name,
                "备用滑动在平台派发前延期；不消耗备用滑动次数，等待新鲜视口", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
                            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                        } else if (result.status == GestureExecutionStatus.COMPLETED) {
                            log("BROWSE_FALLBACK_RECEIPT", RunLogLevel.INFO, RunLogCategory.GESTURE, result.dispatchFact.name,
                "备用坐标滑动手势已完成；等待确认动态列表是否产生真实滚动", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
                            scheduleAccountBrowseStep(SCROLL_SETTLE_MS)
                        } else {
                            pauseAccountBrowse(
                                "备用坐标滑动被系统或用户操作中断；不再尝试节点级滚动"
                            )
                        }
                    }
                }.getOrDefault(GestureSubmission.REJECTED)
                if (submission != GestureSubmission.ACCEPTED) {
                    if (!receipt.claimSubmission(submission)) return@schedule
                    activeBrowseGestureRequestId = null
                }

                if (submission == GestureSubmission.DEFERRED_NOT_READY) {
                    accountBrowseSession.gestureInFlight = false
                    accountBrowseSession.lastProgrammaticScrollAt = 0L
                    accountBrowseSession.lastProgrammaticScrollLabel = ""
                    accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
                    accountBrowseSession.fallbackScrollAttempted = false
                    restoreMonitorOverlayTouchPassthrough("备用坐标滑动因遮挡而延期")
                    accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL
                    log("BROWSE_FALLBACK_DEFERRED", RunLogLevel.INFO, RunLogCategory.GESTURE, submission.dispatchFact.name,
                "备用滑动因当前页面暂时不可操作而延期；没有消耗备用滑动次数，等待重新识别", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
                    scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                } else if (submission != GestureSubmission.ACCEPTED) {
                    accountBrowseSession.gestureInFlight = false
                    accountBrowseSession.lastProgrammaticScrollAt = 0L
                    accountBrowseSession.lastProgrammaticScrollLabel = ""
                    restoreMonitorOverlayTouchPassthrough("备用坐标滑动未被接受")
                    pauseAccountBrowse("Android 拒绝备用可视化坐标滑动；不使用节点级滚动替代")
                } else {
                    log("BROWSE_FALLBACK_SUBMISSION", RunLogLevel.INFO, RunLogCategory.GESTURE, submission.name,
                "备用坐标滑动已提交统一 Gesture Policy Pipeline；屏幕已显示实际滑动轨迹，等待系统完成回调", window = gesturePlan.targetWindow, actionId = gestureRequest.id)
                }
            }
            return
        }

        if (obtainTargetPageOrPause() == null) return
        val feed = socialBrowsePort.inspectFeed()
        if (!feed.ready) {
            accountBrowseRuntime.recordCardAdmissionBlocked(
                setOf(FeedCardAdmissionStage.FEED_NOT_READY), accessibilityGateway.currentGestureWindow())
            log("BROWSE_CARD_WAIT", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "FEED_NOT_READY",
                "滑动后等待动态列表重新确认；保留当前阶段，等待备用路径或遮挡恢复后重扫")
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_SAFE_CARD
            scheduleAccountBrowseStep(SAFE_CARD_RECHECK_INTERVAL_MS)
            return
        }
        if (feed.scrollBounds == null) {
            accountBrowseRuntime.recordCardAdmissionBlocked(
                setOf(FeedCardAdmissionStage.SCAN_INCOMPLETE), accessibilityGateway.currentGestureWindow())
            pauseAccountBrowse("滑动后未找到动态列表；已暂停")
            return
        }
        val minWidth = (displayMetrics.widthPixels * MIN_FEED_CARD_WIDTH_RATIO).toInt()
        val minHeight = (displayMetrics.heightPixels * MIN_FEED_CARD_HEIGHT_RATIO).toInt()
        val result = socialBrowsePort.selectVisibleFeedCard(minWidth, minHeight)
        if (result.sourceFingerprint.isBlank()) {
            accountBrowseRuntime.recordCardAdmissionBlocked(
                setOf(FeedCardAdmissionStage.SCAN_INCOMPLETE), result.observationWindow, result)
            pauseAccountBrowse("滑动后未找到动态列表；已暂停")
            return
        }
        accountBrowseSession.sourceFingerprint = result.sourceFingerprint
        accountBrowseSession.sourceSnapshot = result.sourceSnapshot
        val candidate = result.candidate
        accountBrowseRuntime.clearCardEntryEvidence()
        if (candidate == null || candidate.safeTapBounds == null) {
            accountBrowseRuntime.recordCardAdmissionBlocked(
                result.blockedStages(), result.observationWindow, result)
            if (accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_SAFE_CARD) {
                accountBrowseSession.safeCardRecheckCount++
                if (accountBrowseSession.safeCardRecheckCount >= MAX_SAFE_CARD_RECHECKS_BEFORE_NEXT_SWIPE) {
                    accountBrowseSession.safeCardRecheckCount = 0
                    accountBrowseSession.scrollEventSeen = false
                    accountBrowseSession.scrollEventCount = 0
                    accountBrowseSession.lastScrollEventAt = 0L
                    accountBrowseSession.fallbackScrollAttempted = false
                    accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL
                    val nextSwipeDelay = scrollExecutor.randomScrollIntervalMs()
                    log("BROWSE_CARD_WAIT", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "CONTINUE_SEARCH",
                "连续 ${MAX_SAFE_CARD_RECHECKS_BEFORE_NEXT_SWIPE} 次复查仍未发现可安全打开的普通动态；继续遍历列表，${nextSwipeDelay / 1_000.0} 秒后继续滑动列表搜索", window = result.observationWindow)
                    scheduleAccountBrowseStep(nextSwipeDelay)
                } else {
                    log("BROWSE_CARD_WAIT", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "RECHECK",
                "第 ${accountBrowseSession.safeCardRecheckCount} 次定时复查：当前仍没有符合条件的普通动态；保持等待 ${SAFE_CARD_RECHECK_INTERVAL_MS / 1_000.0} 秒，不点击未确认容器", window = result.observationWindow)
                    scheduleAccountBrowseStep(SAFE_CARD_RECHECK_INTERVAL_MS)
                }
            } else {
                accountBrowseSession.safeCardRecheckCount = 0
                accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_SAFE_CARD
                log("BROWSE_CARD_WAIT", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "WAIT_FOR_SAFE_CARD",
                "本轮选卡进入周期性等待，每 ${SAFE_CARD_RECHECK_INTERVAL_MS / 1_000.0} 秒重新检查；连续复查仍无合适卡片时会继续滑动列表搜索，不会永久停在 PAUSED", window = result.observationWindow)
                scheduleAccountBrowseStep(SAFE_CARD_RECHECK_INTERVAL_MS)
            }
            return
        }
        log("BROWSE_CARD_TARGET", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "SAFE_TARGET_CONFIRMED",
                "普通动态结构已确认；使用扣除独立交互组件后的有效点击区域", window = candidate.targetWindow)
        accountBrowseSession.safeCardRecheckCount = 0
        val tap = navigationExecutor.createCoordinateTap(
            preferredBounds = candidate.safeTapBounds,
            clickableBounds = candidate.safeTapBounds,
            description = "陌陌普通动态卡片",
            expectedWindow = candidate.targetWindow,
            feedbackIntent = GestureFeedbackIntent.NAVIGATION_ENTRY
        )
        if (tap == null) {
            accountBrowseRuntime.recordCardAdmissionBlocked(
                setOf(FeedCardAdmissionStage.PRE_DISPATCH_INVALIDATED),
                accessibilityGateway.currentGestureWindow(), result)
            accountBrowseSession.sourceFingerprint = ""
            accountBrowseSession.sourceSnapshot = ""
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_SAFE_CARD
            log("BROWSE_CARD_TARGET", RunLogLevel.INFO, RunLogCategory.GESTURE, "CONTEXT_INVALIDATED",
                "普通动态卡片进入重新扫描；不执行节点级或猜测性点击", window = candidate.targetWindow)
            scheduleAccountBrowseStep(SAFE_CARD_RECHECK_INTERVAL_MS)
            return
        }
        // A reselected card is now backed by a fresh safe target and a prepared
        // unified gesture command. Move through the existing Runtime phase owner
        // before the dispatcher checks its WAIT_FOR_CARD_OPEN admission contract.
        if (accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_SAFE_CARD) {
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_CARD_OPEN
        }
        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.TAP, "Freedom COORDINATE_TAP 动态卡片")
        // The queue/pre-dispatch delay is not a click feedback window. Only the
        // platform ledger may identify this card click as our own action.
        accountBrowseSession.ignoreManualEventsUntil = 0L
        accountBrowseSession.gestureInFlight = true
        val cardRun = currentRunGeneration()
        val cardEpoch = browseCallbackEpoch
        fun recoverCardContinuation(reason: String) {
            if (!isCurrentBrowseCallback(cardRun, cardEpoch) ||
                accountBrowsePhase == AccountBrowsePhase.IDLE ||
                accountBrowseRuntime.isRecoveryWriteBlocked()
            ) return
            // Report only an actual lost continuation, not an ordinary pre-dispatch delay.
            // The existing card episode and ingress gate bind evidence to the live window.
            accountBrowseRuntime.recordCardAdmissionBlocked(
                emptySet(), runCatching { accessibilityGateway.currentGestureWindow() }.getOrNull(),
                actionId = tap.request.id, continuationFailure = reason)
            pauseAccountBrowse("动态卡片续接失败；交由统一只读恢复：$reason")
        }
        val receipt = beginBrowseGesture(tap.request.id)
        val admissionInvalidationReported = java.util.concurrent.atomic.AtomicBoolean(false)
        val submission = runCatching {
            gesturePolicy.execute(tap.request, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean {
                    if (commandId != tap.request.id || activeBrowseGestureRequestId != commandId ||
                        accountBrowsePhase != AccountBrowsePhase.WAIT_FOR_CARD_OPEN ||
                        !accountBrowseRuntime.canExecuteAutomaticStep() || !isMonitoringRunning() ||
                        accountBrowseSession.touchActive || !isBrowseModeActive()
                    ) return false
                    val fresh = socialBrowsePort.selectVisibleFeedCard(minWidth, minHeight)
                    val verified = fresh.candidate == candidate &&
                        fresh.sourceFingerprint == result.sourceFingerprint &&
                        fresh.sourceSnapshot == result.sourceSnapshot &&
                        candidate.targetWindow?.let(accessibilityGateway::isWindowCurrent) == true
                    if (!verified && admissionInvalidationReported.compareAndSet(false, true)) {
                        accountBrowseRuntime.recordCardAdmissionBlocked(
                            setOf(FeedCardAdmissionStage.PRE_DISPATCH_INVALIDATED) + fresh.blockedStages(),
                            fresh.observationWindow, fresh, commandId)
                    }
                    return verified
                }

                override fun onDispatched(commandId: String, dispatchedAtUptimeMs: Long) {
                    if (commandId == tap.request.id && activeBrowseGestureRequestId == commandId) {
                        candidate.targetWindow?.let {
                            accountBrowseRuntime.recordCardEntryDispatch(it, dispatchedAtUptimeMs)
                        }
                    }
                }

                override fun onResult(result: GestureExecutionResult) {
                if (!receipt.claimResult(result)) return
                activeBrowseGestureRequestId = null
                accountBrowseSession.gestureInFlight = false
                if (accountBrowsePhase != AccountBrowsePhase.WAIT_FOR_CARD_OPEN || !isMonitoringRunning()) {
                    recoverCardContinuation("CARD_TERMINAL_PHASE_MISMATCH")
                    return
                }
                if (result.status != GestureExecutionStatus.COMPLETED) accountBrowseRuntime.clearCardEntryEvidence()
                if (result.status == GestureExecutionStatus.DEFERRED) {
                    if (admissionInvalidationReported.compareAndSet(false, true)) {
                        accountBrowseRuntime.recordCardAdmissionBlocked(
                            setOf(FeedCardAdmissionStage.PRE_DISPATCH_INVALIDATED),
                            accessibilityGateway.currentGestureWindow(), actionId = tap.request.id)
                    }
                    accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
                    accountBrowseSession.sourceFingerprint = ""
                    accountBrowseSession.sourceSnapshot = ""
                    accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_SAFE_CARD
                    log("BROWSE_CARD_RECEIPT", RunLogLevel.INFO, RunLogCategory.GESTURE, result.dispatchFact.name,
                "动态卡片点击在平台派发前延期；丢弃旧坐标，等待重新扫描，不标记卡片失败", window = candidate.targetWindow, actionId = tap.request.id)
                    runCatching { scheduleAccountBrowseStep(SAFE_CARD_RECHECK_INTERVAL_MS) }.onFailure {
                        recoverCardContinuation("CARD_RESCAN_SCHEDULE_REJECTED")
                    }
                    return
                }
                if (result.status != GestureExecutionStatus.COMPLETED) {
                    pauseAccountBrowse(
                        "普通动态卡片坐标点击被系统或用户操作中断；停止本轮自动浏览"
                    )
                    return
                }
                accountBrowseRuntime.completeCardEntryDispatch()
                accountBrowseSession.touchStartedDuringGesture = false
                accountBrowseSession.touchEndedDuringGesture = false
                accountBrowseSession.returnedStableSamples = 0
                accountBrowseSession.lastReturnedSnapshot = ""
                accountBrowseSession.returnMismatchLogged = false
                accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD
                accountBrowseSession.deadlineAt = System.currentTimeMillis() + DETAIL_LOAD_TIMEOUT_MS
                accountBrowseSession.lastStableFingerprint = ""
                accountBrowseSession.stableSamples = 0
                log("BROWSE_CARD_RECEIPT", RunLogLevel.INFO, RunLogCategory.GESTURE, result.dispatchFact.name,
                "普通动态卡片坐标点击已完成；最终坐标由统一策略编译；正在确认详情页面是否成功载入", window = candidate.targetWindow, actionId = tap.request.id)
                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                }
            })
        }.getOrDefault(GestureSubmission.REJECTED)
        if (submission != GestureSubmission.ACCEPTED) {
            if (!receipt.claimSubmission(submission)) return
            activeBrowseGestureRequestId = null
        }
        if (submission == GestureSubmission.DEFERRED_NOT_READY) {
            if (admissionInvalidationReported.compareAndSet(false, true)) {
                accountBrowseRuntime.recordCardAdmissionBlocked(
                    setOf(FeedCardAdmissionStage.PRE_DISPATCH_INVALIDATED),
                    accessibilityGateway.currentGestureWindow(), actionId = tap.request.id)
            }
            accountBrowseRuntime.clearCardEntryEvidence()
            accountBrowseSession.gestureInFlight = false
            accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
            accountBrowseSession.sourceFingerprint = ""
            accountBrowseSession.sourceSnapshot = ""
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_SAFE_CARD
            log("BROWSE_CARD_SUBMISSION", RunLogLevel.INFO, RunLogCategory.GESTURE, submission.dispatchFact.name,
                "动态卡片点击因页面暂时被遮挡而延期；丢弃旧坐标，稍后重新扫描可安全打开的卡片", window = candidate.targetWindow, actionId = tap.request.id)
            runCatching { scheduleAccountBrowseStep(SAFE_CARD_RECHECK_INTERVAL_MS) }.onFailure {
                recoverCardContinuation("CARD_RESCAN_SCHEDULE_REJECTED")
            }
            return
        }
        if (submission != GestureSubmission.ACCEPTED) {
            accountBrowseSession.gestureInFlight = false
            pauseAccountBrowse("Android 拒绝普通动态卡片的可视化坐标点击；已停止本轮操作")
            return
        }
        log("BROWSE_CARD_SUBMISSION", RunLogLevel.INFO, RunLogCategory.GESTURE, submission.name,
                "已提交一条符合条件的普通动态卡片坐标点击；" +
                "最终坐标由统一策略编译；" +
                "统一可视化已显示手指落点，等待系统完成回调", window = candidate.targetWindow, actionId = tap.request.id)
    }

    /** Phase reconciliation only: no gesture, BACK, or new list position proof is minted here. */
    private fun resumeFeedReturnIfConfirmed(page: BrowsePageEvidence): Boolean {
        if (page.pageKind != BrowsePageKind.DYNAMIC_FEED ||
            isRetainedObstructionEvidence(page) ||
            !accountBrowseRuntime.canResumeFeedReturn(page, matchDynamicFeedRoute(page)) ||
            socialBrowsePort.inspectPopup() != null
        ) return false
        accountBrowseRuntime.cancelScheduledStep()
        accountBrowseRuntime.resetDeferredReturnRecheck()
        // A fresh feed may arrive before the terminal callback. Retire only
        // the pending return belonging to the visit being reconciled here.
        activeBrowseGestureRequestId?.takeIf {
            it.startsWith("accountbrowse-detail-return-") ||
                it.startsWith("accountbrowse-detail-comment-return-") ||
                it.startsWith("accountbrowse-location-return-")
        }?.let { commandId ->
            activeBrowseGestureRequestId = null
            accountBrowseSession.gestureInFlight = false
            gesturePolicy.cancelActive(commandId, "account_browse_feed_already_returned")
        }
        accountBrowseSession.imageBrowserActive = false
        accountBrowseSession.imageBrowserReturnActivityClass = ""
        accountBrowseSession.imagePagingProgress = null
        accountBrowseRuntime.clearDetailReading()
        accountBrowseRuntime.clearCardEntryEvidence()
        // No BACK was issued by this reconciliation. A late detail arrival must
        // be admitted as a fresh visit rather than treated as a failed BACK.
        accountBrowseSession.detailFingerprint = ""
        accountBrowseSession.detailActivityClass = ""
        accountBrowseSession.lastStableFingerprint = ""
        accountBrowseSession.stableSamples = 0
        accountBrowseSession.returnedStableSamples = 0
        accountBrowseSession.lastReturnedSnapshot = ""
        accountBrowseSession.returnMismatchLogged = false
        accountBrowseSession.deadlineAt = System.currentTimeMillis() + LIST_RETURN_TIMEOUT_MS
        val previous = accountBrowsePhase
        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_RETURN
        accountBrowseRuntime.recordBusinessBoundary(BusinessCycleBoundary.BROWSE_RETURN_RECONCILED,
            "FEED_OBSERVED_WITHOUT_NEW_BACK")
        activeBrowseGestureRequestId?.takeIf { it.startsWith("accountbrowse-image-") }?.let {
            gesturePolicy.cancelActive(it, "account_browse_image_feed_return")
        }
        addLog("动态浏览阶段续接[FEED_RETURN]：$previous → WAIT_FOR_LIST_RETURN；新鲜动态列表已确认；保留原列表位置快照，不执行 BACK")
        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
        return true
    }

    /** The existing recovery scheduler owns unconfirmed content observations. */
    private fun awaitContentPageEvidence(page: BrowsePageEvidence, reason: String) {
        accountBrowseRuntime.observeRecoveryPage(page.copy(
            pageKind = BrowsePageKind.UNKNOWN, confidence = 0, reason = reason
        ))
    }

    private fun checkDetailPageLoaded() {
        val cycleOrigin = runCatching {
            captureCycleOrigin("ACCOUNT_BROWSE", currentRunGeneration())
        }.getOrNull()
        fun log(type: String, level: RunLogLevel, category: RunLogCategory, result: String,
                message: String, window: WindowRef? = null, actionId: String? = null) {
            cycleDiagnostic(cycleOrigin, type, level, category, result, message, window, actionId)
        }
        val page = obtainTargetPageOrPause() ?: return
        if (resumeFeedReturnIfConfirmed(page)) return
        if (page.pageKind == BrowsePageKind.LOCATION_FEED) {
            recoverUnexpectedLocation(page)
            return
        }
        val fingerprint = page.fingerprint
        if (currentObservedContentWindow(page) != null && fingerprint != accountBrowseSession.sourceFingerprint) {
            if (fingerprint == accountBrowseSession.lastStableFingerprint) {
                accountBrowseSession.stableSamples++
            } else {
                accountBrowseSession.lastStableFingerprint = fingerprint
                accountBrowseSession.stableSamples = 1
            }
            if (accountBrowseSession.stableSamples >= REQUIRED_STABLE_PAGE_SAMPLES) {
                accountBrowseRuntime.recordCardAdmissionDetailConfirmed()
                accountBrowseRuntime.retainCardEntryForObservedChild(page)
                accountBrowseSession.detailFingerprint = fingerprint
                accountBrowseSession.detailActivityClass = if (page.pageKind == BrowsePageKind.IMAGE_VIEWER ||
                    page.pageKind == BrowsePageKind.VIDEO_VIEWER) {
                    page.activityClass
                } else accountBrowseSession.currentActivityClass.ifBlank { socialBrowsePort.detailActivityClass }
                if (page.pageKind == BrowsePageKind.DETAIL) accountBrowseRuntime.beginDetailReading(fingerprint)
                accountBrowsePhase = AccountBrowsePhase.DETAIL_DWELL
                accountBrowseSession.detailDwellRemainingMs = 0L
                accountBrowseSession.detailDwellStartedAt = System.currentTimeMillis()
                accountBrowseSession.detailDwellDueAt = accountBrowseSession.detailDwellStartedAt
                if (page.pageKind == BrowsePageKind.VIDEO_VIEWER) {
                    log("BROWSE_CONTENT_OBSERVED", RunLogLevel.INFO, RunLogCategory.NAVIGATION, page.pageKind.name,
                "全屏视频动态稳定确认；不安排阅读停留；进入原有 BACK 复核流程", window = page.observedWindow)
                } else if (page.pageKind == BrowsePageKind.DETAIL) {
                    log("BROWSE_CONTENT_OBSERVED", RunLogLevel.INFO, RunLogCategory.NAVIGATION, page.pageKind.name,
                "动态详情已确认载入；等待独立正文和评论证据", window = page.observedWindow)
                } else {
                    log("BROWSE_CONTENT_OBSERVED", RunLogLevel.INFO, RunLogCategory.NAVIGATION, page.pageKind.name,
                "图片详情稳定确认；以当前实证创建本次逐图阅读计划", window = page.observedWindow)
                }
                accountBrowseRuntime.recordBusinessBoundary(
                    if (page.pageKind == BrowsePageKind.IMAGE_VIEWER)
                        BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED
                    else BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED,
                    "CONTENT_STABLE")
                initializeImagePaging(page)
                scheduleAccountBrowseStep(accountBrowseRuntime.imageReadingDelayMs(fingerprint))
                return
            }
        } else {
            accountBrowseSession.lastStableFingerprint = ""
            accountBrowseSession.stableSamples = 0
            awaitContentPageEvidence(page, "动态详情载入期间页面尚未确认；保留当前访问上下文")
            return
        }
        if (System.currentTimeMillis() >= accountBrowseSession.deadlineAt) {
            beginDynamicNavigationRecovery("等待动态详情超时；当前 Activity=${accountBrowseSession.currentActivityClass.ifBlank { "未知" }}，重新分析当前页面层级")
        } else {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
        }
    }

    /** Only a live, ledger-correlated card entry may return from this known wrong destination. */
    private fun recoverUnexpectedLocation(page: BrowsePageEvidence) {
        val window = page.locationWindow
        if (window == null || !accountBrowseRuntime.isLocationRecoveryWindow(window) ||
            !accountBrowseRuntime.canExecuteAutomaticStep() || page.confidence < 80 ||
            page.fingerprint.isBlank() || socialBrowsePort.inspectPopup() != null
        ) {
            accountBrowseSession.lastStableFingerprint = ""
            accountBrowseSession.stableSamples = 0
            awaitContentPageEvidence(page, "地点动态无当前访问归属或安全证据；仅只读重检，不执行 BACK")
            return
        }
        if (accountBrowseSession.lastStableFingerprint == page.fingerprint) {
            accountBrowseSession.stableSamples++
        } else {
            accountBrowseSession.lastStableFingerprint = page.fingerprint
            accountBrowseSession.stableSamples = 1
        }
        if (accountBrowseSession.stableSamples < REQUIRED_STABLE_PAGE_SAMPLES) {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        val fresh = socialBrowsePort.inspectPage()
        if (fresh.pageKind != BrowsePageKind.LOCATION_FEED || fresh.locationWindow != window ||
            fresh.fingerprint != page.fingerprint || fresh.confidence < 80 ||
            !accountBrowseRuntime.isLocationRecoveryWindow(window) ||
            !accessibilityGateway.isWindowCurrent(window) || socialBrowsePort.inspectPopup() != null
        ) {
            accountBrowseSession.lastStableFingerprint = ""
            accountBrowseSession.stableSamples = 0
            awaitContentPageEvidence(fresh, "地点动态返回前页面复核失败；不执行 BACK")
            return
        }
        if (accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_LIST_RETURN) {
            resetReturnSourceSamples()
            addLog("地点动态返回未确认；原卡片归属与当前窗口连续复核成立，重新定位返回组件")
        }
        dispatchBrowseReturn(fresh, window) { fact ->
            if (fact != ActionDispatchFact.NOT_DISPATCHED) finishLocationReturn()
        }
    }

    private fun finishLocationReturn() {
        // Keep the actual card navigation ledger until destination proof, not a gesture receipt.
        accountBrowseSession.detailFingerprint = ""
        accountBrowseSession.detailActivityClass = ""
        accountBrowseSession.lastStableFingerprint = ""
        accountBrowseSession.stableSamples = 0
        accountBrowseSession.returnedStableSamples = 0
        accountBrowseSession.lastReturnedSnapshot = ""
        accountBrowseSession.returnMismatchLogged = false
        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_RETURN
        accountBrowseSession.deadlineAt = System.currentTimeMillis() + LIST_RETURN_TIMEOUT_MS
        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
    }

    private fun currentObservedContentWindow(page: BrowsePageEvidence): WindowRef? =
        page.observedWindow?.takeIf {
            page.pageKind.isDynamicContent && page.windowAvailable && page.confidence >= 80 &&
                page.fingerprint.isNotBlank() && !isRetainedObstructionEvidence(page) &&
                it.packageName == page.packageName && it.activityClass == page.activityClass &&
                it.windowId == page.windowId && accessibilityGateway.isWindowCurrent(it)
        }

    private fun advanceDetailReading(page: BrowsePageEvidence): Boolean {
        val window = page.observedWindow?.takeIf {
            it.packageName == page.packageName && it.activityClass == page.activityClass &&
                it.windowId == page.windowId && page.confidence >= 80 &&
                accessibilityGateway.isWindowCurrent(it)
        }
        return when (val step = accountBrowseRuntime.advanceDetailReading(
            page.fingerprint, window, PAGE_STATE_POLL_MS, socialBrowsePort::readBrowseContent
        )) {
            DetailReadingStep.Return -> false
            is DetailReadingStep.Wait -> {
                scheduleAccountBrowseStep(step.delayMs)
                true
            }
            is DetailReadingStep.Scroll -> {
                dispatchDetailScroll(step.content)
                true
            }
        }
    }

    private fun dispatchDetailScroll(content: BrowseContentEvidence.Detail) {
        val duration = socialBrowsePort.loadFeedGestureProfile().durationMillis
        if (duration <= 0 || content.viewport.isEmpty) {
            addLog("详情纵向阅读结束：没有安全手势参数或视口")
            if (content.request.pageKind == BrowsePageKind.IMAGE_VIEWER) {
                pauseAccountBrowse("评论阅读没有安全手势参数；保留原图片访问")
                return
            }
            accountBrowseRuntime.clearDetailReading()
            scheduleAccountBrowseStep(0L)
            return
        }
        if (!enableMonitorOverlayTouchPassthrough("详情纵向阅读")) {
            pauseAccountBrowse("详情纵滑前无法切换触摸穿透；等待重新确认")
            return
        }
        val window = content.request.window
        val commentScroll = content.request.pageKind == BrowsePageKind.IMAGE_VIEWER
        val context = if (accessibilityGateway.isWindowCurrent(window) && socialBrowsePort.inspectPopup() == null)
            gesturePolicy.captureContext(window, displayMetrics.toGestureCoordinateContext()) else null
        if (context == null || accountBrowseSession.touchActive || !accountBrowseRuntime.canExecuteAutomaticStep()) {
            restoreMonitorOverlayTouchPassthrough("详情滑动授权上下文失效")
            pauseAccountBrowse("详情纵滑前页面或操作授权已变化；等待重新确认")
            return
        }
        val request = GestureIntentRequest(
            id = if (commentScroll) "accountbrowse-detail-comment-scroll-${System.nanoTime()}"
                else "accountbrowse-detail-${System.nanoTime()}",
            intent = scrollExecutor.detailReadingSwipeIntent(content.viewport, duration),
            description = "动态详情纵向阅读",
            executionContext = context
        )
        if (!accountBrowseRuntime.startDetailScroll(request.id, content)) {
            restoreMonitorOverlayTouchPassthrough("详情滑动访问已变化")
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }

        val receipt = beginBrowseGesture(request.id)
        accountBrowseSession.gestureInFlight = true
        accountBrowseSession.touchStartedDuringGesture = false
        accountBrowseSession.touchEndedDuringGesture = false
        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.SWIPE, "Freedom 详情纵向滑动")
        accountBrowseSession.lastProgrammaticScrollAt = System.currentTimeMillis()
        accountBrowseSession.lastProgrammaticScrollLabel = accountBrowseSession.programmaticActionLabel
        accountBrowseSession.ignoreManualEventsUntil =
            accountBrowseSession.lastProgrammaticScrollAt + duration + SCROLL_SETTLE_MS

        fun settle(deferred: Boolean, completed: Boolean) {
            activeBrowseGestureRequestId = null
            val touchStarted = accountBrowseSession.touchStartedDuringGesture
            val touchEnded = accountBrowseSession.touchEndedDuringGesture
            accountBrowseSession.gestureInFlight = false
            accountBrowseSession.touchStartedDuringGesture = false
            accountBrowseSession.touchEndedDuringGesture = false
            val restored = restoreMonitorOverlayTouchPassthrough("详情滑动结果")
            accountBrowseRuntime.settleDetailScroll(
                request.id, deferred, completed, touchStarted || touchEnded, NAVIGATION_ACTION_VERIFY_TIMEOUT_MS
            )
            if (!restored || touchStarted || touchEnded || (!completed && !deferred)) {
                if (touchStarted && !touchEnded) accountBrowseSession.touchActive = true
                pauseAccountBrowse("详情滑动结果待核验；等待统一观察")
                if (touchStarted && !touchEnded) accountBrowseRuntime.onUserInteractionStarted()
                if (touchEnded) accountBrowseRuntime.onUserInteractionEnded()
                return
            }
            scheduleAccountBrowseStep(if (deferred) PAGE_STATE_POLL_MS else SCROLL_SETTLE_MS)
        }

        val submission = runCatching {
            gesturePolicy.execute(request, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean =
                    receipt.isPending(commandId) && accountBrowsePhase == AccountBrowsePhase.DETAIL_DWELL &&
                        !accountBrowseSession.touchActive && accountBrowseRuntime.canExecuteAutomaticStep() &&
                        accessibilityGateway.isWindowCurrent(window) &&
                        (!commentScroll || freshCommentScrollTarget(content, socialBrowsePort.inspectPage()))

                override fun onDispatched(commandId: String, dispatchedAtUptimeMs: Long) {
                    if (receipt.isPending(commandId)) {
                        accountBrowseRuntime.noteDetailScrollDispatch(commandId, dispatchedAtUptimeMs)
                    }
                }

                override fun onResult(result: GestureExecutionResult) {
                    if (receipt.claimResult(result)) settle(
                        result.status == GestureExecutionStatus.DEFERRED,
                        result.status == GestureExecutionStatus.COMPLETED
                    )
                }
            })
        }.getOrDefault(GestureSubmission.REJECTED)
        if (submission != GestureSubmission.ACCEPTED && receipt.claimSubmission(submission)) {
            settle(submission == GestureSubmission.DEFERRED_NOT_READY, false)
        }
    }

    private fun imageReadingRequest(page: BrowsePageEvidence): BrowseContentRequest? {
        val window = page.observedWindow?.takeIf {
            it.packageName == page.packageName && it.activityClass == page.activityClass &&
                it.windowId == page.windowId && page.confidence >= 80 &&
                accessibilityGateway.isWindowCurrent(it)
        } ?: return null
        return accountBrowseRuntime.imageContentRequest(page.fingerprint, window)
    }

    private fun readImageContent(request: BrowseContentRequest?): BrowseContentEvidence =
        if (request == null) BrowseContentEvidence.Unknown(BrowseContentUnavailable.OBSERVED_WINDOW_MISSING)
        else socialBrowsePort.readBrowseContent(request)

    /** Only pending image paging needs this positive obstruction check. BACK uses the common page gates. */
    private fun hasUnobstructedImageReading(page: BrowsePageEvidence): Boolean =
        socialBrowsePort.inspectPopup() == null && !socialBrowsePort.hasImageNavigationObstruction(page)

    /** Read-only projection of the existing runtime owner. No additional state or lease. */
    internal fun imageCommentReadinessScope(commandId: String?, observation: Boolean): ImageCommentReadinessScope? {
        if (!isMonitoringRunning() || !isBrowseModeActive() || isGlobalTouchActive() ||
            accountBrowseSession.touchActive) return null
        if (!observation && (commandId == null || commandId != activeBrowseGestureRequestId)) return null
        return accountBrowseRuntime.imageCommentReadinessScope(commandId, observation)
    }

    /** A transaction-owned sheet does not grant global READY or override popup checks. */
    private fun freshOwnedImageComment(
        page: BrowsePageEvidence,
        comment: ImageCommentReadingProgress
    ): BrowseContentEvidence.Image? {
        if (page.pageKind != BrowsePageKind.IMAGE_VIEWER || page.confidence < 80 ||
            page.fingerprint != comment.request.fingerprint || isRetainedObstructionEvidence(page) ||
            !accessibilityGateway.isWindowCurrent(comment.request.window) ||
            socialBrowsePort.inspectPopup() != null
        ) return null
        val full = readImageContent(comment.request)
        // A full optional scan may fail while the physical sheet remains safely
        // identifiable. Never use this fallback for entry or a new scroll.
        if (full is BrowseContentEvidence.Unknown && full.reason in setOf(
                BrowseContentUnavailable.WINDOW_CHANGED, BrowseContentUnavailable.INDEPENDENT_DIALOG)) return null
        if (full is BrowseContentEvidence.Image && (full.request != comment.request ||
                full.index is ImageIndexReadResult.Confirmed && !comment.matches(full))) return null
        val evidence = (full as? BrowseContentEvidence.Image)?.takeIf {
            comment.matches(it) && it.overlay != ImageCommentOverlay.UNKNOWN
        } ?: (socialBrowsePort.readImageCommentStructure(comment.request) as? BrowseContentEvidence.Image)
        return evidence?.takeIf { comment.matches(it) && accessibilityGateway.isWindowCurrent(comment.request.window) }
    }

    private fun freshCommentScrollTarget(content: BrowseContentEvidence.Detail, page: BrowsePageEvidence): Boolean {
        val comment = accountBrowseRuntime.imageCommentProgress() ?: return false
        if (comment.stage != ImageCommentReadingStage.READING || content.request != comment.request) return false
        val fresh = freshOwnedImageComment(page, comment)?.let(comment::readingEvidence) ?: return false
        return fresh.canContinue && fresh.viewport == content.viewport && fresh.contentSignature == content.contentSignature
    }

    /** Entry is admitted only once, from the completed, unobstructed original image visit. */
    private fun maybeOpenImageComments(page: BrowsePageEvidence): Boolean {
        if (accountBrowseRuntime.imageCommentProgress() != null ||
            accountBrowseSession.imagePagingProgress?.finished != true)
            return false
        val request = imageReadingRequest(page)
        val evidence = readImageContent(request)
        val image = (evidence as? BrowseContentEvidence.Image)?.takeIf { it.request == request }
        val eligible = image?.let(accountBrowseRuntime::isImageCommentHeatEligible) == true
        accountBrowseRuntime.recordImageCommentDecision(evidence, eligible)
        if (image == null || !eligible || image.overlay != ImageCommentOverlay.CLOSED) return false
        val bounds = image.commentEntry?.takeUnless { it.isEmpty } ?: return false
        val index = image.index as? ImageIndexReadResult.Confirmed ?: return false
        if (socialBrowsePort.inspectPopup() != null || !accountBrowseRuntime.canExecuteAutomaticStep() ||
            accountBrowseSession.touchActive) return false
        if (!enableMonitorOverlayTouchPassthrough("图片评论入口")) {
            pauseAccountBrowse("图片评论入口前触摸穿透未确认")
            return true
        }
        val context = gesturePolicy.captureContext(image.request.window, displayMetrics.toGestureCoordinateContext())
        if (context == null) {
            if (!restoreMonitorOverlayTouchPassthrough("图片评论入口上下文失效")) {
                pauseAccountBrowse("图片评论入口上下文失效且触摸状态未恢复")
                return true
            }
            return false
        }
        val command = GestureIntentRequest(
            id = "accountbrowse-detail-comment-open-${System.nanoTime()}",
            intent = GestureIntent.Tap(bounds, bounds, COORDINATE_TAP_DURATION_MS),
            description = "图片评论只读入口",
            executionContext = context
        )
        if (!accountBrowseRuntime.beginImageCommentOpen(image, command.id, NAVIGATION_ACTION_VERIFY_TIMEOUT_MS)) {
            if (!restoreMonitorOverlayTouchPassthrough("图片评论访问已变化")) {
                pauseAccountBrowse("图片评论访问变化且触摸状态未恢复")
                return true
            }
            return false
        }
        val receipt = beginBrowseGesture(command.id)
        accountBrowseSession.gestureInFlight = true
        accountBrowseSession.touchStartedDuringGesture = false
        accountBrowseSession.touchEndedDuringGesture = false
        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.TAP, "Freedom 图片评论入口")
        accountBrowseSession.ignoreManualEventsUntil = System.currentTimeMillis() + NAVIGATION_ACTION_VERIFY_TIMEOUT_MS

        fun settle(completed: Boolean) {
            activeBrowseGestureRequestId = null
            accountBrowseSession.gestureInFlight = false
            val touched = accountBrowseSession.touchStartedDuringGesture || accountBrowseSession.touchEndedDuringGesture
            accountBrowseSession.touchStartedDuringGesture = false
            accountBrowseSession.touchEndedDuringGesture = false
            val restored = restoreMonitorOverlayTouchPassthrough("图片评论入口结果")
            accountBrowseRuntime.settleImageCommentOpen(command.id, completed && !touched, NAVIGATION_ACTION_VERIFY_TIMEOUT_MS)
            if (touched || !restored) pauseAccountBrowse("评论入口执行期间用户操作或触摸状态恢复异常")
            else scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
        }

        val submission = runCatching {
            gesturePolicy.execute(command, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean {
                    if (!receipt.isPending(commandId) || accountBrowseSession.touchActive ||
                        !accountBrowseRuntime.canExecuteAutomaticStep()) return false
                    val comment = accountBrowseRuntime.imageCommentProgress() ?: return false
                    if (comment.stage != ImageCommentReadingStage.OPENING || comment.openCommandId != commandId) return false
                    if (!accessibilityGateway.isWindowCurrent(comment.request.window) ||
                        socialBrowsePort.inspectPopup() != null
                    ) return false
                    val fresh = readImageContent(comment.request) as? BrowseContentEvidence.Image ?: return false
                    return fresh.request == comment.request && fresh.overlay == ImageCommentOverlay.CLOSED && fresh.commentEntry == bounds &&
                        (fresh.index as? ImageIndexReadResult.Confirmed)?.position == index.position
                }

                override fun onDispatched(commandId: String, dispatchedAtUptimeMs: Long) {
                    if (receipt.isPending(commandId)) accountBrowseRuntime.noteImageCommentDispatch(commandId)
                }

                override fun onResult(result: GestureExecutionResult) {
                    if (receipt.claimResult(result)) settle(result.status == GestureExecutionStatus.COMPLETED)
                }
            })
        }.getOrDefault(GestureSubmission.REJECTED)
        if (submission != GestureSubmission.ACCEPTED && receipt.claimSubmission(submission)) settle(false)
        return true
    }

    /** Reuse the existing detail reading engine and its per-scroll verification. */
    private fun advanceImageCommentVisit(page: BrowsePageEvidence): Boolean {
        val comment = accountBrowseRuntime.imageCommentProgress() ?: return false
        if (comment.stage == ImageCommentReadingStage.DONE) return false
        val image = freshOwnedImageComment(page, comment)
        if (image == null || image.overlay == ImageCommentOverlay.UNKNOWN) {
            accountBrowseRuntime.invalidateImageCommentClosedSamples()
            awaitContentPageEvidence(page, "图片评论事务窗口或结构未确认；不执行写操作")
            return true
        }
        if (image.overlay == ImageCommentOverlay.CLOSED) {
            accountBrowseRuntime.observeImageCommentClosed(image)
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return true
        }
        accountBrowseRuntime.invalidateImageCommentClosedSamples()
        if (comment.stage == ImageCommentReadingStage.ABANDONED || !comment.completed) {
            awaitContentPageEvidence(page, "评论浮窗无已确认的自动打开收据；不接管用户浮窗")
            return true
        }
        if (comment.stage == ImageCommentReadingStage.OPENING && !accountBrowseRuntime.acceptImageCommentOpen(image)) {
            awaitContentPageEvidence(page, "评论浮窗打开证据不足")
            return true
        }
        val owned = accountBrowseRuntime.imageCommentProgress() ?: return true
        if (!owned.sheetConfirmed(image)) {
            awaitContentPageEvidence(page, "评论浮窗结构未确认")
            return true
        }
        val reading = owned.readingEvidence(image)
        when (val step = accountBrowseRuntime.advanceDetailReading(
            page.fingerprint, owned.request.window, PAGE_STATE_POLL_MS,
            { requested ->
                if (requested != owned.request) BrowseContentEvidence.Unknown(BrowseContentUnavailable.WINDOW_CHANGED)
                else reading ?: BrowseContentEvidence.Unknown(BrowseContentUnavailable.CONTENT_LOADING)
            }
        )) {
            is DetailReadingStep.Wait -> scheduleAccountBrowseStep(step.delayMs)
            is DetailReadingStep.Scroll -> dispatchDetailScroll(step.content)
            DetailReadingStep.Return -> {
                if (accountBrowseRuntime.finishImageCommentReading()) return false
                awaitContentPageEvidence(page, "评论阅读结束时事务授权变化；保留当前访问")
            }
        }
        return true
    }

    private fun readImagePosition(page: BrowsePageEvidence): ImageIndexReadResult =
        runCatching { socialBrowsePort.readImageIndex(page.fingerprint) }
            .getOrElse { ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.NODE_READ_FAILED) }

    private fun initializeImagePaging(page: BrowsePageEvidence) {
        if (page.pageKind == BrowsePageKind.IMAGE_VIEWER) {
            val request = imageReadingRequest(page)
            accountBrowseRuntime.initializeImagePaging(
                page, ::readImagePosition, NAVIGATION_ACTION_VERIFY_TIMEOUT_MS, ::addLog,
                readImageContent(request), request
            )
        } else {
            accountBrowseRuntime.initializeImagePaging(page, ::readImagePosition, NAVIGATION_ACTION_VERIFY_TIMEOUT_MS, ::addLog)
        }
    }

    /** True means this detail step is waiting for fresh evidence or one gesture result.
     * False permits ONLY the already verified, original BACK path.
     */
    private fun advanceImagePaging(page: BrowsePageEvidence): Boolean {
        var progress = accountBrowseSession.imagePagingProgress ?: return false
        if (progress.finished) return false
        if (page.pageKind != BrowsePageKind.IMAGE_VIEWER || page.fingerprint != progress.fingerprint) {
            accountBrowseSession.imagePagingProgress = progress.copy(finished = true)
            addLog("图片翻阅[SKIP]：原图片窗口已变化；不重放旧计划")
            return false
        }
        if (!accountBrowseRuntime.canExecuteAutomaticStep() || accountBrowseSession.touchActive) return true
        if (activeBrowseGestureRequestId != null || accountBrowseSession.gestureInFlight) {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return true
        }
        val now = System.currentTimeMillis()
        val metrics = displayMetrics
        val evidence = readImagePosition(page) as? ImageIndexReadResult.Confirmed
        when (progress.observe(evidence?.position, now)) {
            ImagePagingProgress.Decision.WAIT -> {
                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
                return true
            }
            ImagePagingProgress.Decision.FINISH -> {
                accountBrowseSession.imagePagingProgress = progress.copy(finished = true)
                addLog("图片翻阅[FINISH]：verified=${progress.confirmedSwipes}；不盲滑，沿用原有返回验证")
                return false
            }
            ImagePagingProgress.Decision.VERIFIED -> {
                progress = accountBrowseRuntime.markImagePagingVerified(progress, now + NAVIGATION_ACTION_VERIFY_TIMEOUT_MS)
                addLog("图片翻阅[VERIFIED]：index=${evidence?.position?.current}；verified=${progress.confirmedSwipes}/${progress.plan?.swipeCount}")
                // Even the last verified swipe reads the new image before returning.
                scheduleAccountBrowseStep(maxOf(SCROLL_SETTLE_MS, accountBrowseRuntime.imageReadingDelayMs(page.fingerprint)))
                return true
            }
            ImagePagingProgress.Decision.READY -> Unit
        }
        val current = evidence ?: return true
        if (progress.plan == null) {
            val request = imageReadingRequest(page)
            accountBrowseRuntime.initializeImagePaging(
                page, { current }, NAVIGATION_ACTION_VERIFY_TIMEOUT_MS, ::addLog, readImageContent(request), request
            )
            if (accountBrowseSession.imagePagingProgress?.plan == null) {
                accountBrowseSession.imagePagingProgress = progress.copy(finished = true)
                return false
            }
            scheduleAccountBrowseStep(accountBrowseRuntime.imageReadingDelayMs(page.fingerprint))
            return true
        }
        val viewport = current.viewport
        if (viewport == null || viewport.isEmpty) {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return true
        }
        val direction = requireNotNull(progress.plan).direction
        if (!enableMonitorOverlayTouchPassthrough("图片横向滑动")) {
            pauseAccountBrowse("图片滑动前浮动按钮无法切换触摸穿透")
            return true
        }
        // Overlay changes may invalidate the window: reacquire both position and viewport.
        val fresh = if (accessibilityGateway.isWindowCurrent(current.targetWindow))
            readImagePosition(page) as? ImageIndexReadResult.Confirmed else null
        val freshViewport = fresh?.viewport
        val context = if (fresh != null && fresh.position == current.position &&
            fresh.targetWindow == current.targetWindow && freshViewport != null && !freshViewport.isEmpty
        ) gesturePolicy.captureContext(fresh.targetWindow, metrics.toGestureCoordinateContext()) else null
        if (context == null || freshViewport == null || !accountBrowseRuntime.canExecuteAutomaticStep() ||
            accountBrowseSession.touchActive
        ) {
            if (!restoreMonitorOverlayTouchPassthrough("图片滑动上下文失效")) {
                pauseAccountBrowse("图片滑动上下文失效且触摸穿透恢复失败")
                return true
            }
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return true
        }
        // The sheet may open inside the same window while overlay passthrough or
        // coordinate admission is being prepared. Re-read the actual content before
        // submitting a new command; the earlier reading-step check is not a permit.
        if (!hasUnobstructedImageReading(page)) {
            if (!restoreMonitorOverlayTouchPassthrough("图片滑动前评论遮挡")) {
                pauseAccountBrowse("图片滑动前评论遮挡且触摸穿透恢复失败")
                return true
            }
            accountBrowseRuntime.recordImageReadingObstruction()
            awaitContentPageEvidence(page, "图片滑动前已观察到真实遮挡")
            return true
        }
        val request = GestureIntentRequest(
            id = "accountbrowse-image-${System.nanoTime()}",
            intent = scrollExecutor.imagePagingSwipeIntent(freshViewport, direction),
            description = "动态图片单次横向翻阅",
            executionContext = context
        )
        val generation = currentRunGeneration()
        val epoch = browseCallbackEpoch
        val pending = progress.copy(awaitingVerification = true).copy(pendingActionId = request.id)
        accountBrowseSession.imagePagingProgress = pending
        activeBrowseGestureRequestId = request.id
        accountBrowseSession.gestureInFlight = true
        accountBrowseSession.touchStartedDuringGesture = false
        accountBrowseSession.touchEndedDuringGesture = false
        accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.SWIPE, "Freedom 图片横向滑动")
        accountBrowseSession.lastProgrammaticScrollAt = now
        accountBrowseSession.lastProgrammaticScrollLabel = accountBrowseSession.programmaticActionLabel
        accountBrowseSession.ignoreManualEventsUntil = now + SCROLL_SETTLE_MS + NAVIGATION_ACTION_VERIFY_TIMEOUT_MS

        fun settle(deferred: Boolean, completed: Boolean) {
            if (!isCurrentBrowseCallback(generation, epoch) || activeBrowseGestureRequestId != request.id) return
            activeBrowseGestureRequestId = null
            val touchStarted = accountBrowseSession.touchStartedDuringGesture
            val touchEnded = accountBrowseSession.touchEndedDuringGesture
            accountBrowseSession.gestureInFlight = false
            accountBrowseSession.touchStartedDuringGesture = false
            accountBrowseSession.touchEndedDuringGesture = false
            val restored = restoreMonitorOverlayTouchPassthrough("图片滑动结果")
            val live = accountBrowseSession.imagePagingProgress
            if (live != pending || accountBrowsePhase != AccountBrowsePhase.DETAIL_DWELL) return
            accountBrowseSession.imagePagingProgress = if (deferred) {
                // Known not dispatched: do not count or extend the original readiness window.
                pending.copy(awaitingVerification = false).copy(pendingActionId = null)
            } else {
                pending.copy(
                    deadlineAt = System.currentTimeMillis() + NAVIGATION_ACTION_VERIFY_TIMEOUT_MS,
                    stopAfterVerification = !completed
                )
            }
            addLog("图片翻阅[RESULT]：completed=$completed；deferred=$deferred；等待新序号，不按回调扣次数")
            if (!restored || (!completed && !deferred)) {
                if (touchStarted && !touchEnded) accountBrowseSession.touchActive = true
                pauseAccountBrowse("图片滑动中断或触摸穿透恢复失败；等待统一观察")
                if (touchStarted && !touchEnded) accountBrowseRuntime.onUserInteractionStarted()
                if (touchEnded) {
                    accountBrowseSession.touchActive = false
                    accountBrowseRuntime.onUserInteractionEnded()
                }
                return
            }
            scheduleAccountBrowseStep(if (deferred) PAGE_STATE_POLL_MS else SCROLL_SETTLE_MS)
        }

        val submission = runCatching {
            gesturePolicy.execute(request, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean {
                    if (commandId != request.id || !isCurrentBrowseCallback(generation, epoch) ||
                        activeBrowseGestureRequestId != request.id ||
                        accountBrowsePhase != AccountBrowsePhase.DETAIL_DWELL ||
                        accountBrowseSession.touchActive || !accountBrowseRuntime.canExecuteAutomaticStep() ||
                        !accessibilityGateway.isWindowCurrent(context.targetWindow)
                    ) return false
                    val dispatchPage = socialBrowsePort.inspectPage()
                    return dispatchPage.pageKind == BrowsePageKind.IMAGE_VIEWER &&
                        dispatchPage.confidence >= 80 && dispatchPage.fingerprint == progress.fingerprint &&
                        !isRetainedObstructionEvidence(dispatchPage) &&
                        socialBrowsePort.inspectPopup() == null && hasUnobstructedImageReading(dispatchPage)
                }

                override fun onResult(result: GestureExecutionResult) {
                    if (result.commandId == request.id) {
                        settle(result.status == GestureExecutionStatus.DEFERRED, result.status == GestureExecutionStatus.COMPLETED)
                    }
                }
            })
        }.getOrDefault(GestureSubmission.REJECTED)
        if (submission != GestureSubmission.ACCEPTED) {
            settle(submission == GestureSubmission.DEFERRED_NOT_READY, false)
        }
        return true
    }

    private fun returnFromDetailPage() {
        val cycleOrigin = runCatching {
            captureCycleOrigin("ACCOUNT_BROWSE", currentRunGeneration())
        }.getOrNull()
        fun log(type: String, level: RunLogLevel, category: RunLogCategory, result: String,
                message: String, window: WindowRef? = null, actionId: String? = null) {
            cycleDiagnostic(cycleOrigin, type, level, category, result, message, window, actionId)
        }
        // A queued or admitted reading gesture must settle before another gesture or BACK.
        if (activeBrowseGestureRequestId?.let {
                it.startsWith("accountbrowse-image-") || it.startsWith("accountbrowse-detail-")
            } == true
        ) return
        val preBackPage = socialBrowsePort.inspectPage()
        if (resumeFeedReturnIfConfirmed(preBackPage)) return
        val currentWindow = currentObservedContentWindow(preBackPage)
        if (currentWindow == null || preBackPage.fingerprint != accountBrowseSession.detailFingerprint) {
            awaitContentPageEvidence(preBackPage, "当前动态访问的页面或窗口证据未确认")
            return
        }
        if (advanceImageCommentVisit(preBackPage)) return
        if (accountBrowseSession.imagePagingProgress != null) {
            val readingDelay = accountBrowseRuntime.imageReadingDelayMs(preBackPage.fingerprint)
            if (readingDelay > 0) {
                scheduleAccountBrowseStep(readingDelay)
                return
            }
        }
        if (accountBrowseSession.imagePagingProgress?.finished == false) {
            if (!hasUnobstructedImageReading(preBackPage)) {
                accountBrowseRuntime.recordImageReadingObstruction()
                awaitContentPageEvidence(preBackPage, "图片翻阅前已观察到真实遮挡；等待新鲜页面")
                return
            }
            if (advanceImagePaging(preBackPage)) return
        }
        if (preBackPage.pageKind == BrowsePageKind.IMAGE_VIEWER &&
            accountBrowseRuntime.imageCommentProgress() == null && maybeOpenImageComments(preBackPage)
        ) return
        if (preBackPage.pageKind == BrowsePageKind.DETAIL && accountBrowseRuntime.hasDetailReading() &&
            advanceDetailReading(preBackPage)
        ) return
        if (!accessibilityGateway.isWindowCurrent(currentWindow)) {
            awaitContentPageEvidence(preBackPage, "BACK 前原动态窗口已变化；等待新鲜页面")
            return
        }
        dispatchBrowseReturn(preBackPage, currentWindow) { fact ->
            log("BROWSE_RETURN_RECEIPT", RunLogLevel.INFO, RunLogCategory.GESTURE, fact.name,
                "浏览详情组件返回执行证据：fact=$fact", window = currentWindow)
            if (fact != ActionDispatchFact.NOT_DISPATCHED) finishDetailReturn(preBackPage, fact)
        }
    }

    private fun finishDetailReturn(preBackPage: BrowsePageEvidence, fact: ActionDispatchFact) {
        // Record the actual confirmed BACK source, not an Activity remembered before a page change.
        accountBrowseSession.detailActivityClass = preBackPage.activityClass
        // Gesture completion is not destination proof. Retain the original visit and
        // owned comment sheet until the observed destination actually changes.
        accountBrowseSession.lastStableFingerprint = ""
        accountBrowseSession.stableSamples = 0
        accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_RETURN
        accountBrowseSession.returnedStableSamples = 0
        accountBrowseSession.lastReturnedSnapshot = ""
        accountBrowseSession.returnMismatchLogged = false
        accountBrowseSession.deadlineAt = System.currentTimeMillis() + LIST_RETURN_TIMEOUT_MS
        if (fact == ActionDispatchFact.COMPLETED) accountBrowseRuntime.recordBusinessBoundary(
            BusinessCycleBoundary.BROWSE_BACK_ADMITTED, "PAGE_RETURN_GESTURE_COMPLETED")
        addLog("动态详情已提交组件返回；验证原动态列表位置")
        scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
    }

    private fun dispatchBrowseReturn(
        page: BrowsePageEvidence,
        window: WindowRef,
        onTerminal: (ActionDispatchFact) -> Unit
    ) {
        if (activeBrowseGestureRequestId != null || accountBrowseSession.gestureInFlight) return
        val source = when (page.pageKind) {
            BrowsePageKind.IMAGE_VIEWER -> MomoNavigationController.ReturnSource.IMAGE
            BrowsePageKind.DETAIL -> MomoNavigationController.ReturnSource.DETAIL
            BrowsePageKind.VIDEO_VIEWER -> MomoNavigationController.ReturnSource.VIDEO
            BrowsePageKind.LOCATION_FEED -> MomoNavigationController.ReturnSource.LOCATION
            else -> return
        }
        val target = findReturnTarget(source, window)
        if (target == null) {
            accountBrowseRuntime.scheduleDeferredReturnRecheck()
            return
        }
        val comment = accountBrowseRuntime.imageCommentProgress()?.takeIf {
            source == MomoNavigationController.ReturnSource.IMAGE && it.ownsReturn &&
                it.request.window == window && it.request.fingerprint == page.fingerprint
        }
        val prefix = if (source == MomoNavigationController.ReturnSource.LOCATION)
            "accountbrowse-location-return-" else "accountbrowse-detail-return-"
        val commandId = if (comment != null) {
            accountBrowseRuntime.reserveImageCommentReturnCommand(comment) ?: run {
                accountBrowseRuntime.scheduleDeferredReturnRecheck()
                return
            }
        } else "$prefix${System.nanoTime()}"
        val expectedPhase = accountBrowsePhase
        val generation = currentRunGeneration()
        val epoch = browseCallbackEpoch
        activeBrowseGestureRequestId = commandId
        accountBrowseSession.gestureInFlight = true
        fun ownerCurrent() = isCurrentBrowseCallback(generation, epoch) &&
            activeBrowseGestureRequestId == commandId && accountBrowsePhase == expectedPhase
        submitPageReturn(target, commandId, ::ownerCurrent, {
            val fresh = socialBrowsePort.inspectPage()
            !accountBrowseSession.touchActive && !isGlobalTouchActive() &&
                accountBrowseRuntime.canExecuteAutomaticStep() &&
                accessibilityGateway.isWindowCurrent(window) && fresh.confidence >= 80 &&
                !isRetainedObstructionEvidence(fresh) &&
                fresh.fingerprint == page.fingerprint && fresh.pageKind == page.pageKind &&
                (source != MomoNavigationController.ReturnSource.LOCATION ||
                    accountBrowseRuntime.isLocationRecoveryWindow(window))
        }) { fact ->
            if (!ownerCurrent()) return@submitPageReturn
            activeBrowseGestureRequestId = null
            accountBrowseSession.gestureInFlight = false
            if (fact == ActionDispatchFact.NOT_DISPATCHED) {
                addLog("浏览组件返回未派发；保留原访问，按共享退避重新读取页面")
                accountBrowseRuntime.scheduleDeferredReturnRecheck()
            } else {
                accountBrowseRuntime.resetDeferredReturnRecheck()
                onTerminal(fact)
            }
        }
    }

    /** Machine-detected page uncertainty should enter the same verified navigator, not dead-end PAUSED. */
    private fun beginDynamicNavigationRecovery(reason: String) {
        accountBrowseRuntime.beginNavigationRecovery(
            reason = reason,
            beforeRecovery = {
                restoreMonitorOverlayTouchPassthrough()
                accountBrowseRuntime.cancelScheduledStep()
            },
            initialDynamicTabWaitTimeoutMs = INITIAL_DYNAMIC_TAB_WAIT_TIMEOUT_MS,
            pageStatePollMs = PAGE_STATE_POLL_MS,
            currentTimeMillis = System::currentTimeMillis,
            onStarted = { recoveryReason ->
                addLog("页面状态需要重新定位：$recoveryReason；启动主动导航，重新识别页面层级并验证动态标签")
            },
            scheduleStep = ::scheduleAccountBrowseStep
        )
    }

    /**
     * Track the known Momo photo-browser Activity as a child page of the current dynamic detail.
     * Only the exact Activity that was active before the photo browser is accepted as its return.
     */
    internal fun handleMomoActivityTransition(activityClass: String) {
        if (!isActivityWindowClassName(activityClass)) return

        val previousActivity = accountBrowseSession.currentActivityClass
        accountBrowseSession.currentActivityClass = activityClass
        if (previousActivity.isNotBlank() && previousActivity != activityClass) {
            val transitionEvidence = interactionEvidenceClassifier.describePageTransition(
                now = System.currentTimeMillis(),
                lastGlobalTouchEventAt = accountBrowseSession.lastGlobalTouchEventAt,
                lastGlobalTouchEventName = accountBrowseSession.lastGlobalTouchEventName,
                lastGlobalTouchDuringGesture = accountBrowseSession.lastGlobalTouchDuringGesture,
                lastTargetInteractionAt = accountBrowseSession.lastTargetInteractionAt,
                lastTargetInteractionKind = accountBrowseSession.lastTargetInteractionKind,
                lastTargetInteractionDescription = accountBrowseSession.lastTargetInteractionDescription
            )
            addLog(
                "页面切换来源证据：${previousActivity.substringAfterLast('.')} → " +
                    "${activityClass.substringAfterLast('.')}；$transitionEvidence"
            )
        }

        if (socialBrowsePort.isImageBrowserActivity(activityClass)) {
            // A picture opened directly from the feed is already the current detail.
            // Duplicate Activity events must not turn its ordinary dwell into a wait
            // for an external return. Preserve the existing nested-detail behavior.
            if (accountBrowsePhase == AccountBrowsePhase.DETAIL_DWELL &&
                !socialBrowsePort.isImageBrowserActivity(accountBrowseSession.detailActivityClass)
            ) {
                accountBrowseSession.imageBrowserReturnActivityClass = previousActivity
                    .takeIf { it.isNotBlank() && !socialBrowsePort.isImageBrowserActivity(it) }
                    ?: socialBrowsePort.detailActivityClass
                accountBrowseSession.imageBrowserActive = true
                accountBrowseRuntime.suspendDetailReading()
                accountBrowseSession.detailDwellRemainingMs =
                    (accountBrowseSession.detailDwellDueAt - System.currentTimeMillis()).coerceAtLeast(0L)
                accountBrowseRuntime.cancelScheduledStep()
                accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN
                accountBrowseSession.deadlineAt = System.currentTimeMillis() + IMAGE_BROWSER_RETURN_TIMEOUT_MS
                addLog("自动详情停留期间进入陌陌图片浏览页面：保留详情上下文，等待图片页面返回")
                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            }
            return
        }

        if (accountBrowseSession.imageBrowserActive) {
            val returnedPage = socialBrowsePort.inspectPage()
            val returnedToDetail = returnedPage.pageKind == BrowsePageKind.DETAIL &&
                returnedPage.confidence >= 80 && !isRetainedObstructionEvidence(returnedPage)
            if (accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB ||
                accountBrowsePhase == AccountBrowsePhase.VERIFY_NAVIGATION_ACTION ||
                accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_FEED_STABLE
            ) {
                if (returnedToDetail) {
                    accountBrowseSession.imageBrowserActive = false
                    accountBrowseSession.imageBrowserReturnActivityClass = ""
                    addLog("恢复导航已退出图片浏览页面并回到详情层级；继续主动寻找动态主页面")
                }
                return
            }
            // The Activity notification may precede the new root. Do not decide the
            // return destination from this callback; the existing poll/recovery lane
            // will re-read the actual page and select the appropriate phase.
            if (accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN ||
                accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE
            ) scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
        }
    }

    private fun waitForImageBrowserReturn() {
        val cycleOrigin = runCatching {
            captureCycleOrigin("ACCOUNT_BROWSE", currentRunGeneration())
        }.getOrNull()
        fun log(type: String, level: RunLogLevel, category: RunLogCategory, result: String,
                message: String, window: WindowRef? = null, actionId: String? = null) {
            cycleDiagnostic(cycleOrigin, type, level, category, result, message, window, actionId)
        }
        val page = socialBrowsePort.inspectPage()
        if (resumeFeedReturnIfConfirmed(page)) return
        if (currentObservedContentWindow(page) != null && socialBrowsePort.inspectPopup() == null) {
            // A still-open image is normal dynamic content too. Once touch and
            // recovery gates permit it, use the already saved remaining dwell.
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE
            accountBrowseSession.deadlineAt = System.currentTimeMillis() + DETAIL_RESTABILIZE_TIMEOUT_MS
            accountBrowseSession.lastStableFingerprint = ""
            accountBrowseSession.stableSamples = 0
            log("BROWSE_DETAIL_REENTRY", RunLogLevel.INFO, RunLogCategory.NAVIGATION, page.pageKind.name,
                "动态浏览阶段续接[DETAIL_RETURN]：已重新识别动态内容；类型=${page.pageKind.name}；复核后继续原有剩余阅读时间", window = page.observedWindow)
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        awaitContentPageEvidence(page, "图片浏览器返回目标尚未确认；等待新鲜页面")
    }

    private fun waitForDetailRestabilize() {
        val cycleOrigin = runCatching {
            captureCycleOrigin("ACCOUNT_BROWSE", currentRunGeneration())
        }.getOrNull()
        fun log(type: String, level: RunLogLevel, category: RunLogCategory, result: String,
                message: String, window: WindowRef? = null, actionId: String? = null) {
            cycleDiagnostic(cycleOrigin, type, level, category, result, message, window, actionId)
        }
        val page = obtainTargetPageOrPause() ?: return
        if (resumeFeedReturnIfConfirmed(page)) return
        val currentDetailPage = page
        if (currentObservedContentWindow(currentDetailPage) == null || socialBrowsePort.inspectPopup() != null) {
            awaitContentPageEvidence(currentDetailPage, "图片浏览器返回后未能确认原动态详情身份")
            return
        }
        if (accountBrowseSession.lastStableFingerprint == currentDetailPage.fingerprint) {
            accountBrowseSession.stableSamples++
        } else {
            accountBrowseSession.lastStableFingerprint = currentDetailPage.fingerprint
            accountBrowseSession.stableSamples = 1
        }
        accountBrowseSession.detailFingerprint = currentDetailPage.fingerprint
        accountBrowseSession.detailActivityClass = currentDetailPage.activityClass
        if (accountBrowseSession.stableSamples >= REQUIRED_STABLE_PAGE_SAMPLES) {
            accountBrowseSession.imageBrowserActive = false
            accountBrowseSession.imageBrowserReturnActivityClass = ""
            accountBrowseSession.detailDwellStartedAt = System.currentTimeMillis()
            val remaining = currentDetailPage.pageKind.readingDwellMs { accountBrowseSession.detailDwellRemainingMs }
            accountBrowseSession.detailDwellRemainingMs = remaining
            accountBrowseSession.detailDwellDueAt = accountBrowseSession.detailDwellStartedAt + remaining
            accountBrowsePhase = AccountBrowsePhase.DETAIL_DWELL
            if (currentDetailPage.pageKind == BrowsePageKind.IMAGE_VIEWER)
                accountBrowseRuntime.recordBusinessBoundary(BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED,
                    "CONTENT_RESTABILIZED")
            log("BROWSE_DETAIL_RESTABILIZED", RunLogLevel.INFO, RunLogCategory.NAVIGATION, currentDetailPage.pageKind.name,
                "动态内容已重新确认；页面身份连续 ${REQUIRED_STABLE_PAGE_SAMPLES} 次确认，" +
                    "内容节点变化不影响页面身份；继续剩余阅读时间 ${remaining / 1000.0} 秒", window = currentDetailPage.observedWindow)
            scheduleAccountBrowseStep(if (currentDetailPage.pageKind == BrowsePageKind.VIDEO_VIEWER) 0L else remaining.coerceAtLeast(300L))
            // Preserve an admitted visit across restabilization; never generate a second random plan.
            return
        }
        if (System.currentTimeMillis() >= accountBrowseSession.deadlineAt) {
            beginDynamicNavigationRecovery("图片浏览器已退出，但原动态详情身份未能连续确认")
        } else {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
        }
    }

    /**
     * Some devices do not deliver global touch-interaction events to this service.
     * In that case, infer manual interaction from real target-app click/scroll/input events.
     */
    internal fun currentMonitorPageContext(): String = monitorPageContext()

    private fun interactionContext(): AccountBrowseInteractionContext = accountBrowseRuntime.interactionContext(
        isMainActivity = socialBrowsePort::isMainActivity,
        isDetailActivity = socialBrowsePort::isDetailActivity
    )

    internal fun isTrackedInteractionEvent(eventType: AccessibilityEventType): Boolean =
        interactionEventClassifier.isTrackedInteractionEvent(eventType)

    internal fun classifyInteractionEventOrigin(
        eventType: AccessibilityEventType,
        now: Long,
        className: String
    ): String = interactionEventClassifier.classifyOrigin(
        eventType, now, isRecyclerViewClass(className), interactionContext()
    )

    /** Diagnostic-only evidence classification; this method does not affect control flow. */
    internal fun classifyInteractionEventEvidence(
        event: AccessibilityEventEnvelope,
        now: Long
    ): AccountBrowseInteractionEvidence = interactionEvidenceClassifier.classifyTargetEvent(
        event = event,
        now = now,
        isRecyclerView = isRecyclerViewClass(event.className),
        context = interactionContext(),
        lastProgrammaticScrollAt = accountBrowseSession.lastProgrammaticScrollAt,
        lastProgrammaticScrollLabel = accountBrowseSession.lastProgrammaticScrollLabel
    )

    /**
     * Some devices do not deliver global touch-interaction events to this service.
     * Preserve the safety response to unattributed events without inferring a human actor.
     * The existing input ledger and fresh page observations remain authoritative.
     */
    internal fun handleManualInteractionFallback(event: AccessibilityEventEnvelope) {
        val eventType = event.type
        if (!isTrackedInteractionEvent(eventType)) return
        accountBrowseRuntime.observeDetailScrollPosition(event)
        val now = System.currentTimeMillis()
        val interactionContext = interactionContext()
        val requiresRecheck = interactionEventClassifier.requiresInteractionRecheck(event, now, interactionContext)
        if (!requiresRecheck && interactionEventClassifier.isVerifiedSelfInteraction(event, interactionContext.touchActive)) {
            val eventLabel = if (eventType == AccessibilityEventType.VIEW_CLICKED) "点击" else "滚动"
            addLog("动态浏览${eventLabel}来源[SELF_CONFIRMED]：actionId=${event.inputOriginDecision?.actionId}；保留原业务阶段")
            return
        }
        if (!requiresRecheck && interactionEventClassifier.isProgrammaticInteractionEvent(eventType, now, interactionContext)) return
        val startupSuppressionLog = interactionEventClassifier.startupScrollSuppressionLog(
            eventType = eventType,
            now = now,
            isRecyclerView = isRecyclerViewClass(event.className),
            context = interactionContext
        )
        if (!requiresRecheck && startupSuppressionLog != null) {
            addLog(startupSuppressionLog)
            return
        }
        if (!requiresRecheck && (accountBrowseSession.imageBrowserActive ||
            accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN ||
            accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE)
        ) return

        val eventName = AccessibilityEventFormatter.rawEventName(
            AndroidAccessibilityEventNormalizer.toAndroidEventType(eventType)
        )
        val content = event.eventText.joinToString(" ").trim().take(300)
        val description = event.contentDescription?.take(180).orEmpty()
        val className = event.className
        val target = sequenceOf(content, description, className).firstOrNull { it.isNotBlank() }
            ?.take(120) ?: "未提供控件文本"
        val sourceDetails = AccessibilityEventFormatter.sourceDetails(event.source)
        val evidence = classifyInteractionEventEvidence(event, now)
        accountBrowseSession.lastTargetInteractionAt = now
        accountBrowseSession.lastTargetInteractionKind = evidence.kind
        accountBrowseSession.lastTargetInteractionDescription = evidence.description
        val reason = if (evidence.hasIndependentTouchEvidence) {
            "检测到与全局触摸证据相关的目标应用交互事件（$eventName；控件：${className.substringAfterLast('.')}；内容：$target）"
        } else {
            "检测到未知来源目标应用交互事件（$eventName；控件：${className.substringAfterLast('.')}；内容：$target）；仅触发安全复核，不认定为人工操作"
        }

        addLog(
            "$reason；Activity=${accountBrowseSession.currentActivityClass.ifBlank { "未知" }}；" +
                "自动浏览阶段=${accountBrowsePhase.name}；${currentMonitorPageContext()}；" +
                "事件证据分类=${evidence.category}；${evidence.description}；$sourceDetails"
        )
        // First unknown event still closes the write gate. Repeated unattributed
        // notifications are hints, not fresh page evidence or touch boundaries.
        val observationHint = interactionEventClassifier.isUnattributedObservationHint(
            event, evidence, accountBrowseSession.touchActive
        )
        pauseAccountBrowse("$reason；停止危险操作并交由统一恢复观察", observationHint)

        if (accountBrowseSession.touchActive) {
            addLog("目标控件事件发生时全局触摸仍处于活动状态；暂不恢复快速只读观察，等待 TYPE_TOUCH_INTERACTION_END")
        } else {
            addLog("已记录目标控件交互；沿用统一恢复观察计划，不模拟触摸结束")
        }
    }

    private fun resetReturnSourceSamples() {
        accountBrowseSession.lastStableFingerprint = ""
        accountBrowseSession.stableSamples = 0
    }

    /** A completed/no-op return may be retried only from the exact retained source.
     * Never replay the old command or reopen/re-read the completed visit. */
    private fun retryUnconfirmedDetailReturn(page: BrowsePageEvidence): Boolean {
        val window = currentObservedContentWindow(page)
        if (window == null || page.fingerprint != accountBrowseSession.detailFingerprint ||
            accountBrowseSession.sourceFingerprint.isBlank() || accountBrowseSession.sourceSnapshot.isBlank() ||
            System.currentTimeMillis() < accountBrowseSession.deadlineAt
        ) {
            resetReturnSourceSamples()
            return false
        }
        accountBrowseSession.returnedStableSamples = 0
        accountBrowseSession.lastReturnedSnapshot = ""
        val comment = accountBrowseRuntime.imageCommentProgress()
        val safeSource = if (page.pageKind == BrowsePageKind.IMAGE_VIEWER && comment?.ownsReturn == true) {
            val fresh = freshOwnedImageComment(page, comment)
            fresh != null && (fresh.overlay == ImageCommentOverlay.CLOSED || comment.sheetConfirmed(fresh))
        } else socialBrowsePort.inspectPopup() == null &&
            (page.pageKind != BrowsePageKind.IMAGE_VIEWER || !socialBrowsePort.hasImageNavigationObstruction(page))
        if (!safeSource || !accountBrowseRuntime.canExecuteAutomaticStep() ||
            accountBrowseSession.touchActive || isGlobalTouchActive()
        ) {
            resetReturnSourceSamples()
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return true
        }
        if (accountBrowseSession.lastStableFingerprint == page.fingerprint) {
            accountBrowseSession.stableSamples++
        } else {
            accountBrowseSession.lastStableFingerprint = page.fingerprint
            accountBrowseSession.stableSamples = 1
        }
        if (accountBrowseSession.stableSamples < REQUIRED_STABLE_PAGE_SAMPLES) {
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return true
        }
        resetReturnSourceSamples()
        // A refused dispatch is not a new verification interval. Only the actual
        // terminal return path starts a new destination-verification deadline.
        runCatching {
            onDiagnosticLog(com.freedom.core.logging.RunDiagnosticInput(
                eventType = "BROWSE_RETURN_SOURCE_RECONFIRMED",
                level = com.freedom.core.logging.RunLogLevel.WARN,
                category = com.freedom.core.logging.RunLogCategory.NAVIGATION,
                component = "AccountBrowse", message = "返回目标未确认；原详情连续复核成立",
                taskId = "ACCOUNT_BROWSE", requestGeneration = currentRunGeneration(),
                packageName = window.packageName, activityClass = window.activityClass,
                windowId = window.windowId, windowGeneration = window.generation,
                actionId = comment?.takeIf { it.ownsReturn }?.returnCommandId,
                currentState = accountBrowsePhase.name, result = "RETRY",
                reason = "RETURN_DESTINATION_NOT_CONFIRMED"
            ))
        }
        dispatchBrowseReturn(page, window) { fact ->
            if (fact != ActionDispatchFact.NOT_DISPATCHED) finishDetailReturn(page, fact)
        }
        return true
    }

    private fun checkFeedListReturned() {
        if (activeBrowseGestureRequestId != null || accountBrowseSession.gestureInFlight) return
        val cycleOrigin = runCatching {
            captureCycleOrigin("ACCOUNT_BROWSE", currentRunGeneration())
        }.getOrNull()
        fun log(type: String, level: RunLogLevel, category: RunLogCategory, result: String,
                message: String, window: WindowRef? = null, actionId: String? = null) {
            cycleDiagnostic(cycleOrigin, type, level, category, result, message, window, actionId)
        }
        val page = obtainTargetPageOrPause(pauseWhenUnavailable = false)
        if (page == null) {
            resetReturnSourceSamples()
            accountBrowseSession.returnedStableSamples = 0
            accountBrowseSession.lastReturnedSnapshot = ""
            log("BROWSE_RETURN_OBSERVATION", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "WINDOW_UNAVAILABLE",
                "返回后的活动窗口暂时不可读取；保留原动态详情/列表导航上下文，等待新鲜节点树，不发送额外 BACK 或点击")
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        if (isRetainedObstructionEvidence(page)) {
            resetReturnSourceSamples()
            log("BROWSE_RETURN_OBSERVATION", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "OBSTRUCTED",
                "动态详情返回后检测到临时遮挡；仅保留上一页面上下文，不认定已经返回列表，等待遮挡消失后重新确认", window = page.observedWindow)
            accountBrowseSession.returnedStableSamples = 0
            accountBrowseSession.lastReturnedSnapshot = ""
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        if (page.pageKind == BrowsePageKind.LOCATION_FEED && page.windowAvailable &&
            page.confidence >= 80 && page.fingerprint.isNotBlank() &&
            page.locationWindow?.let(accountBrowseRuntime::isLocationRecoveryWindow) == true
        ) {
            accountBrowseSession.returnedStableSamples = 0
            accountBrowseSession.lastReturnedSnapshot = ""
            if (System.currentTimeMillis() < accountBrowseSession.deadlineAt) {
                resetReturnSourceSamples()
                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            } else recoverUnexpectedLocation(page)
            return
        }
        if (!page.windowAvailable || page.confidence < 80 || page.fingerprint.isBlank() ||
            page.pageKind == BrowsePageKind.UNKNOWN || page.pageKind == BrowsePageKind.OTHER ||
            page.pageKind == BrowsePageKind.LOCATION_FEED
        ) {
            accountBrowseSession.returnedStableSamples = 0
            accountBrowseSession.lastReturnedSnapshot = ""
            resetReturnSourceSamples()
            awaitContentPageEvidence(page, "BACK 后页面尚未确认；保留原列表位置，不重复 BACK")
            return
        }
        if (retryUnconfirmedDetailReturn(page)) return
        // BACK from either media viewer may expose the ordinary parent detail.
        // Reuse the original detail admission instead of issuing a second blind BACK.
        val lateContentArrival = accountBrowseSession.detailFingerprint.isBlank() &&
            accountBrowseSession.sourceFingerprint.isNotBlank() && page.pageKind.isDynamicContent
        val returnedFromMedia = socialBrowsePort.isImageBrowserActivity(accountBrowseSession.detailActivityClass) ||
            socialBrowsePort.isVideoViewerActivity(accountBrowseSession.detailActivityClass)
        val mediaReturnedToDetail = accountBrowseRuntime.canResumeMediaParentDetail(page, returnedFromMedia)
        if ((lateContentArrival || mediaReturnedToDetail) &&
            page.confidence >= 80 && page.fingerprint.isNotBlank()
        ) {
            if (lateContentArrival) accountBrowseRuntime.clearCardEntryEvidence()
            accountBrowseSession.detailFingerprint = ""
            accountBrowseSession.detailActivityClass = ""
            accountBrowseSession.lastStableFingerprint = ""
            accountBrowseSession.stableSamples = 0
            accountBrowseSession.returnedStableSamples = 0
            accountBrowseSession.lastReturnedSnapshot = ""
            accountBrowseSession.returnMismatchLogged = false
            accountBrowseSession.imagePagingProgress = null
            accountBrowseRuntime.clearDetailReading()
            accountBrowseSession.deadlineAt = System.currentTimeMillis() + DETAIL_LOAD_TIMEOUT_MS
            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD
            log("BROWSE_CONTENT_REENTRY", RunLogLevel.INFO, RunLogCategory.NAVIGATION, page.pageKind.name,
                "动态浏览阶段续接[CONTENT_LOAD]：返回验证期间重新识别动态内容；mediaParent=${mediaReturnedToDetail}；进入原有详情载入验证，不重复 BACK", window = page.observedWindow)
            scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            return
        }
        val feed = socialBrowsePort.inspectFeed()
        val isFeedList = feed.ready
        val currentSnapshot = if (isFeedList && feed.scrollBounds != null) {
            socialBrowsePort.captureVisibleFeedSnapshot(listOnly = true)
        } else ""
        val positionMatches = isFeedList && scrollExecutor.isFeedPositionRestored(accountBrowseSession.sourceSnapshot, currentSnapshot)
        val decision = accountBrowseRuntime.observeFeedReturn(
            currentSnapshot, isFeedList, positionMatches, REQUIRED_STABLE_PAGE_SAMPLES
        )
        when (decision) {
            FeedReturnVerificationPolicy.Decision.RESTORED -> {
                accountBrowseRuntime.clearDetailReading()
                accountBrowseRuntime.clearCardEntryEvidence()
                accountBrowseSession.detailActivityClass = ""
                accountBrowseSession.detailFingerprint = ""
                accountBrowseSession.imagePagingProgress = null
                accountBrowseSession.setProgrammaticAction(AccountBrowseActionKind.NONE, "")
                accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL
                accountBrowseSession.returnedStableSamples = 0
                accountBrowseSession.lastReturnedSnapshot = ""
                accountBrowseSession.returnMismatchLogged = false
                accountBrowseRuntime.recordBusinessBoundary(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED,
                    "ORIGINAL_FEED_POSITION_RESTORED")
                val delay = scrollExecutor.randomScrollIntervalMs()
                log("BROWSE_RETURN_OBSERVATION", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "ORIGINAL_POSITION_VERIFIED",
                "已返回原动态列表，位置快照连续 ${REQUIRED_STABLE_PAGE_SAMPLES} 次匹配；下一轮滑动将在随机等待 ${delay / 1000.0} 秒后进行", window = page.observedWindow)
                scheduleAccountBrowseStep(delay)
                return
            }
            FeedReturnVerificationPolicy.Decision.PAUSE_POSITION_UNCONFIRMED -> {
                beginDynamicFeedRefreshRecovery("已返回动态列表，但无法确认恢复到打开动态前的位置")
                return
            }
            FeedReturnVerificationPolicy.Decision.PAUSE_NOT_FEED_PAGE -> {
                beginDynamicFeedRefreshRecovery("返回后没有重新识别到动态列表")
                return
            }
            FeedReturnVerificationPolicy.Decision.WAIT -> {
                if (isFeedList && !positionMatches && !accountBrowseSession.returnMismatchLogged) {
                    log("BROWSE_RETURN_OBSERVATION", RunLogLevel.INFO, RunLogCategory.NAVIGATION, "POSITION_PENDING",
                "已识别动态列表，但当前可见内容与打开动态前的位置快照不匹配；暂不继续滑动，等待列表位置恢复并稳定", window = page.observedWindow)
                    accountBrowseSession.returnMismatchLogged = true
                }
                scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)
            }
        }
    }

    /** A return is accepted only when several list-specific visible nodes and bounds match. */
    private fun ScreenRect.toShortString(): String = "[$left,$top][$right,$bottom]"

    companion object {

        private const val ACCOUNT_BROWSE_PAGE_OBSERVATION_CHANNEL = "ACCOUNT_BROWSE_PAGE_OBSERVATION"
        private const val PAGE_OBSERVATION_QUIET_PERIOD_MS = 300L
        private const val PAGE_OBSERVATION_MAX_WAIT_MS = 1_200L
        private val PAGE_OBSERVATION_PHASES = setOf(
            AccountBrowsePhase.VERIFY_DYNAMIC_FEED_REFRESH,
            AccountBrowsePhase.WAIT_FOR_FEED_STABLE,
            AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE,
            AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD,
            AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN,
            AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE,
            AccountBrowsePhase.WAIT_FOR_LIST_RETURN
        )

        private const val NAV_ACTION_DYNAMIC_TAB = "DYNAMIC_TAB"
        private const val NAV_ACTION_HOME_TAB = "HOME_TAB"
        private const val NAV_ACTION_BACK = "BACK"
        private const val NAVIGATION_ACTION_EVENT_WINDOW_MS = 1_800L
        private const val NAVIGATION_ACTION_VERIFY_TIMEOUT_MS = 2_100L
        private const val NAVIGATION_ACTION_VERIFY_POLL_MS = 350L
        private const val NAVIGATION_ACTION_RETRY_DELAY_MS = 700L
        private const val MAX_RECOVERY_TAB_CLICK_ATTEMPTS = 2
        private const val MAX_RECOVERY_HOME_CLICK_ATTEMPTS = 2
        private const val MAX_RECOVERY_BACK_STEPS = 4
        private const val HOME_REFRESH_TAP_DURATION_MS = 90L
        private const val COORDINATE_TAP_DURATION_MS = 90L
        private const val HOME_REFRESH_TAP_INTERVAL_MS = 380L
        private const val HOME_REFRESH_PROGRAMMATIC_EVENT_WINDOW_MS = 1_800L
        private const val DYNAMIC_FEED_REFRESH_VERIFY_TIMEOUT_MS = 10_000L
        private const val MAX_DYNAMIC_FEED_REFRESH_ATTEMPTS = 2
        private const val REQUIRED_DYNAMIC_REFRESH_STABLE_SAMPLES = 3
        private const val POPUP_VERIFY_POLL_MS = 350L
        private const val POPUP_DISMISS_VERIFY_TIMEOUT_MS = 2_500L
        private const val POPUP_RETRY_DELAY_MS = 900L
        private const val POPUP_BLOCKED_RECHECK_MS = 1_000L
        private const val MAX_POPUP_DISMISS_ATTEMPTS = 2

        private const val MIN_BROWSE_DELAY_MS = 3_000L
        private const val MAX_BROWSE_DELAY_MS = 15_000L
        private const val MIN_SCROLL_INTERVAL_MS = 5_000L
        private const val MAX_SCROLL_INTERVAL_MS = 8_000L
        private const val DETAIL_LOAD_TIMEOUT_MS = 12_000L
        private const val LIST_RETURN_TIMEOUT_MS = 10_000L
        private const val PAGE_STATE_POLL_MS = 300L
        private const val SCROLL_SETTLE_MS = 850L
        private const val CARD_OPEN_SETTLE_MS = 500L
        private const val MONITOR_OVERLAY_PASSTHROUGH_WATCHDOG_MS = 5_000L
        private const val SWIPE_WINDOW_SYNC_DELAY_MS = 120L
        private const val IMAGE_BROWSER_RETURN_TIMEOUT_MS = 60_000L
        private const val DETAIL_RESTABILIZE_TIMEOUT_MS = 10_000L
        private const val SAFE_CARD_RECHECK_INTERVAL_MS = 2_500L
        private const val MAX_SAFE_CARD_RECHECKS_BEFORE_NEXT_SWIPE = 2
        private const val INITIAL_DYNAMIC_TAB_WAIT_TIMEOUT_MS = 60_000L
        private const val INITIAL_FEED_STABILITY_TIMEOUT_MS = 10_000L
        private const val REQUIRED_STABLE_FEED_SAMPLES = 2
        private const val FIRST_SWIPE_COUNTDOWN_SECONDS = 3
        private const val FIRST_SWIPE_COUNTDOWN_STEP_MS = 1_000L
        private const val REQUIRED_STABLE_PAGE_SAMPLES = 2
        private const val MIN_RETURN_SNAPSHOT_MATCH_LINES = 3
        private const val RETURN_SNAPSHOT_MATCH_RATIO = 0.70
        private const val MIN_DETAIL_NODE_COUNT = 12

        private const val MIN_FEED_CARD_WIDTH_RATIO = 0.75f
        private const val MIN_FEED_CARD_HEIGHT_RATIO = 0.18f


    }
}
