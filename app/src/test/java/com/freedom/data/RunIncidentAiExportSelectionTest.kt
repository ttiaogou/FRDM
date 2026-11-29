package com.freedom.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D02-F: pure filter semantics; exporting never grants a task/UI lease. */
class RunIncidentAiExportSelectionTest {
    @Test fun acceptsOnlyTheSelectedRunAndTimeWindow() {
        val selection = RunIncidentAiExport.Selection(
            runId = "run-42", sinceEpochMs = 100L, untilEpochMs = 200L)
        assertTrue(selection.matches("run-42", 100L, "task"))
        assertTrue(selection.matches("run-42", 200L, "task"))
        assertFalse(selection.matches("run-43", 150L, "task"))
        assertFalse(selection.matches("run-42", 99L, "task"))
        assertFalse(selection.matches("run-42", 201L, "task"))
    }

    @Test fun taskAndIncidentFilterMustBothMatch() {
        val selection = RunIncidentAiExport.Selection(
            taskId = "private", incidentId = "incident-27")
        assertTrue(selection.matches("run", 123L, "private", "incident-27"))
        assertFalse(selection.matches("run", 123L, "greetings", "incident-27"))
        assertFalse(selection.matches("run", 123L, "private", "incident-28"))
        assertFalse(selection.matches("run", 123L, "private"))
        assertTrue(RunIncidentAiExport.Selection().matches("run", 0L, null))
    }
}
