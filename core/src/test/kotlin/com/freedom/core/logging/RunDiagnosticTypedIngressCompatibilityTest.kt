package com.freedom.core.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B3/B4: typed severity is producer-owned; legacy inference stays legacy-only. */
class RunDiagnosticTypedIngressCompatibilityTest {
    @Test
    fun typedSuccessWithFailureWordsStaysInfoAndCarriesExplicitProvenance() {
        val input = RunDiagnosticInput(
            eventType = "reply_finished", level = RunLogLevel.INFO,
            category = RunLogCategory.TASK, component = "AiReply",
            message = "失败=0；错误=0；发送已确认",
            taskId = "TASK_9", traceId = "TRACE_9", actionId = "ACTION_9",
            requestGeneration = 42L, windowId = 7, packageName = "test.pkg",
            activityClass = "ChatActivity", pageGeneration = 100L,
            result = "SUCCESS", reason = "NONE"
        )
        val event = input.toEvent("RUN_9", 19L, 1000L, 200L)
        assertEquals(RunLogLevel.INFO, event.level)
        assertEquals(RunLogSeveritySource.PRODUCER_DECLARED, event.severitySource)
        assertEquals("reply_finished", event.eventType)
        assertEquals(RunLogCategory.TASK, event.category)
        assertEquals("TASK_9", event.taskId)
        assertEquals("TRACE_9", event.traceId)
        assertEquals("ACTION_9", event.actionId)
        assertEquals(42L, event.requestGeneration)
        assertEquals(7, event.windowId)
        assertEquals(100L, event.pageGeneration)
        assertEquals("SUCCESS", event.result)
        assertEquals("NONE", event.reason)
        assertEquals(19L, event.sequence)
        assertEquals(1000L, event.timestampEpochMs)
        assertEquals(200L, event.elapsedRealtimeMs)
        assertTrue(event.eventId.isNotBlank())
    }

    @Test
    fun typedWarningsAndErrorsIgnoreTextSentimentAndKeepSeparateErrorDetail() {
        val warning = RunDiagnosticInput(
            eventType = "lookup_retry", level = RunLogLevel.WARN,
            category = RunLogCategory.NAVIGATION, component = "Route",
            message = "successful callback; awaiting verification"
        ).toEvent("RUN", 1L, 1L, 1L)
        assertEquals(RunLogLevel.WARN, warning.level)
        assertEquals(RunLogSeveritySource.PRODUCER_DECLARED, warning.severitySource)

        val error = RunDiagnosticInput(
            eventType = "fatal_callback", level = RunLogLevel.ERROR,
            category = RunLogCategory.ERROR, component = "Gateway",
            message = "callback returned ok", errorType = "RuntimeException",
            errorDetail = "cause: trace-marker"
        ).toEvent("RUN", 2L, 2L, 2L)
        assertEquals(RunLogLevel.ERROR, error.level)
        assertEquals(RunLogSeveritySource.PRODUCER_DECLARED, error.severitySource)
        assertEquals("RuntimeException", error.errorType)
        assertEquals("cause: trace-marker", error.errorDetail)
        assertEquals("callback returned ok", error.message)
    }

    @Test
    fun typedFallbackIdentityAndRedactionRetainOriginalContract() {
        val event = RunDiagnosticInput(
            eventType = "input", level = RunLogLevel.INFO,
            category = RunLogCategory.INPUT, component = "Producer",
            message = "contactName=Alice; eventText=hello",
            reason = "displayName=Bob"
        ).toEvent("RUN", 5L, 1L, 2L)
        assertEquals("UNKNOWN", event.taskId)
        assertEquals("RUN", event.traceId)
        assertFalse(event.message.contains("Alice"))
        assertFalse(event.message.contains("hello"))
        assertFalse(event.reason.orEmpty().contains("Bob"))
        assertTrue(event.message.contains("<REDACTED>"))
    }

    @Test
    fun legacyStringInferenceStillDeclaresItsTrueSource() {
        val legacy = RunLogBudgetPolicy.toEvent(
            message = "13:28:49.314 收到招呼只读 OCR 采集：样本=1；读取状态=SUCCESS；消息行=1；" +
                "OCR目标=1；已识别=1；失败=0；截断=false；唯一身份=已验证",
            runId = "RUN_LEGACY", sequence = 11L,
            timestampEpochMs = 100L, elapsedRealtimeMs = 99L
        )
        assertEquals(RunLogSeveritySource.LEGACY_INFERRED, legacy.severitySource)
        assertEquals(RunLogLevel.INFO, legacy.level)
        assertEquals("RUN_LEGACY", legacy.runId)
        assertEquals(11L, legacy.sequence)
    }
}
