package com.freedom.core.accessibility.api

/** Runtime-facing platform SPI. Business features must never depend on or invoke this port. */
interface GestureExecutionPort {
    /**
     * The dispatcher must preserve request identity, recheck the read-only dispatch guard, and
     * invoke [onPlatformDispatch] only at the actual platform boundary. Queue acceptance alone
     * is not evidence that a platform gesture was attempted.
     */
    fun dispatchGesture(
        spec: GestureSpec,
        listener: GestureResultListener,
        commandId: String?,
        canDispatch: () -> Boolean,
        onPlatformDispatch: () -> Unit
    ): GestureSubmission
}
