package com.freedom.features.aireply.shared.task

/** Narrow lease contract implemented by the single AI Reply task-lease owner. */
internal interface AiReplyTaskLeasePort {
    fun beginRun(generation: Long)
    fun claim(taskId: String, reason: String): Boolean
    fun owns(taskId: String): Boolean
    fun activeTaskId(): String?
    fun release(taskId: String, reason: String): Boolean
    fun releaseCurrent(reason: String)
    fun reset(reason: String)
}
