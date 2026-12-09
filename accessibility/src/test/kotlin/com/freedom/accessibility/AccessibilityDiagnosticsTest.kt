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

    @Test fun repeatedReadFailuresAndPartialResultsKeepEveryAuthoritativeFact() {
        val diagnostics = AccessibilityDiagnostics()
        val recorded = mutableListOf<AccessibilityDiagnostic>()
        diagnostics.install { recorded.add(it) }
        repeat(65) { diagnostics.emit(fact(AccessibilityDiagnosticKind.QUERY_REJECTED, ReadRejection.STALE)
            .copy(queryOperation = QueryOperation.ACTIVE_WINDOW.name, queryStage = QueryStage.WINDOW_RECHECK.name)) }
        repeat(65) { diagnostics.emit(fact(AccessibilityDiagnosticKind.QUERY_PARTIAL, ReadRejection.BUDGET_EXCEEDED)
            .copy(queryOperation = QueryOperation.NODE_SNAPSHOT.name, queryStage = QueryStage.TREE_TRAVERSAL.name)) }
        assertEquals(130, recorded.size)
        assertTrue(recorded.all { it.count == 1L && it.connectionGeneration == 2L })
        assertEquals(65, recorded.count { it.kind == AccessibilityDiagnosticKind.QUERY_REJECTED && it.reason == ReadRejection.STALE })
        assertEquals(65, recorded.count { it.kind == AccessibilityDiagnosticKind.QUERY_PARTIAL && it.reason == ReadRejection.BUDGET_EXCEEDED })
        assertEquals(65, recorded.count { it.queryOperation == QueryOperation.ACTIVE_WINDOW.name && it.queryStage == QueryStage.WINDOW_RECHECK.name })
        assertEquals(65, recorded.count { it.queryOperation == QueryOperation.NODE_SNAPSHOT.name && it.queryStage == QueryStage.TREE_TRAVERSAL.name })
        assertTrue(recorded.none { it.faultConfirmed })
    }
}
