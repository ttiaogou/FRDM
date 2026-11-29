package com.freedom.data

import com.freedom.core.logging.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** D02-R1/R2/R4: actual store and file evidence, no replacement task owner. */
class D02RIncidentLifecycleTest {
    @get:Rule val folder = TemporaryFolder()

    private fun event(seq: Long, level: RunLogLevel, kind: String = "RETRY",
                      result: String? = null) = RunDiagnosticInput(
        eventType = kind, level = level, category = RunLogCategory.TASK,
        component = "State", message = "safe", taskId = "private",
        traceId = "same_trace", reason = "SAME_CAUSE", result = result
    ).toEvent("run", seq, 1_000L + seq * 100L, seq * 100L)

    @Test fun repeatedSameFailureEscalatesWithinOneIncidentAndResetsAfterProof() {
        val dir = folder.newFolder()
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        store.observe(event(1, RunLogLevel.WARN), emptyList())
        store.observe(event(2, RunLogLevel.WARN), emptyList())
        store.observe(event(3, RunLogLevel.WARN), emptyList())
        val incident = File(dir, "incidents/incident-1")
        assertTrue(incident.isDirectory)
        assertEquals(1L, store.stats.captured)
        assertEquals(2L, store.stats.merged)
        assertTrue(File(incident, "change_evidence.json").isFile)
        assertTrue(File(incident, "change_evidence.json").readText().contains("LEVEL_OR_STREAK_CHANGE"))
        assertTrue(File(incident, "change_evidence.json").readText().contains("\"consecutiveFailures\":3"))
        assertTrue(File(incident, "capture.json").readText().contains("\"incidentSignature\":\""))
        assertTrue(File(incident, "transaction.json").readText().contains("\"occurrences\":3"))
        assertTrue(File(incident, "transaction.json").readText().contains("\"consecutiveFailures\":3"))
        assertTrue(store.stats.triggerBytes > 0)
        assertEquals(1L, store.stats.activeCaptures)
        // A recovery-looking event from another producer is not terminal proof
        // for the State/RETRY transaction, even when its trace and task match.
        store.observe(event(4, RunLogLevel.INFO, "RECOVERY_TRANSACTION_RESOLVED", "ACTIVE"), emptyList())
        assertEquals(RunIncidentEvidencePolicy.Outcome.OPEN,
            RunIncidentEvidenceStore.transactionState(incident))
        store.observe(event(5, RunLogLevel.WARN), emptyList())
        // The same State/RETRY transaction still merges while the bounded
        // evidence window remains open; unrelated success never resets its streak.
        assertEquals(1L, store.stats.captured)
        assertEquals(3L, store.stats.merged)
        assertEquals(1L, store.stats.activeCaptures)
        assertTrue(File(incident, "transaction.json").readText().contains("\"consecutiveFailures\":4"))
        // Capture-window expiry is independent from authoritative resolution.
        store.expireAt(30_101L)
        assertEquals(0L, store.stats.activeCaptures)
        assertTrue(File(incident, "capture_end.json").readText().contains("WINDOW_ELAPSED_TIMER"))
        assertEquals(RunIncidentEvidencePolicy.Outcome.OPEN,
            RunIncidentEvidenceStore.transactionState(incident))
    }

    @Test fun opensCaptureThenExpiresWithoutNextBusinessEvent() {
        val dir = folder.newFolder()
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        store.observe(event(1, RunLogLevel.WARN), emptyList())
        assertTrue(store.nextExpiryDelayMillis(100L) != null)
        store.expireAt(31_000L)
        val end = File(dir, "incidents/incident-1/capture_end.json")
        assertTrue(end.isFile)
        assertTrue(end.readText().contains("WINDOW_ELAPSED_TIMER"))
        assertEquals(null, store.nextExpiryDelayMillis(31_000L))
    }

    @Test fun boundedCaptureAndUnrelatedNormalEventNeverBecomeBusinessRecoveryProof() {
        val dir = folder.newFolder()
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        store.observe(event(1, RunLogLevel.WARN), emptyList())
        store.observe(event(2, RunLogLevel.INFO, "ORDINARY_LOG"), emptyList())
        store.finish()
        assertTrue(File(dir, "incidents/incident-1/capture_end.json").isFile)
        assertFalse(File(dir, "incidents/incident-1/transaction.json").readText().contains("\"state\":\"RESOLVED\""))
    }

    @Test fun interleavedTransactionsAndUnrelatedSuccessDoNotEraseFailureStreak() {
        val dir = folder.newFolder()
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        store.observe(event(1, RunLogLevel.WARN), emptyList())
        store.observe(event(2, RunLogLevel.WARN).copy(taskId = "other"), emptyList())
        store.observe(event(3, RunLogLevel.INFO, result = "SUCCEEDED").copy(taskId = "other"), emptyList())
        store.observe(event(4, RunLogLevel.WARN), emptyList())
        store.observe(event(5, RunLogLevel.WARN), emptyList())
        val change = File(dir, "incidents/incident-1/change_evidence.json")
        assertTrue(change.isFile)
        assertTrue(change.readText().contains("CONTINUOUS_FAILURE"))
        assertFalse(File(dir, "incidents/incident-2/change_evidence.json").exists())
    }

    @Test fun exactRecoveryTerminalClearsOnlyItsOwnStreakAndNewIncidentStartsAtOne() {
        val dir = folder.newFolder()
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        fun recovery(seq: Long, type: String, result: String, level: RunLogLevel) =
            event(seq, level, type, result).copy(component = "UnifiedRecovery", requestGeneration = 7L)
        store.observe(recovery(1, "RECOVERY_TRANSACTION_PROGRESS", "RECOVERING", RunLogLevel.WARN), emptyList())
        store.observe(recovery(2, "RECOVERY_TRANSACTION_PROGRESS", "RECOVERING", RunLogLevel.WARN), emptyList())
        store.observe(recovery(3, "RECOVERY_TRANSACTION_RESOLVED", "ACTIVE", RunLogLevel.INFO), emptyList())
        store.observe(recovery(4, "RECOVERY_TRANSACTION_PROGRESS", "RECOVERING", RunLogLevel.WARN), emptyList())
        val next = File(dir, "incidents/incident-4/capture.json")
        assertTrue(next.isFile)
        assertTrue(next.readText().contains("\"consecutiveFailures\":1"))
        assertFalse(File(dir, "incidents/incident-4/change_evidence.json").exists())
    }

}
