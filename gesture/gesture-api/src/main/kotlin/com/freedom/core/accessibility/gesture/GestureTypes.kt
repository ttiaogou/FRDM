package com.freedom.core.accessibility.gesture

import com.freedom.core.accessibility.api.ActionDispatchFact

/** Semantic label for the screen gesture; it never changes the supplied physical path. */
enum class GestureKind {
    TAP,
    DOUBLE_TAP,
    LONG_PRESS,
    SWIPE,
    DRAG,
    CUSTOM
}

enum class GestureExecutionStatus(val dispatchFact: ActionDispatchFact) {
    COMPLETED(ActionDispatchFact.COMPLETED),
    CANCELLED(ActionDispatchFact.UNKNOWN),
    REJECTED(ActionDispatchFact.UNKNOWN),
    FAILED(ActionDispatchFact.UNKNOWN),
    /** Positive pre-platform non-dispatch proof. It is not a business or retry authorization. */
    DEFERRED(ActionDispatchFact.NOT_DISPATCHED)
}

data class GestureExecutionResult(
    val commandId: String,
    val status: GestureExecutionStatus,
    val reason: String = ""
) {
    val dispatchFact: ActionDispatchFact get() = status.dispatchFact
}

fun interface GestureExecutionListener {
    /** Single terminal result; a completion is not proof of the business destination. */
    fun onResult(result: GestureExecutionResult)

    /** Read-only business target proof, evaluated at the first actual platform dispatch.
     * Default preserves existing commands without a mutable business target. */
    fun isDispatchTargetCurrent(commandId: String): Boolean = true

    /**
     * Platform call attempt time in the Android uptime clock domain; not platform acceptance. Queueing, visualization and
     * pre-dispatch delays are deliberately excluded from event-feedback deadlines.
     */
    fun onDispatched(commandId: String, dispatchedAtUptimeMs: Long) = Unit
}
