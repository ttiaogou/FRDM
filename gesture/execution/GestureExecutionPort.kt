package com.freedom.core.accessibility.api

import com.freedom.gesture.api.GestureDispatchGuard

internal interface GestureExecutionPort : AutoCloseable {
    override fun close() = Unit

    fun dispatchGesture(
        spec: GestureSpec,
        listener: GestureResultListener,
        guard: GestureDispatchGuard,
        onPlatformDispatch: () -> Unit
    ): GestureSubmission
}
