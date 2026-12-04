package com.freedom.data

import com.freedom.ui.logs.SessionSampleArchiveManager
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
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

/** Independent resource boundaries; this does not represent an Android ANR or heap measurement. */
class RunDiagnosticsStabilityTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun typedRecoveryProgressKeepsOneIncidentAndExactTerminalProof() {
        val inputs = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        val manager = com.freedom.features.recovery.UnifiedRecoveryTransactionManager(
            currentRunGeneration = { 1L }, onDiagnosticLog = inputs::add)
        val reducer = com.freedom.features.recovery.UnifiedRecoveryTransactionStateMachine()
        val dispatcher = com.freedom.features.recovery.RecoveryEventDispatcher(reducer, sharedManager = manager)
        val identity = com.freedom.features.recovery.RecoveryEventIdentity(
            "task", "route", 1L, "checkpoint", 1L, "SERVICE_RECONNECT_CHECKPOINT")
        val types = com.freedom.core.logging.RunIncidentEvidencePolicy
        dispatcher.activate(identity)
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.CheckpointLoaded(com.freedom.features.recovery.RecoveryTransactionEvent.Source.SERVICE_RECONNECT))
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.VerificationStarted(1))
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.VerificationSample(true))
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.VerificationSample(true))
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.ResumeRequested)
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.ResumeCompleted)
        assertTrue(inputs.isNotEmpty())
        assertTrue(inputs.all { it.level == RunLogLevel.INFO })
        val directory = temporary.newFolder("one-recovery")
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
        inputs.forEachIndexed { index, input ->
            store.observe(input.toEvent("run", index + 1L, 100L + index, index.toLong()), emptyList())
        }
        assertEquals(0L, store.stats.captured)
        inputs.clear()
        dispatcher.activate(identity.copy(checkpointId = "fault-checkpoint", observationGeneration = 2L))
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.UnknownPage("UNKNOWN_PAGE"))
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.VerificationStarted(1))
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.VerificationSample(true))
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.VerificationSample(true))
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.ResumeRequested)
        dispatcher.dispatch(com.freedom.features.recovery.RecoveryTransactionEvent.ResumeCompleted)
        val records = inputs.mapIndexed { index, input ->
            input.toEvent("run", 100L + index, 200L + index, 100L + index)
        }
        assertEquals(1, records.count { types.triggerLevel(it) != null })
        val opened = records.single { it.eventType == "RECOVERY_TRANSACTION_OPENED" }
        val resolved = records.single { it.eventType == "RECOVERY_TRANSACTION_RESOLVED" }
        val key = requireNotNull(types.transactionKey(opened))
        assertEquals(key, types.transactionKey(resolved))
        assertEquals(com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome.RESOLVED,
            types.outcome(resolved, key))
        assertNull(types.outcome(resolved.copy(requestGeneration = 2L), key))
        records.forEach { store.observe(it, emptyList()) }
        store.finish()
        assertEquals(1L, store.stats.captured)
        assertEquals(1L, store.stats.resolved)
        assertEquals(0L, store.stats.unresolved)
        assertEquals(com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome.RESOLVED,
            RunIncidentEvidenceStore.transactionState(RunIncidentEvidenceStore.directories(directory).single()))
    }

    @Test fun producerDeclaredLevelAndLegacyCheckpointMetadataDoNotInventFaults() {
        val policy = com.freedom.core.logging.RunLogBudgetPolicy
        val text = "跨任务循环[CURSOR_RESUME]：普通消息列表已双快照复核；保留原私聊候选、延期记录及游标；不创建异常恢复事务"
        val input = com.freedom.core.logging.RunDiagnosticInput(
            "PRIVATE_CURSOR_RESUMED", RunLogLevel.INFO, RunLogCategory.TASK,
            "PrivateMessagesTraversal", text, result = "VERIFIED_CONTINUATION")
        val event = input.toEvent("run", 1L, 100L, 1L)
        assertEquals(RunLogSeveritySource.PRODUCER_DECLARED, event.severitySource)
        assertEquals(RunLogLevel.INFO, event.level)
        assertNull(com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(event))
        assertEquals(RunLogLevel.ERROR, input.copy(level = RunLogLevel.ERROR)
            .toEvent("run", 2L, 101L, 2L).level)
        val common = "taskId=task; routeId=route; runGeneration=1; checkpointId=checkpoint; observationGeneration=2; unknownReason=SERVICE_RECONNECT_CHECKPOINT"
        assertEquals(RunLogLevel.INFO, policy.inferLevel("12:49:05.997  recoveryType=recovery_identity; outcome=activated; $common"))
        val legacy = "recoveryType=recovery_event; outcome=ResumeCompleted; $common; stateBefore=RESUMING; stateAfter=ACTIVE; accepted=true"
        assertEquals(RunLogLevel.INFO, policy.inferLevel(legacy))
        assertEquals(RunLogLevel.ERROR, policy.inferLevel("$legacy; ERROR: WRITE_FAILURE"))
        assertEquals(RunLogLevel.WARN, policy.inferLevel(
            legacy.replace("SERVICE_RECONNECT_CHECKPOINT", "UNKNOWN_PAGE").replace("accepted=true", "accepted=false")))
    }

    @Test fun processExitEvidenceRequiresOriginalProcessAndRunTimeRange() {
        fun matches(pid: Int = 12, name: String? = "com.freedom", at: Long = 150L) =
            matchesPreviousRunExit(12, "com.freedom", 100L, 200L, pid, name, at)
        assertTrue(matches())
        assertFalse(matches(pid = 13))
        assertFalse(matches(name = "com.freedom.ocr.plugin"))
        assertFalse(matches(at = 99L))
        assertFalse(matches(at = 201L))
        assertFalse(matches(name = null))
        assertFalse(matchesPreviousRunExit(-1, "", 100L, 200L, 12, "com.freedom", 150L))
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

    @Test fun severeIncidentRetainsPriorityWhileContextCaptureIsBusy() {
        val directory = temporary.newFolder("priority")
        val tasks = mutableListOf<Runnable>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { byteArrayOf(1, 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        val low = fault(1L).copy(level = RunLogLevel.WARN, eventType = "RETRYABLE")
        val high = fault(2L)
        store.observe(low, emptyList())
        store.observe(high, emptyList())
        assertEquals(1, tasks.size)
        assertEquals("PRIORITY_CAPTURE_WAITING", captureStatus(directory, 2L).getString("reason"))
        val window = com.freedom.core.accessibility.api.WindowRef("example", "ExampleActivity", 2L, 1)
        assertEquals(high, selectPendingPageTrigger(listOf(high, low.copy(sequence = 3L)), "task", window, 3L))
        assertNull(selectPendingPageTrigger(listOf(high), "another-task", window, 3L))
        assertNull(selectPendingPageTrigger(listOf(high), "task", window.copy(generation = 3L), 3L))
        assertNull(selectPendingPageTrigger(listOf(high), "task", window, 5_003L))
        tasks.first().run()
        store.drainScreenshot()
        assertEquals(2, tasks.size)
        tasks.last().run()
        store.drainScreenshot()
        assertEquals("CAPTURED", captureStatus(directory, 2L).getString("status"))
        assertEquals("TRIGGER_WINDOW_MATCHED", captureStatus(directory, 2L).getString("contextStatus"))
        store.finish()
    }

    @Test fun activityUnavailableRecoveryEvidenceRequiresExactIngressWindowAndRun() {
        val directory = temporary.newFolder("activity-unknown")
        val tasks = mutableListOf<Runnable>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { byteArrayOf(1, 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        val event = fault(1L).copy(level = RunLogLevel.WARN, component = "UnifiedRecovery",
            eventType = "RECOVERY_TRANSACTION_OPENED", reason = "UNKNOWN_PAGE", result = "RECOVERING",
            requestGeneration = 1L, activityClass = "", windowGeneration = 2L,
            inputOrigin = "RECOVERY_TRIGGER_WINDOW", inputOriginEvidence = "LIVE_WINDOW_AT_TRIGGER_INGRESS")
        val policy = com.freedom.core.logging.RunIncidentEvidencePolicy
        assertTrue(policy.isRecoveryOpening(event))
        assertFalse(policy.isRecoveryOpening(event.copy(component = "AiModel",
            eventType = "MODEL_REQUEST_FINISHED", requestGeneration = 99L)))
        assertFalse(policy.isRecoveryOpening(event.copy(component = "AiSend",
            eventType = "SEND_REQUEST_FINISHED", requestGeneration = 99L)))
        assertFalse(policy.isRecoveryOpening(event.copy(eventType = "RECOVERY_TRANSACTION_PROGRESS")))
        assertTrue(policy.hasWindowOnlyRecoveryEvidence(event))
        assertFalse(policy.hasWindowOnlyRecoveryEvidence(event.copy(inputOriginEvidence = null)))
        assertFalse(policy.hasWindowOnlyRecoveryEvidence(event.copy(windowGeneration = 3L)))
        store.observe(event, emptyList())
        tasks.single().run()
        store.drainScreenshot()
        assertEquals("TRIGGER_WINDOW_MATCHED_ACTIVITY_UNAVAILABLE",
            captureStatus(directory, 1L).getString("contextStatus"))
        val window = com.freedom.core.accessibility.api.WindowRef("example", "", 2L, 1)
        val node = com.freedom.core.accessibility.api.AccessibilityNodeSnapshot(
            path = com.freedom.core.accessibility.api.NodePath(emptyList()),
            className = "ExampleView", viewId = "example:id/root", text = null,
            contentDescription = null, bounds = com.freedom.core.accessibility.api.ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 1)
        val snapshot = com.freedom.core.accessibility.api.AccessibilityTreeSnapshot(
            window = window, nodes = listOf(node), visitedNodeCount = 1, truncated = false, capturedAtEpochMs = 103L)
        assertTrue(store.recordPageEvidence("task", 2L, "FAULT", snapshot, 1L))
        assertTrue(store.recordPageEvidence("task", 1L, "FAULT", snapshot, 1L))
        val records = RunIncidentEvidenceStore.pageEvidenceFiles(directory).map {
            JSONObject(it.readText()).getJSONObject("evidence")
        }
        assertTrue(records[0].isNull("incidentId"))
        assertEquals("incident-1", records[1].getString("incidentId"))
        assertEquals("EXACT_TASK_WINDOW_GENERATION_ACTIVITY_UNAVAILABLE",
            records[1].getString("incidentLinkStatus"))
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        val status = JSONObject(File(directory, "incidents/incident-1/node_tree_status.json").readText())
        assertEquals("CAPTURED", status.getString("status"))
    }

    @Test fun blockedTextSendRetainsPhysicalWindowEvidenceWithoutInventingActivity() {
        val directory = temporary.newFolder("text-send-unknown-activity")
        val tasks = mutableListOf<Runnable>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { byteArrayOf(1, 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        val event = fault(1L).copy(level = RunLogLevel.WARN, component = "AiTextSendAdmission",
            eventType = "TEXT_SEND_DISPATCH_BLOCKED", reason = "SEND_ACTIVITY_OR_TARGET_NOT_CONFIRMED",
            result = "NOT_DISPATCHED", taskId = "AI_REPLY_RECEIVED_GREETINGS",
            traceId = "momo-send-1", actionId = "momo-send-1", requestGeneration = 7L,
            activityClass = "", windowGeneration = 2L, inputOrigin = "TEXT_SEND_ADMISSION",
            inputOriginEvidence = "LIVE_WINDOW_AT_TRIGGER_INGRESS")
        val policy = com.freedom.core.logging.RunIncidentEvidencePolicy
        assertTrue(policy.isTextSendDispatchBlocked(event))
        assertTrue(policy.hasWindowOnlyTriggerEvidence(event))
        assertFalse(policy.hasWindowOnlyRecoveryEvidence(event))
        assertFalse(policy.hasWindowOnlyTriggerEvidence(event.copy(inputOriginEvidence = null)))
        assertFalse(policy.hasWindowOnlyTriggerEvidence(event.copy(windowGeneration = 3L)))
        assertFalse(policy.hasWindowOnlyTriggerEvidence(event.copy(actionId = "momo-send-2")))
        assertFalse(policy.hasWindowOnlyTriggerEvidence(event.copy(taskId = "ACCOUNT_BROWSE")))
        assertFalse(policy.hasWindowOnlyTriggerEvidence(event.copy(result = "UNKNOWN")))
        assertEquals(com.freedom.core.logging.RunIncidentCaptureTier.SUMMARY,
            com.freedom.core.logging.RunIncidentClassificationPolicy.classify(event).captureTier)
        assertEquals("TEXT_SEND_ADMISSION", policy.transactionKey(event)?.family)
        assertNull(policy.relation(event, event.copy(eventId = "wrong", windowId = 2)))
        store.observe(event, emptyList())
        tasks.single().run()
        store.drainScreenshot()
        assertEquals("TRIGGER_WINDOW_MATCHED_ACTIVITY_UNAVAILABLE",
            captureStatus(directory, 1L).getString("contextStatus"))
        val window = com.freedom.core.accessibility.api.WindowRef("example", "", 2L, 1)
        val node = com.freedom.core.accessibility.api.AccessibilityNodeSnapshot(
            path = com.freedom.core.accessibility.api.NodePath(emptyList()),
            className = "ExampleView", viewId = "example:id/root", text = null,
            contentDescription = null, bounds = com.freedom.core.accessibility.api.ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 1)
        val snapshot = com.freedom.core.accessibility.api.AccessibilityTreeSnapshot(
            window = window, nodes = listOf(node), visitedNodeCount = 1, truncated = false, capturedAtEpochMs = 103L)
        assertTrue(store.recordPageEvidence(event.taskId, 8L, "FAULT", snapshot, 1L))
        assertTrue(store.recordPageEvidence(event.taskId, 7L, "FAULT", snapshot, 1L))
        val records = RunIncidentEvidenceStore.pageEvidenceFiles(directory).map {
            JSONObject(it.readText()).getJSONObject("evidence")
        }
        assertTrue(records[0].isNull("incidentId"))
        assertEquals("incident-1", records[1].getString("incidentId"))
        assertEquals("EXACT_TASK_WINDOW_GENERATION_ACTIVITY_UNAVAILABLE",
            records[1].getString("incidentLinkStatus"))
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        assertEquals("CAPTURED", JSONObject(File(directory,
            "incidents/incident-1/node_tree_status.json").readText()).getString("status"))

        val missingDirectory = temporary.newFolder("text-send-missing-window")
        var captureCalls = 0
        val missingStore = RunIncidentEvidenceStore(missingDirectory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { captureCalls++; byteArrayOf(1, 2, 3) },
            submitScreenshot = { it.run(); true })
        missingStore.observe(event.copy(inputOriginEvidence = null), emptyList())
        missingStore.drainScreenshot()
        assertEquals(0, captureCalls)
        assertEquals("TRIGGER_WINDOW_NOT_CURRENT", captureStatus(missingDirectory, 1L).getString("reason"))
        missingStore.finish()
        missingStore.writeNodeEvidenceStatuses(emptyMap())
        assertEquals("TRIGGER_WINDOW_NOT_CURRENT", JSONObject(File(missingDirectory,
            "incidents/incident-1/node_tree_status.json").readText()).getString("reason"))
    }

    @Test fun scopedFaultIngressAndWindowOnlyExportCoverAllThreeBusinessOwners() {
        val policy = com.freedom.core.logging.RunIncidentEvidencePolicy
        val window = com.freedom.core.accessibility.api.WindowRef("example", "", 2L, 1)
        val directory = temporary.newFolder("global-page-fault", "run")
        val captured = mutableListOf<Long>()
        val tasks = mutableListOf<Runnable>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { captured.add(it.sequence); byteArrayOf(1, 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        val owners = listOf("ACCOUNT_BROWSE", "AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")
        val inputs = owners.map { task -> com.freedom.core.logging.RunDiagnosticInput(
            eventType = "PAGE_FAULT", level = RunLogLevel.WARN, category = RunLogCategory.NAVIGATION,
            component = "TestPageProducer", message = "page fault", taskId = task, requestGeneration = 7L
        ) }
        for ((index, input) in inputs.withIndex()) {
            assertTrue(policy.isPageFaultIngressCandidate(input))
            assertEquals(input, policy.attachPageFaultIngressWindow(input, window.copy(windowId = -1)))
            val supplied = input.copy(windowId = 9)
            assertEquals(supplied, policy.attachPageFaultIngressWindow(supplied, window))
            val ocr = input.copy(component = "OcrManager")
            assertFalse(policy.isPageFaultIngressCandidate(ocr))
            assertFalse(policy.isPageFaultIngressCandidate(input.copy(requestGeneration = null)))
            assertFalse(policy.isPageFaultIngressCandidate(input.copy(level = RunLogLevel.INFO)))
            val sequence = index + 1L
            val scoped = policy.attachPageFaultIngressWindow(input, window)
                .toEvent("run", sequence, 100L + sequence, sequence)
            assertTrue(policy.hasOwnedPageFaultIngressEvidence(scoped))
            assertTrue(policy.hasWindowOnlyTriggerEvidence(scoped))
            assertFalse(policy.hasWindowOnlyTriggerEvidence(scoped.copy(windowGeneration = 3L)))
            assertFalse(policy.hasWindowOnlyTriggerEvidence(scoped.copy(inputOriginEvidence = null)))
            assertFalse(policy.hasWindowOnlyTriggerEvidence(scoped.copy(severitySource = RunLogSeveritySource.LEGACY_INFERRED)))
            store.observe(scoped, emptyList())
            tasks.last().run()
            store.drainScreenshot()
            assertEquals("TRIGGER_WINDOW_MATCHED_ACTIVITY_UNAVAILABLE",
                captureStatus(directory, sequence).getString("contextStatus"))
        }
        val unscoped = inputs.first().toEvent("run", 4L, 104L, 4L)
        store.observe(unscoped, emptyList())
        tasks.last().run()
        store.drainScreenshot()
        assertEquals("TRIGGER_CONTEXT_INCOMPLETE", captureStatus(directory, 4L).getString("contextStatus"))
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        RunIncidentAiExport.writeSealedRun(directory, "run", 100L, 200L, "PAGE_OBSERVATION", "STOPPED")
        assertEquals(listOf(1L, 2L, 3L, 4L), captured)
        for (sequence in 1L..3L) {
            val evidence = JSONObject(File(directory, "incidents/incident-$sequence/evidence.json").readText())
            assertEquals("CAPTURED", evidence.getJSONObject("screenshot").getString("status"))
            assertEquals("INCIDENT_TRIGGER_CAPTURE_ACTIVITY_UNAVAILABLE",
                evidence.getJSONObject("screenshot").getString("reason"))
        }
        val unverified = JSONObject(File(directory, "incidents/incident-4/evidence.json").readText())
        assertEquals("CAPTURED_UNVERIFIED", unverified.getJSONObject("screenshot").getString("status"))
    }

    @Test fun equalPriorityOwnedFaultCanWaitWithoutUnboundedCaptureBacklog() {
        val directory = temporary.newFolder("owned-priority")
        val tasks = mutableListOf<Runnable>()
        val requested = mutableListOf<Long>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { requested.add(it.sequence); byteArrayOf(1, 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        fun owned(sequence: Long) = fault(sequence).copy(
            level = RunLogLevel.WARN, eventType = "PAGE_FAULT",
            requestGeneration = 7L, windowGeneration = 2L,
            inputOrigin = "PAGE_FAULT_TRIGGER_WINDOW", inputOriginEvidence = "LIVE_WINDOW_AT_TRIGGER_INGRESS"
        )
        store.observe(owned(1L), emptyList())
        store.observe(owned(2L), emptyList())
        store.observe(owned(3L), emptyList())
        assertEquals(1, tasks.size)
        assertEquals("PRIORITY_CAPTURE_WAITING", captureStatus(directory, 2L).getString("reason"))
        assertEquals("CAPTURE_WORKER_BUSY", captureStatus(directory, 3L).getString("reason"))
        tasks.first().run()
        store.drainScreenshot()
        assertEquals(2, tasks.size)
        tasks.last().run()
        store.drainScreenshot()
        assertEquals(listOf(1L, 2L), requested)
        assertEquals("CAPTURED", captureStatus(directory, 2L).getString("status"))
        store.finish()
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

    @Test fun captureCandidateMatchingRetainsWindowAndTimeBoundaries() {
        val event = fault(1L)
        val window = com.freedom.core.accessibility.api.WindowRef("example", "ExampleActivity", 2L, 1)
        assertTrue(matchesRecentPageTrigger(event, window, 1L))
        assertTrue(matchesRecentPageTrigger(event, window, 5_001L))
        assertFalse(matchesRecentPageTrigger(event, window, 5_002L))
        assertFalse(matchesRecentPageTrigger(event, window, 0L))
        assertFalse(matchesRecentPageTrigger(event, window.copy(packageName = "other"), 1L))
        assertFalse(matchesRecentPageTrigger(event, window.copy(activityClass = "OtherActivity"), 1L))
        assertFalse(matchesRecentPageTrigger(event, window.copy(windowId = 2), 1L))
        assertFalse(matchesRecentPageTrigger(event, window.copy(generation = 3L), 1L))
        assertTrue(matchesRecentPageTrigger(event.copy(activityClass = null), window, 1L))
        assertTrue(matchesRecentPageTrigger(event, null, 1L))
    }

    @Test fun lateUnknownFaultRetainsIncidentAndNodeReserveAfterEarlyContextWarnings() {
        val directory = temporary.newFolder("late-fault-reserve")
        val tasks = mutableListOf<Runnable>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { byteArrayOf(1, 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        val window = com.freedom.core.accessibility.api.WindowRef("example", "ExampleActivity", 2L, 1)
        val node = com.freedom.core.accessibility.api.AccessibilityNodeSnapshot(
            path = com.freedom.core.accessibility.api.NodePath(emptyList()),
            className = "ExampleView", viewId = "example:id/root", text = null,
            contentDescription = null, bounds = com.freedom.core.accessibility.api.ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 1)
        fun snapshot(sequence: Long) = com.freedom.core.accessibility.api.AccessibilityTreeSnapshot(
            window = window, nodes = listOf(node), visitedNodeCount = 1, truncated = false,
            capturedAtEpochMs = 100L + sequence)
        fun submit(event: RunDiagnosticEvent) {
            store.observe(event, emptyList())
            tasks.lastOrNull()?.let { task -> tasks.removeAt(tasks.lastIndex); task.run() }
            store.drainScreenshot()
        }
        for (sequence in 1L..20L) {
            val warning = fault(sequence).copy(level = RunLogLevel.WARN, eventType = "RETRYABLE")
            submit(warning)
            val admitted = store.recordPageEvidence("task", 1L, "RETRYABLE", snapshot(sequence), sequence)
            assertEquals(sequence <= 12L, admitted)
        }
        assertEquals(12L, store.stats.captured)
        assertEquals(12L, store.stats.pageEvidenceCount)
        assertFalse(store.hasPageEvidenceCapacityFor(null))
        for (sequence in 21L..24L) {
            val critical = fault(sequence).copy(level = RunLogLevel.WARN, eventType = "UNKNOWN_IMAGE_RESULT",
                reason = "UNKNOWN_IMAGE_STATUS_NODE")
            assertTrue(store.hasPageEvidenceCapacityFor(critical))
            submit(critical)
            assertTrue(store.recordPageEvidence("task", 1L, "UNKNOWN_IMAGE_STATUS_NODE", snapshot(sequence), sequence))
            assertEquals("CAPTURED", captureStatus(directory, sequence).getString("status"))
        }
        assertEquals(16L, store.stats.captured)
        assertEquals(16L, store.stats.pageEvidenceCount)
        assertFalse(store.hasPageEvidenceCapacity)
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        val late = JSONObject(File(directory, "incidents/incident-24/node_tree_status.json").readText())
        assertEquals("CAPTURED", late.getString("status"))
    }

    @Test fun blockedMessageReadRetainsFirstFaultEvidenceAndRequiresExactReadRecovery() {
        val directory = temporary.newFolder("message-read-blocked")
        val tasks = mutableListOf<Runnable>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { byteArrayOf(1, 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        val policy = com.freedom.core.logging.RunIncidentEvidencePolicy
        val first = fault(1L).copy(level = RunLogLevel.WARN,
            component = "AiReplyMessageRead", eventType = "AI_MESSAGE_READ_BLOCKED",
            traceId = "read-visit", observationId = "read-observation-1", requestGeneration = 7L,
            windowGeneration = 2L, inputOrigin = "MESSAGE_READ_ADMISSION",
            inputOriginEvidence = "FAULT_AT_TRIGGER", reason = "LATEST_EFFECTIVE_ROW_UNCONFIRMED",
            result = "READ_BLOCKED")
        val key = requireNotNull(policy.transactionKey(first))
        assertEquals("MESSAGE_READ", key.family)
        assertTrue(policy.capturePriority(first) >
            com.freedom.core.logging.RunIncidentCaptureTier.CONTEXT.ordinal)
        store.observe(first, emptyList())
        tasks.single().run()
        tasks.clear()
        store.drainScreenshot()
        assertEquals("CAPTURED", captureStatus(directory, 1L).getString("status"))
        val window = com.freedom.core.accessibility.api.WindowRef("example", "ExampleActivity", 2L, 1)
        val node = com.freedom.core.accessibility.api.AccessibilityNodeSnapshot(
            path = com.freedom.core.accessibility.api.NodePath(emptyList()),
            className = "ExampleView", viewId = "example:id/root", text = null,
            contentDescription = null, bounds = com.freedom.core.accessibility.api.ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 1)
        val snapshot = com.freedom.core.accessibility.api.AccessibilityTreeSnapshot(
            window = window, nodes = listOf(node), visitedNodeCount = 1, truncated = false,
            capturedAtEpochMs = 102L)
        assertTrue(store.recordPageEvidence("task", 7L, "AI_MESSAGE_READ_BLOCKED", snapshot, 1L))
        val tree = JSONObject(RunIncidentEvidenceStore.pageEvidenceFiles(directory).single().readText())
            .getJSONObject("evidence")
        assertEquals("incident-1", tree.getString("incidentId"))
        assertEquals(1L, tree.getLong("triggerSequence"))
        for (sequence in 2L..3L) {
            store.observe(first.copy(sequence = sequence, eventId = "event-$sequence",
                observationId = "read-observation-$sequence", timestampEpochMs = 100L + sequence * 31_000L,
                elapsedRealtimeMs = sequence * 31_000L, inputOriginEvidence = "RECHECK_OBSERVATION"), emptyList())
        }
        assertEquals(1L, store.stats.captured)
        assertEquals(2L, store.stats.merged)
        assertTrue(tasks.isEmpty())
        val tx = JSONObject(File(directory, "incidents/incident-1/transaction.json").readText())
        assertEquals(3L, tx.getLong("consecutiveFailures"))
        val recovered = first.copy(sequence = 4L, eventId = "event-4", observationId = "read-observation-4",
            level = RunLogLevel.INFO, eventType = "AI_MESSAGE_READ_ADMITTED",
            timestampEpochMs = 100_000L, elapsedRealtimeMs = 100_000L,
            reason = "READ_ADMISSION_VERIFIED", result = "READ_ADMITTED",
            inputOriginEvidence = "FRESH_ADMISSION_VERIFIED")
        assertNull(policy.outcome(recovered.copy(requestGeneration = 8L), key))
        assertNull(policy.outcome(recovered.copy(windowId = 2), key))
        assertNull(policy.outcome(recovered.copy(traceId = "other-visit"), key))
        store.observe(recovered.copy(windowId = 2), emptyList())
        assertEquals(0L, store.stats.resolved)
        store.observe(recovered.copy(sequence = 5L, eventId = "event-5"), emptyList())
        assertEquals(1L, store.stats.resolved)
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        assertEquals("CAPTURED", JSONObject(File(directory,
            "incidents/incident-1/node_tree_status.json").readText()).getString("status"))
        assertEquals(com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome.RESOLVED,
            RunIncidentEvidenceStore.transactionState(RunIncidentEvidenceStore.directories(directory).single()))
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

    @Test fun ocrFailureKeepsExactSourceFrameSeparateFromMissingLiveScreenshot() {
        val directory = temporary.newFolder("ocr-source")
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
        val source = com.freedom.core.logging.OcrObservationContext("run", "task", 7L,
            com.freedom.core.accessibility.api.WindowRef("example", "ExampleActivity", 2L, 1),
            "a".repeat(32))
        val png = byteArrayOf(1, 2, 3) // bounded opaque bytes: platform PNG encoding is outside this test
        store.rememberOcrSourceScreenshot(source, png, 100L)
        val plugin = source.input("ocr_plugin_diagnostic", RunLogLevel.ERROR, "OcrPlugin",
            "OCR_ENGINE_RECOVERY", "ocr-74-attempt-1").toEvent("run", 1L, 120L, 120L)
        store.observe(plugin, emptyList())
        val host = source.input("OCR_CLIENT_BINDER_CALL_FAILED", RunLogLevel.ERROR, "OcrManager",
            "Binder died", "ocr-74-attempt-1").toEvent("run", 2L, 121L, 121L)
        store.observe(host, listOf(plugin))
        val terminal = source.input("DIAGNOSTIC_OCR_OBSERVED", RunLogLevel.WARN, "ChatOcrEvidence",
            "batch failed").copy(result = "FAILED").toEvent("run", 3L, 122L, 122L)
        store.observe(terminal, listOf(plugin, host))
        val wrongSource = source.copy(observationId = "b".repeat(32))
        val other = wrongSource.input("ocr_plugin_diagnostic", RunLogLevel.ERROR, "OcrPlugin",
            "different batch", "ocr-75-attempt-1").toEvent("run", 4L, 123L, 123L)
        store.observe(other, listOf(plugin, host, terminal))
        store.finish()
        val incidents = RunIncidentEvidenceStore.directories(directory)
        assertEquals(2, incidents.size)
        val exact = incidents.first()
        assertArrayEquals(png, File(exact, "last_known_screenshot.png").readBytes())
        val status = JSONObject(File(exact, "last_known_screenshot_status.json").readText())
        assertEquals("LAST_KNOWN", status.getString("phase"))
        assertEquals(100L, status.getLong("capturedAtEpochMs"))
        assertEquals("CAPTURED", status.getString("status"))
        assertFalse(File(exact, "screenshot.png").exists())
        assertEquals("CAPTURE_NOT_REGISTERED", captureStatus(directory, 1L).getString("status"))
        assertEquals(com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome.UNRESOLVED,
            RunIncidentEvidenceStore.transactionState(exact))
        assertEquals(2L, RunIncidentEvidenceStore.mergedOccurrences(exact))
        assertFalse(File(incidents.last(), "last_known_screenshot.png").exists())
        assertEquals("NO_VERIFIED_SOURCE_FRAME",
            JSONObject(File(incidents.last(), "last_known_screenshot_status.json").readText()).getString("reason"))
        assertTrue(RunIncidentEvidenceStore.files(directory).contains(File(exact, "last_known_screenshot.png")))
    }

    @Test fun ocrNodeEvidenceRequiresOriginalRunGenerationAndSeparatesSourceFromLiveExport() {
        val directory = temporary.newFolder("ocr-node", "run")
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
        val window = com.freedom.core.accessibility.api.WindowRef("example", "ExampleActivity", 2L, 1)
        val source = com.freedom.core.logging.OcrObservationContext("run", "task", 7L, window, "a".repeat(32))
        val node = com.freedom.core.accessibility.api.AccessibilityNodeSnapshot(
            path = com.freedom.core.accessibility.api.NodePath(emptyList()),
            className = "ExampleView", viewId = "example:id/root", text = null,
            contentDescription = null, bounds = com.freedom.core.accessibility.api.ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 1)
        val snapshot = com.freedom.core.accessibility.api.AccessibilityTreeSnapshot(
            window = window, nodes = listOf(node), visitedNodeCount = 1, truncated = false, capturedAtEpochMs = 100L)
        val policy = com.freedom.core.logging.RunIncidentEvidencePolicy
        assertTrue(policy.isValidOcrSourceTree(source, snapshot))
        assertFalse(policy.isValidOcrSourceTree(source, snapshot.copy(nodes = emptyList())))
        assertFalse(policy.isValidOcrSourceTree(source, snapshot.copy(capturedAtEpochMs = 0L)))
        assertFalse(policy.isValidOcrSourceTree(source.copy(observationId = "invalid"), snapshot))
        assertFalse(policy.isValidOcrSourceTree(source, snapshot.copy(window = window.copy(generation = 99L))))
        store.rememberOcrSourceTree(source, snapshot)
        store.rememberOcrSourceTree(source, snapshot.copy(window = window.copy(generation = 99L)))
        val fault = source.input("ocr_plugin_diagnostic", RunLogLevel.ERROR, "OcrPlugin",
            "OCR_ENGINE_RECOVERY", "ocr-74-attempt-1").toEvent("run", 1L, 120L, 120L)
        store.observe(fault, emptyList())
        // Same window and trigger sequence cannot compensate for a different run generation.
        assertTrue(store.recordPageEvidence("task", 8L, "WRONG_RUN", snapshot.copy(capturedAtEpochMs = 121L), 1L))
        val failed = source.input("DIAGNOSTIC_OCR_OBSERVED", RunLogLevel.WARN, "ChatOcrEvidence",
            "batch failed").copy(result = "FAILED").toEvent("run", 2L, 122L, 122L)
        store.observe(failed, listOf(fault))
        val late = source.input("DIAGNOSTIC_OCR_OBSERVED", RunLogLevel.INFO, "ChatOcrEvidence",
            "late result").copy(result = "SUCCEEDED").toEvent("run", 3L, 123L, 123L)
        store.observe(late, listOf(fault, failed))
        val other = source.copy(observationId = "b".repeat(32))
            .input("ocr_plugin_diagnostic", RunLogLevel.ERROR, "OcrPlugin",
                "OCR_ENGINE_RECOVERY", "ocr-75-attempt-1").toEvent("run", 4L, 124L, 124L)
        store.observe(other, listOf(fault, failed, late))
        assertTrue(store.recordPageEvidence("task", 7L, "LIVE", snapshot.copy(capturedAtEpochMs = 125L), 4L))
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        val incidents = RunIncidentEvidenceStore.directories(directory)
        assertEquals(2, incidents.size)
        val firstStatus = JSONObject(File(incidents[0], "node_tree_status.json").readText())
        assertEquals("MISSING", firstStatus.getString("status"))
        assertEquals("CAPTURED", firstStatus.getString("lastKnownStatus"))
        assertEquals("EXACT_OCR_SOURCE_PAGE", firstStatus.getString("lastKnownReason"))
        val pages = RunIncidentEvidenceStore.pageEvidenceFiles(directory).map { JSONObject(it.readText()) }
        val original = pages.single { it.getString("reason") == "OCR_SOURCE_PAGE" }.getJSONObject("evidence")
        assertEquals("incident-1", original.getString("incidentId"))
        assertEquals("LAST_KNOWN", original.getString("phase"))
        assertEquals(-20L, original.getLong("captureDelayMs"))
        val wrong = pages.single { it.getString("reason") == "WRONG_RUN" }.getJSONObject("evidence")
        assertTrue(wrong.isNull("incidentId"))
        assertEquals("TRIGGER_SEQUENCE_NOT_RETAINED_OR_CONTEXT_MISMATCH", wrong.getString("missingReason"))
        RunIncidentAiExport.writeSealedRun(directory, "run", 90L, 130L, "AI_REPLY", "STOPPED")
        val evidence = JSONObject(File(incidents[0], "evidence.json").readText())
        assertEquals("MISSING", evidence.getJSONObject("nodeTree").getString("status"))
        assertEquals("CAPTURED", evidence.getJSONObject("lastKnownNodeTree").getString("status"))
        assertEquals(1, evidence.getJSONArray("nodeTrees").length())
        val summary = JSONObject(File(incidents[0], "incident.json").readText())
        assertEquals("UNRESOLVED", summary.getString("recoveryOutcome"))
        assertEquals(2L, summary.getLong("terminalEvidenceSequence"))
        val otherEvidence = JSONObject(File(incidents[1], "evidence.json").readText())
        assertEquals("CAPTURED", otherEvidence.getJSONObject("nodeTree").getString("status"))
        assertEquals("MISSING", otherEvidence.getJSONObject("lastKnownNodeTree").getString("status"))
    }

    @Test fun sourceNodeMissingReasonBelongsOnlyToExactOcrObservation() {
        val directory = temporary.newFolder("ocr-node-missing", "run")
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
        val window = com.freedom.core.accessibility.api.WindowRef("example", "ExampleActivity", 2L, 1)
        val source = com.freedom.core.logging.OcrObservationContext("run", "task", 7L, window, "a".repeat(32))
        val missing = source.input("OCR_SOURCE_NODE_EVIDENCE", RunLogLevel.INFO, "MomoSocialAdapter",
            "source absent").copy(result = "MISSING", evidenceMissingReason = "SOURCE_PAGE_OBJECT_MISMATCH")
            .toEvent("run", 1L, 100L, 100L)
        store.observe(missing, emptyList())
        val unrelated = source.copy(observationId = "b".repeat(32))
            .input("ocr_plugin_diagnostic", RunLogLevel.ERROR, "OcrPlugin", "OCR_ENGINE_RECOVERY")
            .toEvent("run", 2L, 110L, 110L)
        store.observe(unrelated, listOf(missing))
        val exact = source.input("ocr_plugin_diagnostic", RunLogLevel.ERROR, "OcrPlugin", "OCR_ENGINE_RECOVERY")
            .toEvent("run", 3L, 120L, 120L)
        store.observe(exact, listOf(missing, unrelated))
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        val incidents = RunIncidentEvidenceStore.directories(directory)
        val otherStatus = JSONObject(File(incidents.single { it.name == "incident-2" }, "node_tree_status.json").readText())
        val exactStatus = JSONObject(File(incidents.single { it.name == "incident-3" }, "node_tree_status.json").readText())
        assertEquals("NO_VERIFIED_SOURCE_NODE_TREE", otherStatus.getString("lastKnownReason"))
        assertEquals("SOURCE_PAGE_OBJECT_MISMATCH", exactStatus.getString("lastKnownReason"))
        assertEquals("MISSING", exactStatus.getString("lastKnownStatus"))
        assertTrue(RunIncidentEvidenceStore.pageEvidenceFiles(directory).isEmpty())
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

    @Test
    fun combinedExportIncludesAllSealedSamplesAndOnlyEligibleDiagnosticHistory() {
        val root = Files.createTempDirectory("freedom-combined-export").toFile()
        try {
            val samples = File(root, "samples").apply { mkdirs() }
            combinedArchiveSample(samples, "first", "legacy")
            combinedArchiveSample(samples, "second", "legacy")
            combinedArchiveSample(samples, "third", "active")
            combinedArchiveSample(samples, "unsealed", "active")
            File(samples, "unsealed").mkdirs()
            File(samples, ".unsealed.active.json").writeText("{}")
            val runs = File(root, "diagnostics/runs").apply { mkdirs() }
            fun diagnostic(id: String, manifest: Boolean): File =
                File(runs, id).apply {
                    mkdirs()
                    File(this, "diagnostic_report.txt").writeText("report-$id")
                    File(this, "events.jsonl").writeText("events-$id")
                    if (manifest) File(this, "diagnostic_manifest.json").writeText("{}")
                }
            val legacy = diagnostic("legacy", false)
            diagnostic("unlinked-legacy", false)
            val active = diagnostic("active", true)
            diagnostic("standalone", true)
            val retained = File(runs.parentFile, "incident_history/retained").apply { mkdirs() }
            File(retained, "incident_retention.json").writeText("{}")
            File(retained, "incidents/one").mkdirs()
            File(retained, "incidents/one/evidence.txt").writeText("evidence")
            val sealed = SessionSampleArchiveManager.listSealedArchives(samples)
            assertEquals(setOf("first", "second", "third"), sealed.map { it.runId }.toSet())
            val destination = File(root, "combined.zip")
            val receipt = SessionSampleArchiveManager.createExportBundle(
                sealed, runs, destination, includeAllDiagnostics = true,
                recentLogText = "recent", withSealedHistory = { copy -> copy(setOf("active")) }
            )
            ZipFile(destination).use { zip ->
                for (id in listOf("first", "second", "third")) {
                    assertTrue(zip.getEntry("samples/$id/node_trees/page_001.json") != null)
                }
                assertTrue(zip.getEntry("samples/unsealed/run.jsonl") == null)
                assertTrue(zip.getEntry("diagnostics/legacy/events.jsonl") != null)
                assertTrue(zip.getEntry("diagnostics/standalone/events.jsonl") != null)
                assertTrue(zip.getEntry("diagnostics/active/events.jsonl") == null)
                assertTrue(zip.getEntry("diagnostics/unlinked-legacy/events.jsonl") == null)
                assertTrue(zip.getEntry("diagnostics/retained/incidents/one/evidence.txt") != null)
                assertEquals("recent", zip.getInputStream(zip.getEntry("recent-display.txt")).bufferedReader().use { it.readText() })
            }
            assertEquals(1, receipt.sources.count { it.kind == SessionSampleArchiveManager.SourceKind.DIAGNOSTIC && it.runId == "legacy" })
            assertTrue(File(samples, "first.zip").isFile)
            // A corrupt readback must not authorize any cleanup.
            val rejected = runCatching {
                SessionSampleArchiveManager.cleanupAfterVerifiedExport(
                    receipt, byteArrayOf(1, 2, 3).inputStream(), samples, runs,
                    finalDelivery = localDelivery(destination), recoverySource = localRecovery(destination, receipt)
                ) { it(setOf("active")) }
            }
            assertTrue(rejected.isFailure)
            assertTrue(File(samples, "first.zip").isFile)
            assertTrue(File(samples, "second.zip").isFile)
            assertTrue(legacy.isDirectory)
            assertTrue(active.isDirectory)
            SessionSampleArchiveManager.cleanupAfterVerifiedExport(receipt, destination.inputStream(), samples, runs, finalDelivery = localDelivery(destination), recoverySource = localRecovery(destination, receipt)) { it(setOf("active")) }
            assertFalse(File(samples, "first.zip").exists())
            assertTrue(File(samples, "unsealed.zip").isFile)
            assertTrue(legacy.isDirectory) // Legacy evidence has no deletion-authorizing manifest.
            assertTrue(active.isDirectory)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun combinedExportWithoutSamplesStillExportsSealedDiagnostics() {
        val root = Files.createTempDirectory("freedom-combined-diagnostics-only").toFile()
        try {
            val runs = File(root, "diagnostics/runs").apply { mkdirs() }
            val run = File(runs, "sealed").apply { mkdirs() }
            File(run, "diagnostic_manifest.json").writeText("{}")
            File(run, "events.jsonl").writeText("events")
            val destination = File(root, "combined.zip")
            SessionSampleArchiveManager.createExportBundle(
                emptyList(), runs, destination, includeAllDiagnostics = true, recentLogText = "recent"
            )
            ZipFile(destination).use { zip ->
                assertTrue(zip.getEntry("diagnostics/sealed/events.jsonl") != null)
                assertTrue(zip.getEntry("recent-display.txt") != null)
                assertTrue(zip.getEntry("EXPORT-MANIFEST.txt") != null)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun pendingExportSurvivesRecreationRejectsStaleTokenAndRetriesExactBytes() {
        val root = temporary.newFolder("pending-export")
        val directory = File(root, "exports")
        val runs = File(root, "diagnostics/runs").apply { mkdirs() }
        val samples = File(root, "samples").apply { mkdirs() }
        combinedArchiveSample(samples, "first", "none")
        SessionSampleArchiveManager.prepareFreshExport(directory)
        val archive = File(directory, "Freedom-运行诊断与会话采集-20261204-120000-000.zip")
        val receipt = SessionSampleArchiveManager.createExportBundle(
            SessionSampleArchiveManager.listSealedArchives(samples), runs, archive, includeAllDiagnostics = true)
        val pending = SessionSampleArchiveManager.savePendingExport(archive, receipt)
        assertTrue(pending.sizeBytes > 0)
        assertNull(SessionSampleArchiveManager.loadPendingExport(directory, "stale-picker.zip"))
        val recovered = requireNotNull(SessionSampleArchiveManager.loadPendingExport(directory, archive.name))
        assertEquals(pending, recovered)
        // A real output failure must not remove the immutable snapshot or original sources.
        assertTrue(runCatching {
            SessionSampleArchiveManager.writePendingExport(recovered) {
                object : java.io.OutputStream() {
                    override fun write(b: Int) { throw java.io.IOException("injected write failure") }
                }
            }
        }.isFailure)
        assertTrue(archive.isFile)
        assertTrue(File(samples, "first.zip").isFile)
        val target = File(root, "saved.zip")
        assertEquals(pending.sizeBytes, SessionSampleArchiveManager.writePendingExport(recovered) { target.outputStream() })
        assertArrayEquals(archive.readBytes(), target.readBytes())
        // A provider can accept the copy calls but expose a zero-byte document on readback.
        var verified = false
        val rejected = runCatching {
            SessionSampleArchiveManager.cleanupAfterVerifiedExport(
                recovered.receipt, byteArrayOf().inputStream(), samples, runs,
                expectedBytes = recovered.sizeBytes, finalDelivery = localDelivery(target), recoverySource = recovered, onVerified = { verified = true }) { it(emptySet()) }
        }
        assertTrue(rejected.exceptionOrNull() is SessionSampleArchiveManager.ExportReadbackMismatch)
        assertFalse(verified)
        assertTrue(File(samples, "first.zip").isFile)
        assertTrue(archive.isFile)
        SessionSampleArchiveManager.cleanupAfterVerifiedExport(
            recovered.receipt, target.inputStream(), samples, runs,
            expectedBytes = recovered.sizeBytes, finalDelivery = localDelivery(target), recoverySource = recovered, onVerified = { verified = true }) { it(emptySet()) }
        assertTrue(verified)
        assertFalse(File(samples, "first.zip").exists())
        SessionSampleArchiveManager.discardPendingExport(directory, "stale-picker.zip")
        assertTrue(archive.exists())
        SessionSampleArchiveManager.discardPendingExport(directory, archive.name)
        assertFalse(archive.exists())
        assertNull(SessionSampleArchiveManager.loadPendingExport(directory))
    }

    @Test fun invalidPendingArchiveNeverOpensDestinationAndFreshExportBoundsRetrySlot() {
        val root = temporary.newFolder("pending-invalid")
        val directory = File(root, "exports")
        val runs = File(root, "diagnostics/runs").apply { mkdirs() }
        SessionSampleArchiveManager.prepareFreshExport(directory)
        val archive = File(directory, "Freedom-运行诊断与会话采集-20261204-120000-001.zip")
        val receipt = SessionSampleArchiveManager.createExportBundle(emptyList(), runs, archive, includeAllDiagnostics = true)
        val pending = SessionSampleArchiveManager.savePendingExport(archive, receipt)
        archive.writeBytes(byteArrayOf())
        var opened = false
        assertTrue(runCatching {
            SessionSampleArchiveManager.writePendingExport(pending) {
                opened = true
                java.io.ByteArrayOutputStream()
            }
        }.isFailure)
        assertFalse(opened)
        assertTrue(runCatching { SessionSampleArchiveManager.loadPendingExport(directory, archive.name) }.isFailure)
        SessionSampleArchiveManager.prepareFreshExport(directory)
        assertTrue(directory.listFiles().orEmpty().isEmpty())
        assertNull(SessionSampleArchiveManager.loadPendingExport(directory))
    }

    @Test fun exportDeliveryObservesRealCopyAndReadbackWithoutAuthorizingFailedCleanup() {
        val manager = SessionSampleArchiveManager
        val root = temporary.newFolder("export-delivery-observation")
        val directory = File(root, "exports")
        val runs = File(root, "diagnostics/runs").apply { mkdirs() }
        val samples = File(root, "samples").apply { mkdirs() }
        combinedArchiveSample(samples, "first", "none")
        manager.prepareFreshExport(directory)
        val archive = File(directory, "Freedom-运行诊断与会话采集-20261204-120000-003.zip")
        val receipt = manager.createExportBundle(manager.listSealedArchives(samples), runs, archive, includeAllDiagnostics = true)
        val pending = manager.savePendingExport(archive, receipt)
        val observations = mutableListOf<Long>()
        // Copy returned its real byte count, but the provider failed while closing.
        val failedClose = runCatching {
            manager.writePendingExport(pending, onCopied = observations::add) {
                object : java.io.ByteArrayOutputStream() {
                    override fun close() { throw java.io.IOException("injected close failure") }
                }
            }
        }
        assertTrue(failedClose.isFailure)
        assertEquals(listOf(pending.sizeBytes), observations)
        assertTrue(archive.exists())
        assertTrue(File(samples, "first.zip").exists())

        val original = archive.readBytes()
        val altered = original.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        val variants = listOf(byteArrayOf(), original.copyOf(original.size - 1), altered)
        for (bytes in variants) {
            var measured: Pair<Long, String>? = null
            var verified = false
            var historyEntered = false
            val failure = runCatching {
                manager.cleanupAfterVerifiedExport(receipt, bytes.inputStream(), samples, runs,
                    expectedBytes = pending.sizeBytes,
                    onReadback = { length, hash -> measured = length to hash },
                    finalDelivery = localDelivery(archive), recoverySource = pending,
                    onVerified = { verified = true }) {
                    historyEntered = true
                    it(emptySet())
                }
            }
            assertTrue(failure.exceptionOrNull() is SessionSampleArchiveManager.ExportReadbackMismatch)
            assertEquals(bytes.size.toLong(), requireNotNull(measured).first)
            assertNotEquals(receipt.zipSha256, requireNotNull(measured).second)
            assertFalse(verified)
            assertFalse(historyEntered)
            assertTrue(File(samples, "first.zip").exists())
            assertTrue(archive.exists())
        }
        var measuredBrokenRead = false
        var verifiedBrokenRead = false
        val unreadable = runCatching {
            manager.cleanupAfterVerifiedExport(receipt, object : java.io.InputStream() {
                override fun read(): Int { throw java.io.IOException("injected readback failure") }
            }, samples, runs, expectedBytes = pending.sizeBytes,
                onReadback = { _, _ -> measuredBrokenRead = true },
                finalDelivery = localDelivery(archive), recoverySource = pending,
                onVerified = { verifiedBrokenRead = true }) { fail("unreadable target must not enter cleanup") }
        }
        assertTrue(unreadable.isFailure)
        assertFalse(measuredBrokenRead)
        assertFalse(verifiedBrokenRead)

        // A successful copy and readback do not authorize deletion of a source changed after export.
        val source = File(samples, "first.zip")
        source.appendBytes(byteArrayOf(1))
        val order = mutableListOf<String>()
        val saved = File(root, "saved.zip")
        manager.writePendingExport(pending, onCopied = { order += "copy:$it" }) { saved.outputStream() }
        val result = manager.cleanupAfterVerifiedExport(receipt, saved.inputStream(), samples, runs,
            expectedBytes = pending.sizeBytes,
            onReadback = { bytes, hash ->
                assertEquals(receipt.zipSha256, hash)
                order += "readback:$bytes"
            }, finalDelivery = localDelivery(saved), recoverySource = pending, onVerified = { order += "verified" }) {
            order += "cleanup"
            it(emptySet())
        }
        assertEquals(listOf("copy:${pending.sizeBytes}", "readback:${pending.sizeBytes}", "verified", "cleanup"), order)
        assertEquals(0, result.deleted)
        assertEquals(1, result.retained)
        assertTrue(source.exists())
    }

    @Test fun exportObservationUsesMeasuredFactsAndNeverLeaksUnrelatedContext() {
        val manager = SessionSampleArchiveManager
        val name = "Freedom-运行诊断与会话采集-20261204-120000-003.zip"
        val failure = manager.exportObservation(name,
            SessionSampleArchiveManager.ExportStage.FAILED,
            SessionSampleArchiveManager.ExportPhase.READBACK,
            SessionSampleArchiveManager.ExportOutcome.FAILED,
            SessionSampleArchiveManager.ExportFacts(expectedBytes = 64L, copiedBytes = 64L,
                readbackBytes = 0L, verified = false,
                destination = SessionSampleArchiveManager.DestinationDisposition.NOT_REMOVED,
                errorType = "ExportReadbackMismatch"))
        assertEquals("EXPORT_FAILED", failure.eventType)
        assertEquals("COLLECTION_EXPORT", failure.taskId)
        assertEquals("export-20261204-120000-003", failure.traceId)
        assertEquals(failure.traceId, failure.requestId)
        assertEquals(RunLogCategory.ARCHIVE, failure.category)
        assertEquals(RunLogLevel.ERROR, failure.level)
        assertEquals("READBACK", failure.reason)
        assertEquals("FAILED", failure.result)
        assertEquals("NON_PAGE_EXPORT_TRANSACTION", failure.evidenceMissingReason)
        assertNull(failure.windowId)
        assertNull(failure.packageName)
        assertNull(failure.pageGeneration)
        assertTrue(failure.message.contains("expectedBytes=64;copiedBytes=64;readbackBytes=0"))
        assertTrue(failure.message.contains("destinationDisposition=NOT_REMOVED"))
        val unknown = manager.exportObservation("content://private/user/path",
            SessionSampleArchiveManager.ExportStage.FAILED,
            SessionSampleArchiveManager.ExportPhase.WRITE,
            SessionSampleArchiveManager.ExportOutcome.FAILED,
            SessionSampleArchiveManager.ExportFacts(errorType = "/private/path", expectedSha256 = "secret"))
        assertNull(unknown.traceId)
        assertNull(unknown.errorType)
        assertTrue(unknown.message.contains("copiedBytes=UNOBSERVED;readbackBytes=UNOBSERVED"))
        assertFalse(unknown.message.contains("private"))
        assertFalse(unknown.message.contains("secret"))
        val cancelled = manager.exportObservation(name, SessionSampleArchiveManager.ExportStage.CANCELLED,
            SessionSampleArchiveManager.ExportPhase.PICKER_CALLBACK, SessionSampleArchiveManager.ExportOutcome.CANCELLED)
        assertEquals(RunLogLevel.INFO, cancelled.level)
        assertEquals("CANCELLED", cancelled.result)
    }

    @Test fun nonPageExportFaultNeverUsesBusinessScreenshotAndOnlyExactRetryClosesIncident() {
        val manager = SessionSampleArchiveManager
        val policy = com.freedom.core.logging.RunIncidentEvidencePolicy
        val directory = temporary.newFolder("export-incident")
        val captures = mutableListOf<Long>()
        val tasks = mutableListOf<Runnable>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { captures.add(it.sequence); byteArrayOf(1, 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        val name = "Freedom-运行诊断与会话采集-20261204-120000-004.zip"
        val other = "Freedom-运行诊断与会话采集-20261204-120000-005.zip"
        fun event(sequence: Long, archive: String, stage: SessionSampleArchiveManager.ExportStage,
                  outcome: SessionSampleArchiveManager.ExportOutcome) =
            manager.exportObservation(archive, stage, SessionSampleArchiveManager.ExportPhase.READBACK, outcome)
                .toEvent("run", sequence, 100L + sequence, sequence)
        val failed = event(1L, name, SessionSampleArchiveManager.ExportStage.FAILED, SessionSampleArchiveManager.ExportOutcome.FAILED)
        assertTrue(policy.isNonPageExport(failed))
        assertFalse(policy.isNonPageExport(failed.copy(component = "AiReply")))
        assertFalse(policy.isNonPageExport(failed.copy(windowId = 1)))
        assertFalse(policy.isNonPageExport(failed.copy(severitySource = RunLogSeveritySource.LEGACY_INFERRED)))
        val key = requireNotNull(policy.transactionKey(failed))
        assertEquals("EXPORT", key.family)
        store.observe(failed, emptyList())
        assertTrue(tasks.isEmpty())
        assertEquals("CAPTURE_NOT_APPLICABLE", captureStatus(directory, 1L).getString("status"))
        assertEquals("NON_PAGE_EXPORT_TRANSACTION", captureStatus(directory, 1L).getString("reason"))
        val unrelated = event(2L, other, SessionSampleArchiveManager.ExportStage.COMPLETED, SessionSampleArchiveManager.ExportOutcome.SUCCEEDED)
        assertNull(policy.outcome(unrelated, key))
        store.observe(unrelated, emptyList())
        val retry = event(3L, name, SessionSampleArchiveManager.ExportStage.RETRY_REQUESTED, SessionSampleArchiveManager.ExportOutcome.SUCCEEDED)
        assertEquals(com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome.RECOVERING, policy.outcome(retry, key))
        store.observe(retry, emptyList())
        val completed = event(4L, name, SessionSampleArchiveManager.ExportStage.COMPLETED, SessionSampleArchiveManager.ExportOutcome.SUCCEEDED)
        assertEquals(com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome.RESOLVED, policy.outcome(completed, key))
        store.observe(completed, emptyList())
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        assertEquals("NON_PAGE_EXPORT_TRANSACTION", JSONObject(File(directory,
            "incidents/incident-1/node_tree_status.json").readText()).getString("reason"))
        assertFalse(File(directory, "incidents/incident-1/screenshot.png").exists())
        assertTrue(captures.isEmpty())
        assertEquals(1L, store.stats.captured)
    }

    @Test fun finalDeliveryContradictionCannotAuthorizeAnyCleanupOrDiscard() {
        val manager = SessionSampleArchiveManager
        val root = temporary.newFolder("export-final-delivery")
        val directory = File(root, "exports")
        val runs = File(root, "diagnostics/runs").apply { mkdirs() }
        val samples = File(root, "samples").apply { mkdirs() }
        combinedArchiveSample(samples, "first", "none")
        manager.prepareFreshExport(directory)
        val archive = File(directory, "Freedom-运行诊断与会话采集-20261204-120000-006.zip")
        val receipt = manager.createExportBundle(manager.listSealedArchives(samples), runs, archive, includeAllDiagnostics = true)
        val pending = manager.savePendingExport(archive, receipt)
        val target = File(root, "saved.zip")
        val failedSync = runCatching {
            manager.writePendingExport(pending, onFlushed = {
                throw SessionSampleArchiveManager.ExportDeliveryUnconfirmed(
                    SessionSampleArchiveManager.DeliveryFailure.WRITE_SYNC_FAILED)
            }) { target.outputStream() }
        }
        assertEquals(SessionSampleArchiveManager.DeliveryFailure.WRITE_SYNC_FAILED,
            (failedSync.exceptionOrNull() as? SessionSampleArchiveManager.ExportDeliveryUnconfirmed)?.code)
        assertTrue(File(samples, "first.zip").exists())
        assertTrue(archive.exists())
        assertEquals(pending.sizeBytes, manager.writePendingExport(pending, onFlushed = {
            (it as java.io.FileOutputStream).fd.sync()
        }) { target.outputStream() })
        val good = localDelivery(target)
        val goodMetadata = good.queryDocument()
        val actual = target.readBytes()
        val modified = actual.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        val failure = SessionSampleArchiveManager.DeliveryFailure.DOCUMENT_SIZE_MISMATCH
        fun reject(probe: SessionSampleArchiveManager.FinalDeliveryProbe,
                   code: SessionSampleArchiveManager.DeliveryFailure) {
            var firstMeasured = false
            var authorized = false
            var cleanupEntered = false
            val result = runCatching {
                manager.cleanupAfterVerifiedExport(receipt, target.inputStream(), samples, runs,
                    expectedBytes = pending.sizeBytes, finalDelivery = probe, recoverySource = pending,
                    onReadback = { bytes, hash ->
                        assertEquals(pending.sizeBytes, bytes)
                        assertEquals(receipt.zipSha256, hash)
                        firstMeasured = true
                    }, onVerified = { authorized = true }) {
                    cleanupEntered = true
                    it(emptySet())
                }
            }
            assertTrue(firstMeasured)
            assertEquals(code, (result.exceptionOrNull() as? SessionSampleArchiveManager.ExportDeliveryUnconfirmed)?.code)
            assertFalse(authorized)
            assertFalse(cleanupEntered)
            assertTrue(File(samples, "first.zip").exists())
            assertTrue(archive.exists())
            assertNotNull(manager.loadPendingExport(directory, archive.name))
        }
        reject(good.copy(queryDocument = { goodMetadata.copy(sizeBytes = 0L) }), failure)
        reject(good.copy(queryDocument = { goodMetadata.copy(sizeBytes = null) }),
            SessionSampleArchiveManager.DeliveryFailure.DOCUMENT_SIZE_UNCONFIRMED)
        reject(good.copy(queryDocument = { goodMetadata.copy(identityHash = "c".repeat(64)) }),
            SessionSampleArchiveManager.DeliveryFailure.DOCUMENT_IDENTITY_CHANGED)
        reject(good.copy(queryDocument = { goodMetadata.copy(displayNameHash = "d".repeat(64)) }),
            SessionSampleArchiveManager.DeliveryFailure.DOCUMENT_IDENTITY_CHANGED)
        reject(good.copy(syncedBytes = null),
            SessionSampleArchiveManager.DeliveryFailure.WRITE_DESCRIPTOR_SIZE_MISMATCH)
        reject(good.copy(syncedIdentityHash = null),
            SessionSampleArchiveManager.DeliveryFailure.WRITE_DESCRIPTOR_NOT_FILE)
        reject(good.copy(reopenDescriptor = { SessionSampleArchiveManager.DescriptorReadback(
            target.inputStream(), pending.sizeBytes, "d".repeat(64)) }),
            SessionSampleArchiveManager.DeliveryFailure.FINAL_DESCRIPTOR_IDENTITY_MISMATCH)
        reject(good.copy(reopenDescriptor = { SessionSampleArchiveManager.DescriptorReadback(byteArrayOf().inputStream(), 0L, "c".repeat(64)) }),
            SessionSampleArchiveManager.DeliveryFailure.FINAL_DESCRIPTOR_SIZE_MISMATCH)
        reject(good.copy(reopenDescriptor = { SessionSampleArchiveManager.DescriptorReadback(byteArrayOf().inputStream(), pending.sizeBytes, "c".repeat(64)) }),
            SessionSampleArchiveManager.DeliveryFailure.FINAL_READBACK_MISMATCH)
        reject(good.copy(reopenDescriptor = { SessionSampleArchiveManager.DescriptorReadback(modified.inputStream(), pending.sizeBytes, "c".repeat(64)) }),
            SessionSampleArchiveManager.DeliveryFailure.FINAL_READBACK_MISMATCH)
        var queries = 0
        reject(good.copy(queryDocument = {
            queries++
            if (queries == 1) goodMetadata else goodMetadata.copy(sizeBytes = 0L)
        }), failure)
        assertEquals(2, queries)
        // The happy path still enters the original sealed-source cleanup only after
        // both metadata queries and the fresh descriptor read have finished.
        val order = mutableListOf<String>()
        val checked = good.copy(onMetadata = { order += "metadata" }, onDescriptor = { _, _ -> order += "descriptor" },
            onReadback = { bytes, hash ->
                assertEquals(pending.sizeBytes, bytes)
                assertEquals(receipt.zipSha256, hash)
                order += "final-read"
            })
        val cleanup = manager.cleanupAfterVerifiedExport(receipt, target.inputStream(), samples, runs,
            expectedBytes = pending.sizeBytes, finalDelivery = checked, recoverySource = pending, onVerified = { order += "authorized" }) {
            order += "cleanup"
            it(emptySet())
        }
        assertEquals(listOf("metadata", "descriptor", "final-read", "metadata", "authorized", "cleanup"), order)
        assertEquals(1, cleanup.deleted)
        assertFalse(File(samples, "first.zip").exists())
    }

    @Test fun recoverySurvivesFailedReplacementAndReplayCannotCleanNewSources() {
        val manager = SessionSampleArchiveManager
        val root = temporary.newFolder("export-recovery-rotation")
        val directory = File(root, "exports")
        val runs = File(root, "diagnostics/runs").apply { mkdirs() }
        val samples = File(root, "samples").apply { mkdirs() }
        val target = File(root, "saved.zip")
        fun prepare(id: String, stamp: String): SessionSampleArchiveManager.PendingExport {
            combinedArchiveSample(samples, id, "none")
            manager.prepareFreshExport(directory)
            val archive = File(directory, "Freedom-运行诊断与会话采集-$stamp.zip")
            val receipt = manager.createExportBundle(manager.listSealedArchives(samples), runs, archive,
                includeAllDiagnostics = true)
            return manager.savePendingExport(archive, receipt)
        }
        fun deliver(export: SessionSampleArchiveManager.PendingExport,
                    probe: SessionSampleArchiveManager.FinalDeliveryProbe = localDelivery(target),
                    onRecovery: (Long) -> Unit = {},
                    onHistory: () -> Unit = {}): SessionSampleArchiveManager.CleanupResult =
            manager.cleanupAfterVerifiedExport(export.receipt, target.inputStream(), samples, runs,
                expectedBytes = export.sizeBytes, finalDelivery = probe, recoverySource = export,
                onRecoveryPublished = onRecovery) {
                onHistory()
                it(emptySet())
            }
        val first = prepare("first", "20261204-120000-010")
        manager.writePendingExport(first) { target.outputStream() }
        val expectedFirst = first.archive.readBytes()
        val order = mutableListOf<String>()
        assertEquals(1, deliver(first, onRecovery = { bytes ->
            assertEquals(first.sizeBytes, bytes)
            val committed = requireNotNull(manager.loadRecoveryExport(directory))
            assertArrayEquals(expectedFirst, committed.archive.readBytes())
            order += "recovery"
        }, onHistory = { order += "cleanup" }).deleted)
        assertEquals(listOf("recovery", "cleanup"), order)
        manager.discardPendingExport(directory, first.archive.name)
        assertFalse(first.archive.exists())
        val old = requireNotNull(manager.loadRecoveryExport(directory))
        assertTrue(old.recoveryOnly)
        assertTrue(old.receipt.sources.isEmpty())
        assertEquals(first.receipt.zipSha256, old.receipt.zipSha256)
        // Emulate the observed device fault *after* all provider checks and source cleanup.
        target.writeBytes(byteArrayOf())
        assertEquals(0L, target.length())
        assertArrayEquals(expectedFirst, old.archive.readBytes())

        val second = prepare("second", "20261204-120000-011")
        assertEquals(old, manager.loadRecoveryExport(directory))
        assertEquals(second, manager.loadPendingExport(directory))
        assertEquals(old, manager.loadPickerExport(directory, old.pickerToken))
        assertNull(manager.loadPickerExport(directory, old.pickerToken + "stale"))
        assertEquals(second, manager.loadPickerExport(directory, second.pickerToken))

        manager.writePendingExport(second) { target.outputStream() }
        val good = localDelivery(target)
        val badMetadata = good.queryDocument().copy(sizeBytes = 0L)
        val inconsistent = runCatching {
            deliver(second, good.copy(queryDocument = { badMetadata }),
                onHistory = { fail("must not authorize cleanup on contradiction") })
        }
        assertTrue(inconsistent.exceptionOrNull() is SessionSampleArchiveManager.ExportDeliveryUnconfirmed)
        assertEquals(old, manager.loadRecoveryExport(directory))
        assertTrue(File(samples, "second.zip").exists())

        // A real filesystem publication obstruction must retain the previous pointer.
        val recoveryRoot = File(directory, "recovery")
        val obstruction = File(recoveryRoot, "latest.json.tmp").apply { mkdirs() }
        File(obstruction, "block").writeText("injected")
        val blocked = runCatching {
            deliver(second, onHistory = { fail("publication failure must not clean sources") })
        }
        assertEquals(SessionSampleArchiveManager.RecoveryFailure.PUBLISH_FAILED,
            (blocked.exceptionOrNull() as? SessionSampleArchiveManager.ExportRecoveryUnconfirmed)?.code)
        assertEquals(old, manager.loadRecoveryExport(directory))
        assertArrayEquals(expectedFirst, old.archive.readBytes())
        assertEquals(second, manager.loadPendingExport(directory))
        assertTrue(File(samples, "second.zip").exists())
        assertTrue(obstruction.deleteRecursively())

        // Replay the old immutable bytes while the second export is still pending.
        manager.writePendingExport(old) { target.outputStream() }
        val replay = deliver(old, onRecovery = { fail("replay must not rotate") },
            onHistory = { fail("replay must never enter live history cleanup") })
        assertEquals(SessionSampleArchiveManager.CleanupResult(0, 0, 0), replay)
        assertArrayEquals(expectedFirst, target.readBytes())
        assertEquals(second, manager.loadPendingExport(directory))
        assertEquals(old, manager.loadRecoveryExport(directory))
        assertTrue(File(samples, "second.zip").exists())

        // The interrupted inactive slot is reclaimed by the next successful publication.
        manager.writePendingExport(second) { target.outputStream() }
        val expectedSecond = second.archive.readBytes()
        assertEquals(1, deliver(second).deleted)
        manager.discardPendingExport(directory, second.archive.name)
        val latest = requireNotNull(manager.loadRecoveryExport(directory))
        assertArrayEquals(expectedSecond, latest.archive.readBytes())
        assertEquals(second.receipt.zipSha256, latest.receipt.zipSha256)
        assertNull(manager.loadPickerExport(directory, old.pickerToken))
        assertFalse(old.archive.exists())
        assertEquals(1, recoveryRoot.walkTopDown().count { it.isFile && it.extension == "zip" })
        // A changed recovery file cannot open a destination.
        latest.archive.writeBytes(byteArrayOf())
        var opened = false
        assertTrue(runCatching {
            manager.writePendingExport(latest) {
                opened = true
                java.io.ByteArrayOutputStream()
            }
        }.isFailure)
        assertFalse(opened)
        assertTrue(runCatching { manager.loadRecoveryExport(directory) }.isFailure)
    }

    private fun localRecovery(file: File, receipt: SessionSampleArchiveManager.ExportReceipt): SessionSampleArchiveManager.PendingExport {
        val directory = File(file.parentFile, "recovery-fixture").apply { mkdirs() }
        val archive = File(directory, "Freedom-运行诊断与会话采集-20261204-120000-099.zip")
        file.copyTo(archive, overwrite = true)
        return SessionSampleArchiveManager.savePendingExport(archive, receipt)
    }

    /** Local test document stand-in: actual file bytes and separately reopened stream.
     * Android/provider semantics are not simulated by this fixture.
     */
    private fun localDelivery(file: File) = SessionSampleArchiveManager.FinalDeliveryProbe(
        initial = SessionSampleArchiveManager.DocumentEvidence("test.local", "a".repeat(64), "b".repeat(64), 0L),
        syncedBytes = file.length(), syncedIdentityHash = "c".repeat(64),
        queryDocument = { SessionSampleArchiveManager.DocumentEvidence("test.local", "a".repeat(64), "b".repeat(64), file.length()) },
        reopenDescriptor = { SessionSampleArchiveManager.DescriptorReadback(file.inputStream(), file.length(), "c".repeat(64)) }
    )

    private fun combinedArchiveSample(root: File, id: String, diagnostic: String) {
        ZipOutputStream(File(root, "$id.zip").outputStream()).use { zip ->
            fun entry(name: String, body: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("run.jsonl", """{"event":"run_started","runId":"$id","diagnosticRunId":"$diagnostic","startedAt":1000}
                |{"event":"run_finished","finishedAt":2000}
                |""".trimMargin())
            entry("node_trees/page_001.json", "{}")
        }
    }
}
