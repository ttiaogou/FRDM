package com.freedom.core.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class RunIncidentClassificationPolicyTest {
    private fun event(level: RunLogLevel, type: String, result: String? = null) =
        RunDiagnosticInput(type, level, RunLogCategory.TASK, "Test", "literal text", result = result)
            .toEvent("run", 1L, 10L, 10L)

    @Test fun separatesNormalRetryStormUnknownSevereAndCrashWithoutBusinessChanges() {
        val cases = listOf(
            Triple(event(RunLogLevel.INFO, "SUCCESS"), 1L, RunIncidentKind.NORMAL),
            Triple(event(RunLogLevel.WARN, "RETRY"), 1L, RunIncidentKind.RETRYABLE),
            Triple(event(RunLogLevel.WARN, "RETRY"), 3L, RunIncidentKind.CONTINUOUS_FAILURE),
            Triple(event(RunLogLevel.WARN, "PAGE_UNKNOWN"), 1L, RunIncidentKind.UNKNOWN),
            Triple(event(RunLogLevel.ERROR, "FAILED"), 1L, RunIncidentKind.SEVERE),
            Triple(event(RunLogLevel.FATAL, "FATAL"), 1L, RunIncidentKind.SEVERE),
            Triple(event(RunLogLevel.WARN, "previous_run_recovered_uncleanly"), 1L, RunIncidentKind.CRASH)
        )
        for ((input, count, expected) in cases) {
            assertEquals(expected, RunIncidentClassificationPolicy.classify(input, count).kind)
            assertEquals("DIAGNOSTIC_ONLY",
                RunIncidentClassificationPolicy.classify(input, count).evidenceReason)
        }
    }

    @Test fun producerInfoWithErrorWordsIsNeverReinterpreted() {
        val typed = RunDiagnosticInput("COMPLETED", RunLogLevel.INFO,
            RunLogCategory.TASK, "Task", "错误=0，失败=0，完成")
            .toEvent("run", 2L, 20L, 20L)
        assertEquals(RunIncidentKind.NORMAL, RunIncidentClassificationPolicy.classify(typed).kind)
        assertEquals(RunIncidentCaptureTier.NONE,
            RunIncidentClassificationPolicy.classify(typed).captureTier)
        assertEquals(RunIncidentCaptureTier.FULL,
            RunIncidentClassificationPolicy.classify(event(RunLogLevel.ERROR, "FAILED")).captureTier)
    }

    @Test fun signatureIsStableForSameCauseAndChangesForDifferentCause() {
        val first = event(RunLogLevel.WARN, "RETRY")
        val same = first.copy(sequence = 99L, timestampEpochMs = 999L, elapsedRealtimeMs = 999L)
        val different = event(RunLogLevel.WARN, "RETRY", result = "DIFFERENT")
        assertEquals(RunIncidentClassificationPolicy.signature(first),
            RunIncidentClassificationPolicy.signature(same))
        org.junit.Assert.assertNotEquals(RunIncidentClassificationPolicy.signature(first),
            RunIncidentClassificationPolicy.signature(different))
        assertEquals(64, RunIncidentClassificationPolicy.signature(first).value.length)
    }

    @Test fun lifecycleUsesOneTerminalAndMergeVocabulary() {
        val lifecycle = RunIncidentEvidencePolicy.Lifecycle
        assertTrue(lifecycle.isTerminal(RunIncidentEvidencePolicy.Outcome.UNRESOLVED))
        assertFalse(lifecycle.canMerge(RunIncidentEvidencePolicy.Outcome.UNRESOLVED))
        assertEquals(RunIncidentEvidencePolicy.Outcome.RECOVERING,
            lifecycle.advance(RunIncidentEvidencePolicy.Outcome.OPEN,
                RunIncidentEvidencePolicy.Outcome.RECOVERING))
        assertEquals(RunIncidentEvidencePolicy.Outcome.UNRESOLVED,
            lifecycle.advance(RunIncidentEvidencePolicy.Outcome.RECOVERING,
                RunIncidentEvidencePolicy.Outcome.UNRESOLVED))
    }
}
