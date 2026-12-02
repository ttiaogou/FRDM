package com.freedom.data

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import com.freedom.core.logging.RunDiagnosticEvent
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.core.logging.RunLogSeveritySource
import org.json.JSONObject
import java.io.File
import org.junit.Assert.assertEquals
import com.freedom.core.logging.*
import org.junit.Assert.assertTrue
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.data.samples.SessionSampleArchiveIntegrity
import java.nio.file.Files
import org.junit.Assert.assertFalse
import com.freedom.adapters.social.momo.*
import com.freedom.data.samples.SessionSampleArchiveRecovery
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import com.freedom.ui.logs.*

/** Independent resource boundaries; this does not represent an Android ANR or heap measurement. */
class RunDiagnosticsStabilityTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun evidenceEvent(
        sequence: Long, level: RunLogLevel = RunLogLevel.INFO,
        trace: String = "request-a", task: String = "private", run: String = "run",
        elapsed: Long = sequence * 100L, result: String? = null
    ) = RunDiagnosticEvent(
        sequence = sequence, eventId = "event-$sequence", runId = run, taskId = task, traceId = trace,
        timestampEpochMs = elapsed, elapsedRealtimeMs = elapsed, level = level,
        category = RunLogCategory.TASK, component = "Test", eventType = "test_event", message = "bounded evidence",
        result = result, severitySource = RunLogSeveritySource.PRODUCER_DECLARED
    )


    @Test
    fun unattributedWarningFloodPreservesKeyedRecoverySlotsAndExactLateProof() {
        val directory = temporary.newFolder()
        val store = RunIncidentEvidenceStore(directory, encode = { """{"sequence":${it.sequence}}""" })
        for (n in 1L..20L) store.observe(evidenceEvent(n, RunLogLevel.WARN, trace = "run",
            task = "run").copy(severitySource = RunLogSeveritySource.LEGACY_INFERRED), emptyList())
        assertEquals(12L, store.stats.captured)
        assertEquals(8L, store.stats.rejected)
        assertEquals(3L, store.stats.activeCaptures)
        fun recovery(n: Long, trace: String, kind: String, result: String, level: RunLogLevel,
                     generation: Long = 7L) = evidenceEvent(n, level, trace = trace, result = result).copy(
            component = "UnifiedRecovery", eventType = kind, requestGeneration = generation)
        for (n in 21L..24L) store.observe(recovery(n, "recovery-$n",
            "RECOVERY_TRANSACTION_OPENED", "RECOVERING", RunLogLevel.WARN), emptyList())
        assertEquals(16L, store.stats.captured)
        val incident = java.io.File(directory, "incidents/incident-21")
        assertTrue(incident.isDirectory)
        assertFalse(java.io.File(incident, "capture_end.json").exists())
        store.expireAt(40_000L)
        store.observe(recovery(25, "recovery-21", "RECOVERY_TRANSACTION_RESOLVED",
            "ACTIVE", RunLogLevel.INFO, 8L), emptyList())
        assertEquals(0L, store.stats.resolved)
        store.observe(recovery(26, "recovery-21", "RECOVERY_TRANSACTION_RESOLVED",
            "ACTIVE", RunLogLevel.INFO), emptyList())
        assertEquals(1L, store.stats.resolved)
        assertTrue(java.io.File(incident, "latest_evidence.json").readText().contains("\"sequence\":26"))
        assertEquals(RunIncidentEvidencePolicy.Outcome.RESOLVED, RunIncidentEvidenceStore.transactionState(incident))
        store.observe(evidenceEvent(27, RunLogLevel.ERROR, trace = "error"), emptyList())
        store.observe(evidenceEvent(28, RunLogLevel.FATAL, trace = "fatal"), emptyList())
        assertEquals(18L, store.stats.captured)
        store.finish()
        assertEquals(1L, store.stats.resolved)
        assertEquals(17L, store.stats.unresolved)
    }

    @Test
    fun largeUncorrelatedPostEventCannotCloseWindowOrConsumeRelatedBudget() {
        val directory = temporary.newFolder()
        val store = RunIncidentEvidenceStore(directory, encode = {
            """{"sequence":${it.sequence},"message":"${it.message}"}"""
        })
        store.observe(evidenceEvent(1, RunLogLevel.ERROR), emptyList())
        store.observe(evidenceEvent(2, trace = "run", task = "UNKNOWN").copy(message = "x".repeat(20_000)), emptyList())
        store.observe(evidenceEvent(3), emptyList())
        store.finish()
        val lines = java.io.File(directory, "incidents/incident-1/timeline.jsonl").readLines()
        assertEquals(2, lines.size)
        assertTrue(lines.last().contains("SAME_TRACE"))
        assertTrue(lines.last().contains("\"sequence\":3"))
        assertEquals(0L, store.stats.postLimited)
    }

    @Test fun repeatedCancelledFinishAndExpiryTasksDoNotAccumulate() {
        val scheduler = createRunDiagnosticsFinishScheduler()
        try {
            repeat(2_000) {
                val scheduled = scheduler.schedule({ error("cancelled task executed") }, 1, TimeUnit.DAYS)
                assertTrue(scheduled.cancel(false))
            }
            assertEquals(0, scheduler.queue.size)
            assertEquals(1, scheduler.corePoolSize)
            assertEquals("ready", scheduler.submit<String> { "ready" }.get(5, TimeUnit.SECONDS))
        } finally {
            scheduler.shutdownNow()
        }
    }

    @Test fun longNormalEventStreamRotatesWithoutErasingFaultOrLifecycleEvidence() {
        val directory = temporary.newFolder("rolling")
        val store = RunEventRollingStore(directory, normalLimit = 1024L,
            warningLimit = 512L, criticalLimit = 512L, lifecycleLimit = 512L, segmentLimit = 256L)
        val written = RunEventRollingStore.Status.WRITTEN
        val lane = RunEventRollingStore.Lane.NORMAL
        assertEquals(written, store.append(RunEventRollingStore.Lane.LIFECYCLE, "0:started").status)
        assertEquals(written, store.append(RunEventRollingStore.Lane.WARNING, "1:warning").status)
        assertEquals(written, store.append(RunEventRollingStore.Lane.CRITICAL, "2:fault").status)
        var evicted = 0L
        repeat(5_000) { index ->
            val result = store.append(lane, "${index + 3}:" + "normal".repeat(12))
            assertEquals(written, result.status)
            evicted += result.evictedRecords
            assertTrue(RunEventRollingStore.sources(directory)
                .filter { it.name.startsWith("normal-") }.sumOf { it.length() } <= 1024L)
        }
        assertTrue(evicted > 0L)
        assertEquals(written, store.append(RunEventRollingStore.Lane.LIFECYCLE, "5003:finished").status)
        RunEventRollingStore.seal(directory) { it.substringBefore(':').toLong() }
        val lines = RunEventRollingStore.sources(directory).single().readLines()
        assertTrue(lines.containsAll(listOf("0:started", "1:warning", "2:fault", "5003:finished")))
        assertTrue(lines.any { it.startsWith("5002:") })
        assertFalse(lines.any { it.startsWith("3:") })
        assertEquals(lines.map { it.substringBefore(':').toLong() }.sorted(),
            lines.map { it.substringBefore(':').toLong() })
    }

    private fun fault(sequence: Long) = RunDiagnosticEvent(
        sequence = sequence, eventId = "event-$sequence", runId = "run", taskId = "task",
        traceId = "trace-$sequence", timestampEpochMs = 100L + sequence, elapsedRealtimeMs = sequence,
        level = RunLogLevel.FATAL, category = RunLogCategory.TASK,
        component = "Test", eventType = "FAULT", message = "synthetic failure",
        windowId = 1, packageName = "example", activityClass = "ExampleActivity", pageGeneration = 2L,
        severitySource = RunLogSeveritySource.PRODUCER_DECLARED
    )

    private fun captureStatus(directory: File, sequence: Long): JSONObject =
        JSONObject(File(directory, "incidents/incident-$sequence/screenshot_status.json").readText())

    @Test fun pendingScreenshotDoesNotBlockFurtherIncidentWritesAndCannotRewriteSeal() {
        val directory = temporary.newFolder("pending")
        val tasks = mutableListOf<Runnable>()
        var callbacks = 0
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { byteArrayOf(1, 2, 3) },
            submitScreenshot = { tasks.add(it); true },
            onScreenshotReady = { callbacks++ })
        store.observe(fault(1L), emptyList())
        assertEquals("CAPTURE_PENDING", captureStatus(directory, 1L).getString("status"))
        store.observe(fault(2L), emptyList())
        assertEquals(2L, store.stats.captured)
        assertEquals(1, tasks.size)
        assertEquals("CAPTURE_WORKER_BUSY", captureStatus(directory, 2L).getString("reason"))
        store.finish()
        store.writeNodeEvidenceStatuses(mapOf(1L to "NODE_SNAPSHOT_UNAVAILABLE"))
        val statusFile = File(directory, "incidents/incident-1/screenshot_status.json")
        val sealedStatus = statusFile.readBytes()
        assertEquals("CAPTURE_PENDING_AT_SEAL", captureStatus(directory, 1L).getString("reason"))
        tasks.single().run()
        store.drainScreenshot()
        assertEquals(0, callbacks)
        assertFalse(File(directory, "incidents/incident-1/screenshot.png").exists())
        assertArrayEquals(sealedStatus, statusFile.readBytes())
        val node = JSONObject(File(directory, "incidents/incident-1/node_tree_status.json").readText())
        assertEquals("MISSING", node.getString("status"))
        assertEquals("NODE_SNAPSHOT_UNAVAILABLE", node.getString("reason"))
    }

    @Test fun successfulCaptureIsCommittedOnlyByWriterAndRejectionIsExplicit() {
        val directory = temporary.newFolder("completed")
        val tasks = mutableListOf<Runnable>()
        var accept = true
        val png = byteArrayOf(1, 2, 3)
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { png }, submitScreenshot = { task ->
                if (accept) tasks.add(task) else false
            })
        store.observe(fault(1L), emptyList())
        tasks.single().run()
        val screenshot = File(directory, "incidents/incident-1/screenshot.png")
        assertFalse(screenshot.exists())
        assertEquals("CAPTURE_PENDING", captureStatus(directory, 1L).getString("status"))
        store.drainScreenshot()
        assertArrayEquals(png, screenshot.readBytes())
        val status = captureStatus(directory, 1L)
        assertEquals("CAPTURED", status.getString("status"))
        assertEquals("POST_TRIGGER", status.getString("phase"))
        accept = false
        store.observe(fault(2L), emptyList())
        assertEquals("CAPTURE_WORKER_REJECTED", captureStatus(directory, 2L).getString("reason"))
        store.finish()
    }

    @Test fun sameWindowIncidentsCannotStealEachOthersTreeOrScreenshot() {
        val directory = temporary.newFolder("correlation")
        val tasks = mutableListOf<Runnable>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { byteArrayOf(1, 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        store.observe(fault(1L), emptyList())
        tasks.single().run()
        store.drainScreenshot()
        store.observe(fault(2L), emptyList())
        val window = com.freedom.core.accessibility.api.WindowRef("example", "ExampleActivity", 2L, 1)
        val node = com.freedom.core.accessibility.api.AccessibilityNodeSnapshot(
            path = com.freedom.core.accessibility.api.NodePath(emptyList()),
            className = "ExampleView", viewId = "example:id/root", text = null,
            contentDescription = null, bounds = com.freedom.core.accessibility.api.ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 1)
        val snapshot = com.freedom.core.accessibility.api.AccessibilityTreeSnapshot(
            window = window, nodes = listOf(node), visitedNodeCount = 1, truncated = false, capturedAtEpochMs = 103L)
        assertTrue(store.recordPageEvidence("task", 1L, "FAULT", snapshot, 1L))
        val first = JSONObject(RunIncidentEvidenceStore.pageEvidenceFiles(directory).single().readText()).getJSONObject("evidence")
        assertEquals("incident-1", first.getString("incidentId"))
        assertEquals(1L, first.getLong("triggerSequence"))
        assertEquals("INCIDENT_TRIGGER_CAPTURED", first.getString("screenshotStatus"))
        assertTrue(store.recordPageEvidence("task", 1L, "FAULT", snapshot, 2L))
        assertTrue(store.recordPageEvidence("task", 1L, "UNMATCHED", snapshot, 99L))
        val evidence = RunIncidentEvidenceStore.pageEvidenceFiles(directory).map {
            JSONObject(it.readText()).getJSONObject("evidence")
        }
        assertTrue(evidence.any { it.optString("incidentId") == "incident-2" && it.getLong("triggerSequence") == 2L })
        val missing = evidence.single { it.getLong("requestedTriggerSequence") == 99L }
        assertTrue(missing.isNull("incidentId"))
        assertEquals("LAST_KNOWN", missing.getString("phase"))
        assertEquals("TRIGGER_SEQUENCE_NOT_RETAINED_OR_CONTEXT_MISMATCH", missing.getString("missingReason"))
        store.finish()
    }

    @Test fun screenshotWorkerRejectsQueueingBehindAStalledCapture() {
        val worker = createIncidentScreenshotWorker()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            worker.execute {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            try {
                worker.execute { error("must not queue another capture") }
                fail("stalled screenshot must reject new admission")
            } catch (_: RejectedExecutionException) {
                assertEquals(0, worker.queue.size)
            }
        } finally {
            release.countDown()
            worker.shutdownNow()
        }
    }

    // Fault isolation, retention and verified export behavior; no new observation owner.
    @Test
    fun separatesNormalRetryStormUnknownSevereAndCrashWithoutBusinessChanges() = IncidentClassificationFixture().separatesNormalRetryStormUnknownSevereAndCrashWithoutBusinessChanges()

    @Test
    fun producerInfoWithErrorWordsIsNeverReinterpreted() = IncidentClassificationFixture().producerInfoWithErrorWordsIsNeverReinterpreted()

    @Test
    fun signatureIsStableForSameCauseAndChangesForDifferentCause() = IncidentClassificationFixture().signatureIsStableForSameCauseAndChangesForDifferentCause()

    private class IncidentClassificationFixture {
        private fun event(level: RunLogLevel, type: String, result: String? = null) =
            RunDiagnosticInput(type, level, RunLogCategory.TASK, "Test", "literal text", result = result)
                .toEvent("run", 1L, 10L, 10L)

        fun separatesNormalRetryStormUnknownSevereAndCrashWithoutBusinessChanges() {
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

        fun producerInfoWithErrorWordsIsNeverReinterpreted() {
            val typed = RunDiagnosticInput("COMPLETED", RunLogLevel.INFO,
                RunLogCategory.TASK, "Task", "错误=0，失败=0，完成")
                .toEvent("run", 2L, 20L, 20L)
            assertEquals(RunIncidentKind.NORMAL, RunIncidentClassificationPolicy.classify(typed).kind)
            assertEquals(RunIncidentCaptureTier.NONE,
                RunIncidentClassificationPolicy.classify(typed).captureTier)
            assertEquals(RunIncidentCaptureTier.FULL,
                RunIncidentClassificationPolicy.classify(event(RunLogLevel.ERROR, "FAILED")).captureTier)
        }

        fun signatureIsStableForSameCauseAndChangesForDifferentCause() {
            val first = event(RunLogLevel.WARN, "RETRY")
            val same = first.copy(sequence = 99L, timestampEpochMs = 999L, elapsedRealtimeMs = 999L)
            val different = event(RunLogLevel.WARN, "RETRY", result = "DIFFERENT")
            assertEquals(RunIncidentClassificationPolicy.signature(first),
                RunIncidentClassificationPolicy.signature(same))
            org.junit.Assert.assertNotEquals(RunIncidentClassificationPolicy.signature(first),
                RunIncidentClassificationPolicy.signature(different))
            assertEquals(64, RunIncidentClassificationPolicy.signature(first).value.length)
        }
    }

    @Test
    fun redactSensitivePayloadKeepsFieldNameButHidesBody() = LogSafetyFixture().redactSensitivePayloadKeepsFieldNameButHidesBody()

    @Test
    fun malformedOrConflictingAiTraceFieldsCannotOverwriteRunMetadata() = LogSafetyFixture().malformedOrConflictingAiTraceFieldsCannotOverwriteRunMetadata()

    @Test
    fun routineLegacyObservationsDoNotClaimIncidentSlotsButRealWarningsDo() = LogSafetyFixture().routineLegacyObservationsDoNotClaimIncidentSlotsButRealWarningsDo()

    @Test
    fun explicitErrorSeverityIsNotDowngradedWithObservationQualityText() = LogSafetyFixture().explicitErrorSeverityIsNotDowngradedWithObservationQualityText()

    private class LogSafetyFixture {
        fun redactSensitivePayloadKeepsFieldNameButHidesBody() {
            val value = "消息正文=这是用户的私密消息；result=FAILED"
            val result = RunLogBudgetPolicy.redactSensitivePayload(value)

            assertTrue(result.contains("消息正文=<REDACTED>"))
            assertTrue(!result.contains("这是用户的私密消息"))
            assertTrue(result.contains("result=FAILED"))
        }

        fun malformedOrConflictingAiTraceFieldsCannotOverwriteRunMetadata() {
            val prefix = "AI 模型生命周期：component=MODEL；taskId=AI_REPLY_PRIVATE_MESSAGES；"
            val duplicated = prefix + "requestId=first；requestId=second；eventType=MODEL_REQUEST_FINISHED"
            val invalid = prefix + "requestId=secret@example.com；eventType=MODEL_REQUEST_FINISHED"
            val wrongComponent = "AI 模型生命周期：component=SEND；requestId=forged；" +
                "taskId=AI_REPLY_PRIVATE_MESSAGES；eventType=MODEL_REQUEST_FINISHED"
            val wrongEvent = prefix + "requestId=valid-123；eventType=MESSAGE_SEND_COMPLETED"
            for (log in listOf(duplicated, invalid)) {
                val event = RunLogBudgetPolicy.toEvent(log, "RUN_GUARD", 1, 1, 1)
                assertEquals("RUN_GUARD", event.traceId)
                assertEquals("AI_REPLY_PRIVATE_MESSAGES", event.taskId)
                assertEquals("MODEL_REQUEST_FINISHED", event.eventType)
            }
            val spoofed = RunLogBudgetPolicy.toEvent(wrongComponent, "RUN_GUARD", 2, 2, 2)
            assertEquals("RUN_GUARD", spoofed.traceId)
            assertEquals("RUN_GUARD", spoofed.taskId)
            assertEquals("MODEL_REQUEST_FINISHED", spoofed.eventType)
            val crossed = RunLogBudgetPolicy.toEvent(wrongEvent, "RUN_GUARD", 3, 3, 3)
            assertEquals("valid-123", crossed.traceId)
            assertEquals("MESSAGE_SEND_COMPLETED", crossed.eventType)
        }

        fun explicitErrorSeverityIsNotDowngradedWithObservationQualityText() {
            val message = "[ERROR] AI 模式消息读取：状态=DIRECTION_UNKNOWN；OCR失败区域=0"
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(message))
        }

        fun routineLegacyObservationsDoNotClaimIncidentSlotsButRealWarningsDo() {
            val scroll = "22:24:24.795  列表滚动 操作区域：内容列表 说明：检测到内容列表的滚动位置或可见项目发生变化。" +
                "\u001f原始事件名=TYPE_VIEW_SCROLLED；事件类型值=4096；来源应用=com.immomo.momo；" +
                "原始控件类名=androidx.recyclerview.widget.RecyclerView；当前 Activity=com.immomo.momo.maintab.MaintabActivity；" +
                "AI Reply 仅将目标事件用于页面结构观察；UNKNOWN 不参与任务调度；控件坐标范围=[0,156][720,1486]；" +
                "控件 ViewId=com.immomo.momo:id/recyclerview；控件能力=可滚动；注意：这是控件边界，不是手指触摸坐标"
            val routine = listOf(
                scroll,
                "22:22:48.941  导航事务[UNMATCHED]：未找到唯一来源点击；package=com.immomo.momo；targetActivity=com.immomo.momo.message.activity.ChatSettingActivity；sourcePageGeneration=5；targetPageGeneration=6；targetWindowId=97；transitionAtUptimeMs=37750670",
                "22:22:57.540  统一页面恢复[UNMATCHED_OBSERVATION]：未登记导航；targetActivity=com.immomo.momo.message.activity.ChatActivity；等待目标页面指纹，不直接判定UNKNOWN或恢复",
                "22:22:52.876  收到的招呼入口位置记忆[OBSERVED]：previous=UNKNOWN;position=UNKNOWN;reason=NO_CONFIRMED_BASELINE",
                "22:22:51.822  AI Reply 完整模型链路已启动：普通聊天按底部至顶部扫描；进入会话读取消息、调用模型并自动发送；样本目录=/storage/emulated/0/Android/data/com.freedom/files/Documents/FreedomSamples/runs/20261128-222251-67581083",
                "22:22:51.649  目标应用就绪状态[TRANSITION]：UNKNOWN->STARTING；mode=AI_REPLY；package=UNKNOWN；activity=UNKNOWN；windowId=-1；pageGeneration=-1；reason=AI Reply 页面运行时启动；等待目标应用正式就绪",
                "22:22:57.518  目标应用就绪状态[TRANSITION]：STARTING->UNKNOWN；mode=NONE；package=UNKNOWN；activity=UNKNOWN；windowId=-1；pageGeneration=-1；reason=检测到窗口或Activity变化；必须重新确认目标应用和业务页面就绪",
                "22:23:26.494  目标应用就绪状态[TRANSITION]：UNKNOWN->READY；mode=AI_REPLY；package=com.immomo.momo；activity=com.immomo.momo.maintab.MaintabActivity；windowId=83；pageGeneration=10；reason=目标应用前台静默5000ms已完成，Activity、窗口及业务页面条件均已确认"
            )
            for ((index, message) in routine.withIndex()) {
                val event = RunLogBudgetPolicy.toEvent(message, "run", index.toLong() + 1, 100L, 100L)
                assertEquals(message, RunLogLevel.INFO, event.level)
                assertEquals(null, RunIncidentEvidencePolicy.triggerLevel(event))
                val legacyWarning = event.copy(level = RunLogLevel.WARN, result = "WARNING_OR_UNCERTAIN")
                assertEquals(null, RunIncidentEvidencePolicy.triggerLevel(legacyWarning))
                assertEquals(RunLogLevel.WARN, RunIncidentEvidencePolicy.triggerLevel(
                    legacyWarning.copy(severitySource = RunLogSeveritySource.PRODUCER_DECLARED)
                ))
                for (suffix in listOf("；TIMEOUT", "；读取失败")) {
                    val failure = RunLogBudgetPolicy.toEvent(message + suffix, "run", 100L, 200L, 200L)
                    assertTrue(failure.level != RunLogLevel.INFO)
                    assertTrue(RunIncidentEvidencePolicy.triggerLevel(failure) != null)
                }
            }
            val actualFailure = RunLogBudgetPolicy.toEvent(
                "22:23:58.948  PRIVATE_INTERCEPTION WAIT stage=INTERCEPTION_TAP_SWITCH;reason=INTERCEPTION_SETTINGS_STATE_UNKNOWN",
                "run", 101L, 200L, 200L
            )
            assertEquals(RunLogLevel.WARN, RunIncidentEvidencePolicy.triggerLevel(actualFailure))
        }
    }

    @Test
    fun interleavedTransactionsAndUnrelatedSuccessDoNotEraseFailureStreak() = IncidentLifecycleFixture(temporary).interleavedTransactionsAndUnrelatedSuccessDoNotEraseFailureStreak()

    @Test
    fun exactRecoveryTerminalClearsOnlyItsOwnStreakAndNewIncidentStartsAtOne() = IncidentLifecycleFixture(temporary).exactRecoveryTerminalClearsOnlyItsOwnStreakAndNewIncidentStartsAtOne()

    @Test
    fun repeatsAfterCaptureWindowMergeAndOnlyExactTerminalProofResolves() = IncidentLifecycleFixture(temporary).repeatsAfterCaptureWindowMergeAndOnlyExactTerminalProofResolves()

    @Test
    fun explicitFailedModelRequestRemainsCountedAsUnresolved() = IncidentLifecycleFixture(temporary).explicitFailedModelRequestRemainsCountedAsUnresolved()

    @Test
    fun sendSegmentConfirmationDoesNotSettleWholeSendAndInterruptedClosedWindowIsMarked() = IncidentLifecycleFixture(temporary).sendSegmentConfirmationDoesNotSettleWholeSendAndInterruptedClosedWindowIsMarked()

    @Test
    fun explicitRequestGenerationConflictDoesNotAssociateEvenWithSameTrace() = IncidentLifecycleFixture(temporary).explicitRequestGenerationConflictDoesNotAssociateEvenWithSameTrace()

    @Test
    fun opensCaptureThenExpiresWithoutNextBusinessEvent() = IncidentLifecycleFixture(temporary).opensCaptureThenExpiresWithoutNextBusinessEvent()

    @Test
    fun boundedCaptureAndUnrelatedNormalEventNeverBecomeBusinessRecoveryProof() = IncidentLifecycleFixture(temporary).boundedCaptureAndUnrelatedNormalEventNeverBecomeBusinessRecoveryProof()

    private class IncidentLifecycleFixture(private val folder: TemporaryFolder) {
        fun opensCaptureThenExpiresWithoutNextBusinessEvent() {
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

        fun boundedCaptureAndUnrelatedNormalEventNeverBecomeBusinessRecoveryProof() {
            val dir = folder.newFolder()
            val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
            store.observe(event(1, RunLogLevel.WARN), emptyList())
            store.observe(event(2, RunLogLevel.INFO, "ORDINARY_LOG"), emptyList())
            store.finish()
            assertTrue(File(dir, "incidents/incident-1/capture_end.json").isFile)
            assertFalse(File(dir, "incidents/incident-1/transaction.json").readText().contains("\"state\":\"RESOLVED\""))
        }

        private fun event(seq: Long, level: RunLogLevel, kind: String = "RETRY",
                          result: String? = null) = RunDiagnosticInput(
            eventType = kind, level = level, category = RunLogCategory.TASK,
            component = "State", message = "safe", taskId = "private",
            traceId = "same_trace", reason = "SAME_CAUSE", result = result
        ).toEvent("run", seq, 1_000L + seq * 100L, seq * 100L)

        fun interleavedTransactionsAndUnrelatedSuccessDoNotEraseFailureStreak() {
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

        fun exactRecoveryTerminalClearsOnlyItsOwnStreakAndNewIncidentStartsAtOne() {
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

        fun repeatsAfterCaptureWindowMergeAndOnlyExactTerminalProofResolves() {
            val directory = folder.newFolder()
            val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
            fun model(n: Long, type: String, level: RunLogLevel, result: String, generation: Long = 7) =
                event(n, level, result = result).copy(component = "AiModel", eventType = type,
                    requestGeneration = generation, elapsedRealtimeMs = n * 40_000L)
            val trigger = model(1, "MODEL_ATTEMPT_FINISHED", RunLogLevel.WARN, "EMPTY_MODEL_OUTPUT")
            val key = requireNotNull(RunIncidentEvidencePolicy.transactionKey(trigger))
            val foreignTerminal = model(3, "MODEL_REQUEST_FINISHED", RunLogLevel.INFO, "SUCCEEDED", 8)
            assertNull(RunIncidentEvidencePolicy.outcome(foreignTerminal, key))
            assertNull(RunIncidentEvidencePolicy.outcome(foreignTerminal.copy(requestGeneration = 7L, taskId = "other"), key))
            store.observe(trigger, emptyList())
            store.observe(model(2, "MODEL_ATTEMPT_FINISHED", RunLogLevel.WARN, "EMPTY_MODEL_OUTPUT"), emptyList())
            assertEquals(1L, store.stats.captured)
            assertEquals(1L, store.stats.merged)
            store.observe(model(3, "MODEL_REQUEST_FINISHED", RunLogLevel.INFO, "SUCCEEDED", 8), emptyList())
            assertEquals(0L, store.stats.resolved)
            store.observe(model(4, "MODEL_ATTEMPT_FINISHED", RunLogLevel.INFO, "VALID_DECISION"), emptyList())
            assertEquals(0L, store.stats.resolved)
            store.observe(model(5, "MODEL_RETRY_EXECUTING", RunLogLevel.INFO, "EXECUTING"), emptyList())
            assertEquals(RunIncidentEvidencePolicy.Outcome.RECOVERING,
                RunIncidentEvidenceStore.transactionState(java.io.File(directory, "incidents/incident-1")))
            store.observe(model(6, "MODEL_REQUEST_FINISHED", RunLogLevel.INFO, "SUCCEEDED"), emptyList())
            assertEquals(1L, store.stats.resolved)
            assertTrue(RunIncidentEvidencePolicy.Lifecycle.canMerge(RunIncidentEvidencePolicy.Outcome.OPEN))
            assertTrue(RunIncidentEvidencePolicy.Lifecycle.canMerge(RunIncidentEvidencePolicy.Outcome.RECOVERING))
            for (outcome in listOf(RunIncidentEvidencePolicy.Outcome.RESOLVED,
                RunIncidentEvidencePolicy.Outcome.UNRESOLVED, RunIncidentEvidencePolicy.Outcome.INTERRUPTED)) {
                assertFalse(RunIncidentEvidencePolicy.Lifecycle.canMerge(outcome))
            }
            val original = java.io.File(directory, "incidents/incident-1")
            val summary = java.io.File(original, "transaction.json").readText()
            assertTrue(summary.contains("\"occurrences\":2"))
            assertTrue(summary.contains("\"progressEvents\":1"))
            assertTrue(summary.contains("\"lastProgressSequence\":5"))
            assertTrue(java.io.File(original, "latest_evidence.json").readText().contains("\"sequence\":6"))
            store.observe(model(7, "MODEL_ATTEMPT_FINISHED", RunLogLevel.WARN, "EMPTY_MODEL_OUTPUT"), emptyList())
            store.finish()
            assertEquals(2L, store.stats.captured)
            assertEquals(1L, store.stats.unresolved)
            assertEquals(RunIncidentEvidencePolicy.Outcome.RESOLVED, RunIncidentEvidenceStore.transactionState(original))
        }

        fun explicitFailedModelRequestRemainsCountedAsUnresolved() {
            val directory = folder.newFolder()
            val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
            val trigger = event(1, RunLogLevel.WARN, result = "EMPTY_MODEL_OUTPUT").copy(
                component = "AiModel", eventType = "MODEL_ATTEMPT_FINISHED", requestGeneration = 7)
            store.observe(trigger, emptyList())
            store.observe(event(2, RunLogLevel.INFO, result = "FAILED").copy(component = "AiModel",
                eventType = "MODEL_REQUEST_FINISHED", requestGeneration = 7), emptyList())
            assertEquals(RunIncidentEvidencePolicy.Outcome.UNRESOLVED,
                RunIncidentEvidenceStore.transactionState(java.io.File(directory, "incidents/incident-1")))
            assertEquals(1L, store.stats.unresolved)
            assertEquals(0L, store.stats.resolved)
            store.finish()
            assertEquals(1L, store.stats.unresolved)
        }

        fun sendSegmentConfirmationDoesNotSettleWholeSendAndInterruptedClosedWindowIsMarked() {
            val directory = folder.newFolder()
            val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
            fun send(n: Long, type: String, level: RunLogLevel, result: String) =
                event(n, level, result = result).copy(component = "AiSend", eventType = type,
                    requestGeneration = 1, elapsedRealtimeMs = n * 40_000L)
            store.observe(send(1, "MESSAGE_SEND_UNCERTAIN", RunLogLevel.WARN, "UNKNOWN"), emptyList())
            store.observe(send(2, "MESSAGE_SEND_CONFIRMED", RunLogLevel.INFO, "CONFIRMED"), emptyList())
            val incident = java.io.File(directory, "incidents/incident-1")
            assertTrue(java.io.File(incident, "capture_end.json").exists())
            assertEquals(RunIncidentEvidencePolicy.Outcome.RECOVERING, RunIncidentEvidenceStore.transactionState(incident))
            assertEquals(0L, RunIncidentEvidenceStore.recoverInterrupted(directory))
            assertEquals(RunIncidentEvidencePolicy.Outcome.INTERRUPTED, RunIncidentEvidenceStore.transactionState(incident))
        }

        fun explicitRequestGenerationConflictDoesNotAssociateEvenWithSameTrace() {
            val trigger = event(1, RunLogLevel.ERROR).copy(requestGeneration = 1)
            val stale = event(2, RunLogLevel.INFO).copy(requestGeneration = 2)
            assertNull(RunIncidentEvidencePolicy.relation(trigger, stale))
        }
    }

    @Test
    fun firstEvidencePreservedAndSameReasonStructureDeduplicated() = NodeReserveFixture(temporary).firstEvidencePreservedAndSameReasonStructureDeduplicated()

    @Test
    fun ordinaryIncidentCapacityCannotConsumeNodeReserveAndFirstEvidenceSurvivesLimit() = NodeReserveFixture(temporary).ordinaryIncidentCapacityCannotConsumeNodeReserveAndFirstEvidenceSurvivesLimit()

    private class NodeReserveFixture(private val temp: TemporaryFolder) {
        private fun snapshot(checked: Boolean = false, at: Long = 100L, generation: Long = 4L): AccessibilityTreeSnapshot {
            val window = WindowRef("com.immomo.momo", "ChatSettingActivity", generation, 7)
            val node = AccessibilityNodeSnapshot(
                path = NodePath(emptyList()), className = "android.widget.CompoundButton",
                viewId = "com.immomo.momo:id/btn_switch", text = "DO_NOT_EXPORT_MESSAGE",
                contentDescription = "DO_NOT_EXPORT_CONTACT", bounds = ScreenRect(0, 0, 100, 100),
                visible = true, enabled = true, checkable = true, checked = checked, clickable = true,
                longClickable = false, scrollable = false, editable = false, selected = false,
                focused = false, childCount = 0, packageName = window.packageName, windowId = window.windowId
            )
            return AccessibilityTreeSnapshot(window, listOf(node), 1, false,
                capturedAtEpochMs = at, windowId = window.windowId, textCapture = NodeTextCapture.NONE)
        }

        private fun store(directory: File) = RunIncidentEvidenceStore(directory, encode = { "{}" })

        fun firstEvidencePreservedAndSameReasonStructureDeduplicated() {
            val directory = temp.newFolder()
            val store = store(directory)
            assertTrue(store.recordPageEvidence("AI_REPLY_PRIVATE_MESSAGES", 2, "PRIVATE_INTERCEPTION:OPEN_CONTROL:UNKNOWN", snapshot()))
            assertFalse(store.recordPageEvidence("AI_REPLY_PRIVATE_MESSAGES", 2, "PRIVATE_INTERCEPTION:OPEN_CONTROL:UNKNOWN", snapshot(at = 200)))
            assertTrue(store.recordPageEvidence("AI_REPLY_PRIVATE_MESSAGES", 2, "PRIVATE_INTERCEPTION:OPEN_CONTROL:UNKNOWN", snapshot(checked = true)))
            assertTrue(store.recordPageEvidence("AI_REPLY_PRIVATE_MESSAGES", 2, "OTHER_REASON", snapshot()))
            assertTrue(store.recordPageEvidence("AI_REPLY_PRIVATE_MESSAGES", 2, "OTHER_REASON", snapshot(generation = 5)))
            val files = RunIncidentEvidenceStore.pageEvidenceFiles(directory)
            assertEquals(4, files.size)
            assertEquals(files, RunIncidentEvidenceStore.files(directory))
            val first = files.first().readText()
            assertTrue(first.contains("ChatSettingActivity"))
            assertTrue(first.contains("btn_switch"))
            assertTrue(first.contains("\"capturePriority\":\"ANOMALY\""))
            assertTrue(first.contains("\"runGeneration\":2"))
            assertTrue(first.contains("\"capturedAtEpochMs\": 100"))
            assertFalse(first.contains("DO_NOT_EXPORT"))
            assertFalse(store.recordPageEvidence("AI_REPLY_PRIVATE_MESSAGES", 2, "BAD_REASON", snapshot().copy(textCapture = NodeTextCapture.EPHEMERAL)))
            assertFalse(store.recordPageEvidence("AI_REPLY_PRIVATE_MESSAGES", 2, "BAD_REASON", snapshot().copy(windowId = 8)))
        }

        fun ordinaryIncidentCapacityCannotConsumeNodeReserveAndFirstEvidenceSurvivesLimit() {
            val directory = temp.newFolder()
            val store = store(directory)
            for (i in 1L..40L) {
                store.observe(RunDiagnosticEvent(
                    sequence = i, eventId = "event-$i", runId = "run", taskId = "task", traceId = "trace-$i",
                    timestampEpochMs = i, elapsedRealtimeMs = i, level = RunLogLevel.WARN,
                    category = RunLogCategory.NAVIGATION, component = "Test", eventType = "failure", message = "bounded"
                ), emptyList())
            }
            assertTrue(store.stats.rejected > 0)
            for (i in 1..RunIncidentEvidenceStore.MAX_PAGE_EVIDENCE) {
                assertTrue(store.recordPageEvidence("ACCOUNT_BROWSE", 1, "REASON_$i", snapshot()))
            }
            val files = RunIncidentEvidenceStore.pageEvidenceFiles(directory)
            val first = files.first().readBytes()
            assertFalse(store.hasPageEvidenceCapacity)
            assertFalse(store.recordPageEvidence("ACCOUNT_BROWSE", 1, "OVER_LIMIT", snapshot()))
            assertEquals(RunIncidentEvidenceStore.MAX_PAGE_EVIDENCE, files.size)
            assertArrayEquals(first, files.first().readBytes())
            assertTrue(files.all { it.length() <= RunIncidentEvidenceStore.MAX_PAGE_EVIDENCE_BYTES })
        }
    }

    @Test
    fun failedManifestDoesNotPublishOrDeleteSourceAndMismatchRefusesReuse() = IncidentRetentionFixture(temporary).failedManifestDoesNotPublishOrDeleteSourceAndMismatchRefusesReuse()

    @Test
    fun independentLimitEvictsResolvedBeforeUnresolvedEvenWhenResolvedIsNewer() = IncidentRetentionFixture(temporary).independentLimitEvictsResolvedBeforeUnresolvedEvenWhenResolvedIsNewer()

    private class IncidentRetentionFixture(private val temp: TemporaryFolder) {
        private fun run(root: File, id: String, state: String): File {
            val directory = File(root, id)
            val incident = File(directory, "incidents/incident-1")
            check(incident.mkdirs())
            File(incident, "transaction.json").writeText("""{"state":"$state","occurrences":2}""")
            File(incident, "timeline.jsonl").writeText("frozen")
            File(directory, "events.jsonl").writeText("ordinary")
            File(directory, "diagnostic_report.json").writeText("report")
            return directory
        }

        private fun manifest(directory: File) {
            File(directory, "diagnostic_manifest.json").writeText("test-manifest")
        }

        fun failedManifestDoesNotPublishOrDeleteSourceAndMismatchRefusesReuse() {
            val source = run(temp.newFolder("runs"), "run-1", "UNRESOLVED")
            val history = temp.newFolder("history")
            val store = RunIncidentHistoryStore(history)
            assertFalse(store.preserve(source) { error("simulated disk error") })
            assertTrue(File(source, "incidents/incident-1/timeline.jsonl").isFile)
            assertFalse(File(history, "run-1").exists())
            assertTrue(store.preserve(source, ::manifest))
            File(source, "incidents/incident-1/timeline.jsonl").writeText("changed")
            assertFalse(store.preserve(source, ::manifest))
        }

        fun independentLimitEvictsResolvedBeforeUnresolvedEvenWhenResolvedIsNewer() {
            val runs = temp.newFolder("runs")
            val history = temp.newFolder("history")
            val store = RunIncidentHistoryStore(history, maxRuns = 1, maxBytes = 1024 * 1024L)
            assertTrue(store.preserve(run(runs, "older", "UNRESOLVED"), ::manifest))
            assertTrue(store.preserve(run(runs, "newer", "RESOLVED"), ::manifest))
            assertEquals(1, store.prune())
            assertTrue(File(history, "older").isDirectory)
            assertFalse(File(history, "newer").exists())
        }
    }

    @Test
    fun detectsChangedSourceFileAfterManifestCreation() = ArchiveIntegrityFixture().detectsChangedSourceFileAfterManifestCreation()

    private class ArchiveIntegrityFixture {
        fun detectsChangedSourceFileAfterManifestCreation() {
            val root = Files.createTempDirectory("freedom-archive-tamper").toFile()
            try {
                val run = File(root, "run-2").apply { mkdirs() }
                File(run, "run.jsonl").writeText("start")
                File(run, "run_manifest.json").writeText("metadata")
                val snapshot = SessionSampleArchiveIntegrity.writeManifest(run, "run-2", 5678L, emptyList())
                File(run, "run.jsonl").writeText("changed")

                val result = SessionSampleArchiveIntegrity.verifyDirectory(run, snapshot)
                assertFalse(result.valid)
                assertTrue(result.errors.any { it.contains("SHA-256") })

                File(run, "run.jsonl").writeText("start")
                File(run, SessionSampleArchiveIntegrity.MANIFEST_NAME).writeText("tampered manifest")
                val manifestResult = SessionSampleArchiveIntegrity.verifyDirectory(run, snapshot)
                assertFalse(manifestResult.valid)
                assertTrue(manifestResult.errors.any { it.contains("完整性清单 SHA-256") })
            } finally {
                root.deleteRecursively()
            }
        }
    }

    @Test
    fun rejectsExistingZipWhoseEmbeddedFileHashWasTampered() = ArchiveRecoveryFixture().rejectsExistingZipWhoseEmbeddedFileHashWasTampered()

    @Test
    fun neverTouchesRunOwnedByCurrentProcess() = ArchiveRecoveryFixture().neverTouchesRunOwnedByCurrentProcess()

    private class ArchiveRecoveryFixture {
        fun neverTouchesRunOwnedByCurrentProcess() {
            val runs = Files.createTempDirectory("freedom-recovery-active-process").toFile()
            try {
                val runId = "20261109-120001-124"
                val run = createRun(runs, runId)
                assertTrue(SessionSampleArchiveRecovery.writeOwnerMarker(runs, runId, 1L))

                val report = SessionSampleArchiveRecovery.recoverPendingRuns(runs, nowEpochMs = 100_000L)

                assertEquals(0, report.recoveredCount)
                assertEquals(1, report.skippedActiveCount)
                assertTrue(run.isDirectory)
                assertFalse(File(runs, "$runId.zip").exists())
            } finally {
                runs.deleteRecursively()
            }
        }

        fun rejectsExistingZipWhoseEmbeddedFileHashWasTampered() {
            val runs = Files.createTempDirectory("freedom-recovery-tampered-existing-zip").toFile()
            try {
                val runId = "20261109-120005-128"
                val run = createRun(runs, runId)
                val snapshot = SessionSampleArchiveIntegrity.writeManifest(run, runId, 5_000L, emptyList())
                val zip = File(runs, "$runId.zip")
                java.util.zip.ZipOutputStream(zip.outputStream()).use { output ->
                    run.walkTopDown().filter(File::isFile).forEach { file ->
                        val name = file.relativeTo(run).invariantSeparatorsPath
                        output.putNextEntry(java.util.zip.ZipEntry(name))
                        if (name == "runtime_logs.txt") output.write("tampered\n".toByteArray())
                        else file.inputStream().use { it.copyTo(output) }
                        output.closeEntry()
                    }
                }
                assertFalse(SessionSampleArchiveIntegrity.verifyZip(zip, snapshot).valid)
                assertFalse(SessionSampleArchiveIntegrity.verifyZipAgainstEmbeddedManifest(zip).valid)
                File(runs, ".$runId.active.json").writeText(
                    "{\"runId\":\"$runId\",\"ownerProcessToken\":\"dead-process-token\"}"
                )

                val report = SessionSampleArchiveRecovery.recoverPendingRuns(runs, nowEpochMs = 6_000L)

                assertEquals(1, report.recoveredCount)
                assertEquals(0, report.failedCount)
                assertFalse(run.exists())
                assertTrue(SessionSampleArchiveIntegrity.verifyZipAgainstEmbeddedManifest(zip).valid)
            } finally {
                runs.deleteRecursively()
            }
        }

        private fun createRun(runs: File, runId: String): File = File(runs, runId).apply {
            check(mkdirs())
            File(this, "run.jsonl").writeText(
                "{\"event\":\"run_started\",\"runId\":\"$runId\",\"startedAt\":1000}\n"
            )
            File(this, "run_manifest.json").writeText("{\"schemaVersion\":3}")
            File(this, "runtime_logs.txt").writeText("monitor started\n")
        }
    }

    @Test
    fun verifiedExportCleansOnlySelectedUnchangedSourcesAndProtectsReferences() = ExportReadbackFixture().verifiedExportCleansOnlySelectedUnchangedSourcesAndProtectsReferences()

    @Test
    fun failedReadbackAndChangedOrActiveSourcesNeverAuthorizeDeletion() = ExportReadbackFixture().failedReadbackAndChangedOrActiveSourcesNeverAuthorizeDeletion()

    private class ExportReadbackFixture {
        fun verifiedExportCleansOnlySelectedUnchangedSourcesAndProtectsReferences() {
            val root = Files.createTempDirectory("freedom-export-cleanup").toFile()
            try {
                val samples = File(root, "samples").apply { mkdirs() }
                val runs = File(root, "diagnostics/runs").apply { mkdirs() }
                val selected = createRunArchive(samples, "selected.zip", "selected", 1L, 2L, 0, 0, false, diagnosticRunId = "shared")
                val remaining = createRunArchive(samples, "remaining.zip", "remaining", 1L, 2L, 0, 0, false, diagnosticRunId = "shared")
                val diagnostic = File(runs, "shared").apply { mkdirs() }
                File(diagnostic, "diagnostic_manifest.json").writeText("{}")
                File(diagnostic, "events.jsonl").writeText("evidence")
                val output = File(root, "out.zip")
                val receipt = SessionSampleArchiveManager.createExportBundle(
                    listOf(requireNotNull(SessionSampleArchiveManager.inspect(selected))), runs, output
                )
                assertTrue(selected.isFile)
                val result = SessionSampleArchiveManager.cleanupAfterVerifiedExport(receipt, output.inputStream(), samples, runs) { it(emptySet()) }
                assertEquals(1, result.deleted)
                assertEquals(1, result.retained)
                assertFalse(selected.exists())
                assertTrue(remaining.isFile)
                assertTrue(diagnostic.isDirectory)
                val second = SessionSampleArchiveManager.createExportBundle(
                    listOf(requireNotNull(SessionSampleArchiveManager.inspect(remaining))), runs, output
                )
                val finalResult = SessionSampleArchiveManager.cleanupAfterVerifiedExport(second, output.inputStream(), samples, runs) { it(emptySet()) }
                assertEquals(2, finalResult.deleted)
                assertFalse(diagnostic.exists())
                assertFalse(remaining.exists())
            } finally { root.deleteRecursively() }
        }

        fun failedReadbackAndChangedOrActiveSourcesNeverAuthorizeDeletion() {
            val root = Files.createTempDirectory("freedom-export-verify").toFile()
            try {
                val samples = File(root, "samples").apply { mkdirs() }
                val runs = File(root, "diagnostics/runs").apply { mkdirs() }
                fun diagnostic(id: String): File = File(runs, id).apply {
                    mkdirs()
                    File(this, "diagnostic_manifest.json").writeText("{}")
                    File(this, "events.jsonl").writeText("original")
                }
                val changed = diagnostic("changed")
                val active = diagnostic("active")
                val stable = diagnostic("stable")
                val retained = File(runs.parentFile, "incident_history/retained").apply { mkdirs() }
                File(retained, "incident_retention.json").writeText("{}")
                File(retained, "incidents").mkdirs()
                File(retained, "incidents/transaction.json").writeText("evidence")
                val output = File(root, "out.zip")
                val receipt = SessionSampleArchiveManager.createExportBundle(emptyList(), runs, output, includeAllDiagnostics = true)
                val invalid = runCatching {
                    SessionSampleArchiveManager.cleanupAfterVerifiedExport(receipt, byteArrayOf(1).inputStream(), samples, runs) { it(emptySet()) }
                }
                assertTrue(invalid.isFailure)
                assertTrue(stable.isDirectory)
                File(changed, "events.jsonl").writeText("new evidence")
                val result = SessionSampleArchiveManager.cleanupAfterVerifiedExport(receipt, output.inputStream(), samples, runs) { it(setOf("active")) }
                assertEquals(2, result.deleted)
                assertEquals(2, result.retained)
                assertTrue(changed.isDirectory)
                assertTrue(active.isDirectory)
                assertFalse(stable.exists())
                assertFalse(retained.exists())
            } finally { root.deleteRecursively() }
        }

        private fun createRunArchive(
            directory: File,
            fileName: String,
            runId: String,
            startedAt: Long,
            finishedAt: Long,
            sessionLists: Int,
            chatBatches: Int,
            includeChatSamples: Boolean,
            includeCompleteEvidence: Boolean = false,
            diagnosticRunId: String? = null
        ): File {
            val file = File(directory, fileName)
            ZipOutputStream(file.outputStream()).use { output ->
                writeEntry(output, "run.jsonl", """
                    {"event":"run_started","runId":"$runId","diagnosticRunId":${diagnosticRunId?.let { "\"$it\"" } ?: "null"},"startedAt":$startedAt}
                    {"event":"run_finished","finishedAt":$finishedAt,"sessionLists":$sessionLists,"chatBatches":$chatBatches}
                """.trimIndent() + "\n")
                writeEntry(output, "session_lists.jsonl", "{}\n")
                if (includeChatSamples) writeEntry(output, "chat_samples.jsonl", "run-first-chat")
                if (includeCompleteEvidence) {
                    writeEntry(output, "archive_manifest.json", "{\"schemaVersion\":1,\"integrityStatus\":\"HASH_INVENTORY_CREATED_WITH_CAPTURE_WARNINGS\",\"captureWarnings\":[\"NODE_TREE_SAMPLE_LIMIT_REACHED\"]}")
                    writeEntry(output, "run_manifest.json", "{\"nodeTreeCaptureCount\":1,\"selectorDiagnosticCount\":1}")
                    writeEntry(output, "runtime_logs.txt", "06:00:00.000  monitor started\n")
                    writeEntry(output, "runtime_logs.jsonl", "{\"sequence\":1}\n")
                    writeEntry(output, "event_timeline.jsonl", "{\"type\":\"WINDOW_CONTENT_CHANGED\"}\n")
                    writeEntry(output, "node_search.jsonl", "{\"matchCount\":1}\n")
                    writeEntry(output, "node_trees/page_001.json", "{}")
                }
                writeEntry(output, "screenshots/shot.png", "png-data")
            }
            return file
        }

        private fun writeEntry(output: ZipOutputStream, name: String, content: String) {
            output.putNextEntry(ZipEntry(name))
            output.write(content.toByteArray(Charsets.UTF_8))
            output.closeEntry()
        }
    }

    @Test
    fun warningAndCriticalBudgetsCannotConsumeEachOtherOrNormalRetention() = LogLaneFixture(temporary).warningAndCriticalBudgetsCannotConsumeEachOtherOrNormalRetention()

    @Test
    fun queueReservesKeepNormalAndWarningPressureOutOfCriticalAndSealCapacity() = LogLaneFixture(temporary).queueReservesKeepNormalAndWarningPressureOutOfCriticalAndSealCapacity()

    private class LogLaneFixture(private val temp: TemporaryFolder) {
        fun warningAndCriticalBudgetsCannotConsumeEachOtherOrNormalRetention() {
            val directory = temp.newFolder()
            val store = RunEventRollingStore(directory, 8, 4, 4, 4, 4)
            val warning = RunEventRollingStore.Lane.WARNING
            val critical = RunEventRollingStore.Lane.CRITICAL
            assertEquals(RunEventRollingStore.Status.WRITTEN, store.append(warning, "100").status)
            assertEquals(RunEventRollingStore.Status.BUDGET_REJECTED, store.append(warning, "101").status)
            assertEquals(RunEventRollingStore.Status.WRITTEN, store.append(critical, "200").status)
            assertEquals(RunEventRollingStore.Status.BUDGET_REJECTED, store.append(critical, "201").status)
            assertEquals(RunEventRollingStore.Status.WRITTEN, store.append(RunEventRollingStore.Lane.NORMAL, "300").status)
            assertEquals(RunEventRollingStore.Status.WRITTEN, store.append(RunEventRollingStore.Lane.LIFECYCLE, "400").status)
            RunEventRollingStore.seal(directory) { it.toLong() }
            assertEquals(listOf("100", "200", "300", "400"), RunEventRollingStore.sources(directory).single().readLines())
        }

        fun queueReservesKeepNormalAndWarningPressureOutOfCriticalAndSealCapacity() {
            val normal = RunEventRollingStore.Lane.NORMAL
            val warning = RunEventRollingStore.Lane.WARNING
            val critical = RunEventRollingStore.Lane.CRITICAL
            assertTrue(RunEventRollingStore.canEnqueue(normal, 129))
            assertFalse(RunEventRollingStore.canEnqueue(normal, 128))
            assertTrue(RunEventRollingStore.canEnqueue(warning, 128))
            assertFalse(RunEventRollingStore.canEnqueue(warning, 64))
            assertTrue(RunEventRollingStore.canEnqueue(critical, 64))
            assertFalse(RunEventRollingStore.canEnqueue(critical, 1))
        }
    }
}


class RunEventRollingStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun normalCapacityEvictsOldestChunksAndContinuesWithoutTouchingProtectedLanes() {
        val directory = temp.newFolder()
        val store = RunEventRollingStore(directory, normalLimit = 12, warningLimit = 8,
            criticalLimit = 8, lifecycleLimit = 8, segmentLimit = 6)
        val lane = RunEventRollingStore.Lane.NORMAL
        assertEquals(RunEventRollingStore.Status.WRITTEN, store.append(RunEventRollingStore.Lane.LIFECYCLE, "0").status)
        assertEquals(RunEventRollingStore.Status.WRITTEN, store.append(RunEventRollingStore.Lane.WARNING, "1").status)
        assertEquals(RunEventRollingStore.Status.WRITTEN, store.append(RunEventRollingStore.Lane.CRITICAL, "2").status)
        for (n in 10..13) assertEquals(RunEventRollingStore.Status.WRITTEN, store.append(lane, n.toString()).status)
        val rotated = store.append(lane, "14")
        assertEquals(RunEventRollingStore.Status.WRITTEN, rotated.status)
        assertEquals(2L, rotated.evictedRecords)
        assertEquals(6L, rotated.evictedBytes)
        assertEquals(RunEventRollingStore.Status.WRITTEN, store.append(lane, "15").status)
        assertEquals(RunEventRollingStore.Status.WRITTEN, store.append(RunEventRollingStore.Lane.LIFECYCLE, "99").status)
        RunEventRollingStore.seal(directory) { it.toLong() }
        assertEquals(listOf("0", "1", "2", "12", "13", "14", "15", "99"),
            RunEventRollingStore.sources(directory).single().readLines())
    }

    @Test fun restartSealsSpoolOnceAndLegacyCanonicalFileWinsOverInterruptedCleanup() {
        val directory = temp.newFolder()
        val store = RunEventRollingStore(directory, 12, 8, 8, 8, 6)
        store.append(RunEventRollingStore.Lane.NORMAL, "5")
        store.append(RunEventRollingStore.Lane.CRITICAL, "3")
        assertFalse(java.io.File(directory, "events.jsonl").exists())
        java.io.File(directory, "events.jsonl.sealing").writeText("stale")
        RunEventRollingStore.seal(directory) { it.toLong() }
        assertEquals(listOf("3", "5"), RunEventRollingStore.sources(directory).single().readLines())
        java.io.File(directory, "event_segments").mkdirs()
        java.io.File(directory, "event_segments/critical.jsonl").writeText("3\n")
        RunEventRollingStore.seal(directory) { it.toLong() }
        assertEquals(listOf("3", "5"), RunEventRollingStore.sources(directory).single().readLines())
        assertFalse(java.io.File(directory, "event_segments").exists())
    }
}

class RunIncidentHistoryStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private fun run(root: File, id: String, state: String): File {
        val directory = File(root, id)
        val incident = File(directory, "incidents/incident-1")
        check(incident.mkdirs())
        File(incident, "transaction.json").writeText("""{"state":"$state","occurrences":2}""")
        File(incident, "timeline.jsonl").writeText("frozen")
        File(directory, "events.jsonl").writeText("ordinary")
        File(directory, "diagnostic_report.json").writeText("report")
        return directory
    }

    private fun manifest(directory: File) {
        File(directory, "diagnostic_manifest.json").writeText("test-manifest")
    }

    @Test fun normalPruneCanPreserveIncidentCopyButNotOrdinaryRunFiles() {
        val runs = temp.newFolder("runs")
        val history = temp.newFolder("history")
        val source = run(runs, "run-1", "UNRESOLVED")
        val store = RunIncidentHistoryStore(history)
        assertTrue(store.preserve(source, ::manifest))
        assertTrue(store.preserve(source, ::manifest))
        assertTrue(source.deleteRecursively())
        assertEquals("frozen", File(history, "run-1/incidents/incident-1/timeline.jsonl").readText())
        assertFalse(File(history, "run-1/events.jsonl").exists())
        assertTrue(File(history, "run-1/incident_retention.json").isFile)
    }

}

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
