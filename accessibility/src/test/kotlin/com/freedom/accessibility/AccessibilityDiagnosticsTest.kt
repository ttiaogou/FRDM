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
        var constructed = 0
        diagnostics.emit { constructed++; connected }
        assertEquals(0, constructed)
        diagnostics.install { error("observation failure") }
        diagnostics.emit { constructed++; connected }
        assertEquals(1, constructed)
        val recorded = mutableListOf<AccessibilityDiagnostic>()
        diagnostics.install { recorded.add(it) }
        diagnostics.emit { constructed++; connected }
        assertEquals(2, constructed)
        assertEquals(listOf(connected), recorded)

        var notifications = 0
        diagnostics.install(onConnectionChanged = { notifications++ })
        assertFalse(diagnostics.hasArchiveConsumer())
        diagnostics.emit(connectionTransition = true) { constructed++; connected }
        diagnostics.emit { constructed++; fact(AccessibilityDiagnosticKind.QUERY_REJECTED, ReadRejection.STALE) }
        diagnostics.emit(connectionTransition = true) { constructed++; fact(AccessibilityDiagnosticKind.DISCONNECTED) }
        assertEquals(2, constructed)
        assertEquals(2, notifications)

        diagnostics.install(onConnectionChanged = { error("presentation failure") }) { recorded += it }
        assertTrue(diagnostics.hasArchiveConsumer())
        diagnostics.emit(connectionTransition = true) { constructed++; connected }
        assertEquals(3, constructed)
        assertEquals(listOf(connected, connected), recorded)
        diagnostics.install(onConnectionChanged = { notifications++ }) { error("archive failure") }
        diagnostics.emit(connectionTransition = true) { constructed++; connected }
        assertEquals(3, notifications)
        assertEquals(4, constructed)
        diagnostics.emit(connectionTransition = true) { error("fact construction failure") }
        assertEquals(4, notifications)
    }

    @Test fun screenshotRejectionKeepsPurposeStageCodeAndTargetWithoutDeclaringIncident() {
        val diagnostics = AccessibilityDiagnostics()
        val scope = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget("com.example.target"), 2L, 3L, true, 4L)
        val recorded = mutableListOf<AccessibilityDiagnostic>()
        diagnostics.install { recorded += it }
        val rejection = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
            captureStage = CaptureStage.PLATFORM_CALLBACK, screenshotErrorCode = 6)
        assertSame(rejection, diagnostics.captureRejected(scope, CapturePurpose.BUSINESS, 9, rejection))
        val actual = recorded.single()
        assertEquals(AccessibilityDiagnosticKind.SCREENSHOT_REJECTED, actual.kind)
        assertEquals(CapturePurpose.BUSINESS, actual.capturePurpose)
        assertEquals(CaptureStage.PLATFORM_CALLBACK, actual.captureStage)
        assertEquals(6, actual.screenshotErrorCode)
        assertEquals(9, actual.requestedWindowId)
        assertEquals(rejection.reason, actual.reason)
        assertEquals(2L, actual.connectionGeneration)
        assertEquals(3L, actual.configurationGeneration)
        assertFalse(actual.faultConfirmed)
        val noTarget = AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW, captureStage = CaptureStage.TARGET_WINDOW)
        assertSame(noTarget, diagnostics.captureRejected(scope, CapturePurpose.FAULT_EVIDENCE, null, noTarget))
        assertNull(recorded.last().requestedWindowId)
        assertEquals(CaptureStage.TARGET_WINDOW, recorded.last().captureStage)
        diagnostics.install { error("observer unavailable") }
        assertSame(rejection, diagnostics.captureRejected(scope, CapturePurpose.FAULT_EVIDENCE, 9, rejection))
    }

    @Test fun repeatedReadFailuresAndPartialResultsKeepEveryAuthoritativeFact() {
        val diagnostics = AccessibilityDiagnostics()
        val recorded = mutableListOf<AccessibilityDiagnostic>()
        diagnostics.install { recorded.add(it) }
        repeat(65) {
            diagnostics.emit {
                fact(AccessibilityDiagnosticKind.QUERY_REJECTED, ReadRejection.STALE)
                    .copy(queryOperation = QueryOperation.ACTIVE_WINDOW.name, queryStage = QueryStage.WINDOW_RECHECK.name)
            }
        }
        repeat(65) {
            diagnostics.emit {
                fact(AccessibilityDiagnosticKind.QUERY_PARTIAL, ReadRejection.BUDGET_EXCEEDED)
                    .copy(queryOperation = QueryOperation.NODE_SNAPSHOT.name, queryStage = QueryStage.TREE_TRAVERSAL.name)
            }
        }
        assertEquals(130, recorded.size)
        assertTrue(recorded.all { it.count == 1L && it.connectionGeneration == 2L })
        assertEquals(65, recorded.count { it.kind == AccessibilityDiagnosticKind.QUERY_REJECTED && it.reason == ReadRejection.STALE })
        assertEquals(65, recorded.count { it.kind == AccessibilityDiagnosticKind.QUERY_PARTIAL && it.reason == ReadRejection.BUDGET_EXCEEDED })
        assertEquals(65, recorded.count { it.queryOperation == QueryOperation.ACTIVE_WINDOW.name && it.queryStage == QueryStage.WINDOW_RECHECK.name })
        assertEquals(65, recorded.count { it.queryOperation == QueryOperation.NODE_SNAPSHOT.name && it.queryStage == QueryStage.TREE_TRAVERSAL.name })
        assertTrue(recorded.none { it.faultConfirmed })
    }
}
