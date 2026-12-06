package com.freedom.adapters.runtime.android

import com.freedom.application.runtime.EntryPageObservationRetry
import com.freedom.core.accessibility.api.AccessibilityGateway
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.GestureFeedbackIntent
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.core.accessibility.gesture.GestureExecutionListener
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.GestureTerminalReceipt
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.core.accessibility.gesture.toGestureCoordinateContext
import com.freedom.features.nearbybrowse.NearbyAction
import com.freedom.features.nearbybrowse.NearbyActionKind
import com.freedom.features.nearbybrowse.NearbyBrowsePort
import com.freedom.features.nearbybrowse.NearbyObservation
import com.freedom.features.nearbybrowse.NearbyPage
import com.freedom.gesture.api.GestureApi
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.core.runtime.ModeRuntimePort
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.PageObservationSubscription
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskExecutionController
import com.freedom.features.nearbybrowse.NEARBY_BROWSE_TASK
import com.freedom.features.nearbybrowse.NearbyBrowseRuntime

internal class NearbyBrowseModeRuntimeAdapter(
    private val port: NearbyBrowsePort,
    gateway: () -> AccessibilityGateway,
    gestures: () -> GestureApi,
    private val submitReturn: (NearbyAction, () -> Boolean, () -> Boolean, (ActionDispatchFact) -> Unit) -> GestureSubmission,
    private val swipeDurationMs: () -> Long,
    private val isReady: () -> Boolean,
    private val isTouchActive: () -> Boolean,
    private val nowMs: () -> Long,
    private val observation: PageObservationCoordinator,
    taskCoordinator: TaskCoordinator,
    private val currentRunGeneration: () -> Long,
    private val onLog: (String) -> Unit,
    private val onDiagnostic: (RunDiagnosticInput) -> Unit,
    private val confirmIntermediateDestination: (SelfNavigationTransition, WindowRef, Long, Long) -> SelfNavigationTransition? = { _, _, _, _ -> null },
    private val requestOwnedPageRecheck: () -> Unit = {}
) : ModeRuntimePort {
    private val accessibilityGateway by lazy(LazyThreadSafetyMode.NONE, gateway)
    private val gestures by lazy(LazyThreadSafetyMode.NONE, gestures)
    override val mode = RunMode.NEARBY_BROWSE
    private val execution = TaskExecutionController(taskCoordinator, currentRunGeneration, onLog)
    private var subscription: PageObservationSubscription? = null
    // Last emitted diagnostic trace/window only; no independent lifecycle state.
    private var lastRouteFault: Pair<String, WindowRef?>? = null
    private val runtime = NearbyBrowseRuntime(port, nowMs, onDiagnostic = onDiagnostic)
    private val retryObservation = EntryPageObservationRetry(
        observation::scheduleReadOnlyObservation, currentRunGeneration,
        { execution.owns(NEARBY_BROWSE_TASK) }, { subscription?.requestSnapshot() }
    )

    private fun canWrite() = execution.owns(NEARBY_BROWSE_TASK) && isReady() && !isTouchActive()

    fun ownsChild(snapshot: NearbyObservation) =
        execution.owns(NEARBY_BROWSE_TASK) && !isTouchActive() && runtime.ownsChild(snapshot)

    fun ownsRecoveryWindow(window: WindowRef): Boolean =
        execution.owns(NEARBY_BROWSE_TASK) && !isTouchActive() && runtime.ownsRecoveryWindow(window)

    fun permitsCommand(snapshot: NearbyObservation, commandId: String): Boolean =
        runtime.pendingAction()?.let {
            it.id == commandId && it.run == currentRunGeneration() && canWrite() && it.matches(snapshot) &&
                (snapshot.page is NearbyPage.ListPage || runtime.ownsChild(snapshot))
        } == true

    fun attachNavigation(transition: SelfNavigationTransition) {
        if (execution.owns(NEARBY_BROWSE_TASK)) runtime.attachNavigation(transition)
    }

    fun isGestureBusy() = runtime.pendingAction() != null

    /** Called only after the original route owner reconciles a live observation. */
    fun recordRouteObservation(generation: Long, revision: Long, unknown: Boolean, window: WindowRef?) {
        if (generation != currentRunGeneration() || !execution.owns(NEARBY_BROWSE_TASK)) return
        val trace = "nearby-route:$generation:$revision"
        val exactWindow = window?.takeIf(accessibilityGateway::isWindowCurrent)
        val previous = lastRouteFault
        val key = trace to exactWindow
        if (unknown && previous == key) return
        if (!unknown && (previous?.first != trace || exactWindow == null)) return
        lastRouteFault = if (unknown) key else null
        runCatching {
            onDiagnostic(RunDiagnosticInput(
                eventType = if (unknown) "NEARBY_PAGE_ROUTE_UNKNOWN" else "NEARBY_ROUTE_RECOGNIZED",
                level = if (unknown) RunLogLevel.WARN else RunLogLevel.INFO,
                category = RunLogCategory.NAVIGATION, component = "NearbyBrowseRuntime",
                message = if (unknown) "附近路由未确认；保留只读重检" else "附近路由重新确认；非业务完成证明",
                taskId = NEARBY_BROWSE_TASK, requestGeneration = generation,
                traceId = trace, actionId = runtime.diagnosticActionId(),
                currentState = runtime.diagnostics(), result = if (unknown) "UNKNOWN" else "ROUTE_RECOGNIZED",
                reason = if (unknown) "PAGE_ROUTE_UNCLASSIFIED" else "FRESH_ROUTE_CONFIRMED",
                packageName = exactWindow?.packageName, activityClass = exactWindow?.activityClass,
                windowId = exactWindow?.windowId, pageGeneration = exactWindow?.generation,
                windowGeneration = exactWindow?.generation,
                evidenceMissingReason = if (exactWindow == null) "TRIGGER_WINDOW_NOT_CURRENT" else null
            ))
        }
    }

    private fun dispatch(action: NearbyAction) {
        fun current() = action.run == currentRunGeneration() && execution.owns(NEARBY_BROWSE_TASK) &&
            runtime.pendingAction() == action
        fun finish(fact: ActionDispatchFact) {
            if (!current() || !runtime.settle(action, fact)) return
            if (fact == ActionDispatchFact.UNKNOWN && !isTouchActive()) recordDispatchFault(action)
            if (fact == ActionDispatchFact.NOT_DISPATCHED) retryObservation.update(true)
            else subscription?.requestSnapshot()
        }
        if (!canWrite() || !accessibilityGateway.isWindowCurrent(action.window)) {
            finish(ActionDispatchFact.NOT_DISPATCHED)
            return
        }
        if (action.kind == NearbyActionKind.BACK) {
            // Use the existing page-return transaction, including its last-moment
            // component re-location and physical gesture terminal receipt.
            runCatching {
                submitReturn(action, ::current, {
                    current() && canWrite() && port.observe()?.let(action::matches) == true
                }, ::finish)
            }.onFailure { finish(ActionDispatchFact.UNKNOWN) }
            return
        }
        val bounds = action.bounds
        val context = gestures.captureContext(action.window, accessibilityGateway.displayMetrics().toGestureCoordinateContext())
        if (bounds == null || bounds.isEmpty || context == null) {
            finish(ActionDispatchFact.NOT_DISPATCHED)
            return
        }
        val intent = when (action.kind) {
            NearbyActionKind.USER_TAP -> GestureIntent.Tap(bounds, bounds, 90L,
                feedbackIntent = GestureFeedbackIntent.NAVIGATION_ENTRY)
            NearbyActionKind.DYNAMIC_TAB -> GestureIntent.Tap(bounds, bounds, 90L,
                feedbackIntent = GestureFeedbackIntent.NAVIGATION_TAB)
            NearbyActionKind.BACK -> return // handled by the shared return transaction above
            else -> {
                val duration = swipeDurationMs()
                if (duration <= 0L) {
                    finish(ActionDispatchFact.NOT_DISPATCHED)
                    return
                }
                GestureIntent.VerticalSwipe(bounds, VerticalSwipeDirection.UP, duration)
            }
        }
        val receipt = GestureTerminalReceipt(action.id, ::current)
        val request = GestureIntentRequest(action.id, intent, "附近浏览", context)
        val submission = runCatching {
            gestures.execute(request, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean =
                    receipt.isPending(commandId) && canWrite() && accessibilityGateway.isWindowCurrent(action.window) &&
                        port.observe()?.let(action::matches) == true

                override fun onResult(result: GestureExecutionResult) {
                    if (receipt.claimResult(result)) finish(result.dispatchFact)
                }
            })
        }.getOrDefault(GestureSubmission.REJECTED)
        if (receipt.claimSubmission(submission)) finish(submission.dispatchFact)
    }

    private fun recordDispatchFault(action: NearbyAction) {
        runCatching {
            val trigger = RunDiagnosticInput(
                "NEARBY_ACTION_OUTCOME_UNKNOWN", RunLogLevel.WARN, RunLogCategory.NAVIGATION,
                "NearbyBrowseRuntime", "附近动作结果未知，等待当前页面证据",
                taskId = NEARBY_BROWSE_TASK, requestGeneration = action.run, actionId = action.id,
                traceId = action.id, currentState = runtime.diagnostics(), result = "UNKNOWN", reason = action.kind.name
            )
            val exactWindow = accessibilityGateway.isWindowCurrent(action.window)
            // The shared diagnostic ingress independently checks the producer's
            // exact window and live lease; never attach a later foreground scene.
            onDiagnostic(trigger.copy(
                packageName = action.window.packageName, activityClass = action.window.activityClass,
                windowId = action.window.windowId, pageGeneration = action.window.generation,
                windowGeneration = action.window.generation,
                evidenceMissingReason = if (exactWindow) null else "TRIGGER_WINDOW_NOT_CURRENT"
            ))
        }
    }

    override fun onRunStarted(taskId: String, retry: Boolean): Boolean {
        if (taskId != NEARBY_BROWSE_TASK) return false
        val generation = currentRunGeneration()
        execution.beginRun(generation)
        if (!execution.claim(taskId, "附近浏览")) return false
        if (subscription == null) {
            runtime.start(generation)
            subscription = observation.registerChannel(
                channelId = NEARBY_BROWSE_TASK,
                quietPeriodMs = 250L,
                maxWaitMs = 1_200L,
                onObservationRequested = {
                    if (generation == currentRunGeneration() && execution.owns(NEARBY_BROWSE_TASK)) {
                        val advanced = runtime.observe(generation, canWrite(), ::dispatch,
                            confirmIntermediateDestination = { intermediate, snapshot ->
                                if (generation == currentRunGeneration() &&
                                    execution.owns(NEARBY_BROWSE_TASK) && !isTouchActive() &&
                                    accessibilityGateway.currentGestureWindow() == snapshot.window &&
                                    accessibilityGateway.isWindowCurrent(snapshot.window)
                                ) confirmIntermediateDestination(intermediate, snapshot.window, generation, nowMs())
                                else null
                            },
                            onIntermediateDestinationConfirmed = requestOwnedPageRecheck)
                        retryObservation.update(!advanced, keepObserving = true)
                        if (advanced && runtime.pendingAction() == null) retryObservation.update(true)
                    }
                }
            )
        }
        subscription?.requestSnapshot()
        return true
    }

    override fun onPageRecovered(taskId: String, isCurrent: () -> Boolean): Boolean {
        if (taskId != NEARBY_BROWSE_TASK || !isCurrent()) return false
        val current = subscription ?: return false
        current.requestSnapshot()
        return true
    }

    override fun pendingObservationDiagnostics() = runtime.diagnostics()
    override fun onRunStopped(reason: String) {
        subscription?.close()
        subscription = null
        lastRouteFault = null
        retryObservation.cancel()
        val action = runtime.pendingAction()
        runtime.stop()
        action?.let { gestures.cancelActive(it.id, reason) }
        execution.release(NEARBY_BROWSE_TASK, reason)
    }

    override fun onAccessibilityServiceConnected() = Unit
    override fun onAccessibilityServiceDisconnected() = onRunStopped("附近无障碍服务断开")
    override fun onAccessibilityServiceInterrupted(reason: String) = onRunStopped(reason)
    override fun onServiceDestroyed() = onRunStopped("附近无障碍服务销毁")
    override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
    override fun onGlobalTouchEvent(event: AccessibilityEventEnvelope) {
        if (event.inputOriginDecision?.shouldYieldAutomation == false) return
        if (event.type == AccessibilityEventType.TOUCH_INTERACTION_START) {
            runtime.interrupt()?.let { gestures.cancelActive(it.id, "附近用户接管") }
        }
        subscription?.requestSnapshot()
    }
    override fun onExternalRefresh() { subscription?.requestSnapshot() }
}
