package com.freedom.core.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M01FAvatarRetryDiagnosticsTest {
    private val retry = "AI 联系人身份采集失败：LEFT_AVATAR_TARGET_INVALID；不可见或边界为空"

    private fun event(message: String) =
        RunLogBudgetPolicy.toEvent(message, "run", 1L, 100L, 100L)

    @Test
    fun temporaryAvatarVisibilityIsRetainedAsObservationNotIncident() {
        for (message in listOf(retry, "12:34:56.789 $retry")) {
            val observed = event(message)
            assertEquals(RunLogLevel.INFO, observed.level)
            assertEquals(RunLogSeveritySource.LEGACY_INFERRED, observed.severitySource)
            assertFalse(RunDiagnosticAnalyzer.isRuntimeFailureEvent(observed))
            assertNull(RunIncidentEvidencePolicy.triggerLevel(observed))
        }
    }

    @Test
    fun realFailureAndExplicitSeverityAreNotSuppressed() {
        for (message in listOf(
            "$retry；exception=IllegalStateException",
            "$retry；TIMEOUT",
            "AI 联系人身份采集失败：IDENTITY_CAPTURE_INTERFACE_EXCEPTION"
        )) {
            val observed = event(message)
            assertEquals(RunLogLevel.ERROR, observed.level)
            assertTrue(RunDiagnosticAnalyzer.isRuntimeFailureEvent(observed))
            assertEquals(RunLogLevel.ERROR, RunIncidentEvidencePolicy.triggerLevel(observed))
        }
        val explicit = event(retry).copy(
            level = RunLogLevel.ERROR,
            severitySource = RunLogSeveritySource.PRODUCER_DECLARED
        )
        assertTrue(RunDiagnosticAnalyzer.isRuntimeFailureEvent(explicit))
        assertEquals(RunLogLevel.ERROR, RunIncidentEvidencePolicy.triggerLevel(explicit))
    }
}
