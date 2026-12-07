package com.freedom.features.aireply.shared.task

/** Shared yield result used by the private-messages and received-greetings parent flows. */
internal enum class AiReplyTaskYieldReason {
    TRAVERSAL_EXHAUSTED,
    SAFE_SESSION_BOUNDARY,
    DEFERRED_WORK;

    val hasNoImmediatelyRunnableWork: Boolean
        get() = this == TRAVERSAL_EXHAUSTED || this == DEFERRED_WORK
}
