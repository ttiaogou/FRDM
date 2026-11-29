package com.freedom.core.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B1: freeze the existing event v2 names, ordering, and declared-level contract. */
class RunDiagnosticEventSchemaTest {
    @Test
    fun v2FieldNamesAndOrderRemainCompatibleWithPersistedJsonl() {
        assertEquals(2, RunDiagnosticEventSchema.CURRENT_VERSION)
        assertEquals(1, RunDiagnosticEventSchema.LEGACY_VERSION)
        assertEquals(
            listOf(
                "schemaVersion", "sequence", "eventId", "runId", "taskId", "traceId",
                "processSessionId", "observationId", "captureId", "requestId", "parentEventId", "incidentId",
                "evidencePhase", "capturedAtEpochMs", "captureDelayMs", "windowGeneration",
                "evidenceTruncated", "evidenceMissingReason",
                "timestampEpochMs", "elapsedRealtimeMs", "level", "category", "component",
                "eventType", "message", "actionId", "windowId", "packageName", "activityClass",
                "pageGeneration", "inputOrigin", "inputOriginEvidence", "viewId", "previousState",
                "currentState", "result", "reason", "errorType", "severitySource", "requestGeneration"
            ),
            RunDiagnosticEventSchema.FIELD_NAMES
        )
        assertEquals(
            RunDiagnosticEventSchema.FIELD_NAMES.size,
            RunDiagnosticEventSchema.FIELD_NAMES.toSet().size
        )
    }

    @Test
    fun typedProducerLevelAndIdentityProvenanceAreNotInferredFromMessage() {
        val input = RunDiagnosticInput(
            eventType = "reply_complete",
            level = RunLogLevel.INFO,
            category = RunLogCategory.TASK,
            component = "Reply",
            message = "失败=0；已完成",
            taskId = "TASK_B1",
            actionId = "ACTION_B1"
        )
        val event = input.toEvent("RUN_B1", 7, 100L, 200L)
        assertEquals(RunLogLevel.INFO, event.level)
        assertEquals(RunLogSeveritySource.PRODUCER_DECLARED, event.severitySource)
        assertEquals("TASK_B1", event.taskId)
        assertEquals("ACTION_B1", event.traceId)
        assertEquals("RUN_B1", event.processSessionId)
        assertEquals("ACTION_B1", event.observationId)
        assertEquals("ACTION_B1", event.captureId)
        assertEquals(null, event.parentEventId)
        assertEquals(null, event.evidencePhase)
        assertEquals("reply_complete", event.eventType)
        assertEquals(7L, event.sequence)
        assertFalse(event.eventId.isBlank())
    }

    @Test
    fun explicitObservationContextIsPreservedAcrossEventCreation() {
        val event = RunDiagnosticInput(
            eventType = "capture_complete",
            level = RunLogLevel.INFO,
            category = RunLogCategory.COLLECTION,
            component = "Capture",
            message = "captured",
            observationId = "observation-1",
            captureId = "capture-1",
            requestId = "request-1",
            parentEventId = "event-0",
            incidentId = "incident-1"
            ,evidencePhase = EvidencePhase.AT_TRIGGER
            ,capturedAtEpochMs = 101L
            ,captureDelayMs = 1L
            ,windowGeneration = 7L
            ,evidenceTruncated = false
            ,evidenceMissingReason = null
        ).toEvent("RUN_B1", 9, 100L, 200L, processSessionId = "process-1")
        assertEquals("process-1", event.processSessionId)
        assertEquals("observation-1", event.observationId)
        assertEquals("capture-1", event.captureId)
        assertEquals("request-1", event.requestId)
        assertEquals("event-0", event.parentEventId)
        assertEquals("incident-1", event.incidentId)
        assertEquals(EvidencePhase.AT_TRIGGER, event.evidencePhase)
        assertEquals(101L, event.capturedAtEpochMs)
        assertEquals(1L, event.captureDelayMs)
        assertEquals(7L, event.windowGeneration)
        assertEquals(false, event.evidenceTruncated)
    }

    @Test
    fun legacyStringLogsRetainTheirExistingClassificationProvenance() {
        val event = RunLogBudgetPolicy.toEvent(
            message = "任务完成",
            runId = "RUN_B1",
            sequence = 8,
            timestampEpochMs = 101L,
            elapsedRealtimeMs = 201L
        )
        assertEquals(RunLogSeveritySource.LEGACY_INFERRED, event.severitySource)
        assertEquals("RUN_B1", event.runId)
        assertTrue(event.eventId.isNotBlank())
    }
}
