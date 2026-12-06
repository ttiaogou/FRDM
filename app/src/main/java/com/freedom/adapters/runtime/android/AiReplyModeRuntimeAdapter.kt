package com.freedom.adapters.runtime.android

import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.runtime.ModeRuntimePort
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.RunMode
import com.freedom.features.aireply.AiReplyObservationRuntime

/** 通过应用运行时契约封装 AI 页面观察能力。 */
internal class AiReplyModeRuntimeAdapter(
    private val runtime: () -> AiReplyObservationRuntime,
    private val onReadinessStarting: (RunMode, String) -> Unit = { _, _ -> },
    private val onReadinessInvalidated: (String) -> Unit = {},
    private val currentRunGeneration: () -> Long
) : ModeRuntimePort {
    override val mode: RunMode = RunMode.AI_REPLY

    // RunSessionCoordinator advances the generation before notifying a service
    // boundary. Only that replacement generation may resume the interrupted run.
    private var reconnectGeneration: Long? = null
    private var awaitingServiceReconnect: Boolean
        get() = reconnectGeneration == currentRunGeneration()
        set(value) { reconnectGeneration = if (value) currentRunGeneration() else null }

    override fun onRunStarted(taskId: String, retry: Boolean): Boolean {
        val resumeInterruptedRun = awaitingServiceReconnect
        if (!retry) {
            onReadinessStarting(mode, "AI Reply 页面运行时启动；等待目标应用正式就绪")
            if (!resumeInterruptedRun) awaitingServiceReconnect = false
            runtime().reset("开始新页面运行前清理", preservePendingRecovery = resumeInterruptedRun)
        }
        // Configuration/consent and archive admission remain mandatory.
        if (!runtime().preparePageSelectedStartup(taskId, resumeInterruptedRun)) return false
        awaitingServiceReconnect = false
        runtime().requestPageRouteObservation()
        return true
    }

    override fun onPageTaskChanged(session: PageRuntimeSessionState) {
        runtime().requestPageRouteObservation()
    }

    override fun pendingObservationDiagnostics(): String = runtime().pendingObservationDiagnostics()

    override fun onPageRecovered(taskId: String, isCurrent: () -> Boolean): Boolean {
        if (!isCurrent()) return false
        // The AI owner selects its current private/greeting checkpoint and preserves
        // protected send/gesture verification reads. No startup/reset or lease claim.
        return runtime().requestPageRouteObservation(recoveredTaskId = taskId)
    }

    override fun saveProgressBeforeExit(reason: String, serviceBoundary: Boolean) {
        runtime().persistTaskProgressBeforeExit(reason, serviceBoundary)
    }

    override fun onRunPaused(reason: String) {
        onReadinessInvalidated("AI Reply 页面任务暂停：$reason")
        awaitingServiceReconnect = false
        runtime().reset("页面任务暂停：$reason", preservePendingRecovery = false)
    }

    override fun onRunStopped(reason: String) {
        onReadinessInvalidated("AI Reply 已停止：$reason")
        awaitingServiceReconnect = false
        val activeRuntime = runtime()
        try {
            activeRuntime.reset("运行停止：$reason", preservePendingRecovery = false)
        } finally {
            activeRuntime.clearRecoverySchedulesAfterRunStop()
        }
    }

    override fun onAccessibilityServiceDisconnected() {
        onReadinessInvalidated("无障碍服务断开；目标应用就绪状态失效")
        awaitingServiceReconnect = true
        val activeRuntime = runtime()
        activeRuntime.persistCheckpointBeforeServiceInterruption("SERVICE_DISCONNECTED")
        activeRuntime.reset("无障碍服务断开连接")
    }

    override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = runtime().schedule(event)

    override fun onGlobalTouchEvent(event: AccessibilityEventEnvelope) = runtime().onGlobalTouchEvent(event)

    override fun onAccessibilityServiceInterrupted(reason: String) {
        onReadinessInvalidated("无障碍服务中断；目标应用就绪状态失效：$reason")
        awaitingServiceReconnect = true
        val activeRuntime = runtime()
        activeRuntime.persistCheckpointBeforeServiceInterruption("SERVICE_INTERRUPTED")
        activeRuntime.reset("无障碍服务中断：$reason")
    }

    override fun onServiceDestroyed() {
        onReadinessInvalidated("无障碍服务销毁；目标应用就绪状态失效")
        val activeRuntime = runtime()
        activeRuntime.persistCheckpointBeforeServiceInterruption("SERVICE_DESTROYED")
        activeRuntime.reset("无障碍服务销毁")
    }

}
