package com.freedom.data

import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class D02RRecoveryNodeEvidenceTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun sameNodeStructureIsRetainedAfterExactRecoveryProof() {
        val dir = temp.newFolder()
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        val trigger = RunDiagnosticInput("RECOVERY_TRANSACTION_STARTED", RunLogLevel.WARN,
            RunLogCategory.TASK, "UnifiedRecovery", "start", taskId = "private",
            traceId = "recovery-1", windowId = 7, pageGeneration = 4)
        store.observe(trigger.toEvent("run", 1, 100, 100), emptyList())
        val window = WindowRef("com.immomo.momo", "Chat", 4, 7)
        val node = AccessibilityNodeSnapshot(NodePath(emptyList()), "android.view.View",
            "com.immomo.momo:id/container", null, null, ScreenRect(0, 0, 100, 100),
            true, true, false, false, false, false, false, false, false, false, 0)
        fun capture(at: Long, reason: String = "RECOVERY") = store.recordPageEvidence(
            "private", 1, reason, AccessibilityTreeSnapshot(
                window, listOf(node), 1, false, capturedAtEpochMs = at, windowId = 7))
        assertTrue(capture(101))
        val resolved = trigger.copy(eventType = "RECOVERY_TRANSACTION_RESOLVED",
            level = RunLogLevel.INFO, result = "ACTIVE")
        store.observe(resolved.copy(traceId = "another-recovery").toEvent("run", 2, 110, 110), emptyList())
        assertTrue(capture(111, "OTHER_TRACE"))
        store.observe(resolved.toEvent("run", 3, 120, 120), emptyList())
        assertTrue(capture(120, "SAME_TIMESTAMP"))
        assertTrue(capture(121))

        val byTimestamp = RunIncidentEvidenceStore.pageEvidenceFiles(dir).map {
            JSONObject(it.readText()).getJSONObject("evidence")
        }.associate { it.getLong("capturedAtEpochMs") to it.getString("phase") }
        assertEquals(mapOf(101L to "POST_TRIGGER", 111L to "POST_TRIGGER",
            120L to "POST_TRIGGER", 121L to "POST_RECOVERY"), byTimestamp)
    }
}
