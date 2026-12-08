package com.freedom.accessibility

import com.freedom.accessibility.api.*
import com.freedom.accessibility.service.AccessibilityDiagnostics
import org.junit.Assert.*
import org.junit.Test

class AccessibilityDiagnosticsTest {
    private fun fact(kind: AccessibilityDiagnosticKind, reason: ReadRejection? = null) =
        AccessibilityDiagnostic(kind, 2L, 3L, reason)

    @Test fun missingOrFailingObservationSinkDoesNotInterruptPlatformFacts() {
        val diagnostics = AccessibilityDiagnostics()
        val connected = fact(AccessibilityDiagnosticKind.CONNECTED)
        diagnostics.emit(connected)
        diagnostics.install { error("observation failure") }
        diagnostics.emit(connected)
        val recorded = mutableListOf<AccessibilityDiagnostic>()
        diagnostics.install { recorded.add(it) }
        diagnostics.emit(connected)
        assertEquals(listOf(connected), recorded)
    }

    @Test fun repeatedReadFailuresAndPartialResultsAggregateIndependently() {
        val diagnostics = AccessibilityDiagnostics()
        val recorded = mutableListOf<AccessibilityDiagnostic>()
        diagnostics.install { recorded.add(it) }
        repeat(65) { diagnostics.readOutcome(fact(AccessibilityDiagnosticKind.QUERY_REJECTED, ReadRejection.STALE)) }
        repeat(65) { diagnostics.readOutcome(fact(AccessibilityDiagnosticKind.QUERY_PARTIAL, ReadRejection.BUDGET_EXCEEDED)) }
        assertEquals(listOf(1L, 64L, 1L, 64L), recorded.map { it.count })
        assertEquals(listOf(AccessibilityDiagnosticKind.QUERY_REJECTED, AccessibilityDiagnosticKind.QUERY_REJECTED,
            AccessibilityDiagnosticKind.QUERY_PARTIAL, AccessibilityDiagnosticKind.QUERY_PARTIAL), recorded.map { it.kind })
        assertEquals(listOf(2L, 2L, 2L, 2L), recorded.map { it.connectionGeneration })
    }
}
