package com.freedom.accessibility.service

import com.freedom.accessibility.api.AccessibilityDiagnostic
import com.freedom.accessibility.api.AccessibilityDiagnosticKind
import com.freedom.accessibility.api.ReadRejection
import java.util.concurrent.atomic.AtomicLongArray

/** Optional host adapter, not a log store or a second observation pipeline. */
internal class AccessibilityDiagnostics {
    @Volatile private var sink: ((AccessibilityDiagnostic) -> Unit)? = null
    private val readCounts = AtomicLongArray(ReadRejection.values().size * 2)

    fun install(sink: (AccessibilityDiagnostic) -> Unit) {
        this.sink = sink
    }

    fun emit(fact: AccessibilityDiagnostic) {
        try {
            sink?.invoke(fact)
        } catch (_: Exception) {
            // Observation failure must not alter platform operation or query results.
        }
    }

    /** Aggregate repeated read outcomes; never emit one record per high-frequency rejection. */
    fun readOutcome(fact: AccessibilityDiagnostic) {
        val reason = fact.reason ?: return
        val index = reason.ordinal * 2 + if (fact.kind == AccessibilityDiagnosticKind.QUERY_PARTIAL) 1 else 0
        val count = readCounts.incrementAndGet(index)
        if (count == 1L || count % 64L == 0L) emit(fact.copy(count = count))
    }
}
