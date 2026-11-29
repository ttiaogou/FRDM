package com.freedom.core.logging

import org.junit.Assert.assertEquals
import org.junit.Test

/** D02-R1: evidence-only UNKNOWN priority and producer severity are independent of business recovery. */
class D02RClassificationPriorityTest {
    private fun event(type: String, level: RunLogLevel, result: String? = null) =
        RunDiagnosticInput(type, level, RunLogCategory.TASK, "Producer", "safe-code",
            result = result).toEvent("run", 1L, 100L, 5L)

    @Test fun errorLevelUnknownRetainsUnknownEvidenceKind() {
        val unknown = RunIncidentClassificationPolicy.classify(event("PAGE_UNKNOWN", RunLogLevel.ERROR))
        assertEquals(RunIncidentKind.UNKNOWN, unknown.kind)
        assertEquals(RunIncidentCaptureTier.SUMMARY, unknown.captureTier)
    }

    @Test fun continuousWarningsCanBeEscalatedOnlyWithObservedConsecutiveCount() {
        assertEquals(RunIncidentKind.RETRYABLE,
            RunIncidentClassificationPolicy.classify(event("RETRY", RunLogLevel.WARN), 1).kind)
        assertEquals(RunIncidentKind.CONTINUOUS_FAILURE,
            RunIncidentClassificationPolicy.classify(event("RETRY", RunLogLevel.WARN), 3).kind)
        assertEquals(RunIncidentKind.NORMAL,
            RunIncidentClassificationPolicy.classify(event("FINISHED", RunLogLevel.INFO), 3).kind)
    }

    @Test fun nonCrashSevereAndVerifiedCrashRemainDistinct() {
        assertEquals(RunIncidentKind.SEVERE,
            RunIncidentClassificationPolicy.classify(event("FAILED", RunLogLevel.FATAL)).kind)
        assertEquals(RunIncidentKind.CRASH,
            RunIncidentClassificationPolicy.classify(event(
                "previous_run_recovered_uncleanly", RunLogLevel.WARN)).kind)
    }
}
