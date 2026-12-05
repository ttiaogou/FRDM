package com.freedom.application.runtime

import com.freedom.core.runtime.RunStateRepository

/**
 * Application command boundary used by UI surfaces to request a run-state change.
 * Runtime lifecycle and event distribution remain exclusively owned by RunSessionCoordinator
 * inside the active AccessibilityService composition root.
 */
class RunSessionCommandUseCase(
    private val state: RunStateRepository,
    private val onDiagnostic: (String) -> Unit = {}
) {
    /** Authorize unified page observation, without selecting or persisting a business runtime. */
    @Synchronized
    fun requestStart(): Boolean {
        if (state.isRunRequested()) return false
        return state.setRunRequested(true)
    }

    /** Clear persisted run intent; the service coordinator stops the active runtime on refresh. */
    @Synchronized
    fun requestStop(): Boolean {
        val wasRequested = state.isRunRequested()
        runCatching {
            onDiagnostic(
                "运行请求停止[REQUESTED]：source=RunSessionCommandUseCase.requestStop；" +
                    "previousRunRequested=$wasRequested"
            )
        }
        val persisted = runCatching { state.setRunRequested(false) }.getOrDefault(false)
        if (!persisted) runCatching {
            onDiagnostic(
                "运行请求停止[NOT_DURABLE]：当前进程按撤权处理且停止清理继续；磁盘授权未确认，若此时进程异常退出，旧磁盘授权可能在重启时恢复"
            )
        }
        return persisted
    }
}
