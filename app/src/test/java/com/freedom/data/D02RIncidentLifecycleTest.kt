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
        assertTrue(File(incident, "transaction.json").readText().contains("\"occurrences\":3"))
        store.observe(event(4, RunLogLevel.INFO, "RECOVERY_TRANSACTION_RESOLVED", "ACTIVE"), emptyList())
        store.observe(event(5, RunLogLevel.WARN), emptyList())
        // Same active transaction may merge; streak itself must reset and start
        // from one, never claiming another continuous failure on first retry.
        assertEquals(1L, store.stats.captured)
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
}
