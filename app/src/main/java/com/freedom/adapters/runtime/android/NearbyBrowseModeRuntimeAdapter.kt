package com.freedom.adapters.runtime.android

import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.runtime.ModeRuntimePort
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.PageObservationSubscription
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskExecutionController
import com.freedom.features.nearbybrowse.NEARBY_BROWSE_TASK
import com.freedom.features.nearbybrowse.NearbyBrowseRuntime

internal class NearbyBrowseModeRuntimeAdapter(
    private val runtime: NearbyBrowseRuntime,
    private val observation: PageObservationCoordinator,
    taskCoordinator: TaskCoordinator,
    private val currentRunGeneration: () -> Long,
    private val onLog: (String) -> Unit
) : ModeRuntimePort {
    override val mode = RunMode.NEARBY_BROWSE
    private val execution = TaskExecutionController(taskCoordinator, currentRunGeneration, onLog)
    private var subscription: PageObservationSubscription? = null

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
                    if (generation == currentRunGeneration()) runtime.observe(generation)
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
        runtime.stop()
        execution.release(NEARBY_BROWSE_TASK, reason)
    }

    override fun onAccessibilityServiceConnected() = Unit
    override fun onAccessibilityServiceDisconnected() = onRunStopped("附近无障碍服务断开")
    override fun onAccessibilityServiceInterrupted(reason: String) = onRunStopped(reason)
    override fun onServiceDestroyed() = onRunStopped("附近无障碍服务销毁")
    override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
    override fun onExternalRefresh() { subscription?.requestSnapshot() }
}
