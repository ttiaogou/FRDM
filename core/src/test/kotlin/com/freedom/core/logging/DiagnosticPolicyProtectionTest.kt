package com.freedom.core.logging

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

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

class NodeTreeCaptureBudgetPolicyTest {
    @Test
    fun standardSnapshotsCannotConsumeReservedKeyPageCapacity() {
        assertEquals(
            NodeTreeCaptureAdmission.STANDARD_QUOTA_REACHED,
            NodeTreeCaptureBudgetPolicy.evaluate(
                priority = NodeTreeCapturePriority.STANDARD,
                totalCaptured = RunLogBudgetPolicy.MAX_SAMPLE_STANDARD_NODE_TREE_SAMPLES,
                standardCaptured = RunLogBudgetPolicy.MAX_SAMPLE_STANDARD_NODE_TREE_SAMPLES
            )
        )
    }

    @Test
    fun keyPagesRemainAdmissibleAfterStandardQuotaIsReached() {
        assertEquals(
            NodeTreeCaptureAdmission.ALLOWED,
            NodeTreeCaptureBudgetPolicy.evaluate(
                priority = NodeTreeCapturePriority.KEY_PAGE,
                totalCaptured = RunLogBudgetPolicy.MAX_SAMPLE_STANDARD_NODE_TREE_SAMPLES,
                standardCaptured = RunLogBudgetPolicy.MAX_SAMPLE_STANDARD_NODE_TREE_SAMPLES
            )
        )
    }

    @Test
    fun keyPagesCanUseRemainingCapacityUntilGlobalLimit() {
        assertEquals(
            NodeTreeCaptureAdmission.ALLOWED,
            NodeTreeCaptureBudgetPolicy.evaluate(
                priority = NodeTreeCapturePriority.KEY_PAGE,
                totalCaptured = RunLogBudgetPolicy.MAX_SAMPLE_NODE_TREE_SAMPLES - 1,
                standardCaptured = RunLogBudgetPolicy.MAX_SAMPLE_STANDARD_NODE_TREE_SAMPLES
            )
        )
        assertEquals(
            NodeTreeCaptureAdmission.TOTAL_LIMIT_REACHED,
            NodeTreeCaptureBudgetPolicy.evaluate(
                priority = NodeTreeCapturePriority.KEY_PAGE,
                totalCaptured = RunLogBudgetPolicy.MAX_SAMPLE_NODE_TREE_SAMPLES,
                standardCaptured = RunLogBudgetPolicy.MAX_SAMPLE_STANDARD_NODE_TREE_SAMPLES
            )
        )
    }

    @Test
    fun globalLimitAlsoRejectsStandardSnapshots() {
        assertEquals(
            NodeTreeCaptureAdmission.TOTAL_LIMIT_REACHED,
            NodeTreeCaptureBudgetPolicy.evaluate(
                priority = NodeTreeCapturePriority.STANDARD,
                totalCaptured = RunLogBudgetPolicy.MAX_SAMPLE_NODE_TREE_SAMPLES,
                standardCaptured = 0
            )
        )
    }
}

class RunDiagnosticAnalyzerTest {
    @Test
    fun successfulOcrSummaryDoesNotCreateRuntimeErrorsPresentIssue() {
        val message = "13:28:49.314 收到招呼只读 OCR 采集：样本=1；读取状态=SUCCESS；" +
            "消息行=1；OCR目标=1；已识别=1；失败=0；截断=false；唯一身份=已验证；" +
            "未调用 AI 消息回调，不输入、不发送"
        val persistedEvent = RunLogBudgetPolicy.toEvent(
            message = message,
            runId = "RUN_OCR_SUCCESS",
            sequence = 1,
            timestampEpochMs = 1,
            elapsedRealtimeMs = 1
        )
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_OCR_SUCCESS",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 2,
            events = listOf(persistedEvent),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1)
        )

        assertEquals(RunLogLevel.INFO, persistedEvent.level)
        assertEquals(0L, report.counters.errorEvents)
        assertTrue(report.issues.none { it.code == "RUNTIME_ERRORS_PRESENT" })
        assertTrue(report.issues.none { it.code == "RUNTIME_WARNINGS_PRESENT" })
    }

    @Test
    fun identifiesPossibleCrossPageActionTraceGapWithoutClaimingConfirmedCause() {
        val events = listOf(
            event(1, 10_000, "tap", "点击动作已提交；actionId=ACTION_1" , actionId = "ACTION_1"),
            event(2, 12_000, "input", "输入来源分类：origin=UNKNOWN；evidence=NO_MATCHING_FREEDOM_ACTION")
        )
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_1",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 15_000,
            events = events,
            counters = RunDiagnosticCounters(acceptedEvents = 2, writtenEvents = 2)
        )

        val issue = report.issues.first { it.code == "POSSIBLE_CROSS_PAGE_ACTION_TRACE_GAP" }
        assertTrue(issue.description.contains("不能仅据此确认因果"))
        assertTrue(issue.evidenceSequences.containsAll(listOf(1L, 2L)))
    }

    @Test
    fun reportsMissingEvidenceWhenEventsWereDroppedOrTruncated() {
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_2",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 1,
            events = emptyList(),
            counters = RunDiagnosticCounters(droppedEvents = 2, droppedBytes = 300, truncatedRecords = 1, truncatedBytes = 80)
        )

        assertTrue(report.issues.any { it.code == "DIAGNOSTIC_DATA_INCOMPLETE" })
    }


    @Test
    fun archiveSummaryWithZeroCountersDoesNotCreateFalseQualityWarning() {
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_ARCHIVE_OK",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 2,
            events = listOf(
                event(
                    1,
                    1,
                    "sample_archive_summary",
                    "runtimeLogDropped=0/0 bytes；eventTimelineDropped=0/0 bytes；runtimeLogTruncated=0/0 bytes；writeFailures=0",
                ).copy(result = "SEALED")
            ),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1)
        )

        assertTrue(report.issues.none { it.code == "SAMPLE_ARCHIVE_DATA_QUALITY_WARNING" })
    }

    @Test
    fun typedInputOriginEvidenceTriggersUnresolvedOriginDiagnosis() {
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_INPUT",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 2,
            events = listOf(
                event(1, 1, "accessibility_event", "页面滚动事件").copy(
                    inputOrigin = "UNKNOWN",
                    inputOriginEvidence = "NO_MATCHING_FREEDOM_ACTION"
                )
            ),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1)
        )

        assertTrue(report.issues.any { it.code == "INPUT_ORIGIN_UNRESOLVED" })
    }

    @Test
    fun nonZeroArchiveDropCountTriggersQualityWarning() {
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_ARCHIVE_WARN",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 2,
            events = listOf(
                event(
                    1,
                    1,
                    "sample_archive_summary",
                    "runtimeLogDropped=0/0 bytes；eventTimelineDropped=2/120 bytes；runtimeLogTruncated=0/0 bytes；writeFailures=0",
                ).copy(result = "SEALED_WITH_WARNINGS", level = RunLogLevel.WARN)
            ),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1)
        )

        assertTrue(report.issues.any { it.code == "SAMPLE_ARCHIVE_DATA_QUALITY_WARNING" })
    }


    @Test
    fun missingErrorDetailsIsReportedAsIncompleteEvidence() {
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_ERROR_DETAIL",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 2,
            events = emptyList(),
            counters = RunDiagnosticCounters(errorDetailDroppedCount = 1, errorDetailDroppedBytes = 64)
        )

        assertTrue(report.issues.any { it.code == "DIAGNOSTIC_DATA_INCOMPLETE" })
    }

    @Test
    fun uncleanProcessExitIsReportedWithoutGuessingCrashCause() {
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_RECOVERY",
            result = "ABORTED_UNCLEANLY",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 2,
            events = emptyList(),
            counters = RunDiagnosticCounters()
        )

        val issue = report.issues.first { it.code == "RUN_INTERRUPTED_WITH_UNVERIFIED_QUEUE" }
        assertTrue(issue.description.contains("无法确认"))
        assertTrue(issue.description.contains("不完整"))
    }


    @Test
    fun callbackDrainTimeoutFalseIsNotTaskStepTimeout() {
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_GESTURE_OK",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 1,
            events = listOf(
                event(
                    1,
                    1,
                    "gesture_terminal",
                    "platformResult=COMPLETED；businessResult=COMPLETED；callbackAfterDrainTimeout=false"
                )
            ),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1)
        )

        assertTrue(report.issues.none { it.code == "TASK_STEP_TIMEOUT" })
    }

    @Test
    fun callbackDrainTimeoutTrueIsNotMisclassifiedAsTaskStepTimeout() {
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_GESTURE_DRAIN",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 1,
            events = listOf(
                event(1, 1, "gesture_terminal", "callbackAfterDrainTimeout=true")
            ),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1)
        )

        assertTrue(report.issues.none { it.code == "TASK_STEP_TIMEOUT" })
    }

    @Test
    fun explicitTaskStepTimeoutStillTriggersDiagnosis() {
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_STEP_TIMEOUT",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 1,
            events = listOf(
                event(1, 1, "task_step_timeout", "任务步骤超时；taskStepTimeout=true")
            ),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1)
        )

        assertTrue(report.issues.any { it.code == "TASK_STEP_TIMEOUT" })
    }

    @Test
    fun legacyProcessRecoveryErrorIsNotReportedAsCurrentRuntimeError() {
        val recovery = event(
            1,
            1,
            "process_exit_without_run_finish",
            "检测到上次运行未正常结束"
        ).copy(
            level = RunLogLevel.ERROR,
            category = RunLogCategory.LIFECYCLE,
            component = "ProcessRecovery",
            result = "ABORTED_UNCLEANLY"
        )
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_RECOVERY_LEGACY",
            result = "ABORTED_UNCLEANLY",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 1,
            events = listOf(recovery),
            counters = RunDiagnosticCounters(errorEvents = 1, acceptedEvents = 1, writtenEvents = 1)
        )

        assertEquals(0L, report.counters.errorEvents)
        assertTrue(report.issues.none { it.code == "RUNTIME_ERRORS_PRESENT" })
        val interruption = report.issues.first { it.code == "RUN_INTERRUPTED_WITH_UNVERIFIED_QUEUE" }
        assertEquals(RunLogLevel.WARN, interruption.level)
    }

    @Test
    fun currentRecoveryMarkerProducesOnlyDedicatedPreviousRunWarning() {
        val recovery = event(
            1,
            1,
            "previous_run_recovered_uncleanly",
            "本次启动识别并恢复上一次未正常收尾的运行记录"
        ).copy(
            level = RunLogLevel.WARN,
            category = RunLogCategory.LIFECYCLE,
            component = "ProcessRecovery",
            result = "ABORTED_UNCLEANLY"
        )
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_RECOVERY_CURRENT_MARKER",
            result = "ABORTED_UNCLEANLY",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 1,
            events = listOf(recovery),
            counters = RunDiagnosticCounters(warningEvents = 1, acceptedEvents = 1, writtenEvents = 1)
        )

        assertTrue(report.issues.any { it.code == "RUN_INTERRUPTED_WITH_UNVERIFIED_QUEUE" })
        assertTrue(report.issues.none { it.code == "RUNTIME_WARNINGS_PRESENT" })
        assertTrue(report.issues.none { it.code == "RUNTIME_ERRORS_PRESENT" })
        assertEquals(0L, report.counters.errorEvents)
        assertEquals(0L, report.counters.warningEvents)
    }

    @Test
    fun errorCounterIsReconciledWithPersistedRuntimeErrorEvidence() {
        val actualError = event(1, 1, "runtime_failure", "节点检索失败").copy(
            level = RunLogLevel.ERROR,
            category = RunLogCategory.ERROR
        )
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_COUNTER_RECONCILE",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 1,
            events = listOf(actualError),
            counters = RunDiagnosticCounters(errorEvents = 0, acceptedEvents = 1, writtenEvents = 1)
        )

        assertEquals(1L, report.counters.errorEvents)
        assertTrue(report.issues.any { it.code == "RUNTIME_ERRORS_PRESENT" })
    }


    @Test
    fun legacyObservationQualityErrorsAreDowngradedToWarnings() {
        val directionUnknown = event(
            1, 1, "chat_read", "AI 模式消息读取：状态=DIRECTION_UNKNOWN；方向不明=7；OCR失败区域=0"
        ).copy(level = RunLogLevel.ERROR, category = RunLogCategory.ERROR, result = "FAILED_OR_EXCEPTION")
        val partialOcr = event(
            2, 2, "chat_read", "AI 模式消息读取：状态=OCR_PARTIAL；方向不明=6；OCR失败区域=1"
        ).copy(level = RunLogLevel.ERROR, category = RunLogCategory.ERROR, result = "FAILED_OR_EXCEPTION")
        val safePause = event(
            3, 3, "navigation_pause", "收到的招呼导航暂停：异步页面切换等待失败或超时；不把中间页面当作消息列表"
        ).copy(level = RunLogLevel.ERROR, category = RunLogCategory.ERROR, result = "FAILED_OR_EXCEPTION")

        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_LEGACY_FALSE_ERRORS",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 4,
            events = listOf(directionUnknown, partialOcr, safePause),
            counters = RunDiagnosticCounters(
                acceptedEvents = 3,
                writtenEvents = 3,
                errorEvents = 3
            )
        )

        assertEquals(0L, report.counters.errorEvents)
        assertEquals(3L, report.counters.warningEvents)
        assertTrue(report.issues.none { it.code == "RUNTIME_ERRORS_PRESENT" })
        assertTrue(report.issues.any { it.code == "MESSAGE_DIRECTION_UNRESOLVED" && it.level == RunLogLevel.WARN })
        assertTrue(report.issues.any { it.code == "OCR_PARTIAL_READ" && it.level == RunLogLevel.WARN })
        assertTrue(report.issues.any { it.code == "NAVIGATION_PAUSED_AFTER_WAIT_TIMEOUT" && it.level == RunLogLevel.WARN })
    }


    @Test
    fun legacyIdentityObserveWaitingErrorIsRemovedFromErrorAndWarningCounts() {
        val waitingText = "AI 联系人身份采集[OBSERVE_WAITING]：事务仍在进行；不返回失败原因"
        val legacy = RunLogBudgetPolicy.toEvent(waitingText, "RUN_LEGACY_WAIT", 1, 1, 1)
            .copy(level = RunLogLevel.ERROR, category = RunLogCategory.ERROR, result = "FAILED_OR_EXCEPTION")
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_LEGACY_WAIT",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 3,
            events = listOf(legacy),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1, errorEvents = 1)
        )
        assertEquals(0L, report.counters.errorEvents)
        assertEquals(0L, report.counters.warningEvents)
        assertTrue(report.issues.none { it.code == "RUNTIME_ERRORS_PRESENT" })
        assertTrue(report.issues.none { it.code == "RUNTIME_WARNINGS_PRESENT" })
    }

    @Test
    fun identityWaitClassificationKeepsActualErrorsAndQualityWarnings() {
        val waitingText = "AI 联系人身份采集[OBSERVE_WAITING]：事务仍在进行；不返回失败原因"
        val legacy = RunLogBudgetPolicy.toEvent(waitingText, "RUN_MIXED", 1, 1, 1)
            .copy(level = RunLogLevel.ERROR, category = RunLogCategory.ERROR, result = "FAILED_OR_EXCEPTION")
        val exception = RunLogBudgetPolicy.toEvent(
            "$waitingText；读取失败：IllegalStateException", "RUN_MIXED", 2, 2, 2
        )
        val warning = RunLogBudgetPolicy.toEvent(
            "AI 模式消息读取：状态=OCR_PARTIAL；OCR失败区域=1", "RUN_MIXED", 3, 3, 3
        )
        val explicit = legacy.copy(sequence = 4, errorType = "IllegalStateException")
        assertTrue(RunDiagnosticAnalyzer.isRuntimeFailureEvent(explicit))
        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_MIXED",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 5,
            events = listOf(legacy, exception, warning),
            counters = RunDiagnosticCounters(acceptedEvents = 3, writtenEvents = 3, errorEvents = 2, warningEvents = 1)
        )
        assertEquals(1L, report.counters.errorEvents)
        assertEquals(1L, report.counters.warningEvents)
        assertEquals(listOf(2L), report.issues.first { it.code == "RUNTIME_ERRORS_PRESENT" }.evidenceSequences)
        assertTrue(report.issues.any { it.code == "OCR_PARTIAL_READ" })
    }

    @Test
    fun t05LegacyRecoveryTransitionDoesNotCountAsErrorButTypedFailureDoes() {
        val legacy = event(1, 1, "private_recovery",
            "AI 私聊异常会话[RELOCATION_ORIGIN_VERIFIED]：已重新找到目标或确认已读边界；保留未解决身份"
        ).copy(level = RunLogLevel.ERROR, result = "FAILED_OR_EXCEPTION")
        val quality = event(2, 2, "private_recovery",
            "AI 私聊异常会话[INCOMPLETE_UNREAD_RETRYABLE]：unresolved=1；cacheWrite=false；保持检查点"
        ).copy(level = RunLogLevel.ERROR, result = "FAILED_OR_EXCEPTION")
        val actual = quality.copy(sequence = 3, errorType = "IllegalStateException")
        val detail = legacy.copy(sequence = 4, errorDetail = "actual failure")
        val report = RunDiagnosticAnalyzer.analyze("RUN_T05", "STOPPED", 0, 5,
            listOf(legacy, quality, actual, detail), RunDiagnosticCounters(errorEvents = 4))
        assertEquals(2L, report.counters.errorEvents)
        assertEquals(1L, report.counters.warningEvents)
        assertEquals(listOf(3L, 4L), report.issues.first { it.code == "RUNTIME_ERRORS_PRESENT" }.evidenceSequences)
    }

    @Test
    fun zeroDirectionUnknownSummaryDoesNotCreateFalseDirectionIssue() {
        val warningSummary = event(
            1, 1, "chat_batch_summary", "AI 模式消息批次摘要：状态=WARN；方向不明=0；OCR失败区域=0"
        ).copy(level = RunLogLevel.WARN, category = RunLogCategory.DATA_QUALITY)

        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_DIRECTION_ZERO",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 2,
            events = listOf(warningSummary),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1, warningEvents = 1)
        )

        assertTrue(report.issues.none { it.code == "MESSAGE_DIRECTION_UNRESOLVED" })
    }

    @Test
    fun nonZeroDirectionUnknownSummaryUsesActualMessageCount() {
        val warningSummary = event(
            1, 1, "chat_batch_summary", "AI 模式消息批次摘要：状态=WARN；方向不明=3；OCR失败区域=0"
        ).copy(level = RunLogLevel.WARN, category = RunLogCategory.DATA_QUALITY)

        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_DIRECTION_THREE",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 2,
            events = listOf(warningSummary),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1, warningEvents = 1)
        )

        val issue = report.issues.first { it.code == "MESSAGE_DIRECTION_UNRESOLVED" }
        assertTrue(issue.description.contains("检测到 3 条消息方向不明"))
        assertEquals(listOf(1L), issue.evidenceSequences)
    }

    @Test
    fun explicitZeroDirectionCountOverridesUnknownStatusToken() {
        val warning = event(
            1, 1, "chat_batch_summary", "AI 模式消息读取：状态=DIRECTION_UNKNOWN；方向不明=0"
        ).copy(level = RunLogLevel.WARN)

        val report = RunDiagnosticAnalyzer.analyze(
            runId = "RUN_DIRECTION_ZERO_OVERRIDE",
            result = "STOPPED",
            startedAtEpochMs = 0,
            finishedAtEpochMs = 2,
            events = listOf(warning),
            counters = RunDiagnosticCounters(acceptedEvents = 1, writtenEvents = 1, warningEvents = 1)
        )

        assertTrue(report.issues.none { it.code == "MESSAGE_DIRECTION_UNRESOLVED" })
    }

    @Test
    fun l11bProducerSeverityIsAuthoritativeAndLegacyUnknownSendOriginIsNotInput() {
        val normal = RunDiagnosticInput(
            "MODEL_REQUEST_FINISHED", RunLogLevel.INFO, RunLogCategory.TASK,
            "AiModel", "origin=UNKNOWN; error=0; sendAttemptOrigin=UNKNOWN",
            taskId = "AI_REPLY_PRIVATE_MESSAGES", traceId = "request-1", result = "SUCCEEDED",
            requestGeneration = 7
        ).toEvent("RUN", 1, 1, 1)
        val declaredFailure = RunDiagnosticInput(
            "explicit_failure", RunLogLevel.ERROR, RunLogCategory.DATA_QUALITY,
            "Test", "AI 模式消息读取：状态=OCR_PARTIAL；OCR失败区域=1"
        ).toEvent("RUN", 2, 2, 2)
        val legacySend = event(3, 3, "MESSAGE_SEND_COMPLETED", "sendAttemptOrigin=UNKNOWN")
        assertEquals(RunLogSeveritySource.PRODUCER_DECLARED, normal.severitySource)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", normal.taskId)
        assertEquals(7L, normal.requestGeneration)
        assertTrue(RunDiagnosticAnalyzer.isRuntimeFailureEvent(declaredFailure))
        val report = RunDiagnosticAnalyzer.analyze("RUN", "STOPPED", 0, 4,
            listOf(normal, declaredFailure, legacySend), RunDiagnosticCounters(errorEvents = 1))
        assertEquals(1L, report.counters.errorEvents)
        assertEquals(0L, report.counters.warningEvents)
        assertTrue(report.issues.none { it.code == "INPUT_ORIGIN_UNRESOLVED" ||
            it.code == "POSSIBLE_CROSS_PAGE_ACTION_TRACE_GAP" })
    }

    @Test
    fun l11bDeclaredOcrRequestIsNotCrossPageGestureEvidence() {
        val ocr = RunDiagnosticInput(
            "ocr_plugin_diagnostic", RunLogLevel.INFO, RunLogCategory.COLLECTION,
            "OcrPlugin", "OCR request", actionId = "OCR-1"
        ).toEvent("RUN", 1, 100, 100)
        val input = RunDiagnosticInput(
            "accessibility_event", RunLogLevel.WARN, RunLogCategory.INPUT,
            "InputClassifier", "source unknown", inputOrigin = "UNKNOWN"
        ).toEvent("RUN", 2, 200, 200)
        val report = RunDiagnosticAnalyzer.analyze("RUN", "STOPPED", 0, 300,
            listOf(ocr, input), RunDiagnosticCounters(warningEvents = 1))
        assertTrue(report.issues.any { it.code == "INPUT_ORIGIN_UNRESOLVED" })
        assertTrue(report.issues.none { it.code == "POSSIBLE_CROSS_PAGE_ACTION_TRACE_GAP" })
    }

    @Test
    fun l11cIntentionalNormalRotationIsNotDiagnosticDataLoss() {
        val report = RunDiagnosticAnalyzer.analyze("RUN", "STOPPED", 0, 10,
            emptyList(), RunDiagnosticCounters(acceptedEvents = 100, writtenEvents = 100,
                normalEvictedEvents = 90, normalEvictedBytes = 9000, retainedEvents = 10))
        assertTrue(report.issues.none { it.code == "DIAGNOSTIC_DATA_INCOMPLETE" })
        assertEquals(90L, report.counters.normalEvictedEvents)
        val lost = RunDiagnosticAnalyzer.analyze("RUN", "STOPPED", 0, 10,
            emptyList(), RunDiagnosticCounters(droppedEvents = 1, queueDroppedEvents = 1))
        assertTrue(lost.issues.any { it.code == "DIAGNOSTIC_DATA_INCOMPLETE" })
    }

    @Test
    fun l11dIncidentEvidenceLimitIsReportedSeparatelyFromNormalRotation() {
        val report = RunDiagnosticAnalyzer.analyze("RUN", "STOPPED", 0, 10,
            emptyList(), RunDiagnosticCounters(normalEvictedEvents = 100,
                incidentCaptured = 16, incidentRejected = 1, incidentPostLimited = 2))
        assertTrue(report.issues.any { it.code == "INCIDENT_EVIDENCE_INCOMPLETE" })
        assertTrue(report.issues.none { it.code == "DIAGNOSTIC_DATA_INCOMPLETE" })
    }

    private fun event(
        sequence: Long,
        timestamp: Long,
        eventType: String,
        message: String,
        actionId: String? = null
    ) = RunDiagnosticEvent(
        sequence = sequence,
        eventId = "EVENT_$sequence",
        runId = "RUN_1",
        taskId = "RUN_1",
        traceId = actionId ?: "RUN_1",
        timestampEpochMs = timestamp,
        elapsedRealtimeMs = timestamp,
        level = RunLogLevel.INFO,
        category = RunLogCategory.INPUT,
        component = "Test",
        eventType = eventType,
        message = message,
        actionId = actionId
    )
}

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

class RunDiagnosticHistoryAnalyzerTest {
    @Test
    fun identifiesRecurringIssueWithoutClaimingSameRootCause() {
        val current = reportWithIssues("RUN_3", "INPUT_ORIGIN_UNRESOLVED")
        val enriched = RunDiagnosticHistoryAnalyzer.enrich(
            current,
            previousRunIssueCodes = listOf(
                setOf("INPUT_ORIGIN_UNRESOLVED"),
                setOf("INPUT_ORIGIN_UNRESOLVED", "EVENT_BURST_DEDUPLICATED"),
                setOf("RUNTIME_ERRORS_PRESENT")
            )
        )
        val pattern = enriched.historicalPatterns.first { it.code == "INPUT_ORIGIN_UNRESOLVED" }

        assertEquals(3, pattern.occurrenceCount)
        assertEquals(4, pattern.analyzedRunCount)
        assertTrue(pattern.presentInCurrentRun)
    }

    @Test
    fun reportsPastRecurringIssueAsNotPresentInCurrentRun() {
        val current = reportWithIssues("RUN_4", "RUNTIME_ERRORS_PRESENT")
        val enriched = RunDiagnosticHistoryAnalyzer.enrich(
            current,
            previousRunIssueCodes = listOf(
                setOf("EVENT_BURST_DEDUPLICATED"),
                setOf("EVENT_BURST_DEDUPLICATED")
            )
        )
        val pattern = enriched.historicalPatterns.first { it.code == "EVENT_BURST_DEDUPLICATED" }
        assertTrue(!pattern.presentInCurrentRun)
        assertEquals(2, pattern.occurrenceCount)
    }

    private fun reportWithIssues(runId: String, code: String) = RunDiagnosticReport(
        runId = runId,
        taskId = runId,
        result = "STOPPED",
        startedAtEpochMs = 0,
        finishedAtEpochMs = 1,
        durationMs = 1,
        counters = RunDiagnosticCounters(),
        issues = listOf(
            RunDiagnosticIssue(
                code = code,
                level = RunLogLevel.WARN,
                title = code,
                description = "test",
                suggestedAction = "review"
            )
        ),
        conclusion = "test"
    )
}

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

class RunIncidentClassificationPolicyTest {
    private fun event(level: RunLogLevel, type: String, result: String? = null) =
        RunDiagnosticInput(type, level, RunLogCategory.TASK, "Test", "literal text", result = result)
            .toEvent("run", 1L, 10L, 10L)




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

class RunLogBudgetPolicyTest {
    @Test
    fun truncateUtf8NeverExceedsLimitForChineseText() {
        val value = "自由运行日志诊断".repeat(100)
        val result = RunLogBudgetPolicy.truncateUtf8(value, 97)

        assertTrue(RunLogBudgetPolicy.utf8Size(result) <= 97)
        assertTrue(result.isNotEmpty())
        assertTrue(result.all { it.code in 0x4E00..0x9FFF })
    }

    @Test
    fun truncateUtf8DoesNotSplitSurrogatePair() {
        val value = "A😀B"
        val result = RunLogBudgetPolicy.truncateUtf8(value, 5)

        assertEquals("A😀", result)
        assertTrue(RunLogBudgetPolicy.utf8Size(result) <= 5)
    }




    @Test
    fun bothAiReplyBusinessesMapModelAndSendFieldsToStructuredEventMetadata() {
        for (task in listOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")) {
            val requestId = "12345678-1234-1234-1234-123456789abc"
            val modelLog = "AI 模型生命周期：component=MODEL；requestId=$requestId；" +
                "taskId=$task；generation=12；eventType=MODEL_REQUEST_FINISHED；" +
                "retryState=SUCCEEDED；reasonCode=MODEL_DECISION_REPLY；finalState=SUCCEEDED"
            val sendLog = "AI 消息发送链路：component=SEND；requestId=$requestId；" +
                "taskId=$task；generation=12；eventType=MESSAGE_SEND_CONFIRMED；" +
                "segmentIndex=0；sendStatus=CONFIRMED"

            val model = RunLogBudgetPolicy.toEvent(modelLog, "RUN_01", 1, 100, 200)
            val send = RunLogBudgetPolicy.toEvent(sendLog, "RUN_01", 2, 101, 201)

            assertEquals("RUN_01", model.runId)
            assertEquals("RUN_01", send.runId)
            assertEquals(task, model.taskId)
            assertEquals(task, send.taskId)
            assertEquals(requestId, model.traceId)
            assertEquals(model.traceId, send.traceId)
            assertEquals("MODEL_REQUEST_FINISHED", model.eventType)
            assertEquals("MESSAGE_SEND_CONFIRMED", send.eventType)
            assertEquals("AI 模型生命周期", model.component)
            assertEquals("AI 消息发送链路", send.component)
            assertEquals(modelLog, model.message)
            assertEquals(sendLog, send.message)
        }
    }

    @Test
    fun aiTraceUnknownTaskKeepsRunIdentityButStillLinksByRequestId() {
        val log = "AI 消息发送链路：component=SEND；requestId=request-123；" +
            "taskId=UNKNOWN；eventType=MESSAGE_SEND_REHYDRATED；sendAttemptOrigin=RECOVERED_SYNTHETIC"
        val event = RunLogBudgetPolicy.toEvent(log, "RUN_RECOVERY", 3, 4, 5)
        assertEquals("RUN_RECOVERY", event.taskId)
        assertEquals("request-123", event.traceId)
        assertEquals("MESSAGE_SEND_REHYDRATED", event.eventType)
    }

    @Test
    fun legacyEventsKeepOriginalActionIdAndTextInferenceWithoutAiTracePrefix() {
        val log = "正常任务：eventType=NOT_A_TRACE；requestId=foreign-value；" +
            "taskId=AI_REPLY_PRIVATE_MESSAGES；actionId=gesture-123"
        val event = RunLogBudgetPolicy.toEvent(log, "RUN_LEGACY", 1, 1, 1)
        assertEquals("RUN_LEGACY", event.taskId)
        assertEquals("gesture-123", event.traceId)
        assertEquals("gesture-123", event.actionId)
        // Legacy substring matching of "Type=" inside "eventType=" is unchanged.
        assertEquals("NOT_A_TRACE", event.eventType)
        assertEquals(log, event.message)
    }


    @Test
    fun structuredNodeEvidenceLongerThanLegacyFourKbLimitIsPreserved() {
        val value = "AI 模式节点树明细：" + "node-evidence/0/1/2;class=TextView;flags=visible || ".repeat(90)
        val event = RunLogBudgetPolicy.toEvent(
            message = value,
            runId = "RUN_NODE_TREE",
            sequence = 1,
            timestampEpochMs = 1,
            elapsedRealtimeMs = 1
        )

        assertEquals(value, event.message)
        assertTrue(RunLogBudgetPolicy.utf8Size(event.message) > 4 * 1024)
        assertTrue(RunLogBudgetPolicy.utf8Size(event.message) < RunLogBudgetPolicy.MAX_RUN_EVENT_RECORD_BYTES)
    }

    @Test
    fun sampleArchiveBudgetsAllowMoreRuntimeLogsAndNodeTrees() {
        assertTrue(RunLogBudgetPolicy.MAX_SAMPLE_RUNTIME_LOG_RECORD_BYTES >= 32 * 1024)
        assertTrue(RunLogBudgetPolicy.MAX_SAMPLE_RUNTIME_LOG_BYTES >= 8 * 1024 * 1024)
        assertTrue(RunLogBudgetPolicy.MAX_SAMPLE_RUNTIME_LOG_ENTRIES >= 2_500)
        assertTrue(RunLogBudgetPolicy.MAX_SAMPLE_NODE_TREE_SAMPLES >= 64)
        assertEquals(16, RunLogBudgetPolicy.MAX_SAMPLE_STANDARD_NODE_TREE_SAMPLES)
    }

    @Test
    fun successfulReadOnlyOcrSummaryWithZeroFailuresRemainsInfo() {
        val message = "收到招呼只读 OCR 采集：样本=1；读取状态=SUCCESS；消息行=1；" +
            "OCR目标=1；已识别=1；失败=0；截断=false；唯一身份=已验证；未调用 AI 消息回调，不输入、不发送"
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(message))
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel("OCR采集汇总：OCR失败区域=0"))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel("诊断记录：截断=true"))
    }

    @Test
    fun nonZeroFailureCounterStillProducesError() {
        val message = "收到招呼只读 OCR 采集：读取状态=PARTIAL；已识别=1；失败=1；截断=false"
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(message))
    }

    @Test
    fun asynchronousReceivedGreetingsNavigationWaitIsInfoNotFalseError() {
        val message = "收到的招呼导航：入口点击已提交，等待异步进入 NewSayHiCardActivity；" +
            "当前过渡 Activity=NewSayHiSessionListActivity；elapsed=1370ms；不执行主聊天列表身份失败判定"
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(message))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(
            "$message；页面切换失败：IllegalStateException"
        ))
    }

    @Test
    fun exhaustedSnapshotRecoveryIsWarningWhileIntermediateRetriesRemainInfo() {
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(
            "AI 页面观察[SNAPSHOT_RECOVERY]：页面快照为空；retry=1/3；350ms 后重新获取"
        ))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(
            "AI 页面观察[SNAPSHOT_RECOVERY_EXHAUSTED]：连续 3 次快照恢复仍为空"
        ))
    }

    @Test
    fun completedGestureWithCallbackDrainTimeoutFalseRemainsInfo() {
        assertEquals(
            RunLogLevel.INFO,
            RunLogBudgetPolicy.inferLevel(
                "手势平台终态已确认；platformResult=COMPLETED；businessResult=COMPLETED；callbackAfterDrainTimeout=false"
            )
        )
        assertEquals(
            RunLogLevel.WARN,
            RunLogBudgetPolicy.inferLevel("手势回调等待；callbackAfterDrainTimeout=true")
        )
    }


    @Test
    fun observationQualityStatesAreWarningsRatherThanRuntimeErrors() {
        val directionUnknown = "AI 模式消息读取：状态=DIRECTION_UNKNOWN；方向不明=7；" +
            "OCR失败区域=0；最新对方文字消息=无/不确定"
        val partialOcr = "AI 模式消息读取：状态=OCR_PARTIAL；方向不明=6；" +
            "OCR已识别区域=6；OCR失败区域=1；OCR状态=部分 OCR 目标未产生有效文字或文本框"

        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(directionUnknown))
        assertEquals(RunLogCategory.DATA_QUALITY, RunLogBudgetPolicy.inferCategory(directionUnknown))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(partialOcr))
        assertEquals(RunLogCategory.DATA_QUALITY, RunLogBudgetPolicy.inferCategory(partialOcr))
    }

    @Test
    fun privateRowObservationWarningsDoNotHideRealFailures() {
        val retry = "AI 私聊异常会话[INCOMPLETE_UNREAD_RETRYABLE]：unresolved=1；cacheWrite=false；保持检查点"
        val blocked = "AI 私聊异常会话[ROW_SCOPED_BLOCK]：仅隔离待复核会话；禁止提前完成本轮"
        val relocation = "AI 私聊异常会话[RELOCATION_WAIT]：已确认顶部但原异常未解决；按现有退避等待下一次新鲜列表观察"
        for (message in listOf(retry, blocked, relocation)) {
            assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(message))
            assertEquals(RunLogCategory.DATA_QUALITY, RunLogBudgetPolicy.inferCategory(message))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；读取失败"))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；IllegalStateException"))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；写入失败"))
            assertEquals(RunLogLevel.FATAL, RunLogBudgetPolicy.inferLevel("$message；FATAL"))
        }
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("AI 私聊异常会话[OTHER]：异常"))
    }

    @Test
    fun t05PrivateRowRecoveryTransitionsAreInfoButActualFailuresStayVisible() {
        val messages = listOf(
            "AI 私聊异常会话[RELOCATION_ORIGIN_VERIFIED]：已重新找到目标或确认已读边界；保留未解决身份",
            "AI 私聊异常会话[RELOCATION_STARTED]：保留原轮次、已处理记录与未决身份；重新寻找待处理目标，找到后立即反向处理",
            "AI 私聊异常会话[DEFERRED_WORK_HANDOFF]：局部待复核身份不计为完成；保留检查点并安全交接"
        )
        for (message in messages) {
            assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(message))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；写入失败"))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；IllegalStateException"))
            assertEquals(RunLogLevel.FATAL, RunLogBudgetPolicy.inferLevel("$message；FATAL"))
            assertTrue(RunLogBudgetPolicy.inferLevel("$message；TIMEOUT") != RunLogLevel.INFO)
        }
    }

    @Test
    fun t05CombinedPrivateRowDecisionRetainsWarningAndScope() {
        val prefix = "AI 私聊异常会话[INCOMPLETE_UNREAD_RETRYABLE]：unresolved=1；cacheWrite=false；保持检查点，待原行新鲜可操作证据确认；scope="
        for (scope in listOf(
            "ROW_SCOPED_BLOCK；仅隔离待复核会话；其余列表动作仍须通过原有窗口、租约与手势门禁；禁止提前完成本轮",
            "LIST_EVIDENCE_INSUFFICIENT；缺少独立完整行证据或存在无法安全跨视口匹配的匿名行；保持原恢复门禁"
        )) {
            val message = prefix + scope
            assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(message))
            assertEquals(RunLogCategory.DATA_QUALITY, RunLogBudgetPolicy.inferCategory(message))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；读取失败"))
        }
    }

    @Test
    fun receivedGreetingsNavigationPauseAfterTimeoutIsWarning() {
        val message = "收到的招呼导航暂停：异步页面切换等待失败或超时；不把中间页面当作消息列表"

        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(message))
        assertEquals(RunLogCategory.NAVIGATION, RunLogBudgetPolicy.inferCategory(message))
    }

    @Test
    fun concreteExceptionStillOverridesObservationQualityWarning() {
        assertEquals(
            RunLogLevel.ERROR,
            RunLogBudgetPolicy.inferLevel("AI 模式消息读取：状态=OCR_PARTIAL；OCR解析异常：IllegalStateException")
        )
    }



    @Test
    fun identityObserveWaitingWithNegatedFailureIsInfoWithoutHidingRealFailures() {
        val waiting = "AI 联系人身份采集[OBSERVE_WAITING]：事务仍在进行；不返回失败原因"
        val event = RunLogBudgetPolicy.toEvent(
            waiting, "RUN_IDENTITY_WAIT", 1, 1, 1
        )
        assertEquals(RunLogLevel.INFO, event.level)
        assertEquals(null, event.result)
        assertTrue(RunLogBudgetPolicy.isBenignIdentityObservationWait(waiting))
        // The negation must not suppress real failures or other uncertain observations.
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(
            "$waiting；资料页读取失败：IllegalStateException"
        ))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(
            "$waiting；状态=UNKNOWN"
        ))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(
            "其他模块：不返回失败原因"
        ))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(
            "AI 联系人身份采集[OBSERVE_WAITING]：资料页读取失败"
        ))
    }

    @Test
    fun routineReadOnlyReadinessWaitIsInfoButActualRejectionAndFailuresRemainVisible() {
        val waiting = "目标应用就绪状态[TRANSITION]：READY->STARTING；mode=AI_REPLY；" +
            "package=com.immomo.momo；activity=UNKNOWN；windowId=3083；pageGeneration=24；" +
            "reason=当前 Activity 身份尚未确认"
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(waiting))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(
            "自主手势派发拒绝[APP_NOT_READY]：status=STARTING；mode=AI_REPLY；windowId=3083；reason=当前 Activity 身份尚未确认"
        ))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$waiting；读取失败"))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$waiting；读取异常：IllegalStateException"))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel("$waiting；TIMEOUT"))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(
            waiting.replace("READY->STARTING", "READY->BLOCKED")
        ))
    }


    @Test
    fun exactGreetingMilestonesDoNotConsumeIncidentBudgetButFailuresStillDo() {
        val messages = listOf(
            "收到的招呼入口位置记忆[OBSERVED]：previous=UNKNOWN;position=UNKNOWN;reason=NO_CONFIRMED_BASELINE;searchPosition=ABOVE",
            "收到的招呼入口位置记忆[OBSERVED]：previous=UNKNOWN;position=VISIBLE;reason=ENTRY_VISIBLE;searchPosition=VISIBLE",
            "收到招呼业务导航[CHAT_DETAIL_VERIFIED]：联系人ID、聊天标题、窗口和任务租约已复核；保留收到招呼任务继续读取消息",
            "AI 发送确认[READ_ONLY_RECHECK]：当前目标聊天与任务租约已验证；重新读取消息，不发送",
            "GREETING_SEND_FACT_PERSISTED：已确认发送事实落盘；尚未确认安全返回"
        )
        for (message in messages) {
            val normal = RunLogBudgetPolicy.toEvent("23:13:23.403  " + message, "run", 1L, 100L, 100L)
            assertEquals(message, RunLogLevel.INFO, normal.level)
            assertEquals(null, RunIncidentEvidencePolicy.triggerLevel(normal))
            assertEquals(RunLogLevel.WARN, RunIncidentEvidencePolicy.triggerLevel(
                normal.copy(level = RunLogLevel.WARN, severitySource = RunLogSeveritySource.PRODUCER_DECLARED)))
            for (suffix in listOf("；TIMEOUT", "；读取失败")) {
                val failure = RunLogBudgetPolicy.toEvent(message + suffix, "run", 2L, 200L, 200L)
                assertTrue(failure.level != RunLogLevel.INFO)
                assertTrue(RunIncidentEvidencePolicy.triggerLevel(failure) != null)
            }
        }
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(
            "收到的招呼入口位置记忆[OBSERVED]：previous=ABOVE;position=UNKNOWN;reason=MOVEMENT_UNPROVEN;searchPosition=ABOVE"))
    }

    @Test
    fun normalStartupDirectoryIsMetadataAndAppendedFailureIsNotHidden() {
        val startup = "AI Reply 完整模型链路已启动：普通聊天按底部至顶部扫描；进入会话读取消息、调用模型并自动发送；样本目录="
        val directory = "/storage/emulated/0/Android/data/com.freedom/files/Documents/FreedomSamples/runs/20261128-222251-67581083"
        for (message in listOf(startup + directory, "22:22:51.822  " + startup + directory)) {
            assertTrue(RunLogBudgetPolicy.isRoutineLegacyObservation(message))
            assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(message))
            assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.toEvent(message, "run", 1, 100, 100).level)
            assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel("$message；TIMEOUT"))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；读取失败"))
        }
        // Path components are metadata, even if they resemble failure keywords.
        val keywordDirectory = directory.replace("/Documents/", "/Documents/ERROR/")
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(startup + keywordDirectory))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(startup + keywordDirectory + "；读取失败"))
        assertTrue(!RunLogBudgetPolicy.isRoutineLegacyObservation(startup + directory + " TIMEOUT"))
        assertTrue(!RunLogBudgetPolicy.isRoutineLegacyObservation(startup + directory + "；取消"))
        assertTrue(!RunLogBudgetPolicy.isRoutineLegacyObservation(startup + directory + "；状态=UNKNOWN"))
        assertTrue(!RunLogBudgetPolicy.isRoutineLegacyObservation(startup + ""))
    }

    @Test
    fun acceptedRecoveryProgressDoesNotCreateAnotherIncident() {
        val transitions = listOf(
            Triple("CheckpointLoaded", "ACTIVE", "RECOVERING"),
            Triple("VerificationStarted", "RECOVERING", "VERIFYING"),
            Triple("VerificationSample", "VERIFYING", "VERIFYING"),
            Triple("ResumeRequested", "VERIFYING", "RESUMING"),
            Triple("ResumeCompleted", "RESUMING", "ACTIVE")
        )
        for (reason in listOf("GESTURE_SCROLL_CANCELLED", "EMPTY_SNAPSHOT")) {
            for ((outcome, before, after) in transitions) {
                val message = "23:13:47.409  recoveryType=recovery_event; outcome=$outcome; " +
                    "taskId=AI_REPLY_PRIVATE_MESSAGES; routeId=AI_REPLY_PRIVATE_MESSAGES; runGeneration=1; " +
                    "checkpointId=AI_REPLY_PRIVATE_MESSAGES:CHECKPOINT:1795878826784; observationGeneration=10; " +
                    "unknownReason=$reason; stateBefore=$before; stateAfter=$after; accepted=true"
                val event = RunLogBudgetPolicy.toEvent(message, "run", 1, 100, 100)
                assertEquals(message, RunLogLevel.INFO, event.level)
                assertEquals(null, RunIncidentEvidencePolicy.triggerLevel(event))
                val legacyWarning = event.copy(level = RunLogLevel.WARN)
                assertEquals(null, RunIncidentEvidencePolicy.triggerLevel(legacyWarning))
                assertEquals(RunLogLevel.WARN, RunIncidentEvidencePolicy.triggerLevel(
                    legacyWarning.copy(severitySource = RunLogSeveritySource.PRODUCER_DECLARED)
                ))
                assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(message.replace("accepted=true", "accepted=false")))
                assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(message + ";TIMEOUT"))
                assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(message + ";读取失败"))
            }
        }
        val opening = "23:13:46.796  recoveryType=recovery_event; outcome=UnknownPage; " +
            "taskId=AI_REPLY_PRIVATE_MESSAGES; routeId=AI_REPLY_PRIVATE_MESSAGES; runGeneration=1; " +
            "checkpointId=AI_REPLY_PRIVATE_MESSAGES:CHECKPOINT:1795878826784; observationGeneration=9; " +
            "unknownReason=GESTURE_SCROLL_CANCELLED; stateBefore=ACTIVE; stateAfter=RECOVERING; accepted=true"
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(opening))
    }

    @Test
    fun inferLevelAndCategoryAreDeterministic() {
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("OCR 解析失败：IllegalStateException"))
        assertEquals(RunLogCategory.ERROR, RunLogBudgetPolicy.inferCategory("节点检索失败"))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel("事件提纯[DEDUP]"))
    }
}
