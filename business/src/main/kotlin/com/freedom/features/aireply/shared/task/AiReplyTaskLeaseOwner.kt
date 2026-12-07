package com.freedom.features.aireply.shared.task

import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskExecutionController

/** The sole AI Reply adapter over the process task lease authority. */
internal class AiReplyTaskLeaseOwner(
    coordinator: TaskCoordinator?,
    currentRunGeneration: () -> Long,
    onLog: (String) -> Unit
) : AiReplyTaskLeasePort {
    private val delegate = TaskExecutionController(
        coordinator = coordinator,
        currentRunGeneration = currentRunGeneration,
        onLog = onLog
    )

    override fun beginRun(generation: Long) = delegate.beginRun(generation)
    override fun claim(taskId: String, reason: String): Boolean = delegate.claim(taskId, reason)
    override fun owns(taskId: String): Boolean = delegate.owns(taskId)
    override fun activeTaskId(): String? = delegate.activeTaskId()
    override fun release(taskId: String, reason: String): Boolean = delegate.release(taskId, reason)
    override fun releaseCurrent(reason: String) = delegate.releaseCurrent(reason)
    override fun reset(reason: String) = delegate.reset(reason)
}
