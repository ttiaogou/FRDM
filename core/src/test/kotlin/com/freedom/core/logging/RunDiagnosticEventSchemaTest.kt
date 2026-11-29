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
        assertEquals("reply_complete", event.eventType)
        assertEquals(7L, event.sequence)
        assertFalse(event.eventId.isBlank())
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
