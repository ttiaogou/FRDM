package com.freedom.accessibility

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.application.ports.GestureCalibrationContract

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import com.freedom.adapters.accessibility.android.AndroidAccessibilityEventForwarder
import com.freedom.adapters.accessibility.android.AndroidAccessibilitySubscriptionPolicy
import com.freedom.adapters.accessibility.android.isMomoDialogHWindowClass
import com.freedom.adapters.accessibility.android.NodeHierarchyOverlay
import com.freedom.core.runtime.RunMode
import com.freedom.core.accessibility.api.UnifiedAccessibilityEvent
import com.freedom.adapters.android.MonitorActions
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.adapters.accessibility.android.MonitorOverlay

class FreedomAccessibilityService : AccessibilityService() {
    private var lastAppliedSubscriptionSignature: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowContextTracker get() = dependencies.windowContextTracker
    private var pendingNavigationSourcePageGeneration: Long? = null
    private var pendingNavigationSourceAtUptimeMs: Long = 0L
    private val dependencies by lazy(LazyThreadSafetyMode.NONE) {
        com.freedom.app.FreedomApplication.root(this).createAccessibilityServiceDependencies(
            service = this,
            mainHandler = mainHandler,
            addLog = ::addLog,
            addDiagnosticLog = ::addDiagnosticLog,
            dp = ::dp,
            refreshViews = ::refreshViews
        )
    }
    private val monitorRepository get() = dependencies.monitorRepository
    private val diagnostics get() = dependencies.diagnostics
    private val inputOriginClassifier get() = dependencies.inputOriginClassifier
    private val touchInteractionMonitor get() = dependencies.touchInteractionMonitor
    private val monitorLogPresenter get() = dependencies.monitorLogPresenter
    private val targetAppReadinessController get() = dependencies.targetAppReadinessController
    private val runSessionCoordinator get() = dependencies.runSessionCoordinator
    private val accessibilityEventPipelineDelegate get() = dependencies.accessibilityEventPipelineDelegate
    private val accessibilityEventPipeline get() = dependencies.accessibilityEventPipeline
    private val accessibilityGateway get() = dependencies.accessibilityGateway
    private val gestureVisualizerDelegate get() = dependencies.gestureVisualizerDelegate
    private val gestureVisualizer get() = dependencies.gestureVisualizer
    private val gestureRuntimeDelegate get() = dependencies.gestureRuntimeDelegate
    private val gestureRuntime get() = dependencies.gestureRuntime
    private val overlayPort get() = dependencies.overlayPort
    private val globalNodeLayoutVisualizationUseCase get() = dependencies.globalNodeLayoutVisualizationUseCase
    private val momoSocialAdapterDelegate get() = dependencies.momoSocialAdapterDelegate
    private val momoSocialAdapter get() = dependencies.momoSocialAdapter
    private val unifiedAccessibilityEntry get() = dependencies.unifiedAccessibilityEntry
    private val monitorPreviewSchedulerDelegate get() = dependencies.monitorPreviewSchedulerDelegate
    private val monitorPreviewScheduler get() = dependencies.monitorPreviewScheduler
    private val gestureCalibrationController get() = dependencies.gestureCalibrationController
    private val serviceReceiverRegistryDelegate get() = dependencies.serviceReceiverRegistryDelegate
    private val serviceReceiverRegistry get() = dependencies.serviceReceiverRegistry
    private val serviceRecoveryCoordinatorDelegate get() = dependencies.serviceRecoveryCoordinatorDelegate
    private val serviceRecoveryCoordinator get() = dependencies.serviceRecoveryCoordinator
    private val activityRecoveryCoordinator get() = dependencies.activityRecoveryCoordinator

    private val accessibilityEventForwarder by lazy(LazyThreadSafetyMode.NONE) {
        AndroidAccessibilityEventForwarder(
            activeMode = runSessionCoordinator::activeMode,
            targetPackage = monitorRepository::targetPackage,
            isRunRequested = monitorRepository::isRunRequested,
            onLog = ::addLog,
            onGlobalTouch = { type, eventTimeMs, callbackUptimeMs, packageName, windowId ->
                touchInteractionMonitor.record(type, eventTimeMs, callbackUptimeMs, packageName, windowId)
                inputOriginClassifier.noteExpectedNavigationTouch(eventTimeMs)
            },
            onWindowTransition = ::handleAccessibilityWindowTransition,
            pipeline = accessibilityEventPipeline,
            currentRunGeneration = runSessionCoordinator::currentRunGeneration,
            currentWindowGeneration = accessibilityGateway::currentWindowGeneration,
            onFilteredWindowObservation = { sourcePackage ->
                // Freedom's own log/overlay refresh cannot wake the entry reader.
                if (sourcePackage != packageName) dependencies.requestIndependentPageObservation()
            }
        )
    }

    private val targetChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            runSessionCoordinator.onTargetPackageChanged("监听目标已更新")
            activityRecoveryCoordinator.stop()
            windowContextTracker.clearActivityClass()
            overlayPort.clearNodeBoundsHighlight()
            NodeHierarchyOverlay.clear()
            globalNodeLayoutVisualizationUseCase.clear()
            applyTargetPackageFilter()
            activityRecoveryCoordinator.ensureStarted()
            addLog("监听目标已更新：${monitorRepository.targetPackage()}；清除上一目标的节点快照")
        }
    }

    private val refreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // Only an explicit external refresh may reconcile or wake a runtime.
            if (intent?.action != MonitorActions.ACTION_REFRESH) return
            runSessionCoordinator.onExternalRefresh()
            applyTargetPackageFilter()
            if (!monitorRepository.isRunRequested()) {
                activityRecoveryCoordinator.stop()
                windowContextTracker.clearActivityClass()
            } else {
                activityRecoveryCoordinator.ensureStarted()
            }
        }
    }

    private val bootRecoveryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == MonitorActions.ACTION_BOOT_RECOVERY) {
                serviceRecoveryCoordinator.onBootRecoverySignal()
            }
        }
    }

    private val nodeBoundsHighlightReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                MonitorActions.ACTION_SHOW_GLOBAL_NODE_LAYOUT_BOUNDS -> handleGlobalNodeLayoutBoundsRequest()
                MonitorActions.ACTION_SHOW_GLOBAL_NODE_HIERARCHY -> handleGlobalNodeHierarchyRequest()
                MonitorActions.ACTION_CLEAR_GLOBAL_NODE_LAYOUT_BOUNDS -> {
                    globalNodeLayoutVisualizationUseCase.clear()
                    NodeHierarchyOverlay.clear()
                }
            }
        }
    }

    /** Platform receiver entry; the application use case owns the capture-and-draw flow. */
    private fun handleGlobalNodeLayoutBoundsRequest() {
        NodeHierarchyOverlay.clear()
        globalNodeLayoutVisualizationUseCase.show()
    }

    private fun handleGlobalNodeHierarchyRequest() {
        val snapshots = globalNodeLayoutVisualizationUseCase.snapshots()
        if (!NodeHierarchyOverlay.show(this, snapshots)) {
            addLog("节点层级视图未显示[NO_CACHED_SNAPSHOT]：请先从悬浮按钮执行全局节点可视化")
        } else {
            addLog("节点层级浮层已显示[DETACHED_SNAPSHOT]：windows=${snapshots.size}")
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceReceiverRegistry.register(
            targetChangedReceiver,
            IntentFilter(MonitorActions.ACTION_TARGET_CHANGED)
        )
        serviceReceiverRegistry.register(
            refreshReceiver,
            IntentFilter(MonitorActions.ACTION_REFRESH)
        )
        serviceReceiverRegistry.register(
            bootRecoveryReceiver,
            IntentFilter(MonitorActions.ACTION_BOOT_RECOVERY)
        )
        val nodeHighlightFilter = IntentFilter().apply {
            addAction(MonitorActions.ACTION_SHOW_GLOBAL_NODE_LAYOUT_BOUNDS)
            addAction(MonitorActions.ACTION_SHOW_GLOBAL_NODE_HIERARCHY)
            addAction(MonitorActions.ACTION_CLEAR_GLOBAL_NODE_LAYOUT_BOUNDS)
        }
        serviceReceiverRegistry.register(nodeBoundsHighlightReceiver, nodeHighlightFilter)
        val calibrationFilter = IntentFilter().apply {
            addAction(GestureCalibrationContract.ACTION_START_CALIBRATION)
            addAction(GestureCalibrationContract.ACTION_CANCEL_CALIBRATION)
        }
        serviceReceiverRegistry.register(gestureCalibrationController.receiver, calibrationFilter)
        // Subscribe to target observations before reconciling the run authorization.
        applyTargetPackageFilter()
        serviceRecoveryCoordinator.onServiceConnected()
        applyTargetPackageFilter()
        // Reacquire live Activity evidence even when Momo stays on the same page and
        // Android emits no new TYPE_WINDOW_STATE_CHANGED callback after reconnect.
        activityRecoveryCoordinator.restart()
        diagnostics.recordStructured(
            eventType = "accessibility_service_connected",
            category = RunLogCategory.LIFECYCLE,
            level = RunLogLevel.INFO,
            component = "FreedomAccessibilityService",
            message = "无障碍服务连接回调已完成运行时协调与事件订阅；服务连接不等同于业务任务就绪",
            packageName = packageName,
            activityClass = windowContextTracker.currentActivityClass(),
            currentState = "CONNECTED",
            result = "CONNECTED"
        )
        diagnostics.whenInitialized { initialized ->
            mainHandler.post {
                if (serviceReceiverRegistry.isRegistered(refreshReceiver)) {
                    if (initialized) {
                        // A persisted run is admitted only after startup diagnostics recovery.
                        runSessionCoordinator.onExternalRefresh()
                        applyTargetPackageFilter()
                    } else {
                        addLog("诊断启动恢复未完成；运行授权保持关闭，服务不派发业务动作")
                    }
                }
            }
        }
        addLog("无障碍服务已连接；按运行授权应用目标包名和事件类型订阅策略")
    }

    private fun applyTargetPackageFilter() {
        runCatching {
            val info = serviceInfo ?: return
            val targetPackage = monitorRepository.targetPackage()
            val activeMode = runSessionCoordinator.activeMode()
            val subscription = AndroidAccessibilitySubscriptionPolicy.forRunMode(
                targetPackage = targetPackage,
                fallbackPackage = packageName,
                runMode = activeMode,
                runRequested = monitorRepository.isRunRequested()
            )
            val signature = "${subscription.packageNames?.joinToString(",") ?: "<GLOBAL_FOR_BROWSE_TOUCH>"}|${subscription.eventTypes}"
            if (signature == lastAppliedSubscriptionSignature) return
            if (lastAppliedSubscriptionSignature != null) {
                touchInteractionMonitor.appendSummary("无障碍订阅切换")
            }

            // Never let a short-lived dispatch ledger entry cross a target/mode subscription change.
            inputOriginClassifier.clear()
            touchInteractionMonitor.reset("目标包名或运行模式订阅发生变化")
            addLog("输入来源账本[RESET]：目标包名或运行模式订阅发生变化；清理旧动作关联；旧版本持久化复核状态保留至显式新运行清理")

            info.eventTypes = subscription.eventTypes
            info.packageNames = subscription.packageNames?.toTypedArray()
            setServiceInfo(info)
            lastAppliedSubscriptionSignature = signature

            when (activeMode) {
                RunMode.NEARBY_BROWSE -> addLog("无障碍订阅：附近浏览；沿用目标应用及全局触摸边界")
                RunMode.ACCOUNT_BROWSE -> addLog(
                    "无障碍订阅：自动浏览；保留系统触摸开始/结束事件的 Android 兼容例外（packageNames=null）；" +
                        "回调入口先按目标包名过滤普通应用事件，非目标事件不读取 source、不进入归一化"
                )
                RunMode.AI_REPLY -> addLog(
                    "无障碍订阅：AI 回复；普通事件由服务回调严格限制在目标包名；" +
                        "额外接收系统全局触摸开始/结束事件用于用户优先权仲裁；不读取非目标应用节点"
                )
                null -> addLog(
                    if (monitorRepository.isRunRequested())
                        "无障碍订阅：统一页面观察待命；业务尚未分配；普通事件仍严格过滤目标包名"
                    else "无障碍订阅：空闲；仅订阅目标包名事件"
                )
            }
        }.onFailure {
            addLog("更新目标应用过滤器失败：${it.javaClass.simpleName}")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        accessibilityEventForwarder.accept(event)
    }

    private fun handleAccessibilityWindowTransition(event: AccessibilityEvent, activeMode: RunMode?) {
        // Preserve the existing transition ordering and attribution semantics. This callback is
        // owned by the forwarder boundary; the Service callback itself remains pure forwarding.
        val sourcePageGeneration = accessibilityGateway.currentWindowGeneration()
        accessibilityGateway.noteWindowTransition()
        windowContextTracker.invalidateRecoveredActivity()
        activityRecoveryCoordinator.onWindowTransition()
        overlayPort.clearNodeBoundsHighlight()
        NodeHierarchyOverlay.clear()
        if (globalNodeLayoutVisualizationUseCase.snapshots().isNotEmpty()) {
            globalNodeLayoutVisualizationUseCase.clear()
        }
        if (activeMode == RunMode.AI_REPLY) {
            val foregroundPackage = accessibilityGateway.observeForegroundWindowForReadiness()
            addLog("AI启动保护[FOREGROUND_OBSERVED]：activeWindowPackage=${foregroundPackage.ifBlank { "UNKNOWN" }}；targetPackage=${monitorRepository.targetPackage()}；静默窗口=5000ms")
        }
        targetAppReadinessController.invalidate("检测到窗口或Activity变化；必须重新确认目标应用和业务页面就绪", android.os.SystemClock.uptimeMillis())
        val isTargetWindowEvent = event.packageName?.toString() == monitorRepository.targetPackage()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED && isTargetWindowEvent) {
            if (pendingNavigationSourcePageGeneration == null || event.eventTime - pendingNavigationSourceAtUptimeMs > NAVIGATION_TRANSITION_EVENT_PAIR_MS) {
                pendingNavigationSourcePageGeneration = sourcePageGeneration
                pendingNavigationSourceAtUptimeMs = event.eventTime
            }
        }
        val pairedSource = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isTargetWindowEvent) {
            pendingNavigationSourcePageGeneration?.takeIf {
                event.eventTime >= pendingNavigationSourceAtUptimeMs && event.eventTime - pendingNavigationSourceAtUptimeMs <= NAVIGATION_TRANSITION_EVENT_PAIR_MS
            }
        } else null
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isTargetWindowEvent) {
            inputOriginClassifier.noteActivityTransition(
                packageName = monitorRepository.targetPackage(),
                targetActivityClass = event.className?.toString().orEmpty(),
                sourcePageGeneration = pairedSource ?: sourcePageGeneration,
                targetPageGeneration = accessibilityGateway.currentWindowGeneration(),
                targetWindowId = runCatching { event.windowId }.getOrDefault(-1),
                transitionAtUptimeMs = event.eventTime,
                runGeneration = runSessionCoordinator.currentRunGeneration(),
                intermediateWindow = activeMode == RunMode.NEARBY_BROWSE &&
                    isMomoDialogHWindowClass(event.className?.toString().orEmpty())
            )
            val attachedSelfNavigation = inputOriginClassifier.takeAttachedSelfNavigation()
            // Business-facing navigation attribution now crosses the same normalized entry.
            unifiedAccessibilityEntry.accept(
                UnifiedAccessibilityEvent.NavigationObservation(
                    activityClass = event.className?.toString().orEmpty(),
                    attachedSelfNavigation = attachedSelfNavigation
                )
            )
            pendingNavigationSourcePageGeneration = null
            pendingNavigationSourceAtUptimeMs = 0L
        }
        val currentPageGeneration = accessibilityGateway.currentWindowGeneration()
        if (gestureRuntimeDelegate.isInitialized()) {
            gestureRuntime.onPageTransition(currentPageGeneration, "accessibility_window_or_activity_transition")
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun addLog(message: String) {
        monitorLogPresenter.addLog(message)
        // Only unpaired legacy sample runs need a local JSONL fallback. Paired runs
        // reference the canonical diagnostics store; never initialize the adapter merely to log.
        if (momoSocialAdapterDelegate.isInitialized()) {
            runCatching { momoSocialAdapter.recordRuntimeLog(message) }
        }
    }

    private fun addDiagnosticLog(input: RunDiagnosticInput) {
        // One canonical event. The monitor is a bounded display projection; the sample
        // store accepts only the unpaired-run compatibility fallback.
        monitorRepository.addDiagnosticLog(input)
        monitorLogPresenter.refresh()
        if (momoSocialAdapterDelegate.isInitialized()) {
            runCatching { momoSocialAdapter.recordRuntimeLog(input.message) }
        }
    }

    private fun refreshViews() {
        monitorLogPresenter.refresh()
    }

    override fun onInterrupt() {
        activityRecoveryCoordinator.stop()
        windowContextTracker.discardPlatformRecoveryEvidence()
        diagnostics.recordStructured(
            eventType = "accessibility_service_interrupted",
            category = RunLogCategory.LIFECYCLE,
            level = RunLogLevel.WARN,
            component = "FreedomAccessibilityService",
            message = "系统调用 AccessibilityService.onInterrupt；该回调不等同于服务销毁或授权撤销",
            packageName = packageName,
            activityClass = windowContextTracker.currentActivityClass(),
            currentState = "INTERRUPTED",
            reason = "SYSTEM_INTERRUPT"
        )
        touchInteractionMonitor.appendSummary("AccessibilityService.onInterrupt", com.freedom.core.logging.RunLogCategory.LIFECYCLE)
        inputOriginClassifier.clear()
        pendingNavigationSourcePageGeneration = null
        pendingNavigationSourceAtUptimeMs = 0L
        targetAppReadinessController.invalidate(
            "无障碍服务中断；应用就绪状态失效",
            android.os.SystemClock.uptimeMillis()
        )
        MonitorOverlay.releaseAllObservationVisibility("AccessibilityService.onInterrupt")
        overlayPort.clearNodeBoundsHighlight()
        NodeHierarchyOverlay.clear()
        globalNodeLayoutVisualizationUseCase.clear()
        runSessionCoordinator.onAccessibilityServiceInterrupted(
            "无障碍服务被系统中断；请检查系统设置后重新启动"
        )
        addLog("无障碍服务被系统中断")
    }

    override fun onDestroy() {
        activityRecoveryCoordinator.stop()
        diagnostics.recordStructured(
            eventType = "accessibility_service_destroyed",
            category = RunLogCategory.LIFECYCLE,
            level = RunLogLevel.WARN,
            component = "FreedomAccessibilityService",
            message = "AccessibilityService.onDestroy 开始执行资源释放和运行时断开清理",
            packageName = packageName,
            activityClass = windowContextTracker.currentActivityClass(),
            currentState = "DESTROYING",
            reason = "SERVICE_DESTROY_CALLBACK"
        )
        touchInteractionMonitor.appendSummary("AccessibilityService.onDestroy", com.freedom.core.logging.RunLogCategory.LIFECYCLE)
        inputOriginClassifier.clear()
        pendingNavigationSourcePageGeneration = null
        pendingNavigationSourceAtUptimeMs = 0L
        targetAppReadinessController.invalidate(
            "无障碍服务销毁；应用就绪状态失效",
            android.os.SystemClock.uptimeMillis()
        )
        // Seal the route and release its lease before shutting down adapters and callbacks.
        runSessionCoordinator.onServiceDestroyed()
        dependencies.releaseIncidentScreenshotCapture()
        MonitorOverlay.releaseAllObservationVisibility("AccessibilityService.onDestroy")
        overlayPort.clearNodeBoundsHighlight()
        NodeHierarchyOverlay.clear()
        if (globalNodeLayoutVisualizationUseCase.snapshots().isNotEmpty()) {
            globalNodeLayoutVisualizationUseCase.clear()
        }
        if (monitorPreviewSchedulerDelegate.isInitialized()) monitorPreviewScheduler.cancel()
        if (momoSocialAdapterDelegate.isInitialized()) momoSocialAdapter.close()
        if (serviceRecoveryCoordinatorDelegate.isInitialized()) {
            serviceRecoveryCoordinator.onServiceDestroyed()
        }
        mainHandler.removeCallbacksAndMessages(null)
        if (accessibilityEventPipelineDelegate.isInitialized()) {
            accessibilityEventPipeline.resetDuplicateWindow()
        }
        if (serviceReceiverRegistryDelegate.isInitialized()) {
            serviceReceiverRegistry.unregisterAll()
        }
        gestureCalibrationController.onServiceDestroyed()
        if (gestureVisualizerDelegate.isInitialized()) gestureVisualizer.clear()
        super.onDestroy()
    }

    companion object {
        private const val NAVIGATION_TRANSITION_EVENT_PAIR_MS = 1_500L
        internal const val AI_CHAT_INSPECT_DEBOUNCE_MS = 300L
        internal const val AI_CHAT_REGION_DEBOUNCE_MS = 500L

    }
}
