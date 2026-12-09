package com.freedom.accessibility.service

import com.freedom.accessibility.api.AccessibilityDiagnostic

/** Optional host adapter, not a log store or a second observation pipeline. */
internal class AccessibilityDiagnostics {
    @Volatile private var sink: ((AccessibilityDiagnostic) -> Unit)? = null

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

}
