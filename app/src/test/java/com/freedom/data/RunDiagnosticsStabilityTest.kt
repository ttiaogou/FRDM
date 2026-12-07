package com.freedom.data
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsAdmissionDiagnostic

import com.freedom.features.shared.personalvisit.NearbyPage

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
import com.freedom.data.samples.MomoChatSampleArchivePackager
import java.nio.file.Files
import org.junit.Assert.assertFalse
import com.freedom.adapters.social.momo.*
import com.freedom.features.aireply.shared.reply.*
import com.freedom.data.samples.SessionSampleArchiveRecovery
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import com.freedom.ui.logs.*
import com.freedom.core.runtime.RunMode
import com.freedom.adapters.accessibility.android.*
import com.freedom.core.accessibility.api.*
import com.freedom.core.runtime.*
import com.freedom.features.aireply.ai.*
import com.freedom.features.aireply.domain.message.*
import com.freedom.features.aireply.ports.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.Executor
import javax.net.ssl.SSLHandshakeException
import com.freedom.adapters.ai.*
import com.freedom.ui.logs.SessionSampleArchiveManager
import java.util.zip.ZipFile
import org.junit.Assert.assertNotNull
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.runtime.ModeRuntimePort
import com.freedom.core.runtime.RunStateRepository
import com.freedom.core.runtime.RuntimeLogSink
import com.freedom.application.runtime.*
import com.freedom.core.logging.RunDiagnosticInput

/** Independent resource boundaries; this does not represent an Android ANR or heap measurement. */
class RunDiagnosticsStabilityTest {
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


    @Test fun businessCycleEvidenceUsesExactGenerationAndPreservesOriginalTrace() {
        val evidence = RunBusinessCycleEvidence()
        val privateTask = "AI_REPLY_PRIVATE_MESSAGES"
        val greetingsTask = "AI_REPLY_RECEIVED_GREETINGS"
        val browseTask = "ACCOUNT_BROWSE"
        fun fact(boundary: BusinessCycleBoundary, task: String, generation: Long = 7L): RunDiagnosticInput {
            val main = if (task == browseTask) "ACCOUNT_BROWSE" else "AI_REPLY"
            val component = when {
                boundary.name.startsWith("MAIN_") -> "RunSessionCoordinator"
                task == browseTask -> "AccountBrowseRuntime"
                else -> "AiReplyObservationRuntime"
            }
            return boundary.input(main, task, generation, component, "TEST_PROOF")
        }
        fun observe(boundary: BusinessCycleBoundary, task: String, generation: Long = 7L) =
            evidence.observe(fact(boundary, task, generation))

        val stage = requireNotNull(observe(BusinessCycleBoundary.MAIN_READY, privateTask))
        val start = requireNotNull(observe(BusinessCycleBoundary.PRIVATE_STARTED, privateTask))
        assertEquals(stage.traceId, start.requestId)
        assertNull(observe(BusinessCycleBoundary.PRIVATE_STARTED, privateTask))
        assertNull(observe(BusinessCycleBoundary.MAIN_READY, greetingsTask))
        val handoff = requireNotNull(observe(BusinessCycleBoundary.PRIVATE_HANDOFF, greetingsTask))
        assertEquals(start.traceId, handoff.traceId)
        val original = RunDiagnosticInput("MODEL_REQUEST_FINISHED", RunLogLevel.INFO,
            RunLogCategory.TASK, "Model", "fact", taskId = privateTask, traceId = "model-trace",
            requestGeneration = 7L)
        assertSame(original, evidence.observe(original))
        val returned = requireNotNull(observe(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask))
        assertEquals("BOUNDARY_CONFIRMED", returned.currentState)
        assertEquals(start.traceId, returned.traceId)
        val event = returned.toEvent("run", 17L, 100L, 10L)
        val decoded = RunDiagnosticEventJsonCodec.decode(JSONObject(RunDiagnosticEventJsonCodec.encode(event)))
        assertEquals(returned.traceId, decoded.traceId)
        assertEquals(returned.requestId, decoded.requestId)
        assertEquals(returned.currentState, decoded.currentState)
        assertEquals(7L, decoded.requestGeneration)
        assertEquals("PARTIAL", observe(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask)?.currentState)

        val next = requireNotNull(observe(BusinessCycleBoundary.PRIVATE_STARTED, privateTask))
        assertNotEquals(start.traceId, next.traceId)
        val exit = requireNotNull(observe(BusinessCycleBoundary.MAIN_SWITCHED, privateTask))
        assertEquals("SWITCHED", exit.currentState)
        assertEquals(next.traceId, exit.traceId)
        val browseStage = requireNotNull(observe(BusinessCycleBoundary.MAIN_READY, browseTask, 8L))
        assertNotEquals(stage.traceId, browseStage.traceId)
        assertEquals("UNBOUND", observe(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask)?.currentState)
        assertEquals("UNBOUND", observe(BusinessCycleBoundary.MAIN_READY, privateTask)?.currentState)
        val browse = requireNotNull(observe(BusinessCycleBoundary.BROWSE_STARTED, browseTask, 8L))
        assertEquals(browseStage.traceId, browse.requestId)
        assertEquals("INTERRUPTED", observe(BusinessCycleBoundary.MAIN_INTERRUPTED, browseTask, 8L)?.currentState)
        assertEquals("UNBOUND", observe(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED, browseTask, 8L)?.currentState)
    }

    @Test fun sourceCycleOriginSurvivesLateCallbacksAndNeverBorrowsAnotherCycle() {
        val evidence = RunBusinessCycleEvidence()
        val privateTask = "AI_REPLY_PRIVATE_MESSAGES"
        val greetings = "AI_REPLY_RECEIVED_GREETINGS"
        val browse = "ACCOUNT_BROWSE"
        var sequence = 0L
        fun boundary(fact: BusinessCycleBoundary, task: String, generation: Long): RunDiagnosticEvent {
            val main = if (task == browse) browse else "AI_REPLY"
            val component = when {
                fact.name.startsWith("MAIN_") -> "RunSessionCoordinator"
                task == browse -> "AccountBrowseRuntime"
                else -> "AiReplyObservationRuntime"
            }
            val event = requireNotNull(evidence.observe(fact.input(main, task, generation, component, "TEST")))
                .toEvent("run-a", ++sequence, sequence, sequence)
            evidence.noteBoundaryEvent(event)
            return event
        }
        boundary(BusinessCycleBoundary.MAIN_READY, privateTask, 7)
        val beforeStart = evidence.capture("run-a", privateTask, 7)
        assertNull(beforeStart.startEventId)
        val first = boundary(BusinessCycleBoundary.PRIVATE_STARTED, privateTask, 7)
        val old = evidence.capture("run-a", privateTask, 7)
        assertEquals(first.eventId, old.startEventId)
        assertNull(evidence.capture("run-a", privateTask, 6).startEventId)
        assertNull(evidence.capture("run-a", browse, 7).startEventId)
        boundary(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings, 7)
        assertEquals(first.eventId, evidence.capture("run-a", greetings, 7).startEventId)
        boundary(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask, 7)
        assertNull(evidence.capture("run-a", privateTask, 7).startEventId)
        val second = boundary(BusinessCycleBoundary.PRIVATE_STARTED, privateTask, 7)
        assertNotEquals(first.eventId, second.eventId)
        val next = evidence.capture("run-a", privateTask, 7)
        assertEquals(second.eventId, next.startEventId)

        // Model generation is local to the request; it must not be replaced by 7.
        val input = RunDiagnosticInput("MODEL_REQUEST_FINISHED", RunLogLevel.INFO,
            RunLogCategory.TASK, "AiModel", "original fact", taskId = privateTask,
            traceId = "model-1", requestId = "request-1", requestGeneration = 2,
            cycleOrigin = old)
        val callback = input.toEvent("run-a", ++sequence, sequence, sequence)
        val decoded = RunDiagnosticEventJsonCodec.decode(JSONObject(RunDiagnosticEventJsonCodec.encode(callback)))
        assertEquals(first.eventId, decoded.parentEventId)
        assertEquals("model-1", decoded.traceId)
        assertEquals("request-1", decoded.requestId)
        assertEquals(2L, decoded.requestGeneration)
        assertNull(input.copy(cycleOrigin = beforeStart).toEvent("run-a", ++sequence, sequence, sequence).parentEventId)
        assertNull(input.toEvent("run-b", ++sequence, sequence, sequence).parentEventId)
        assertNull(input.copy(taskId = browse).toEvent("run-a", ++sequence, sequence, sequence).parentEventId)
        assertEquals("original-parent", input.copy(parentEventId = "original-parent")
            .toEvent("run-a", ++sequence, sequence, sequence).parentEventId)

        val legacy = RunLogBudgetPolicy.toEvent("normal gesture metadata", "run-a", ++sequence, sequence, sequence)
        val gesture = old.copy(actionId = "gesture-1").attach(legacy)
        assertEquals(first.eventId, gesture.parentEventId)
        assertEquals(privateTask, gesture.taskId)
        assertEquals("gesture-1", gesture.actionId)
        assertEquals(7L, gesture.requestGeneration)
        assertEquals(legacy.level, gesture.level)
        assertEquals(legacy.severitySource, gesture.severitySource)
        assertNull(old.copy(actionId = "gesture-2").attach(legacy.copy(actionId = "gesture-1")).parentEventId)

        boundary(BusinessCycleBoundary.MAIN_SWITCHED, privateTask, 7)
        boundary(BusinessCycleBoundary.MAIN_READY, browse, 8)
        val browseStart = boundary(BusinessCycleBoundary.BROWSE_STARTED, browse, 8)
        val browseOrigin = evidence.capture("run-a", browse, 8)
        assertEquals(browseStart.eventId, browseOrigin.startEventId)
        assertEquals(first.eventId, input.toEvent("run-a", ++sequence, sequence, sequence).parentEventId)
        assertNull(evidence.capture("run-a", privateTask, 7).startEventId)
        assertNull(BusinessCycleOrigin(null, privateTask, 7, null).attach(legacy).parentEventId)
    }

    @Test fun incompleteDeferredRecoveredAndImageReturnFactsNeverBecomePristineCompletion() {
        val evidence = RunBusinessCycleEvidence()
        val privateTask = "AI_REPLY_PRIVATE_MESSAGES"
        val greetingsTask = "AI_REPLY_RECEIVED_GREETINGS"
        val browseTask = "ACCOUNT_BROWSE"
        fun observe(boundary: BusinessCycleBoundary, task: String, generation: Long = 1L): RunDiagnosticInput? {
            val main = if (task == browseTask) "ACCOUNT_BROWSE" else "AI_REPLY"
            val component = when {
                boundary.name.startsWith("MAIN_") -> "RunSessionCoordinator"
                task == browseTask -> "AccountBrowseRuntime"
                else -> "AiReplyObservationRuntime"
            }
            return evidence.observe(boundary.input(main, task, generation, component, "TEST_PROOF"))
        }
        observe(BusinessCycleBoundary.MAIN_READY, greetingsTask)
        assertEquals("PARTIAL", observe(BusinessCycleBoundary.PRIVATE_RETURN_PARTIAL, privateTask)?.currentState)
        observe(BusinessCycleBoundary.PRIVATE_STARTED, privateTask)
        observe(BusinessCycleBoundary.PRIVATE_HANDOFF_DEFERRED, greetingsTask)
        assertEquals("DEFERRED", observe(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask)?.currentState)
        observe(BusinessCycleBoundary.PRIVATE_STARTED, privateTask)
        observe(BusinessCycleBoundary.PRIVATE_HANDOFF, greetingsTask)
        assertEquals("RECOVERY_PENDING", observe(BusinessCycleBoundary.PRIVATE_RECOVERY_REARMED, greetingsTask)?.currentState)
        assertEquals("RECOVERY_BOUNDARY", observe(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask)?.currentState)
        observe(BusinessCycleBoundary.MAIN_SWITCHED, privateTask)
        observe(BusinessCycleBoundary.MAIN_READY, browseTask, 2L)
        fun browse(boundary: BusinessCycleBoundary) = observe(boundary, browseTask, 2L)
        browse(BusinessCycleBoundary.BROWSE_STARTED)
        browse(BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED)
        browse(BusinessCycleBoundary.BROWSE_BACK_ADMITTED)
        assertEquals("PARTIAL", browse(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED)?.currentState)
        browse(BusinessCycleBoundary.BROWSE_STARTED)
        browse(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED)
        browse(BusinessCycleBoundary.BROWSE_RETURN_RECONCILED)
        assertEquals("PARTIAL", browse(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED)?.currentState)
        browse(BusinessCycleBoundary.BROWSE_STARTED)
        browse(BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED)
        browse(BusinessCycleBoundary.BROWSE_IMAGE_VERIFIED)
        browse(BusinessCycleBoundary.BROWSE_BACK_ADMITTED)
        assertEquals("BOUNDARY_CONFIRMED", browse(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED)?.currentState)
        browse(BusinessCycleBoundary.BROWSE_STARTED)
        browse(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED)
        evidence.observe(RunDiagnosticInput("RECOVERY_TRANSACTION_OPENED", RunLogLevel.WARN,
            RunLogCategory.TASK, "UnifiedRecovery", "fact", taskId = browseTask, requestGeneration = 2L))
        browse(BusinessCycleBoundary.BROWSE_BACK_ADMITTED)
        assertEquals("RECOVERY_BOUNDARY", browse(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED)?.currentState)
        val abandoned = requireNotNull(browse(BusinessCycleBoundary.BROWSE_STARTED))
        browse(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED)
        browse(BusinessCycleBoundary.BROWSE_BACK_ADMITTED)
        val restarted = requireNotNull(browse(BusinessCycleBoundary.BROWSE_STARTED))
        assertNotEquals(abandoned.traceId, restarted.traceId)
        browse(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED)
        assertEquals("PARTIAL", browse(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED)?.currentState)
        browse(BusinessCycleBoundary.BROWSE_STARTED)
        browse(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED)
        browse(BusinessCycleBoundary.BROWSE_BACK_ADMITTED)
        browse(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED)
        assertEquals("PARTIAL", browse(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED)?.currentState)
        browse(BusinessCycleBoundary.BROWSE_STARTED)
        assertEquals("STOPPED", browse(BusinessCycleBoundary.MAIN_STOPPED)?.currentState)
    }

    @Test fun sealedIncidentClassificationRetainsInitialCurrentAndPeakWithoutReclassifyingExport() {
        val directory = temporary.newFolder("classification-run")
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
        fun event(n: Long, level: RunLogLevel, reason: String, type: String = "MODEL_ATTEMPT_FINISHED",
                  result: String = "FAILED") = RunDiagnosticInput(
            eventType = type, level = level, category = RunLogCategory.TASK,
            component = "AiModel", message = "safe", taskId = "private",
            traceId = "request", requestGeneration = 7L, reason = reason, result = result
        ).toEvent(directory.name, n, 1_000L + n * 100L, n * 100L)
        val events = listOf(
            event(1, RunLogLevel.WARN, "EMPTY"),
            event(2, RunLogLevel.WARN, "EMPTY"),
            event(3, RunLogLevel.WARN, "EMPTY"),
            event(4, RunLogLevel.ERROR, "TRANSPORT_FAILED"),
            event(5, RunLogLevel.WARN, "EMPTY"),
            event(6, RunLogLevel.INFO, "NONE", "MODEL_REQUEST_FINISHED", "SUCCEEDED")
        )
        events.forEach { store.observe(it, emptyList()) }
        store.finish()
        assertEquals(1L, store.stats.captured)
        assertEquals(1L, store.stats.resolved)
        File(directory, "events.jsonl").writeText(events.joinToString("\n") {
            RunDiagnosticEventJsonCodec.encode(it)
        } + "\n")
        val incident = RunIncidentEvidenceStore.directories(directory).single()
        val transaction = JSONObject(File(incident, "transaction.json").readText())
        assertEquals("RETRYABLE", transaction.getString("currentKind"))
        assertEquals("SEVERE", transaction.getString("highestKind"))
        assertEquals(4L, transaction.getLong("highestClassificationSequence"))
        assertEquals(1L, transaction.getLong("consecutiveFailures"))
        assertEquals(5L, transaction.getLong("lastTriggerSequence"))
        assertEquals(6L, transaction.getLong("lastEvidenceSequence"))
        val peakEvidence = JSONObject(File(incident, "change_evidence.json").readText())
        assertEquals("SEVERE", peakEvidence.getString("kind"))
        assertEquals(4L, peakEvidence.getLong("eventSequence"))
        fun export(): JSONObject {
            RunIncidentAiExport.writeSealedRun(directory, directory.name, 1_000L, 2_000L, "AI", "STOPPED")
            return JSONObject(File(incident, "incident.json").readText())
        }
        val summary = export()
        assertEquals("SEALED_TRANSACTION", summary.getString("classificationSource"))
        assertEquals("RETRYABLE", summary.getString("firstKind"))
        assertEquals("RETRYABLE", summary.getString("kind"))
        assertEquals("CONTEXT", summary.getString("captureTier"))
        assertEquals("SEVERE", summary.getString("highestKind"))
        assertEquals("FULL", summary.getString("highestCaptureTier"))
        assertEquals(4L, summary.getLong("highestClassificationSequence"))
        assertEquals(5L, summary.getLong("classificationSequence"))
        assertEquals("RESOLVED", summary.getString("recoveryOutcome"))
        val index = JSONObject(File(directory, "ai_evidence/incident_index.jsonl").readLines().single())
        assertEquals(summary.getString("classificationSource"), index.getString("classificationSource"))
        assertEquals(summary.getString("highestKind"), index.getString("highestKind"))
        // Historical metadata without writer-owned current/peak values must not
        // pretend the initial WARN occurred with the final transaction's streak.
        listOf("currentKind", "currentCaptureTier", "highestKind", "highestCaptureTier",
            "highestClassificationSequence").forEach { transaction.remove(it) }
        transaction.put("consecutiveFailures", 4)
        File(incident, "transaction.json").writeText(transaction.toString())
        val legacy = export()
        assertEquals("LEGACY_INITIAL_CAPTURE", legacy.getString("classificationSource"))
        assertEquals("RETRYABLE", legacy.getString("kind"))
        assertEquals(1L, legacy.getLong("classificationConsecutiveFailures"))
        assertEquals(4L, legacy.getLong("consecutiveFailures"))
        assertTrue(legacy.isNull("highestKind"))
    }

    // PP accepted component regressions, retained in the existing protection file.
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

    @Test fun sealedExportChecksDiagnosticAndAiManifestBeforeAuthorizingReceipt() {
        val root = temporary.newFolder("seal-checksum")
        val runs = File(root, "diagnostics/runs").apply { mkdirs() }
        val samples = File(root, "samples").apply { mkdirs() }
        val run = File(runs, "run").apply { mkdirs() }
        val data = File(run, "events.jsonl").apply { writeText("original") }
        val resource = File(run, "resource_usage.json").apply { writeText("resource-checkpoint") }
        val ai = File(run, "ai_evidence").apply { mkdirs() }
        val pointer = File(ai, "timeline.jsonl").apply { writeText("pointer") }
        fun entry(file: File, base: File): JSONObject = JSONObject()
            .put("path", file.relativeTo(base).invariantSeparatorsPath)
            .put("sizeBytes", file.length())
            .put("sha256", java.security.MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) })
        fun seal(base: File, name: String, vararg files: File) {
            File(base, name).writeText(JSONObject().put("schemaVersion", 1).put("runId", "run")
                .put("files", org.json.JSONArray(files.map { entry(it, base) })).toString())
        }
        seal(ai, "manifest.json", pointer)
        val manifest = File(ai, "manifest.json")
        seal(run, "diagnostic_manifest.json", data, pointer, manifest, resource)
        val output = File(root, "out.zip")
        fun export() = SessionSampleArchiveManager.createExportBundle(emptyList(), runs, output,
            includeAllDiagnostics = true)
        val first = export()
        assertTrue(first.sources.any { it.runId == "run" })
        ZipFile(output).use { zip ->
            val text = zip.getInputStream(zip.getEntry("EXPORT-MANIFEST.txt")).bufferedReader().use { it.readText() }
            assertTrue(text.contains("VERIFIED_LISTED_FILES_AI_INDEX"))
            assertEquals("resource-checkpoint", zip.getInputStream(zip.getEntry("diagnostics/run/resource_usage.json"))
                .bufferedReader().use { it.readText() })
        }
        resource.writeText("resource-checkpoinu") // Same length, different hash.
        assertTrue(runCatching { export() }.isFailure)
        assertFalse(output.exists())
        assertTrue(resource.isFile)
        resource.writeText("resource-checkpoint")
        // Same-length mutation: ZIP CRC and fresh directory fingerprint alone would pass.
        data.writeText("altered!")
        assertTrue(runCatching { export() }.isFailure)
        assertFalse(output.exists())
        assertTrue(data.isFile)
        data.writeText("original")
        pointer.writeText("changed")
        // Recompute only the outer manifest; the stale inner manifest must still reject.
        seal(run, "diagnostic_manifest.json", data, pointer, manifest, resource)
        assertTrue(runCatching { export() }.isFailure)
        assertFalse(output.exists())
        assertTrue(run.isDirectory)
        pointer.writeText("pointer")
        seal(run, "diagnostic_manifest.json", data, pointer, manifest, resource)
        val restored = export()
        val result = SessionSampleArchiveManager.cleanupAfterVerifiedExport(restored,
            output.inputStream(), samples, runs) { it(emptySet()) }
        assertEquals(1, result.deleted)
        assertFalse(run.exists())
    }

    @Test fun aiNodeAttachmentRequiresOriginalTaskWindowAndSequenceAndMissingMetricsStayUnknown() {
        val directory = temporary.newFolder("export-node", "run")
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
        val trigger = fault(1L).copy(runId = "run", taskId = "task")
        store.observe(trigger, emptyList())
        val window = WindowRef("example", "ExampleActivity", 2L, 1)
        val node = AccessibilityNodeSnapshot(path = NodePath(emptyList()), className = "ExampleView",
            viewId = "example:id/root", text = null, contentDescription = null,
            bounds = ScreenRect(0, 0, 10, 10), visible = true, enabled = true, checkable = false,
            checked = false, clickable = false, longClickable = false, scrollable = false,
            editable = false, selected = false, focused = false, childCount = 0, packageName = "example", windowId = 1)
        val snapshot = AccessibilityTreeSnapshot(window = window, nodes = listOf(node), visitedNodeCount = 1,
            truncated = false, capturedAtEpochMs = trigger.timestampEpochMs + 1L)
        assertTrue(store.recordPageEvidence("task", 1L, "FAULT", snapshot, 1L))
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        val page = RunIncidentEvidenceStore.pageEvidenceFiles(directory).single()
        val original = page.readText()
        File(directory, "diagnostic_counters.json").writeText("""{"queueDroppedEvents":0}""")
        fun export(): JSONObject {
            RunIncidentAiExport.writeSealedRun(directory, "run", 1L, 200L, "AI", "STOPPED")
            return JSONObject(File(directory, "incidents/incident-1/evidence.json").readText())
        }
        assertEquals("CAPTURED", export().getJSONObject("nodeTree").getString("status"))
        val metrics = JSONObject(File(directory, "ai_evidence/resource_metrics.jsonl").readText().trim())
        assertEquals(0L, metrics.getLong("eventQueueDropped"))
        assertTrue(metrics.isNull("incidentRejected"))
        assertEquals("MISSING", metrics.getString("sourceEventsStatus"))
        assertEquals("NOT_COLLECTED", metrics.getString("resourceUsageStatus"))
        assertTrue(metrics.isNull("resourceUsagePath"))
        val resource = File(directory, "resource_usage.json")
        fun readResourceMetrics(result: String = "STOPPED"): JSONObject {
            RunIncidentAiExport.writeSealedRun(directory, "run", 1L, 200L, "AI", result)
            return JSONObject(File(directory, "ai_evidence/resource_metrics.jsonl").readText().trim())
        }
        resource.writeText("{bad")
        assertEquals("INVALID_OR_UNREADABLE_CHECKPOINT", readResourceMetrics().getString("resourceUsageStatus"))
        fun checkpoint(id: String, complete: Boolean) = JSONObject().put("schemaVersion", 1)
            .put("runId", id).put("latest", JSONObject().put("elapsedMs", 300000L)
                .put("knownDiskBytes", 123L).put("allKnownRootsRead", complete)).toString()
        resource.writeText(checkpoint("other-run", true))
        assertTrue(readResourceMetrics().isNull("resourceUsagePath"))
        resource.writeText(checkpoint("run", false))
        assertEquals("PARTIAL_CHECKPOINT_FILE_AVAILABLE", readResourceMetrics().getString("resourceUsageStatus"))
        resource.writeText(checkpoint("run", true))
        val valid = readResourceMetrics()
        assertEquals("CHECKPOINT_FILE_AVAILABLE", valid.getString("resourceUsageStatus"))
        assertEquals("../resource_usage.json", valid.getString("resourceUsagePath"))
        assertEquals("RECOVERED_CHECKPOINT_MAY_BE_INCOMPLETE",
            readResourceMetrics("ABORTED_UNCLEANLY").getString("resourceUsageStatus"))
        assertEquals("INDEX_PARTIAL", JSONObject(File(directory, "ai_evidence/run_summary.json").readText()).getString("completeness"))
        val altered = JSONObject(original)
        altered.getJSONObject("evidence").put("windowId", 99)
        page.writeText(altered.toString())
        assertEquals("MISSING", export().getJSONObject("nodeTree").getString("status"))
        page.writeText(original)
        assertEquals("CAPTURED", export().getJSONObject("nodeTree").getString("status"))
    }

    @Test fun physicalPageFaultCandidateDoesNotDependOnCategoryOrBorrowMissingContext() {
        val event = fault(1L).copy(category = RunLogCategory.COLLECTION, windowGeneration = 2L)
        assertTrue(RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event))
        assertTrue(RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event.copy(category = RunLogCategory.ERROR)))
        assertFalse(RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event.copy(windowGeneration = 3L)))
        assertFalse(RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event.copy(packageName = "UNKNOWN")))
        assertFalse(RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event.copy(activityClass = null)))
        assertFalse(RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event.copy(windowId = null)))
        assertFalse(RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event.copy(severitySource = RunLogSeveritySource.LEGACY_INFERRED)))
    }

    @Test fun ocrSourceScreenshotMissingReasonIsExactAndNeverReplacesCapturedFrame() {
        val directory = temporary.newFolder("source-frame-missing")
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
        val source = com.freedom.core.logging.OcrObservationContext("run", "task", 7L,
            WindowRef("example", "ExampleActivity", 2L, 1), "a".repeat(32))
        val other = source.copy(observationId = "b".repeat(32))
        val third = source.copy(observationId = "c".repeat(32))
        fun missing(context: com.freedom.core.logging.OcrObservationContext, n: Long, reason: String) =
            context.input("OCR_SOURCE_SCREENSHOT_EVIDENCE", RunLogLevel.INFO, "ChatOcrEvidence", "missing")
                .copy(result = "MISSING", evidenceMissingReason = reason)
                .toEvent("run", n, 100L + n, n)
        fun trigger(context: com.freedom.core.logging.OcrObservationContext, n: Long) =
            context.input("ocr_plugin_diagnostic", RunLogLevel.ERROR, "OcrPlugin", "failure")
                .toEvent("run", n, 100L + n, n)
        store.observe(missing(source, 1L, "SOURCE_FRAME_BYTE_BUDGET"), emptyList())
        store.observe(trigger(other, 2L), emptyList())
        store.observe(trigger(source, 3L), emptyList())
        store.observe(missing(other, 4L, "SOURCE_FRAME_WRITER_BUSY"), emptyList())
        store.rememberOcrSourceScreenshot(third, byteArrayOf(1, 2, 3), 100L)
        store.observe(trigger(third, 5L), emptyList())
        store.observe(missing(third, 6L, "SOURCE_FRAME_WRITER_BUSY"), emptyList())
        store.finish()
        fun status(n: Long) = JSONObject(File(directory, "incidents/incident-$n/last_known_screenshot_status.json").readText())
        assertEquals("SOURCE_FRAME_BYTE_BUDGET", status(3L).getString("reason"))
        assertEquals("SOURCE_FRAME_WRITER_BUSY", status(2L).getString("reason"))
        assertEquals("CAPTURED", status(5L).getString("status"))
        assertArrayEquals(byteArrayOf(1, 2, 3), File(directory, "incidents/incident-5/last_known_screenshot.png").readBytes())
        assertFalse(File(directory, "incidents/incident-3/screenshot.png").exists())
        assertFalse(File(directory, "incidents/incident-3/last_known_screenshot.png").exists())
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

    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun diagnosticMarkerPublishUsesReplaceWithoutTruncatingThePreviousMarker() {
        val root = temporary.newFolder("marker-atomic-publish")
        val marker = File(root, "active_run.json")
        val previous = "{\"schemaVersion\":1,\"active\":true,\"runId\":\"previous\"}"
        marker.writeText(previous, Charsets.UTF_8)
        val replacement = File(root, "active_run.json.tmp")
        replacement.writeText("{\"schemaVersion\":1,\"active\":false}", Charsets.UTF_8)
        Files.move(replacement.toPath(), marker.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        assertEquals("{\"schemaVersion\":1,\"active\":false}", marker.readText(Charsets.UTF_8))
        assertFalse(replacement.exists())

        val failedTemporary = File(root, "active_run.json.tmp")
        failedTemporary.writeText("incomplete", Charsets.UTF_8)
        failedTemporary.delete()
        assertEquals("{\"schemaVersion\":1,\"active\":false}", marker.readText(Charsets.UTF_8))
    }

    @Test
    fun malformedDiagnosticMarkerRemainsAvailableForForensicReview() {
        val marker = File(temporary.newFolder("marker-invalid"), "active_run.json")
        val original = "{truncated"
        marker.writeText(original, Charsets.UTF_8)
        assertEquals(original, marker.readText(Charsets.UTF_8))
    }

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
            component = "UnifiedRecovery", eventType = kind, requestGeneration = generation,
            reason = if (kind == "RECOVERY_TRANSACTION_OPENED") "UNKNOWN_PAGE" else null)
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

    @Test fun exactNormalBoundaryEvidenceReplacesOnlyItsOwnMainTaskWithinOriginalBudget() {
        val directory = temporary.newFolder("cycle-boundary-slots")
        val limit = 64L * 1024
        val store = RunEventRollingStore(directory, normalLimit = limit,
            warningLimit = 8192L, criticalLimit = 8192L, lifecycleLimit = 8192L,
            segmentLimit = 4096L)
        val projection = RunBusinessCycleEvidence()
        var sequence = 0L
        val privateTask = "AI_REPLY_PRIVATE_MESSAGES"
        val greetings = "AI_REPLY_RECEIVED_GREETINGS"
        val browseTask = "ACCOUNT_BROWSE"
        fun event(fact: BusinessCycleBoundary, task: String, generation: Long): RunDiagnosticEvent {
            val main = if (task == browseTask) browseTask else "AI_REPLY"
            val component = when {
                fact.name.startsWith("MAIN_") -> "RunSessionCoordinator"
                task == browseTask -> "AccountBrowseRuntime"
                else -> "AiReplyObservationRuntime"
            }
            return requireNotNull(projection.observe(fact.input(main, task, generation, component, "PROOF")))
                .toEvent("run", ++sequence, sequence, sequence)
        }
        fun write(event: RunDiagnosticEvent, epoch: Long = 0L, fault: Boolean = false,
                  lane: RunEventRollingStore.Lane = RunEventRollingStore.Lane.NORMAL):
            RunEventRollingStore.AppendResult {
            val result = store.append(lane, RunDiagnosticEventJsonCodec.encode(event), event, epoch, fault)
            assertEquals(RunEventRollingStore.Status.WRITTEN, result.status)
            assertTrue(RunEventRollingStore.sources(directory).filter { it.name.startsWith("normal-") }
                .sumOf { it.length() } <= limit)
            return result
        }
        fun emit(fact: BusinessCycleBoundary, task: String, generation: Long,
                 epoch: Long = 0L, fault: Boolean = false) =
            write(event(fact, task, generation), epoch, fault)
        fun slot(main: String) = RunEventRollingStore.sources(directory)
            .single { it.name == "normal-latest-$main.jsonl" }
        fun traces(main: String) = slot(main).readLines().map {
            JSONObject(it).getString("traceId")
        }.distinct()
        fun pair(generation: Long): RunEventRollingStore.AppendResult {
            emit(BusinessCycleBoundary.PRIVATE_STARTED, privateTask, generation)
            emit(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings, generation)
            return emit(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask, generation)
        }
        fun browse(generation: Long): RunEventRollingStore.AppendResult {
            emit(BusinessCycleBoundary.BROWSE_STARTED, browseTask, generation)
            emit(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED, browseTask, generation)
            emit(BusinessCycleBoundary.BROWSE_BACK_ADMITTED, browseTask, generation)
            return emit(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED, browseTask, generation)
        }
        write(fault(++sequence).copy(level = RunLogLevel.INFO, eventType = "run_started"),
            lane = RunEventRollingStore.Lane.LIFECYCLE)
        emit(BusinessCycleBoundary.MAIN_READY, privateTask, 1L)
        assertEquals("AI_REPLY", pair(1L).publishedMainTask)
        val first = traces("AI_REPLY").single()
        var replaced = 0L
        repeat(99) {
            val result = pair(1L)
            assertEquals("AI_REPLY", result.publishedMainTask)
            replaced += result.replacedCycleRecords
            assertEquals(3L, result.replacedCycleRecords)
        }
        assertEquals(297L, replaced)
        assertNotEquals(first, traces("AI_REPLY").single())
        val privateLatest = slot("AI_REPLY").readText()
        emit(BusinessCycleBoundary.MAIN_SWITCHED, privateTask, 1L)
        emit(BusinessCycleBoundary.MAIN_READY, browseTask, 2L)
        repeat(100) {
            assertEquals(browseTask, browse(2L).publishedMainTask)
        }
        assertEquals(privateLatest, slot("AI_REPLY").readText())
        assertEquals(4, slot(browseTask).readLines().size)
        val browseLatest = slot(browseTask).readText()

        // Missing persisted row, early return, unresolved evidence and ordinary
        // fallback pressure must never replace either last confirmed slot.
        emit(BusinessCycleBoundary.BROWSE_STARTED, browseTask, 2L)
        emit(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED, browseTask, 2L)
        emit(BusinessCycleBoundary.BROWSE_BACK_ADMITTED, browseTask, 2L)
        assertNull(emit(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED, browseTask, 2L,
            epoch = 1L).publishedMainTask)
        assertEquals(browseLatest, slot(browseTask).readText())
        // The ingress projection saw detail, but the writer never received it.
        // Even a confirmed terminal and unchanged loss token cannot replace
        // the old slot without its actual minimum persisted proof rows.
        emit(BusinessCycleBoundary.BROWSE_STARTED, browseTask, 2L, epoch = 1L)
        event(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED, browseTask, 2L)
        emit(BusinessCycleBoundary.BROWSE_BACK_ADMITTED, browseTask, 2L, epoch = 1L)
        assertNull(emit(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED, browseTask, 2L,
            epoch = 1L).publishedMainTask)
        assertEquals(browseLatest, slot(browseTask).readText())
        emit(BusinessCycleBoundary.BROWSE_STARTED, browseTask, 2L, epoch = 1L)
        emit(BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED, browseTask, 2L, epoch = 1L)
        emit(BusinessCycleBoundary.BROWSE_BACK_ADMITTED, browseTask, 2L, epoch = 1L)
        assertNull(emit(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED, browseTask, 2L,
            epoch = 1L).publishedMainTask)
        emit(BusinessCycleBoundary.BROWSE_STARTED, browseTask, 2L, epoch = 1L)
        emit(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED, browseTask, 2L, epoch = 1L)
        val failure = fault(++sequence)
        write(failure, epoch = 1L, fault = true, lane = RunEventRollingStore.Lane.CRITICAL)
        emit(BusinessCycleBoundary.BROWSE_BACK_ADMITTED, browseTask, 2L, epoch = 1L)
        assertNull(emit(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED, browseTask, 2L,
            epoch = 1L, fault = true).publishedMainTask)
        assertEquals(browseLatest, slot(browseTask).readText())
        repeat(150) {
            write(fault(++sequence).copy(level = RunLogLevel.INFO, eventType = "unbound_ordinary"),
                epoch = 1L)
        }
        assertEquals(privateLatest, slot("AI_REPLY").readText())
        assertEquals(browseLatest, slot(browseTask).readText())

        // The canonical sealed stream includes the new owned slot names once,
        // preserves critical/start evidence and remains sequence ordered.
        RunEventRollingStore.seal(directory) { JSONObject(it).getLong("sequence") }
        val sealed = RunEventRollingStore.sources(directory).single().readLines().map { JSONObject(it) }
        val sequences = sealed.map { it.getLong("sequence") }
        assertEquals(sequences.sorted().distinct(), sequences)
        assertTrue(sealed.any { it.getLong("sequence") == failure.sequence })
        assertTrue(sealed.any { it.getString("eventType") == "run_started" })
        for (line in (privateLatest + browseLatest).lineSequence().filter { it.isNotBlank() })
            assertTrue(sequences.contains(JSONObject(line).getLong("sequence")))
    }

    @Test fun ordinaryAdmissionRequiresWrittenOpeningAndProtectsUnprovenEvidence() {
        val directory = temporary.newFolder("ordinary-cycle-admission")
        val store = RunEventRollingStore(directory, normalLimit = 65536L,
            warningLimit = 8192L, criticalLimit = 8192L, lifecycleLimit = 8192L,
            segmentLimit = 4096L)
        val projection = RunBusinessCycleEvidence()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val greetings = "AI_REPLY_RECEIVED_GREETINGS"
        var sequence = 0L
        fun boundary(fact: BusinessCycleBoundary, owner: String = task): RunDiagnosticEvent {
            val component = if (fact == BusinessCycleBoundary.MAIN_READY)
                "RunSessionCoordinator" else "AiReplyObservationRuntime"
            val event = requireNotNull(projection.observe(fact.input("AI_REPLY", owner, 7L, component, "TEST")))
                .toEvent("run", ++sequence, sequence, sequence)
            projection.noteBoundaryEvent(event)
            return event
        }
        fun append(event: RunDiagnosticEvent, epoch: Long = 0L, fault: Boolean = false,
                   lane: RunEventRollingStore.Lane = RunEventRollingStore.Lane.NORMAL): RunEventRollingStore.AppendResult {
            val result = store.append(lane, RunDiagnosticEventJsonCodec.encode(event), event, epoch, fault)
            assertEquals(RunEventRollingStore.Status.WRITTEN, result.status)
            return result
        }
        fun ordinary(origin: BusinessCycleOrigin, owner: String = task) = RunDiagnosticInput(
            "MODEL_ATTEMPT_STARTED", RunLogLevel.INFO, RunLogCategory.TASK, "AiModel", "metadata",
            taskId = owner, requestGeneration = 2L, traceId = "model", cycleOrigin = origin
        ).toEvent("run", ++sequence, sequence, sequence)
        val unproven = RunEventRollingStore.OrdinaryAdmission.UNPROVEN
        val eligible = RunEventRollingStore.OrdinaryAdmission.CURRENT_CYCLE_CANDIDATE
        val protectedAdmission = RunEventRollingStore.OrdinaryAdmission.PROTECTED
        append(boundary(BusinessCycleBoundary.MAIN_READY))
        val first = boundary(BusinessCycleBoundary.PRIVATE_STARTED)
        val source = projection.capture("run", task, 7L)
        assertEquals(first.eventId, source.startEventId)
        // Ingress allocated the start, but the writer has not persisted it.
        assertEquals(unproven, append(ordinary(source)).ordinaryAdmission)
        append(first)
        val evidence = ordinary(source)
        assertEquals(2L, evidence.requestGeneration)
        assertEquals(eligible, append(evidence).ordinaryAdmission)
        val linked = ordinary(source).copy(parentEventId = evidence.eventId)
        assertEquals(eligible, append(linked).ordinaryAdmission)
        assertEquals(eligible, append(ordinary(source).copy(parentEventId = linked.eventId)).ordinaryAdmission)
        assertEquals(unproven, append(ordinary(source).copy(parentEventId = linked.eventId,
            sequence = linked.sequence)).ordinaryAdmission)
        val greeting = projection.capture("run", greetings, 7L)
        assertEquals(eligible, append(ordinary(greeting, greetings)).ordinaryAdmission)
        assertEquals(unproven, append(ordinary(greeting, greetings).copy(parentEventId = linked.eventId)).ordinaryAdmission)
        assertEquals(unproven, append(ordinary(source).copy(parentEventId = null)).ordinaryAdmission)
        assertEquals(unproven, append(ordinary(source).copy(parentEventId = "indirect-parent")).ordinaryAdmission)
        assertEquals(unproven, append(ordinary(source).copy(runId = "other-run")).ordinaryAdmission)
        assertEquals(unproven, append(ordinary(source).copy(taskId = "ACCOUNT_BROWSE")).ordinaryAdmission)
        assertEquals(protectedAdmission, append(ordinary(source).copy(evidencePhase = EvidencePhase.POST_RECOVERY)).ordinaryAdmission)
        val sample = ordinary(source).copy(eventType = "DIAGNOSTIC_SCREENSHOT_OBSERVED")
        assertEquals(protectedAdmission, append(sample).ordinaryAdmission)
        assertEquals(unproven, append(ordinary(source).copy(parentEventId = sample.eventId)).ordinaryAdmission)
        assertEquals(protectedAdmission, append(ordinary(source).copy(component = "ProcessRecovery")).ordinaryAdmission)
        // The formerly fallback parent now survives unrelated fallback pressure
        // in the same candidate. Unknown, protected and wrong-owner rows cannot join it.
        repeat(100) { append(ordinary(source).copy(parentEventId = null, message = "x".repeat(2048))) }
        assertEquals(eligible, append(ordinary(source).copy(parentEventId = linked.eventId)).ordinaryAdmission)
        assertEquals(eligible, append(ordinary(source)).ordinaryAdmission)
        val modelDone = ordinary(source).copy(eventType = "MODEL_REQUEST_FINISHED", result = "SUCCEEDED")
        val greetingDone = ordinary(greeting, greetings).copy(eventType = "MODEL_REQUEST_FINISHED", result = "SUCCEEDED")
        assertEquals(eligible, append(modelDone, lane = RunEventRollingStore.Lane.CRITICAL).ordinaryAdmission)
        assertEquals(eligible, append(greetingDone, lane = RunEventRollingStore.Lane.CRITICAL).ordinaryAdmission)
        append(boundary(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings))
        val published = append(boundary(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED))
        assertEquals("AI_REPLY", published.publishedMainTask)
        assertEquals(8L, published.publishedOrdinaryRecords)
        val slot = RunEventRollingStore.sources(directory).single { it.name == "normal-latest-AI_REPLY.jsonl" }
        val rows = slot.readLines().map { JSONObject(it) }
        assertEquals(11, rows.size)
        val ids = rows.map { it.getString("eventId") }.toSet()
        assertTrue(ids.containsAll(listOf(first.eventId, evidence.eventId, linked.eventId, modelDone.eventId, greetingDone.eventId)))
        assertFalse(sample.eventId in ids)
        assertEquals(rows.size, ids.size)
        assertEquals(unproven, append(ordinary(source)).ordinaryAdmission)
        append(boundary(BusinessCycleBoundary.PRIVATE_STARTED))
        val next = projection.capture("run", task, 7L)
        assertEquals(unproven, append(ordinary(source)).ordinaryAdmission)
        assertEquals(eligible, append(ordinary(next)).ordinaryAdmission)
        assertEquals(protectedAdmission, append(ordinary(next), fault = true).ordinaryAdmission)
        assertEquals(unproven, append(ordinary(next)).ordinaryAdmission)
    }

    @Test fun admittedProcessRowsRollWithConfirmedCyclesAndIncompleteCandidatesKeepOldSlot() {
        val directory = temporary.newFolder("process-cycle-slots")
        val limit = 64L * 1024
        val store = RunEventRollingStore(directory, normalLimit = limit,
            warningLimit = 8192L, criticalLimit = 8192L, lifecycleLimit = 8192L, segmentLimit = 4096L)
        val projection = RunBusinessCycleEvidence()
        val privateTask = "AI_REPLY_PRIVATE_MESSAGES"
        val greetings = "AI_REPLY_RECEIVED_GREETINGS"
        val browse = "ACCOUNT_BROWSE"
        var sequence = 0L
        fun boundary(fact: BusinessCycleBoundary, task: String, generation: Long): RunDiagnosticEvent {
            val main = if (task == browse) browse else "AI_REPLY"
            val component = when {
                fact.name.startsWith("MAIN_") -> "RunSessionCoordinator"
                task == browse -> "AccountBrowseRuntime"
                else -> "AiReplyObservationRuntime"
            }
            val row = requireNotNull(projection.observe(fact.input(main, task, generation, component, "PROOF")))
                .toEvent("run", ++sequence, sequence, sequence)
            projection.noteBoundaryEvent(row)
            return row
        }
        fun write(row: RunDiagnosticEvent, lane: RunEventRollingStore.Lane = RunEventRollingStore.Lane.NORMAL,
                  epoch: Long = 0L, fault: Boolean = false): RunEventRollingStore.AppendResult {
            val result = store.append(lane, RunDiagnosticEventJsonCodec.encode(row), row, epoch, fault)
            assertEquals(RunEventRollingStore.Status.WRITTEN, result.status)
            assertTrue(RunEventRollingStore.sources(directory).filter { it.name.startsWith("normal-") }.sumOf { it.length() } <= limit)
            return result
        }
        fun emit(fact: BusinessCycleBoundary, task: String, generation: Long, epoch: Long = 0L) =
            write(boundary(fact, task, generation), epoch = epoch)
        fun ordinary(origin: BusinessCycleOrigin, type: String, component: String, trace: String,
                     result: String? = null) = RunDiagnosticInput(type, RunLogLevel.INFO,
            RunLogCategory.TASK, component, "metadata", taskId = origin.taskId,
            traceId = trace, requestGeneration = 2L, result = result, cycleOrigin = origin)
            .toEvent("run", ++sequence, sequence, sequence)
        fun slot(main: String) = RunEventRollingStore.sources(directory).single { it.name == "normal-latest-$main.jsonl" }
        fun rows(main: String) = slot(main).readLines().map { JSONObject(it) }
        val eligible = RunEventRollingStore.OrdinaryAdmission.CURRENT_CYCLE_CANDIDATE
        emit(BusinessCycleBoundary.MAIN_READY, privateTask, 1L)
        var firstProcessId: String? = null
        var previousProcessId: String? = null
        var replaced = 0L
        repeat(100) { index ->
            val start = boundary(BusinessCycleBoundary.PRIVATE_STARTED, privateTask, 1L)
            write(start)
            val origin = projection.capture("run", privateTask, 1L)
            val started = ordinary(origin, "MODEL_ATTEMPT_STARTED", "AiModel", "model-$index")
            assertEquals(eligible, write(started).ordinaryAdmission)
            val done = ordinary(origin, "MODEL_REQUEST_FINISHED", "AiModel", "model-$index", "SUCCEEDED")
            assertEquals(eligible, write(done, RunEventRollingStore.Lane.CRITICAL).ordinaryAdmission)
            val submitted = ordinary(origin, "MESSAGE_SEND_SUBMITTED", "AiSend", "send-$index")
            assertEquals(eligible, write(submitted).ordinaryAdmission)
            val sent = ordinary(origin, "MESSAGE_SEND_COMPLETED", "AiSend", "send-$index", "CONFIRMED")
            assertEquals(eligible, write(sent, RunEventRollingStore.Lane.CRITICAL).ordinaryAdmission)
            emit(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings, 1L)
            val greetingOrigin = projection.capture("run", greetings, 1L)
            val greeting = ordinary(greetingOrigin, "greeting_read", "Test", "read-$index")
            assertEquals(eligible, write(greeting).ordinaryAdmission)
            val result = emit(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask, 1L)
            assertEquals("AI_REPLY", result.publishedMainTask)
            assertEquals(5L, result.publishedOrdinaryRecords)
            val stats = requireNotNull(result.publishedStatistics)
            assertEquals(1L, stats.privateCompletedSendObservations)
            assertEquals(0L, stats.greetingsCompletedSendObservations)
            assertEquals(1L, stats.publishedHandoffCycles)
            assertTrue(stats.publishedAiCycleElapsedMs > 0L)
            assertEquals(if (index == 0) 0L else 5L, result.replacedOrdinaryRecords)
            assertEquals(if (index == 0) 0L else 8L, result.replacedCycleRecords)
            assertTrue(result.publishedOrdinaryBytes > 0L)
            if (index > 0) assertTrue(result.replacedOrdinaryBytes > 0L)
            replaced += result.replacedOrdinaryRecords
            val ids = rows("AI_REPLY").map { it.getString("eventId") }
            assertEquals(8, ids.size)
            assertTrue(ids.containsAll(listOf(start.eventId, started.eventId, done.eventId, submitted.eventId, sent.eventId, greeting.eventId)))
            assertFalse(previousProcessId in ids)
            if (index == 0) firstProcessId = started.eventId
            previousProcessId = started.eventId
        }
        assertEquals(495L, replaced)
        val privateLatest = slot("AI_REPLY").readText()
        val retained = RunEventRollingStore.sources(directory).flatMap { it.readLines() }
        assertFalse(retained.any { JSONObject(it).getString("eventId") == firstProcessId })
        emit(BusinessCycleBoundary.PRIVATE_STARTED, privateTask, 1L)
        val incomplete = projection.capture("run", privateTask, 1L)
        write(ordinary(incomplete, "MODEL_ATTEMPT_STARTED", "AiModel", "pending"))
        emit(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings, 1L)
        assertNull(emit(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask, 1L).publishedMainTask)
        assertEquals(privateLatest, slot("AI_REPLY").readText())
        // A late terminal remains in the original protected lane, not the next candidate.
        emit(BusinessCycleBoundary.PRIVATE_STARTED, privateTask, 1L)
        val late = ordinary(incomplete, "MODEL_REQUEST_FINISHED", "AiModel", "pending", "SUCCEEDED")
        assertNotEquals(eligible, write(late, RunEventRollingStore.Lane.CRITICAL).ordinaryAdmission)
        val next = projection.capture("run", privateTask, 1L)
        repeat(12) { write(ordinary(next, "ordinary", "Test", "big-$it").copy(message = "x".repeat(2048))) }
        emit(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings, 1L)
        assertNull(emit(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask, 1L).publishedMainTask)
        assertEquals(privateLatest, slot("AI_REPLY").readText())
        emit(BusinessCycleBoundary.MAIN_SWITCHED, privateTask, 1L)
        emit(BusinessCycleBoundary.MAIN_READY, browse, 2L)
        repeat(100) { index ->
            emit(BusinessCycleBoundary.BROWSE_STARTED, browse, 2L)
            val origin = projection.capture("run", browse, 2L)
            val action = ordinary(origin, "browse_action", "Test", "browse-$index")
            assertEquals(eligible, write(action).ordinaryAdmission)
            emit(BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED, browse, 2L)
            emit(BusinessCycleBoundary.BROWSE_IMAGE_VERIFIED, browse, 2L)
            emit(BusinessCycleBoundary.BROWSE_BACK_ADMITTED, browse, 2L)
            val result = emit(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED, browse, 2L)
            assertEquals(browse, result.publishedMainTask)
            assertEquals(1L, result.publishedOrdinaryRecords)
            val stats = requireNotNull(result.publishedStatistics)
            assertEquals(1L, stats.publishedImageVerifiedCycles)
            assertTrue(stats.publishedBrowseCycleElapsedMs > 0L)
            assertEquals(if (index == 0) 0L else 1L, result.replacedOrdinaryRecords)
            assertTrue(rows(browse).any { it.getString("eventId") == action.eventId })
            assertEquals(privateLatest, slot("AI_REPLY").readText())
        }
        val browseLatest = slot(browse).readText()
        emit(BusinessCycleBoundary.BROWSE_STARTED, browse, 2L)
        val current = projection.capture("run", browse, 2L)
        write(ordinary(current, "browse_action", "Test", "faulted"))
        val failure = fault(++sequence)
        write(failure, RunEventRollingStore.Lane.CRITICAL, fault = true)
        emit(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED, browse, 2L)
        emit(BusinessCycleBoundary.BROWSE_BACK_ADMITTED, browse, 2L)
        assertNull(emit(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED, browse, 2L).publishedMainTask)
        assertEquals(browseLatest, slot(browse).readText())
        assertEquals(privateLatest, slot("AI_REPLY").readText())
        RunEventRollingStore.seal(directory) { JSONObject(it).getLong("sequence") }
        val sealed = RunEventRollingStore.sources(directory).single().readLines().map { JSONObject(it) }
        val ids = sealed.map { it.getString("eventId") }
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(ids.contains(failure.eventId))
        assertTrue(ids.contains(late.eventId))
        assertFalse(firstProcessId in ids)
        assertEquals(sealed.map { it.getLong("sequence") }.sorted(), sealed.map { it.getLong("sequence") })
    }

    @Test fun cycleSlotPublicationFailureAndOversizedCandidateNeverClaimReplacement() {
        val directory = temporary.newFolder("cycle-boundary-failed-publish")
        val store = RunEventRollingStore(directory, normalLimit = 32L * 1024,
            warningLimit = 4096, criticalLimit = 4096, lifecycleLimit = 4096, segmentLimit = 4096)
        val projection = RunBusinessCycleEvidence()
        var sequence = 0L
        fun emit(fact: BusinessCycleBoundary, padding: String = ""): RunEventRollingStore.AppendResult {
            val input = fact.input("ACCOUNT_BROWSE", "ACCOUNT_BROWSE", 1L,
                if (fact == BusinessCycleBoundary.MAIN_READY) "RunSessionCoordinator" else "AccountBrowseRuntime",
                "PROOF")
            val event = requireNotNull(projection.observe(input))
                .toEvent("run", ++sequence, sequence, sequence).copy(message = padding)
            return store.append(RunEventRollingStore.Lane.NORMAL,
                RunDiagnosticEventJsonCodec.encode(event), event)
        }
        emit(BusinessCycleBoundary.MAIN_READY)
        val destination = File(directory, "event_segments/normal-latest-ACCOUNT_BROWSE.jsonl")
        assertTrue(destination.mkdir())
        emit(BusinessCycleBoundary.BROWSE_STARTED)
        emit(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED)
        emit(BusinessCycleBoundary.BROWSE_BACK_ADMITTED)
        val failed = emit(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED)
        assertTrue(failed.cyclePublishFailed)
        assertNull(failed.publishedMainTask)
        assertEquals(0L, failed.replacedCycleRecords)
        assertTrue(destination.isDirectory)
        assertTrue(destination.delete())
        emit(BusinessCycleBoundary.BROWSE_STARTED)
        emit(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED)
        emit(BusinessCycleBoundary.BROWSE_BACK_ADMITTED)
        assertEquals("ACCOUNT_BROWSE", emit(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED).publishedMainTask)
        val good = destination.readText()
        emit(BusinessCycleBoundary.BROWSE_STARTED, "x".repeat(3000))
        emit(BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED, "x".repeat(3000))
        emit(BusinessCycleBoundary.BROWSE_BACK_ADMITTED, "x".repeat(3000))
        assertNull(emit(BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED).publishedMainTask)
        assertEquals(good, destination.readText())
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
        val sourceBytes = RunEventRollingStore.sources(directory).sumOf(File::length)
        val seal = RunEventRollingStore.seal(directory) { it.substringBefore(':').toLong() }
        assertEquals(sourceBytes, seal.sourceBytes)
        assertEquals(RunEventRollingStore.sources(directory).single().length(), seal.temporaryBytes)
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

    @Test fun incidentFreezesProvenOnDiskCycleBeforeNormalRotationEvenOutsideRecentWindow() {
        val directory = temporary.newFolder("incident-cycle-before")
        val store = RunEventRollingStore(directory, normalLimit = 64L * 1024,
            warningLimit = 8192L, criticalLimit = 8192L, lifecycleLimit = 8192L, segmentLimit = 4096L)
        val incidents = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
        val projection = RunBusinessCycleEvidence()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val greetings = "AI_REPLY_RECEIVED_GREETINGS"
        var sequence = 0L
        fun boundary(fact: BusinessCycleBoundary, owner: String = task): RunDiagnosticEvent {
            val component = if (fact == BusinessCycleBoundary.MAIN_READY)
                "RunSessionCoordinator" else "AiReplyObservationRuntime"
            val row = requireNotNull(projection.observe(fact.input("AI_REPLY", owner, 1L, component, "PROOF")))
                .toEvent("run", ++sequence, sequence, sequence)
            projection.noteBoundaryEvent(row)
            return row
        }
        fun write(row: RunDiagnosticEvent, faultContext: Boolean = false,
                  lane: RunEventRollingStore.Lane = RunEventRollingStore.Lane.NORMAL) =
            store.append(lane, RunDiagnosticEventJsonCodec.encode(row), row, faultContext = faultContext).also {
                assertEquals(RunEventRollingStore.Status.WRITTEN, it.status)
            }
        write(boundary(BusinessCycleBoundary.MAIN_READY))
        val start = boundary(BusinessCycleBoundary.PRIVATE_STARTED)
        write(start)
        val origin = projection.capture("run", task, 1L)
        val early = RunDiagnosticInput("READ_PROCESS", RunLogLevel.INFO, RunLogCategory.TASK,
            "Test", "original process", taskId = task, traceId = "read", cycleOrigin = origin)
            .toEvent("run", ++sequence, sequence, sequence)
        assertEquals(RunEventRollingStore.OrdinaryAdmission.CURRENT_CYCLE_CANDIDATE, write(early).ordinaryAdmission)
        write(boundary(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings))
        val greetingOrigin = projection.capture("run", greetings, 1L)
        val greeting = RunDiagnosticInput("GREETING_PROCESS", RunLogLevel.INFO, RunLogCategory.TASK,
            "Test", "greeting process", taskId = greetings, traceId = "greeting", cycleOrigin = greetingOrigin)
            .toEvent("run", ++sequence, sequence, sequence)
        write(greeting)
        val trigger = fault(++sequence).copy(taskId = greetings, traceId = "different-fault",
            parentEventId = greeting.eventId, elapsedRealtimeMs = 100_000L)
        // Neither recent-buffer proximity nor the transaction's local trace is the source proof.
        val source = store.cycleBefore(trigger)
        assertEquals("VERIFIED_SOURCE", source.status)
        assertEquals(start.eventId, source.rootEventId)
        assertEquals(setOf(start.eventId, early.eventId, greeting.eventId),
            source.rows.filter { it.eventType != BusinessCycleBoundary.EVENT_TYPE || it.eventId == start.eventId }
                .map { it.eventId }.toSet())
        assertEquals("SOURCE_NOT_RETAINED_OR_UNPROVEN", store.cycleBefore(trigger.copy(runId = "other")).status)
        assertEquals("SOURCE_NOT_RETAINED_OR_UNPROVEN", store.cycleBefore(trigger.copy(taskId = task)).status)
        assertEquals("NO_EXPLICIT_PARENT", store.cycleBefore(trigger.copy(parentEventId = null)).status)
        incidents.observe(trigger, emptyList()) { store.cycleBefore(trigger) }
        write(trigger, true, RunEventRollingStore.Lane.CRITICAL)
        val incident = File(directory, "incidents/incident-${trigger.sequence}")
        val capture = JSONObject(File(incident, "capture.json").readText())
        assertEquals("ALL_AVAILABLE_ROWS_FROZEN", capture.getString("cycleBeforeStatus"))
        assertEquals(start.eventId, capture.getString("cycleBeforeRootEventId"))
        assertEquals(4L, capture.getLong("cycleBeforeFrozenRecords"))
        val timeline = File(incident, "timeline.jsonl")
        val frozen = timeline.readText()
        assertTrue(frozen.contains(early.eventId))
        assertTrue(frozen.contains(greeting.eventId))
        assertTrue(frozen.contains("SAME_BUSINESS_CYCLE"))
        assertTrue(File(incident, "screenshot_status.json").isFile)
        repeat(100) { index ->
            val row = RunDiagnosticInput("UNRELATED", RunLogLevel.INFO, RunLogCategory.TASK,
                "Test", "x".repeat(2048), taskId = task)
                .toEvent("run", ++sequence, sequence, sequence)
            write(row)
        }
        assertFalse(RunEventRollingStore.sources(directory).any { it.readText().contains(early.eventId) })
        assertEquals(frozen, timeline.readText())
        assertTrue(RunIncidentEvidenceStore.files(directory).contains(timeline))
        incidents.finish()
        incidents.writeNodeEvidenceStatuses(emptyMap())
        assertTrue(File(incident, "node_tree_status.json").isFile)

        // Late evidence may refer to a published original slot, but never the
        // newly started candidate simply because it has the same main task.
        write(boundary(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED))
        val latestStart = boundary(BusinessCycleBoundary.PRIVATE_STARTED)
        write(latestStart)
        val latestOrigin = projection.capture("run", task, 1L)
        val latestRow = RunDiagnosticInput("READ_PROCESS", RunLogLevel.INFO, RunLogCategory.TASK,
            "Test", "latest original", taskId = task, traceId = "read", cycleOrigin = latestOrigin)
            .toEvent("run", ++sequence, sequence, sequence)
        write(latestRow)
        write(boundary(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings))
        assertEquals("AI_REPLY", write(boundary(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED)).publishedMainTask)
        val newer = boundary(BusinessCycleBoundary.PRIVATE_STARTED)
        write(newer)
        val late = fault(++sequence).copy(taskId = task, parentEventId = latestRow.eventId)
        val lateSource = store.cycleBefore(late)
        assertEquals("VERIFIED_SOURCE", lateSource.status)
        assertEquals(latestStart.eventId, lateSource.rootEventId)
        assertFalse(lateSource.rows.any { it.eventId == newer.eventId })
        assertEquals("SOURCE_NOT_RETAINED_OR_UNPROVEN", store.cycleBefore(trigger).status)
    }

    @Test fun exactIncidentContinuationSurvivesWindowAndDoesNotVetoNewCycle() {
        val directory = temporary.newFolder("incident-cycle-after")
        val rolling = RunEventRollingStore(directory, normalLimit = 64L * 1024,
            warningLimit = 8192L, criticalLimit = 8192L, lifecycleLimit = 8192L, segmentLimit = 4096L)
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode)
        val projection = RunBusinessCycleEvidence()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val greetings = "AI_REPLY_RECEIVED_GREETINGS"
        var seq = 0L
        fun boundary(fact: BusinessCycleBoundary, owner: String = task): RunDiagnosticEvent {
            val component = if (fact == BusinessCycleBoundary.MAIN_READY)
                "RunSessionCoordinator" else "AiReplyObservationRuntime"
            val row = requireNotNull(projection.observe(fact.input("AI_REPLY", owner, 1L, component, "PROOF")))
                .toEvent("run", ++seq, seq, seq)
            projection.noteBoundaryEvent(row)
            return row
        }
        fun write(row: RunDiagnosticEvent, fault: Boolean = false,
                  lane: RunEventRollingStore.Lane = RunEventRollingStore.Lane.NORMAL) =
            rolling.append(lane, RunDiagnosticEventJsonCodec.encode(row), row, faultContext = fault).also {
                assertEquals(RunEventRollingStore.Status.WRITTEN, it.status)
            }
        write(boundary(BusinessCycleBoundary.MAIN_READY))
        val start = boundary(BusinessCycleBoundary.PRIVATE_STARTED)
        write(start)
        val source = projection.capture("run", task, 1L)
        fun event(type: String, component: String, trace: String, result: String,
                  origin: BusinessCycleOrigin? = null, level: RunLogLevel = RunLogLevel.INFO,
                  generation: Long = 1L, elapsed: Long = 100_000L): RunDiagnosticEvent =
            RunDiagnosticInput(type, level, RunLogCategory.TASK, component, "metadata",
                taskId = task, traceId = trace, requestGeneration = generation,
                result = result, cycleOrigin = origin).toEvent("run", ++seq, seq, elapsed)
        val trigger = event("RECOVERY_TRANSACTION_OPENED", "UnifiedRecovery", "recovery", "RECOVERING",
            source, RunLogLevel.WARN, elapsed = 5L)
        store.observe(trigger, emptyList()) { rolling.cycleBefore(trigger) }
        assertTrue(store.hasIncidentForCycle(start.eventId))
        write(trigger, true, RunEventRollingStore.Lane.WARNING)
        store.expireAt(40_000L)
        val incident = File(directory, "incidents/incident-${trigger.sequence}")
        val end = File(incident, "capture_end.json")
        assertEquals("WINDOW_ELAPSED_TIMER", JSONObject(end.readText()).getString("captureStatus"))
        val progress = event("RECOVERY_TRANSACTION_PROGRESS", "UnifiedRecovery", "recovery", "VERIFYING")
        store.observe(progress, emptyList())
        val late = event("READ_PROCESS", "Test", "read", "OBSERVED", source)
        store.observe(late, emptyList())
        val chained = event("READ_PROCESS", "Test", "read2", "OBSERVED")
            .copy(parentEventId = late.eventId)
        store.observe(chained, emptyList())
        val wrongRun = event("READ_PROCESS", "Test", "wrong", "OBSERVED", source).copy(runId = "other")
        val wrongTask = event("READ_PROCESS", "Test", "wrong", "OBSERVED").copy(
            taskId = "ACCOUNT_BROWSE", parentEventId = late.eventId)
        val wrongGeneration = event("RECOVERY_TRANSACTION_PROGRESS", "UnifiedRecovery", "recovery", "VERIFYING",
            generation = 2L)
        val stale = event("RECOVERY_TRANSACTION_OBSERVED", "UnifiedRecovery", "recovery", "STALE_DISCARDED")
        listOf(wrongRun, wrongTask, wrongGeneration, stale).forEach { store.observe(it, emptyList()) }
        val resolved = event("RECOVERY_TRANSACTION_RESOLVED", "UnifiedRecovery", "recovery", "ACTIVE")
        store.observe(resolved, emptyList())
        val timeline = File(incident, "timeline.jsonl")
        val saved = timeline.readLines().map { JSONObject(it) }
        val ids = saved.map { it.getJSONObject("event").getString("eventId") }
        assertTrue(ids.containsAll(listOf(progress.eventId, late.eventId, chained.eventId, resolved.eventId)))
        assertTrue(listOf(wrongRun, wrongTask, wrongGeneration, stale).none { it.eventId in ids })
        assertEquals(4, JSONObject(end.readText()).getInt("afterRecords"))
        assertEquals("WINDOW_ELAPSED_TIMER", JSONObject(end.readText()).getString("captureStatus"))
        assertEquals("EXACT_IDENTITY", saved.single {
            it.getJSONObject("event").getString("eventId") == resolved.eventId
        }.getString("relation"))
        assertEquals("SAME_BUSINESS_CYCLE", saved.single {
            it.getJSONObject("event").getString("eventId") == chained.eventId
        }.getString("relation"))
        assertEquals(com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome.RESOLVED,
            RunIncidentEvidenceStore.transactionState(incident))
        // A separate unresolved fault remains recorded, without globally vetoing
        // the next root or pretending that the fault was recovered.
        val unresolved = event("RECOVERY_TRANSACTION_OPENED", "UnifiedRecovery", "other-recovery",
            "RECOVERING", level = RunLogLevel.WARN)
        store.observe(unresolved, emptyList())
        assertTrue(store.stats.unresolved > 0L)
        // The completed incident stays frozen and is not a veto for a new root.
        write(boundary(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings))
        write(boundary(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED))
        val next = boundary(BusinessCycleBoundary.PRIVATE_STARTED)
        write(next)
        assertFalse(store.hasIncidentForCycle(rolling.currentCycleStartId()))
        val unrelated = event("READ_PROCESS", "Test", "new", "OBSERVED",
            projection.capture("run", task, 1L))
        store.observe(unrelated, emptyList())
        assertFalse(timeline.readText().contains(unrelated.eventId))
        assertEquals(RunEventRollingStore.OrdinaryAdmission.CURRENT_CYCLE_CANDIDATE, write(unrelated).ordinaryAdmission)
        write(boundary(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings))
        assertEquals("AI_REPLY", write(boundary(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED)).publishedMainTask)
        assertTrue(store.hasIncidentForCycle(start.eventId))
        assertTrue(store.stats.unresolved > 0L)
        // Further same-source evidence cannot exceed the original AFTER limits.
        repeat(100) {
            store.observe(event("READ_PROCESS", "Test", "old-read", "OBSERVED", source), emptyList())
        }
        val boundedEnd = JSONObject(end.readText())
        assertTrue(boundedEnd.getInt("afterRecords") <= 32)
        assertTrue(boundedEnd.getBoolean("relatedAfterLimited"))
        val afterBytes = timeline.readLines().filter { JSONObject(it).getString("phase") == "AFTER" }
            .sumOf { it.toByteArray(Charsets.UTF_8).size + 1 }
        assertTrue(afterBytes <= RunLogBudgetPolicy.MAX_INCIDENT_AFTER_BYTES)
        // The original attachment remains a separate exact trigger record.
        assertTrue(File(incident, "screenshot_status.json").isFile)
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        assertTrue(File(incident, "node_tree_status.json").isFile)
    }

    @Test fun resourceInventoryChargesOwnedFilesAndReportsUnknownsWithoutDoubleCounting() {
        val root = temporary.newFolder("resource-inventory")
        fun put(path: String, bytes: Int) {
            File(root, path).apply { parentFile?.mkdirs(); writeBytes(ByteArray(bytes)) }
        }
        put("runs/active/event_segments/normal-latest-ai.jsonl", 11)
        put("runs/active/incidents/incident-1/first.png", 13)
        put("runs/active/incidents/incident-1/page_nodes/tree.json", 17)
        put("runs/active/ai_context_diagnostics.jsonl", 19)
        put("runs/old/events.jsonl", 23)
        put("runs/active/events.sealing", 29)
        fun measure() = measureObservationFiles(root) { observationResourceCategory("DIAGNOSTICS", it, "active") }
        val result = measure()
        assertEquals("MEASURED", result.getString("status"))
        assertEquals(112L, result.getLong("knownBytes"))
        assertEquals(6L, result.getLong("knownFiles"))
        val classes = result.getJSONObject("categories")
        for ((name, bytes) in mapOf("ACTIVE_LATEST_NORMAL_CYCLES" to 11L,
                "ACTIVE_INCIDENT_SCREENSHOTS" to 13L, "ACTIVE_INCIDENT_NODES" to 17L,
                "ACTIVE_AI_CONTEXT" to 19L, "DIAGNOSTIC_HISTORY" to 23L, "TEMPORARY" to 29L)) {
            assertEquals(bytes, classes.getJSONObject(name).getLong("bytes"))
        }
        val outside = temporary.newFile("outside-resource").apply { writeBytes(ByteArray(97)) }
        Files.createSymbolicLink(File(root, "alias").toPath(), outside.toPath())
        assertEquals("PARTIAL", measure().getString("status"))
        assertEquals(112L, measure().getLong("knownBytes"))
        assertEquals("ABSENT", measureObservationFiles(File(root, "absent")) { "OTHER" }.getString("status"))
        var charged = 0
        val interrupted = measureObservationFiles(root, { if (charged >= 1) "WRITER_PRESSURE" else null }) {
            charged++
            observationResourceCategory("DIAGNOSTICS", it, "active")
        }
        assertEquals("PARTIAL", interrupted.getString("status"))
        assertEquals("WRITER_PRESSURE", interrupted.getString("stopReason"))
        assertEquals(1L, interrupted.getLong("knownFiles"))
        assertTrue(interrupted.getLong("knownBytes") in 1L until 112L)
        val skipped = measureObservationFiles(root, { "CHECKPOINT_TIME_SLICE" }) { error("must not visit") }
        assertEquals("PARTIAL", skipped.getString("status"))
        assertEquals("CHECKPOINT_TIME_SLICE", skipped.getString("stopReason"))
        assertEquals(0L, skipped.getLong("knownFiles"))
    }

    @Test fun physicalSpaceRejectionPreservesOriginalEventSegmentsUntilRetry() {
        val directory = temporary.newFolder("seal-space-pressure")
        val store = RunEventRollingStore(directory, normalLimit = 1024L,
            warningLimit = 512L, criticalLimit = 512L, lifecycleLimit = 512L, segmentLimit = 256L)
        assertEquals(RunEventRollingStore.Status.WRITTEN,
            store.append(RunEventRollingStore.Lane.NORMAL, "2:normal").status)
        assertEquals(RunEventRollingStore.Status.WRITTEN,
            store.append(RunEventRollingStore.Lane.CRITICAL, "1:fault").status)
        val before = RunEventRollingStore.sources(directory).associate { it.name to it.readText() }
        File(directory, "events.jsonl.sealing").writeText("stale partial")
        val error = runCatching {
            RunEventRollingStore.seal(directory, availableBytes = { 0L }) { it.substringBefore(':').toLong() }
        }.exceptionOrNull()
        assertEquals("EVENT_SEAL_SPACE_UNAVAILABLE", error?.message)
        assertFalse(File(directory, "events.jsonl").exists())
        assertFalse(File(directory, "events.jsonl.sealing").exists())
        assertEquals(before, RunEventRollingStore.sources(directory).associate { it.name to it.readText() })
        val sealed = RunEventRollingStore.seal(directory, availableBytes = { Long.MAX_VALUE }) {
            it.substringBefore(':').toLong()
        }
        assertTrue(sealed.newlySealed)
        assertEquals(listOf("1:fault", "2:normal"), RunEventRollingStore.sources(directory).single().readLines())
    }

    @Test fun incidentHistoryBudgetProtectsCurrentAndReportsEvictionImpact() {
        val history = temporary.newFolder("protected-history")
        val sources = temporary.newFolder("protected-sources")
        // Seed already-retained histories under a valid budget, then simulate a tighter budget.
        val admission = RunIncidentHistoryStore(history)
        val store = RunIncidentHistoryStore(history, maxRuns = 1, maxBytes = 1L)
        for (id in listOf("current", "resolved", "unresolved")) {
            val run = File(sources, id).apply { mkdirs() }
            val incident = File(run, "incidents/incident-1").apply { mkdirs() }
            File(incident, "transaction.json").writeText(
                JSONObject().put("state", if (id == "unresolved") "OPEN" else "RESOLVED").toString())
            assertTrue(admission.preserve(run) { File(it, "diagnostic_manifest.json").writeText("{}") })
        }
        val removedBytes = listOf("resolved", "unresolved").sumOf { id ->
            File(history, id).walkTopDown().filter(File::isFile).sumOf(File::length)
        }
        var summary: RunIncidentHistoryStore.PruneSummary? = null
        assertEquals(2, store.prune(setOf("current")) { summary = it })
        val report = requireNotNull(summary)
        assertEquals(1L, report.resolvedRuns)
        assertEquals(1L, report.unresolvedRuns)
        assertEquals(removedBytes, report.removedBytes)
        assertEquals(1L, report.protectedSkippedRuns)
        assertTrue(report.overBudget)
        assertTrue(File(history, "current/incidents/incident-1/transaction.json").isFile)
        assertTrue(File(sources, "resolved/incidents/incident-1/transaction.json").isFile)
    }

    @Test fun faultHistoryAdmitsLargeRunAndRefusesOversizedCopyBeforeSourceCanBeRemoved() {
        val history = temporary.newFolder("large-fault-history")
        val source = temporary.newFolder("large-fault-source", "run")
        val incident = File(source, "incidents/incident-1").apply { mkdirs() }
        File(incident, "transaction.json").writeText("""{"state":"UNRESOLVED"}""")
        val nodes = File(source, "incidents/page_nodes").apply { mkdirs() }
        // Three individually bounded files exceed the previous 16 MiB history ceiling.
        val original = (1..3).map { index ->
            File(nodes, "page-$index.json").apply {
                java.io.RandomAccessFile(this, "rw").use { it.setLength(6L * 1024L * 1024L) }
            }
        }
        val tight = RunIncidentHistoryStore(history, maxBytes = 16L * 1024L * 1024L)
        fun manifest(dir: File) { File(dir, "diagnostic_manifest.json").writeText("{}") }
        assertFalse(tight.preserve(source, ::manifest))
        assertFalse(File(history, "run").exists())
        assertTrue(original.all { it.isFile })
        val store = RunIncidentHistoryStore(history)
        assertTrue(store.preserve(source, ::manifest))
        assertEquals(0, store.prune())
        val copies = RunIncidentEvidenceStore.pageEvidenceFiles(File(history, "run"))
        assertEquals(original.size, copies.size)
        original.zip(copies).forEach { (a, b) ->
            assertEquals(a.length(), b.length())
            assertEquals(RunIncidentEvidenceStore.digestFile(a), RunIncidentEvidenceStore.digestFile(b))
        }
        assertTrue(RunIncidentHistoryStore.MAX_BYTES >=
            RunIncidentEvidenceStore.MAX_RUN_PAGE_EVIDENCE_BYTES + 32L * 1024L * 1024L)
    }

    @Test fun independentFaultCapacityExceedsOldIncidentAndWarningLimitsWithoutGrowingContext() {
        val dir = temporary.newFolder("fault-budget-priority")
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        for (i in 1L..40L) {
            store.observe(fault(i).copy(level = RunLogLevel.WARN, eventType = "RETRYABLE"), emptyList())
        }
        assertEquals(12L, store.stats.captured)
        assertEquals(28L, store.stats.rejected)
        val window = WindowRef("example", "ExampleActivity", 2L, 1)
        val node = AccessibilityNodeSnapshot(
            path = NodePath(emptyList()), className = "ExampleView", viewId = "example:id/root",
            text = null, contentDescription = null, bounds = ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 1)
        for (i in 41L..140L) {
            val event = fault(i).copy(level = RunLogLevel.WARN, eventType = "UNKNOWN_PAGE",
                reason = "UNKNOWN_PAGE")
            store.observe(event, emptyList())
            val snapshot = AccessibilityTreeSnapshot(window, listOf(node), 1, false,
                capturedAtEpochMs = event.timestampEpochMs, windowId = 1, textCapture = NodeTextCapture.NONE)
            assertTrue("independent fault $i", store.recordPageEvidence("task", 1L, "UNKNOWN_PAGE", snapshot, i))
        }
        assertEquals(112L, store.stats.captured)
        assertEquals(100L, store.stats.pageEvidenceCount)
        assertEquals(100, RunIncidentEvidenceStore.pageEvidenceFiles(dir).size)
        val first = RunIncidentEvidenceStore.pageEvidenceFiles(dir).first().readBytes()
        // The high-priority warning budget is bounded; fatal capacity is still reserved.
        store.observe(fault(141L).copy(level = RunLogLevel.WARN, eventType = "UNKNOWN_PAGE",
            reason = "UNKNOWN_PAGE"), emptyList())
        assertEquals(112L, store.stats.captured)
        store.observe(fault(142L), emptyList())
        assertEquals(113L, store.stats.captured)
        assertArrayEquals(first, RunIncidentEvidenceStore.pageEvidenceFiles(dir).first().readBytes())
        assertTrue(store.stats.pageEvidenceBytes <= RunIncidentEvidenceStore.MAX_RUN_PAGE_EVIDENCE_BYTES)
        store.finish()
    }

    @Test fun abandonedExportCacheCleanupKeepsCurrentAndUnknownFiles() {
        val root = temporary.newFolder("export-cache")
        val name = "Freedom-运行诊断与会话采集-20261204-123456-001.zip"
        val legacy = File(root, name).apply { writeText("legacy") }
        val old = File(root, "session-00000000-0000-0000-0000-000000000000").apply { mkdirs() }
        val stale = File(old, name).apply { writeText("stale") }
        val unknown = File(old, "user-file").apply { writeText("keep") }
        val current = SessionSampleArchiveManager.temporaryExportPath(root, name).apply {
            parentFile?.mkdirs(); writeText("current")
        }
        SessionSampleArchiveManager.prepareTemporaryExport(root)
        assertFalse(legacy.exists())
        assertFalse(stale.exists())
        assertEquals("keep", unknown.readText())
        assertEquals("current", current.readText())
    }

    @Test fun boundedFailureVariantsKeepLatestTriggerAcrossTerminalAndIsolateConflictingRoots() {
        val dir = temporary.newFolder("variant-run")
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        var seq = 0L
        fun event(reason: String = "SAME", parent: String? = "root-a", trace: String = "request",
                  type: String = "MODEL_ATTEMPT_FINISHED", result: String = "FAILED",
                  level: RunLogLevel = RunLogLevel.WARN, page: Long = 1L) =
            RunDiagnosticInput(type, level, RunLogCategory.TASK, "AiModel", "bounded",
                taskId = "private", traceId = trace, requestGeneration = 1L, reason = reason,
                result = result, parentEventId = parent, windowId = 7, pageGeneration = page)
                .toEvent(dir.name, ++seq, seq * 100L, seq * 100L)
        val first = event()
        store.observe(first, emptyList())
        val incident = File(dir, "incidents/incident-1")
        val timeline = File(incident, "timeline.jsonl")
        repeat(100) { store.observe(event(), emptyList()) }
        assertEquals(1L, store.stats.captured)
        assertEquals(100L, store.stats.merged)
        val initial = JSONObject(File(incident, "transaction.json").readText())
        assertEquals(1, initial.getJSONArray("failureVariants").length())
        assertEquals(101L, initial.getJSONArray("failureVariants").getJSONObject(0).getLong("occurrences"))
        assertEquals(1, timeline.readLines().size)
        repeat(12) { store.observe(event(reason = "CAUSE_$it", page = it.toLong() + 2L), emptyList()) }
        val last = event("LAST", page = 55L)
        store.observe(last, emptyList())
        val other = event(parent = "root-b")
        store.observe(other, emptyList())
        val independent = event(trace = "other-request")
        store.observe(independent, emptyList())
        assertEquals(3L, store.stats.captured)
        fun terminal(parent: String?) = event(parent = parent, type = "MODEL_REQUEST_FINISHED",
            result = "SUCCEEDED", level = RunLogLevel.INFO)
        val ambiguous = terminal(null)
        store.observe(ambiguous, emptyList())
        assertEquals(0L, store.stats.resolved)
        assertFalse(timeline.readText().contains(ambiguous.eventId))
        assertFalse(timeline.readText().contains(other.eventId))
        val resolved = terminal("root-a")
        store.observe(resolved, emptyList())
        assertEquals(1L, store.stats.resolved)
        val transaction = JSONObject(File(incident, "transaction.json").readText())
        val variants = transaction.getJSONArray("failureVariants")
        assertEquals(8, variants.length())
        assertTrue(transaction.getLong("variantOmittedOccurrences") > 0L)
        assertEquals(114L, transaction.getLong("occurrences"))
        assertEquals(114L, (0 until variants.length()).sumOf {
            variants.getJSONObject(it).getLong("occurrences")
        } + transaction.getLong("variantOmittedOccurrences"))
        assertEquals(first.sequence, variants.getJSONObject(0).getLong("firstSequence"))
        val latestFile = File(incident, "latest_evidence.json")
        val latest = JSONObject(latestFile.readText())
        assertEquals(resolved.eventId, latest.getJSONObject("event").getString("eventId"))
        assertEquals(last.eventId, latest.getJSONObject("latestTrigger").getString("eventId"))
        assertTrue(latestFile.length() <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
        store.finish()
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 1L, 100_000L, "AI", "STOPPED")
        val summary = JSONObject(File(incident, "incident.json").readText())
        assertEquals("BOUNDED_WRITER_SUMMARY", summary.getString("failureVariantStatus"))
        assertEquals("LATEST_ENVELOPE", summary.getString("latestTriggerStatus"))
        assertEquals(last.sequence, summary.getLong("latestTriggerSequence"))
        assertEquals("RESOLVED", summary.getString("recoveryOutcome"))
        assertEquals(RunIncidentEvidencePolicy.Outcome.UNRESOLVED,
            RunIncidentEvidenceStore.transactionState(File(dir, "incidents/incident-${other.sequence}")))
    }

    @Test fun largeFaultTreesKeepAllCapturedNodesAndExportFirstAndRecentProof() {
        val dir = temporary.newFolder("large-scene-run")
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        val base = System.currentTimeMillis() - 10_000L
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val window = WindowRef("example", "ExampleActivity", 4L, 7)
        val root = AccessibilityNodeSnapshot(
            path = NodePath(emptyList()), className = "ExampleView", viewId = "example:id/root",
            text = "DO_NOT_EXPORT_MESSAGE", contentDescription = null, bounds = ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 1800, packageName = "example", windowId = 7)
        val nodes = listOf(root) + (0 until 1800).map { i ->
            root.copy(path = NodePath(listOf(i)), childCount = 0,
                viewId = "example:id/node_" + i + "_" + "layout".repeat(90))
        }
        fun capture(sequence: Long, tree: List<AccessibilityNodeSnapshot>) {
            val event = RunDiagnosticInput("MODEL_ATTEMPT_FINISHED", RunLogLevel.WARN, RunLogCategory.TASK,
                "AiModel", "same", taskId = task, traceId = "request", parentEventId = "root",
                requestGeneration = 1L, reason = "SAME", result = "FAILED", windowId = 7,
                pageGeneration = 4L, packageName = "example", activityClass = "ExampleActivity")
                .toEvent(dir.name, sequence, base + sequence, sequence)
            store.observe(event, emptyList())
            val snapshot = AccessibilityTreeSnapshot(window, tree, tree.size, false,
                capturedAtEpochMs = base + sequence + 1L, windowId = 7, textCapture = NodeTextCapture.NONE)
            assertTrue(store.recordPageEvidence(task, 1L, "FAULT", snapshot, sequence))
        }
        capture(1L, nodes)
        val first = RunIncidentEvidenceStore.pageEvidenceFiles(dir).single()
        assertTrue(first.length() > 1024L * 1024L)
        val firstText = first.readText()
        val manifest = JSONObject(firstText).getJSONObject("manifest")
        assertEquals(nodes.size, manifest.getInt("exportedNodeCount"))
        assertFalse(manifest.getBoolean("dumpTruncated"))
        assertTrue(firstText.contains("example:id/node_1799_"))
        assertFalse(firstText.contains("DO_NOT_EXPORT_MESSAGE"))
        capture(2L, nodes.dropLast(1) + nodes.last().copy(bounds = ScreenRect(0, 0, 20, 20)))
        val incident = File(dir, "incidents/incident-1")
        val recent = RunIncidentEvidenceStore.recentBlobs(incident, "node").single()
        assertTrue(recent.length() > 1024L * 1024L)
        val recentManifest = JSONObject(recent.readText()).getJSONObject("manifest")
        assertEquals(nodes.size, recentManifest.getInt("exportedNodeCount"))
        assertFalse(recentManifest.getBoolean("dumpTruncated"))
        assertEquals(firstText, first.readText())
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        RunIncidentAiExport.writeSealedRun(dir, dir.name, base, System.currentTimeMillis(), "AI", "STOPPED")
        val evidence = JSONObject(File(incident, "evidence.json").readText())
        assertEquals("CAPTURED", evidence.getJSONObject("nodeTree").getString("status"))
        val attachment = evidence.getJSONArray("nodeTrees").getJSONObject(0)
        assertFalse(attachment.getBoolean("truncated"))
        assertEquals(nodes.size, attachment.getInt("exportedNodeCount"))
        assertEquals("CAPTURED", evidence.getJSONObject("recentNodeTree").getString("status"))
    }

    @Test fun samePageIndependentIncidentsFreezeSeparateCompleteTreesAfterRecovery() {
        val dir = temporary.newFolder("independent-node-scenes")
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val window = WindowRef("example", "ExampleActivity", 4L, 7)
        val node = AccessibilityNodeSnapshot(
            path = NodePath(emptyList()), className = "ExampleView", viewId = "example:id/root",
            text = null, contentDescription = null, bounds = ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 7)
        val input = RunDiagnosticInput("MODEL_ATTEMPT_FINISHED", RunLogLevel.WARN, RunLogCategory.TASK,
            "AiModel", "same", taskId = task, traceId = "request", parentEventId = "root",
            requestGeneration = 1L, reason = "SAME", result = "FAILED", windowId = 7,
            pageGeneration = 4L, packageName = "example", activityClass = "ExampleActivity")
        fun capture(seq: Long, at: Long, truncated: Boolean = false): Boolean =
            store.recordPageEvidence(task, 1L, "FAULT", AccessibilityTreeSnapshot(
                window, listOf(node), 1, truncated, capturedAtEpochMs = at,
                windowId = 7, textCapture = NodeTextCapture.NONE), seq)
        store.observe(input.toEvent(dir.name, 1L, 100L, 100L), emptyList())
        assertTrue(capture(1L, 101L, true))
        assertFalse(capture(1L, 102L, true))
        assertTrue(capture(1L, 103L))
        assertFalse(capture(1L, 104L))
        val firstFiles = RunIncidentEvidenceStore.pageEvidenceFiles(dir)
        assertEquals(2, firstFiles.size)
        val firstBytes = firstFiles.map { it.readBytes() }
        store.observe(input.copy(eventType = "MODEL_REQUEST_FINISHED", level = RunLogLevel.INFO,
            result = "SUCCEEDED").toEvent(dir.name, 2L, 110L, 110L), emptyList())
        assertEquals(RunIncidentEvidencePolicy.Outcome.RESOLVED,
            RunIncidentEvidenceStore.transactionState(File(dir, "incidents/incident-1")))
        store.observe(input.toEvent(dir.name, 3L, 120L, 120L), emptyList())
        assertTrue(capture(3L, 121L))
        assertFalse(capture(3L, 122L))
        val all = RunIncidentEvidenceStore.pageEvidenceFiles(dir)
        assertEquals(3, all.size)
        firstFiles.forEachIndexed { i, file -> assertArrayEquals(firstBytes[i], file.readBytes()) }
        val second = JSONObject(all.last().readText())
        assertEquals("incident-3", second.getJSONObject("evidence").getString("incidentId"))
        assertEquals(3L, second.getJSONObject("evidence").getLong("triggerSequence"))
        assertFalse(second.getJSONObject("manifest").getBoolean("dumpTruncated"))
        assertEquals(2L, store.stats.captured)
    }

    @Test fun repeatedScenesReuseContentAndPreserveFirstAndLatestProof() {
        val dir = temporary.newFolder("scene-run")
        var png = byteArrayOf(1, 2, 3)
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { png }, submitScreenshot = { it.run(); true })
        val base = System.currentTimeMillis() - 10_000L
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val window = WindowRef("example", "ExampleActivity", 4L, 7)
        val node = AccessibilityNodeSnapshot(
            path = NodePath(emptyList()), className = "ExampleView", viewId = "example:id/root",
            text = null, contentDescription = null, bounds = ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 7)
        var seq = 0L
        fun capture(n: AccessibilityNodeSnapshot = node) {
            val event = RunDiagnosticInput("MODEL_ATTEMPT_FINISHED", RunLogLevel.WARN, RunLogCategory.TASK,
                "AiModel", "same", taskId = task, traceId = "request", parentEventId = "root",
                requestGeneration = 1L, reason = "SAME", result = "FAILED", windowId = 7,
                pageGeneration = 4L, packageName = "example", activityClass = "ExampleActivity")
                .toEvent(dir.name, ++seq, base + seq, seq)
            store.observe(event, emptyList())
            store.drainScreenshot()
            val snapshot = AccessibilityTreeSnapshot(window, listOf(n), 1, false,
                capturedAtEpochMs = base + seq + 1L, windowId = 7, textCapture = NodeTextCapture.NONE)
            assertTrue(store.recordPageEvidence(task, 1L, "FAULT", snapshot, seq))
        }
        capture()
        val incident = File(dir, "incidents/incident-1")
        val firstScreenshot = File(incident, "screenshot.png").readBytes()
        val firstNode = RunIncidentEvidenceStore.pageEvidenceFiles(dir).single().readBytes()
        repeat(100) { capture() }
        assertEquals(100L, store.stats.merged)
        assertTrue(store.stats.aggregatedDetail > 90L)
        assertTrue(RunIncidentEvidenceStore.recentBlobs(incident, "screenshot").isEmpty())
        assertTrue(RunIncidentEvidenceStore.recentBlobs(incident, "node").isEmpty())
        png = byteArrayOf(4, 5, 6)
        capture(node.copy(bounds = ScreenRect(0, 0, 20, 20)))
        png = byteArrayOf(7, 8, 9)
        capture(node.copy(bounds = ScreenRect(0, 0, 30, 30)))
        assertEquals(2, RunIncidentEvidenceStore.recentBlobs(incident, "screenshot").size)
        assertEquals(2, RunIncidentEvidenceStore.recentBlobs(incident, "node").size)
        assertArrayEquals(firstScreenshot, File(incident, "screenshot.png").readBytes())
        assertArrayEquals(firstNode, RunIncidentEvidenceStore.pageEvidenceFiles(dir).single().readBytes())
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        RunIncidentAiExport.writeSealedRun(dir, dir.name, base, System.currentTimeMillis(), "AI", "STOPPED")
        val evidence = JSONObject(File(incident, "evidence.json").readText())
        for (kind in listOf("recentScreenshot", "recentNodeTree")) {
            val recent = evidence.getJSONObject(kind)
            assertEquals("CAPTURED", recent.getString("status"))
            assertEquals(seq, recent.getJSONObject("lastVerifiedCapture").getLong("triggerSequence"))
            assertEquals("VERIFIED_DISTINCT_CONTENT", recent.getString("representativeStatus"))
        }
        val latest = evidence.getJSONObject("recentScreenshot").getJSONObject("lastVerifiedCapture")
        File(incident, latest.getString("path")).writeBytes(byteArrayOf(0))
        RunIncidentAiExport.writeSealedRun(dir, dir.name, base, System.currentTimeMillis(), "AI", "STOPPED")
        assertEquals("MISSING", JSONObject(File(incident, "evidence.json").readText())
            .getJSONObject("recentScreenshot").getString("status"))
        assertArrayEquals(firstScreenshot, File(incident, "screenshot.png").readBytes())
    }

    @Test fun contextReferencesSurviveIncidentHistoryWithoutUnrelatedRows() {
        val dir = temporary.newFolder("context-run")
        val history = temporary.newFolder("context-history")
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        val event = RunDiagnosticInput("MODEL_ATTEMPT_FINISHED", RunLogLevel.WARN, RunLogCategory.TASK,
            "AiModel", "failure", taskId = "private", traceId = "request", parentEventId = "root",
            requestGeneration = 1L, result = "FAILED").toEvent(dir.name, 1L, 100L, 100L)
        store.observe(event, emptyList())
        store.finish()
        fun row(task: String, request: String) = JSONObject()
            .put("diagnosticRunId", dir.name).put("taskId", task).put("requestId", request)
            .put("cycleStartEventId", "root").put("attemptIndex", 0).put("stage", "REQUEST_PREPARED")
            .put("capturedAtEpochMs", 99L).put("messages", "redacted-test").toString()
        val exact = row("private", "request")
        val context = File(dir, "ai_context_diagnostics.jsonl")
        context.writeText(listOf(exact, row("other", "request"), row("private", "other")).joinToString("\n", postfix = "\n"))
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 1L, 200L, "AI", "STOPPED")
        val evidence = JSONObject(File(dir, "incidents/incident-1/evidence.json").readText())
        val refs = evidence.getJSONObject("aiContextReferences")
        assertEquals("VERIFIED_REFERENCES", refs.getString("status"))
        assertEquals(1, refs.getJSONArray("references").length())
        assertFalse(evidence.toString().contains("redacted-test"))
        val retention = RunIncidentHistoryStore(history)
        assertTrue(retention.preserve(dir) { File(it, "diagnostic_manifest.json").writeText("{}") })
        assertEquals(listOf(exact), File(history, dir.name + "/ai_context_diagnostics.jsonl").readLines())
        assertEquals(3, context.readLines().size)
        context.writeText(row("other", "request"))
        assertFalse(retention.preserve(dir) { File(it, "diagnostic_manifest.json").writeText("{}") })
    }

    @Test fun firstConfirmedPostRecoveryCycleIsFrozenOnceAndIndependentlyExported() {
        for (scenario in listOf("AI", "BROWSE", "QUEUE_LOSS", "PUBLISH_FAILED", "STAGE_SWITCH", "PARTIAL_BUDGET")) {
            val browse = scenario == "BROWSE"
            val dir = temporary.newFolder("resume-$scenario", "run")
            val rolling = RunEventRollingStore(dir, normalLimit = 256L * 1024,
                warningLimit = 8192L, criticalLimit = 8192L, lifecycleLimit = 8192L, segmentLimit = 8192L)
            val incidents = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
            val projection = RunBusinessCycleEvidence()
            val main = if (browse) "ACCOUNT_BROWSE" else "AI_REPLY"
            val task = if (browse) "ACCOUNT_BROWSE" else "AI_REPLY_PRIVATE_MESSAGES"
            val greetings = "AI_REPLY_RECEIVED_GREETINGS"
            val starts = if (browse) BusinessCycleBoundary.BROWSE_STARTED else BusinessCycleBoundary.PRIVATE_STARTED
            val closes = if (browse) BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED else BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED
            var seq = 0L
            fun boundary(fact: BusinessCycleBoundary, owner: String = task): RunDiagnosticEvent {
                val component = if (fact == BusinessCycleBoundary.MAIN_READY ||
                    fact == BusinessCycleBoundary.MAIN_SWITCHED) "RunSessionCoordinator"
                    else if (browse) "AccountBrowseRuntime" else "AiReplyObservationRuntime"
                val input = requireNotNull(projection.observe(fact.input(main, owner, 1L, component, "PROOF")))
                return input.toEvent("run", ++seq, seq, seq).also { projection.noteBoundaryEvent(it) }
            }
            var lossEpoch = 0L
            fun write(row: RunDiagnosticEvent, forceFault: Boolean = false): RunEventRollingStore.AppendResult {
                incidents.observe(row, emptyList()) { rolling.cycleBefore(row) }
                val fault = forceFault || RunIncidentEvidencePolicy.triggerLevel(row) != null ||
                    incidents.hasIncidentForCycle(rolling.currentCycleStartId()) || row.component == "UnifiedRecovery"
                val result = rolling.append(if (row.level == RunLogLevel.WARN) RunEventRollingStore.Lane.WARNING
                    else RunEventRollingStore.Lane.NORMAL, RunDiagnosticEventJsonCodec.encode(row), row, lossEpoch, fault)
                incidents.observeContinuation(row, lossEpoch, result) { rolling.publishedCycle(row) }
                return result
            }
            fun recovery(type: String, trace: String, result: String, level: RunLogLevel,
                         origin: BusinessCycleOrigin? = null): RunDiagnosticEvent {
                val input = RunDiagnosticInput(type, level, RunLogCategory.TASK, "UnifiedRecovery", "proof",
                    taskId = task, traceId = trace, requestGeneration = 1L, result = result, cycleOrigin = origin)
                return requireNotNull(projection.observe(input)).toEvent("run", ++seq, seq, seq)
            }
            fun finishCycle(forceFault: Boolean = false): RunDiagnosticEvent {
                if (browse) {
                    write(boundary(BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED))
                    write(boundary(BusinessCycleBoundary.BROWSE_IMAGE_VERIFIED))
                    write(boundary(BusinessCycleBoundary.BROWSE_BACK_ADMITTED))
                } else write(boundary(BusinessCycleBoundary.PRIVATE_HANDOFF, greetings))
                return boundary(closes).also { write(it, forceFault) }
            }
            write(boundary(BusinessCycleBoundary.MAIN_READY))
            write(boundary(starts))
            val opened = recovery("RECOVERY_TRANSACTION_OPENED", "recovery", "RECOVERING", RunLogLevel.WARN,
                projection.capture("run", task, 1L))
            write(opened)
            val incident = File(dir, "incidents/incident-${opened.sequence}")
            val latest = File(incident, "latest_evidence.json")
            // Wrong identity is neither recovery nor a continuation permit.
            write(recovery("RECOVERY_TRANSACTION_RESOLVED", "wrong", "ACTIVE", RunLogLevel.INFO))
            assertFalse(latest.isFile)
            val terminal = recovery("RECOVERY_TRANSACTION_RESOLVED", "recovery", "ACTIVE", RunLogLevel.INFO)
            write(terminal)
            assertFalse(JSONObject(latest.readText()).has("firstEffectiveCycle"))
            val recoveredBoundary = finishCycle()
            assertEquals("RECOVERY_BOUNDARY", recoveredBoundary.currentState)
            assertFalse(JSONObject(latest.readText()).has("firstEffectiveCycle"))
            if (scenario == "STAGE_SWITCH") {
                write(boundary(BusinessCycleBoundary.MAIN_SWITCHED))
                val proof = JSONObject(latest.readText()).getJSONObject("firstEffectiveCycle")
                assertEquals("AUTHORITY_STAGE_CHANGED", proof.getString("status"))
                assertFalse(proof.has("rows"))
                incidents.finish()
                continue
            }
            val first = boundary(starts)
            write(first)
            if (scenario == "QUEUE_LOSS") lossEpoch++
            val process = RunDiagnosticInput("READ_PROCESS", RunLogLevel.INFO, RunLogCategory.TASK,
                "Test", "first resumed process", taskId = task, cycleOrigin = projection.capture("run", task, 1L))
                .toEvent("run", ++seq, seq, seq)
            write(process)
            if (scenario == "PARTIAL_BUDGET") repeat(12) {
                val row = RunDiagnosticInput("READ_PROCESS", RunLogLevel.INFO, RunLogCategory.TASK,
                    "Test", "x".repeat(3000), taskId = task, cycleOrigin = projection.capture("run", task, 1L))
                    .toEvent("run", ++seq, seq, seq)
                assertEquals(RunEventRollingStore.OrdinaryAdmission.CURRENT_CYCLE_CANDIDATE, write(row).ordinaryAdmission)
            }
            val completed = finishCycle(forceFault = scenario == "PUBLISH_FAILED")
            assertEquals("BOUNDARY_CONFIRMED", completed.currentState)
            val frozen = latest.readText()
            val doc = JSONObject(frozen)
            assertEquals(terminal.eventId, doc.getJSONObject("event").getString("eventId"))
            val proof = doc.getJSONObject("firstEffectiveCycle")
            val expected = when (scenario) {
                "QUEUE_LOSS" -> "QUEUE_LOSS_AFTER_RECOVERY_OPEN"
                "PUBLISH_FAILED" -> "FIRST_CONFIRMED_CYCLE_NOT_PUBLISHED"
                "PARTIAL_BUDGET" -> "FIRST_CONFIRMED_CYCLE_BOUNDARIES_FROZEN"
                else -> "FIRST_CONFIRMED_CYCLE_FROZEN"
            }
            assertEquals(expected, proof.getString("status"))
            if (scenario in setOf("QUEUE_LOSS", "PUBLISH_FAILED")) {
                assertFalse(proof.has("rows"))
                repeat(3) { write(boundary(starts)); finishCycle() }
                assertEquals(frozen, latest.readText())
                incidents.finish()
                continue
            }
            assertTrue(frozen.contains(first.eventId))
            if (scenario != "PARTIAL_BUDGET") assertTrue(frozen.contains(process.eventId))
            else assertTrue(proof.getLong("availableRecords") > proof.getLong("frozenRecords"))
            assertTrue(frozen.contains(completed.eventId))
            repeat(10) { write(boundary(starts)); finishCycle() }
            assertEquals(frozen, latest.readText())
            assertFalse(RunEventRollingStore.sources(dir).any { it.readText().contains(first.eventId) })
            assertTrue(latest.length() <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
            incidents.finish()
            incidents.writeNodeEvidenceStatuses(emptyMap())
            RunEventRollingStore.seal(dir) { JSONObject(it).getLong("sequence") }
            RunIncidentAiExport.writeSealedRun(dir, "run", 1L, 2000L, main, "STOPPED")
            val export = JSONObject(File(incident, "recovery_result.json").readText())
            assertEquals("EXPLICIT_TRANSACTION_TERMINAL", export.getString("status"))
            assertEquals(expected, export.getString("firstEffectiveCycleStatus"))
            assertEquals(first.sequence, export.getLong("firstEffectiveCycleOpeningSequence"))
            assertEquals(completed.sequence, export.getLong("firstEffectiveCycleClosingSequence"))
            assertTrue(RunIncidentEvidenceStore.files(dir).contains(latest))
        }
    }

    @Test fun postRecoveryOnlyNodeNeverSatisfiesMissingFaultScene() {
        val dir = temporary.newFolder("post-recovery-node-only", "run")
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        val trigger = RunDiagnosticInput("RECOVERY_TRANSACTION_OPENED", RunLogLevel.WARN,
            RunLogCategory.TASK, "UnifiedRecovery", "start", taskId = "AI_REPLY_PRIVATE_MESSAGES",
            traceId = "recovery-1", result = "RECOVERING", requestGeneration = 1L,
            packageName = "com.immomo.momo", activityClass = "Chat", windowId = 7, pageGeneration = 4)
        store.observe(trigger.toEvent("run", 1, 100, 100), emptyList())
        store.observe(trigger.copy(eventType = "RECOVERY_TRANSACTION_RESOLVED", level = RunLogLevel.INFO,
            result = "ACTIVE").toEvent("run", 2, 120, 120), emptyList())
        val window = WindowRef("com.immomo.momo", "Chat", 4, 7)
        val node = AccessibilityNodeSnapshot(NodePath(emptyList()), "android.view.View",
            "com.immomo.momo:id/container", null, null, ScreenRect(0, 0, 100, 100),
            true, true, false, false, false, false, false, false, false, false, 0)
        assertTrue(store.recordPageEvidence("AI_REPLY_PRIVATE_MESSAGES", 1L, "RECOVERY",
            AccessibilityTreeSnapshot(window, listOf(node), 1, false, capturedAtEpochMs = 121L,
                windowId = 7, textCapture = NodeTextCapture.NONE), triggerSequence = 1L))
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        val incident = File(dir, "incidents/incident-1")
        val nodeStatus = JSONObject(File(incident, "node_tree_status.json").readText())
        assertEquals("MISSING", nodeStatus.getString("status"))
        assertEquals("CAPTURED", nodeStatus.getString("postRecoveryStatus"))
        RunIncidentAiExport.writeSealedRun(dir, "run", 1L, 200L, "AI", "STOPPED")
        val evidence = JSONObject(File(incident, "evidence.json").readText())
        assertEquals("MISSING", evidence.getJSONObject("nodeTree").getString("status"))
        assertEquals("ONLY_POST_RECOVERY_NODE_AVAILABLE", evidence.getJSONObject("nodeTree").getString("reason"))
        assertEquals("CAPTURED", evidence.getJSONObject("postRecoveryNodeTree").getString("status"))
    }

    @Test fun latestSameIncidentTriggerWaitsForBusyWorkerWithoutOverwritingFirstScene() {
        val dir = temporary.newFolder("scene-busy")
        val tasks = mutableListOf<Runnable>()
        val at = System.currentTimeMillis() - 100L
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { byteArrayOf(it.sequence.toByte(), 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        val input = RunDiagnosticInput("MODEL_ATTEMPT_FINISHED", RunLogLevel.WARN, RunLogCategory.TASK,
            "AiModel", "same", taskId = "AI_REPLY_PRIVATE_MESSAGES", traceId = "request",
            parentEventId = "root", requestGeneration = 1L, reason = "SAME", result = "FAILED",
            windowId = 7, pageGeneration = 4L, packageName = "example", activityClass = "ExampleActivity")
        for (seq in listOf(1L, 2L, 3L)) store.observe(input.toEvent(dir.name, seq, at + seq, seq), emptyList())
        val incident = File(dir, "incidents/incident-1")
        val recent = File(incident, "recent_screenshot_evidence.json")
        assertEquals(1, tasks.size)
        assertEquals(3L, JSONObject(recent.readText()).getLong("attemptSequence"))
        assertEquals("PRIORITY_CAPTURE_WAITING", JSONObject(recent.readText()).getString("attemptReason"))
        tasks.removeAt(0).run()
        store.drainScreenshot()
        assertEquals(1, tasks.size)
        tasks.removeAt(0).run()
        store.drainScreenshot()
        assertArrayEquals(byteArrayOf(1, 2, 3), File(incident, "screenshot.png").readBytes())
        assertEquals("CAPTURED", JSONObject(recent.readText()).getString("attemptStatus"))
        assertEquals(3L, JSONObject(recent.readText()).getLong("attemptSequence"))
        assertEquals(1, RunIncidentEvidenceStore.recentBlobs(incident, "screenshot").size)
        store.finish()
        RunIncidentAiExport.writeSealedRun(dir, dir.name, at, System.currentTimeMillis(), "AI", "STOPPED")
        val exported = JSONObject(File(incident, "evidence.json").readText()).getJSONObject("recentScreenshot")
        assertEquals(3L, exported.getJSONObject("lastVerifiedCapture").getLong("triggerSequence"))
    }

    @Test fun recoveryTargetAttachmentsUseTerminalWindowAndDoNotClaimBusinessSuccess() {
        val dir = temporary.newFolder("exact-recovery-target")
        val tasks = mutableListOf<Runnable>()
        val at = System.currentTimeMillis() - 100L
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { byteArrayOf(it.sequence.toByte(), 2, 3) },
            submitScreenshot = { tasks.add(it); true })
        val trigger = RunDiagnosticInput("RECOVERY_TRANSACTION_OPENED", RunLogLevel.WARN,
            RunLogCategory.TASK, "UnifiedRecovery", "start", taskId = "ACCOUNT_BROWSE",
            traceId = "recovery-1", result = "RECOVERING", requestGeneration = 1L,
            packageName = "example", activityClass = "Original", windowId = 7, pageGeneration = 4)
        store.observe(trigger.toEvent(dir.name, 1, at, 100), emptyList())
        val terminal = trigger.copy(eventType = "RECOVERY_TRANSACTION_RESOLVED", level = RunLogLevel.INFO,
            result = "ACTIVE", activityClass = "Recovered", windowId = 8, pageGeneration = 5,
            observationId = "terminal-observation").toEvent(dir.name, 2, at + 2, 102)
        store.observe(terminal, emptyList())
        val window = WindowRef("example", "Recovered", 5, 8)
        val node = AccessibilityNodeSnapshot(NodePath(emptyList()), "android.view.View",
            "example:id/container", null, null, ScreenRect(0, 0, 100, 100),
            true, true, false, false, false, false, false, false, false, false, 0)
        assertTrue(store.recordPageEvidence("ACCOUNT_BROWSE", 1L, "INCIDENT_TRIGGER",
            AccessibilityTreeSnapshot(window, listOf(node), 1, false, capturedAtEpochMs = at + 3,
                windowId = 8, textCapture = NodeTextCapture.NONE), triggerSequence = 2L))
        assertEquals(1, tasks.size)
        tasks.removeAt(0).run()
        store.drainScreenshot()
        assertEquals(1, tasks.size)
        tasks.removeAt(0).run()
        store.drainScreenshot()
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        RunIncidentAiExport.writeSealedRun(dir, dir.name, at, System.currentTimeMillis(), "ACCOUNT_BROWSE", "STOPPED")
        val incident = File(dir, "incidents/incident-1")
        val evidence = JSONObject(File(incident, "evidence.json").readText())
        assertEquals("CAPTURED", evidence.getJSONObject("postRecoveryNodeTree").getString("status"))
        assertEquals("CAPTURED", evidence.getJSONObject("postRecoveryScreenshot").getString("status"))
        assertTrue(RunIncidentEvidenceStore.files(dir).contains(File(incident, "post_recovery_screenshot.png")))
        assertEquals("NOT_RETAINED_OR_UNPROVEN", JSONObject(File(incident, "recovery_result.json").readText())
            .getString("firstEffectiveCycleStatus"))
        File(incident, "post_recovery_screenshot.png").writeBytes(byteArrayOf(9, 8, 7))
        RunIncidentAiExport.writeSealedRun(dir, dir.name, at, System.currentTimeMillis(), "ACCOUNT_BROWSE", "STOPPED")
        val tampered = JSONObject(File(incident, "evidence.json").readText())
        assertEquals("MISSING", tampered.getJSONObject("postRecoveryScreenshot").getString("status"))
        assertEquals("CAPTURED", tampered.getJSONObject("postRecoveryNodeTree").getString("status"))
    }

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
        assertTrue(store.hasPageEvidenceCapacity)
        assertFalse(store.hasPageEvidenceCapacityFor(null))
        val next = fault(25L)
        submit(next)
        assertTrue(store.recordPageEvidence("task", 1L, "FAULT", snapshot(25L), 25L))
        assertEquals(17L, store.stats.pageEvidenceCount)
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        val late = JSONObject(File(directory, "incidents/incident-24/node_tree_status.json").readText())
        assertEquals("CAPTURED", late.getString("status"))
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
        assertEquals("PROVIDER_COMPLETION_NOT_PLATFORM_CAPTURE", status.getString("timestampSource"))
        assertTrue(status.getLong("providerStartedAtEpochMs") > 0L)
        assertTrue(status.getLong("recordedAtEpochMs") > 0L)
        assertTrue(status.getLong("persistedAtEpochMs") > 0L)
        assertFalse(status.has("capturedAtEpochMs"))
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
            // Context evidence remains bounded to 12; exact faults use the remaining byte budget.
            val contextLimit = 12
            for (i in 1..contextLimit) {
                assertTrue(store.recordPageEvidence("ACCOUNT_BROWSE", 1, "REASON_$i", snapshot()))
            }
            val firstFile = RunIncidentEvidenceStore.pageEvidenceFiles(directory).first()
            val first = firstFile.readBytes()
            assertTrue(store.hasPageEvidenceCapacity)
            assertFalse(store.hasPageEvidenceCapacityFor(null))
            assertFalse(store.recordPageEvidence("ACCOUNT_BROWSE", 1, "CONTEXT_OVER_LIMIT", snapshot()))
            for (i in 41L..45L) {
                val tree = snapshot(at = 100L + i)
                val fault = RunDiagnosticEvent(
                    sequence = i, eventId = "event-$i", runId = "run", taskId = "ACCOUNT_BROWSE",
                    traceId = "trace-$i", timestampEpochMs = tree.capturedAtEpochMs,
                    elapsedRealtimeMs = i, level = if (i == 45L) RunLogLevel.FATAL else RunLogLevel.WARN,
                    category = RunLogCategory.NAVIGATION,
                    component = "Test", eventType = "UNKNOWN_PAGE", message = "bounded fault",
                    reason = "UNKNOWN_PAGE", packageName = tree.window.packageName,
                    activityClass = tree.window.activityClass, windowId = tree.windowId,
                    pageGeneration = tree.window.generation, requestGeneration = 1L,
                    severitySource = RunLogSeveritySource.PRODUCER_DECLARED
                )
                assertTrue(store.hasPageEvidenceCapacityFor(fault))
                store.observe(fault, emptyList())
                assertTrue(store.recordPageEvidence("ACCOUNT_BROWSE", 1, "UNKNOWN_PAGE", tree, i))
            }
            val files = RunIncidentEvidenceStore.pageEvidenceFiles(directory)
            assertEquals(17L, store.stats.captured)
            assertTrue(store.hasPageEvidenceCapacity)
            assertFalse(store.hasPageEvidenceCapacityFor(null))
            assertFalse(store.recordPageEvidence("ACCOUNT_BROWSE", 1, "OVER_LIMIT", snapshot()))
            assertEquals(17, files.size)
            assertTrue(store.stats.pageEvidenceBytes <= RunIncidentEvidenceStore.MAX_RUN_PAGE_EVIDENCE_BYTES)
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

    @Test fun browseStallRequiresExactOwnedFailureWindowAndTerminalDetailProof() {
        verifyBrowseAdmissionIncident("CONTINUOUS_NO_PROGRESS", "PRE_DISPATCH_INVALIDATED")
    }

    @Test fun browseContinuationFailureRetainsExactSceneAndSealedEvidence() {
        verifyBrowseAdmissionIncident("CONTINUATION_FAILED", "CARD_RESCAN_SCHEDULE_REJECTED")
    }

    @Test fun nearbyFaultEvidenceUsesSameTriggerAndRejectsReplacementWindow() {
        val policy = com.freedom.core.logging.RunIncidentEvidencePolicy
        val window = com.freedom.core.accessibility.api.WindowRef("example", "", 2L, 1)
        val input = com.freedom.core.logging.RunDiagnosticInput(
            eventType = "NEARBY_PAGE_ROUTE_UNKNOWN", level = RunLogLevel.WARN,
            category = RunLogCategory.NAVIGATION, component = "NearbyBrowseRuntime",
            message = "route unclassified", taskId = "NEARBY_BROWSE", requestGeneration = 7L,
            traceId = "nearby-route:7:3", actionId = "nearby-7-11", result = "UNKNOWN",
            reason = "PAGE_ROUTE_UNCLASSIFIED", packageName = window.packageName,
            activityClass = window.activityClass, windowId = window.windowId,
            pageGeneration = window.generation, windowGeneration = window.generation)
        assertTrue(policy.isNearbyPageFaultTrigger(input))
        assertFalse(policy.isPageFaultIngressCandidate(input))
        assertEquals(input, policy.verifyNearbyPageFaultWindow(input, window.copy(generation = 3L)))
        val missing = input.copy(windowId = null, packageName = null, activityClass = null,
            pageGeneration = null, windowGeneration = null)
        assertFalse(policy.isPageFaultIngressCandidate(missing))
        assertEquals(missing, policy.verifyNearbyPageFaultWindow(missing, window))
        val scoped = policy.verifyNearbyPageFaultWindow(input, window).toEvent("run", 1L, 100L, 1L)
        assertTrue(policy.hasOwnedPageFaultIngressEvidence(scoped))
        assertTrue(policy.hasPhysicalTriggerWindow(scoped))
        assertTrue(policy.hasWindowOnlyTriggerEvidence(scoped))
        val directory = temporary.newFolder("nearby-fault", "run")
        val captures = mutableListOf<Long>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { captures.add(it.sequence); byteArrayOf(1, 2, 3) },
            submitScreenshot = { it.run(); true })
        store.observe(scoped, emptyList())
        store.drainScreenshot()
        val node = com.freedom.core.accessibility.api.AccessibilityNodeSnapshot(
            path = com.freedom.core.accessibility.api.NodePath(emptyList()),
            className = "ExampleView", viewId = "example:id/root", text = null,
            contentDescription = null, bounds = com.freedom.core.accessibility.api.ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 1)
        val snapshot = com.freedom.core.accessibility.api.AccessibilityTreeSnapshot(
            window = window, nodes = listOf(node), visitedNodeCount = 1, truncated = false, capturedAtEpochMs = 101L)
        assertTrue(store.recordPageEvidence("NEARBY_BROWSE", 7L, "FAULT", snapshot, 1L))
        val evidence = JSONObject(RunIncidentEvidenceStore.pageEvidenceFiles(directory).single().readText())
            .getJSONObject("evidence")
        assertEquals("incident-1", evidence.getString("incidentId"))
        assertEquals(1L, evidence.getLong("triggerSequence"))
        assertEquals("POST_TRIGGER", evidence.getString("phase"))
        assertEquals("TRIGGER_WINDOW_MATCHED_ACTIVITY_UNAVAILABLE", captureStatus(directory, 1L).getString("contextStatus"))
        val terminal = input.copy(eventType = "NEARBY_ROUTE_RECOGNIZED", level = RunLogLevel.INFO,
            result = "ROUTE_RECOGNIZED", reason = "FRESH_ROUTE_CONFIRMED").toEvent("run", 2L, 102L, 2L)
        val key = requireNotNull(policy.transactionKey(scoped))
        assertNull(policy.outcome(terminal.copy(requestGeneration = 8L), key))
        assertNull(policy.outcome(terminal.copy(windowId = null), key))
        assertEquals(policy.outcome(terminal, key), com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome.RESOLVED)
        store.observe(terminal, emptyList())
        val stale = input.copy(traceId = "nearby-route:7:4",
            evidenceMissingReason = "TRIGGER_WINDOW_NOT_CURRENT").toEvent("run", 3L, 103L, 3L)
        assertFalse(policy.hasPhysicalTriggerWindow(stale))
        store.observe(stale, emptyList())
        store.drainScreenshot()
        assertEquals(listOf(1L), captures)
        assertEquals("TRIGGER_WINDOW_NOT_CURRENT", captureStatus(directory, 3L).getString("reason"))
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        assertEquals("TRIGGER_WINDOW_NOT_CURRENT", JSONObject(File(directory,
            "incidents/incident-3/node_tree_status.json").readText()).getString("reason"))
        assertEquals(1L, store.stats.resolved)
        File(directory, "events.jsonl").writeText(listOf(scoped, terminal, stale)
            .joinToString("\n", transform = RunDiagnosticEventJsonCodec::encode) + "\n")
        RunIncidentAiExport.writeSealedRun(directory, "run", 100L, 200L, "NEARBY_BROWSE", "STOPPED")
        assertTrue(File(directory, "ai_evidence/manifest.json").isFile)
        assertTrue(File(directory, "ai_evidence/incident_index.jsonl").readText().contains("incident-1"))
    }

    private fun verifyBrowseAdmissionIncident(faultResult: String, faultReason: String) {
        val policy = com.freedom.core.logging.RunIncidentEvidencePolicy
        val window = com.freedom.core.accessibility.api.WindowRef("example", "ExampleActivity", 2L, 1)
        val trace = "browse-card:7:episode"
        val input = com.freedom.core.logging.RunDiagnosticInput(
            eventType = "BROWSE_CARD_ADMISSION", level = RunLogLevel.WARN,
            category = RunLogCategory.NAVIGATION, component = "AccountBrowseRuntime",
            taskId = "ACCOUNT_BROWSE", requestGeneration = 7L, traceId = trace, requestId = trace,
            result = faultResult, reason = faultReason,
            message = "consecutiveNoProgress=3", previousState = "WAIT_FOR_CARD_OPEN",
            packageName = window.packageName, activityClass = window.activityClass,
            windowId = window.windowId, pageGeneration = window.generation, windowGeneration = window.generation)
        assertFalse(policy.isPageFaultIngressCandidate(input))
        assertEquals(input, policy.verifyBrowseAdmissionWindow(input, window.copy(generation = 3L)))
        val missing = input.copy(windowId = null, packageName = null, activityClass = null,
            pageGeneration = null, windowGeneration = null)
        assertEquals(missing, policy.verifyBrowseAdmissionWindow(missing, window))
        val scoped = policy.verifyBrowseAdmissionWindow(input, window).toEvent("run", 1L, 100L, 1L)
        assertTrue(policy.hasOwnedPageFaultIngressEvidence(scoped))
        assertEquals(com.freedom.core.logging.RunIncidentKind.CONTINUOUS_FAILURE,
            com.freedom.core.logging.RunIncidentClassificationPolicy.classify(scoped).kind)
        val directory = temporary.newFolder("browse-admission", "run")
        val captureCalls = mutableListOf<Long>()
        val store = RunIncidentEvidenceStore(directory, RunDiagnosticEventJsonCodec::encode,
            captureScreenshot = { captureCalls.add(it.sequence); byteArrayOf(1, 2, 3) },
            submitScreenshot = { it.run(); true })
        store.observe(scoped, emptyList())
        store.drainScreenshot()
        val node = com.freedom.core.accessibility.api.AccessibilityNodeSnapshot(
            path = com.freedom.core.accessibility.api.NodePath(emptyList()),
            className = "ExampleView", viewId = "example:id/root", text = null,
            contentDescription = null, bounds = com.freedom.core.accessibility.api.ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = "example", windowId = 1)
        val snapshot = com.freedom.core.accessibility.api.AccessibilityTreeSnapshot(
            window = window, nodes = listOf(node), visitedNodeCount = 1, truncated = false, capturedAtEpochMs = 101L)
        assertTrue(store.recordPageEvidence("ACCOUNT_BROWSE", 7L, faultReason, snapshot, 1L))
        val evidence = JSONObject(RunIncidentEvidenceStore.pageEvidenceFiles(directory).single().readText())
            .getJSONObject("evidence")
        assertEquals("incident-1", evidence.getString("incidentId"))
        assertEquals(1L, evidence.getLong("triggerSequence"))
        assertEquals("POST_TRIGGER", evidence.getString("phase"))
        assertEquals("INCIDENT_TRIGGER_CAPTURED", evidence.getString("screenshotStatus"))
        assertTrue(store.recordPageEvidence("ACCOUNT_BROWSE", 8L, "WRONG_GENERATION", snapshot, 1L))
        val unmatched = RunIncidentEvidenceStore.pageEvidenceFiles(directory).map {
            JSONObject(it.readText()).getJSONObject("evidence")
        }.single { it.isNull("incidentId") }
        assertEquals("LAST_KNOWN", unmatched.getString("phase"))
        val key = requireNotNull(policy.transactionKey(scoped))
        val terminal = input.copy(level = RunLogLevel.INFO, result = "DETAIL_CONFIRMED",
            reason = "DETAIL_CONFIRMED").toEvent("run", 2L, 102L, 2L)
        assertNull(policy.outcome(terminal.copy(requestGeneration = 8L), key))
        assertEquals(com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome.RESOLVED,
            policy.outcome(terminal, key))
        store.observe(terminal, emptyList())
        val bad = input.copy(traceId = "browse-card:7:stale", requestId = "browse-card:7:stale")
            .toEvent("run", 3L, 103L, 3L)
        store.observe(bad, emptyList())
        store.drainScreenshot()
        assertEquals(listOf(1L), captureCalls)
        assertEquals("TRIGGER_WINDOW_NOT_CURRENT", captureStatus(directory, 3L).getString("reason"))
        store.finish()
        store.writeNodeEvidenceStatuses(emptyMap())
        assertEquals("TRIGGER_WINDOW_NOT_CURRENT", JSONObject(File(directory,
            "incidents/incident-3/node_tree_status.json").readText()).getString("reason"))
        assertEquals(1L, store.stats.resolved)
        if (faultResult == "CONTINUATION_FAILED") {
            File(directory, "events.jsonl").writeText(
                listOf(scoped, terminal, bad).joinToString("\n", transform = RunDiagnosticEventJsonCodec::encode) + "\n")
            RunIncidentAiExport.writeSealedRun(directory, directory.name, 100L, 200L, "ACCOUNT_BROWSE", "STOPPED")
            val sealed = JSONObject(File(directory, "incidents/incident-1/evidence.json").readText())
            assertEquals("CAPTURED", sealed.getJSONObject("screenshot").getString("status"))
            assertTrue(File(directory, "ai_evidence/manifest.json").isFile)
            assertTrue(File(directory, "ai_evidence/incident_index.jsonl").readText().contains("incident-1"))
        }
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
                expectedBytes = recovered.sizeBytes, onVerified = { verified = true }) { it(emptySet()) }
        }
        assertTrue(rejected.exceptionOrNull() is SessionSampleArchiveManager.ExportReadbackMismatch)
        assertFalse(verified)
        assertTrue(File(samples, "first.zip").isFile)
        assertTrue(archive.isFile)
        SessionSampleArchiveManager.cleanupAfterVerifiedExport(
            recovered.receipt, target.inputStream(), samples, runs,
            expectedBytes = recovered.sizeBytes, onVerified = { verified = true }) { it(emptySet()) }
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
            }, onVerified = { order += "verified" }) {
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


class RunEventRollingStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun nearbyCyclesRequireOrderedProofAndYieldCapacityOnlyToOriginalTasks() {
        val directory = temp.newFolder()
        val store = RunEventRollingStore(directory, normalLimit = 32_000L, segmentLimit = 4_000L)
        val projection = RunBusinessCycleEvidence()
        val nearby = "NEARBY_BROWSE"
        val browse = "ACCOUNT_BROWSE"
        val privateTask = "AI_REPLY_PRIVATE_MESSAGES"
        val greetingTask = "AI_REPLY_RECEIVED_GREETINGS"
        var sequence = 0L
        val lane = RunEventRollingStore.Lane.NORMAL
        fun fact(step: BusinessCycleBoundary, task: String, generation: Long,
                 componentOverride: String? = null): RunDiagnosticEvent {
            val main = if (task == nearby || task == browse) task else "AI_REPLY"
            val owner = componentOverride ?: when {
                step.name.startsWith("MAIN_") -> "RunSessionCoordinator"
                task == nearby -> "NearbyBrowseRuntime"
                task == browse -> "AccountBrowseRuntime"
                else -> "AiReplyObservationRuntime"
            }
            val event = requireNotNull(projection.observe(step.input(main, task, generation, owner, "proof")))
                .toEvent("run", ++sequence, sequence, sequence)
            projection.noteBoundaryEvent(event)
            return event
        }
        fun write(row: RunDiagnosticEvent, width: Int = 1440): RunEventRollingStore.AppendResult {
            val raw = RunDiagnosticEventJsonCodec.encode(row)
            val padded = RunDiagnosticEventJsonCodec.encode(row.copy(message = row.message + "x".repeat((width - raw.length).coerceAtLeast(0))))
            val result = store.append(lane, padded, row)
            assertTrue(RunEventRollingStore.sources(directory).filter { it.name.startsWith("normal-") }
                .sumOf { it.length() } <= 32_000L)
            return result
        }
        fun emit(step: BusinessCycleBoundary, task: String, generation: Long) = write(fact(step, task, generation))
        fun slot(main: String) = RunEventRollingStore.sources(directory)
            .singleOrNull { it.name == "normal-latest-$main.jsonl" }
        emit(BusinessCycleBoundary.MAIN_READY, nearby, 1L)
        val steps = listOf(BusinessCycleBoundary.NEARBY_STARTED, BusinessCycleBoundary.NEARBY_USER_CLICK_COMPLETED,
            BusinessCycleBoundary.NEARBY_DYNAMIC_BOTTOM, BusinessCycleBoundary.NEARBY_BACK_ADMITTED,
            BusinessCycleBoundary.NEARBY_RETURN_CONFIRMED)
        val opening = fact(steps.first(), nearby, 1L)
        write(opening)
        assertEquals(opening.eventId, projection.capture("run", nearby, 1L).startEventId)
        val nearFault = RunDiagnosticInput("NEARBY_ACTION_OUTCOME_UNKNOWN", RunLogLevel.WARN, RunLogCategory.NAVIGATION,
            "NearbyBrowseRuntime", "unknown", taskId = nearby, requestGeneration = 1L,
            cycleOrigin = projection.capture("run", nearby, 1L)).toEvent("run", ++sequence, sequence, sequence)
        val before = store.cycleBefore(nearFault)
        assertEquals(opening.eventId, before.rootEventId)
        assertNull(store.cycleBefore(nearFault.copy(taskId = browse)).rootEventId)
        val valid = listOf(opening) + steps.drop(1).map { fact(it, nearby, 1L).also { row -> write(row) } }
        assertTrue(RunEventRollingStore.confirmedCycleRows(valid))
        assertFalse(RunEventRollingStore.confirmedCycleRows(valid.filterNot { it.result == "NEARBY_DYNAMIC_BOTTOM" }))
        assertFalse(RunEventRollingStore.confirmedCycleRows(valid.filterNot { it.result == "NEARBY_BACK_ADMITTED" }))
        assertFalse(RunEventRollingStore.confirmedCycleRows(valid.dropLast(1)))
        assertFalse(RunEventRollingStore.confirmedCycleRows(valid.dropLast(1) + valid.last().copy(traceId = "business-cycle:1:999")))
        assertFalse(RunEventRollingStore.confirmedCycleRows(valid.dropLast(1) + valid.last().copy(component = "AccountBrowseRuntime")))
        val previous = requireNotNull(slot(nearby)).readText()
        assertEquals("UNBOUND", fact(steps.first(), nearby, 1L, "AccountBrowseRuntime").currentState)
        assertEquals("UNBOUND", fact(steps.first(), nearby, 9L).currentState)
        for (missing in listOf(BusinessCycleBoundary.NEARBY_BACK_ADMITTED,
            BusinessCycleBoundary.NEARBY_DYNAMIC_BOTTOM, BusinessCycleBoundary.NEARBY_RETURN_CONFIRMED)) {
            steps.filterNot { it == missing }.forEach { emit(it, nearby, 1L) }
            assertEquals(previous, slot(nearby)?.readText())
        }
        steps.dropLast(1).forEach { emit(it, nearby, 1L) }
        val openCandidate = RunEventRollingStore.sources(directory)
            .filter { it.name.matches(Regex("normal-[0-9]+\\.jsonl")) }
            .maxBy { it.name.removePrefix("normal-").removeSuffix(".jsonl").toLong() }
        openCandidate.appendText("incomplete payload")
        val failed = emit(steps.last(), nearby, 1L)
        assertTrue(failed.cyclePublishFailed)
        assertEquals(previous, slot(nearby)?.readText())
        openCandidate.writeText(openCandidate.readText().replaceFirst("incomplete payload", ""))

        emit(BusinessCycleBoundary.MAIN_READY, browse, 2L)
        listOf(BusinessCycleBoundary.BROWSE_STARTED, BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED,
            BusinessCycleBoundary.BROWSE_IMAGE_VERIFIED, BusinessCycleBoundary.BROWSE_BACK_ADMITTED,
            BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED).forEach { emit(it, browse, 2L) }
        val retainedBrowse = requireNotNull(slot(browse)).readText()
        emit(BusinessCycleBoundary.MAIN_READY, privateTask, 3L)
        fun writeAi(generation: Long, width: Int = 1440) = listOf(
            write(fact(BusinessCycleBoundary.PRIVATE_STARTED, privateTask, generation), width),
            write(fact(BusinessCycleBoundary.PRIVATE_HANDOFF, greetingTask, generation), width),
            write(fact(BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, privateTask, generation), width)
        )
        val ai = writeAi(3L)
        assertEquals("AI_REPLY", ai.last().publishedMainTask)
        assertEquals(previous, slot(nearby)?.readText())
        emit(BusinessCycleBoundary.MAIN_READY, nearby, 4L)
        val refusedNearby = steps.map { write(fact(it, nearby, 4L), 1500) }
        assertTrue(refusedNearby.any { it.status == RunEventRollingStore.Status.BUDGET_REJECTED })
        assertEquals(0L, refusedNearby.sumOf { it.nearbyPressureEvictedRecords })
        assertEquals(previous, slot(nearby)?.readText())
        emit(BusinessCycleBoundary.MAIN_READY, privateTask, 5L)
        val pressure = writeAi(5L, 2300)
        assertEquals(5L, pressure.sumOf { it.nearbyPressureEvictedRecords })
        assertTrue(pressure.sumOf { it.nearbyPressureEvictedBytes } > 0L)
        assertEquals("AI_REPLY", pressure.last().publishedMainTask)
        assertNull(slot(nearby))
        assertEquals(retainedBrowse, slot(browse)?.readText())
        emit(BusinessCycleBoundary.MAIN_READY, nearby, 6L)
        steps.map { if (it == BusinessCycleBoundary.NEARBY_DYNAMIC_BOTTOM)
            BusinessCycleBoundary.NEARBY_DYNAMIC_SKIPPED else it }.forEach { emit(it, nearby, 6L) }
        assertNotNull(slot(nearby))
        RunEventRollingStore.seal(directory) { JSONObject(it).getLong("sequence") }
        assertTrue(RunEventRollingStore.sources(directory).single().readText().contains("NEARBY_RETURN_CONFIRMED"))

        // The original capacity-pressure scenario intentionally fills the protected
        // slots. Verify the new exit facts in an independent store with exactly
        // the same limits and record sizes, not by weakening the capacity guard.
        val sampledDirectory = temp.newFolder()
        val sampledStore = RunEventRollingStore(sampledDirectory, normalLimit = 32_000L, segmentLimit = 4_000L)
        val sampledProjection = RunBusinessCycleEvidence()
        fun sampledFact(step: BusinessCycleBoundary, generation: Long): RunDiagnosticEvent {
            val owner = if (step == BusinessCycleBoundary.MAIN_READY) "RunSessionCoordinator" else "NearbyBrowseRuntime"
            val event = requireNotNull(sampledProjection.observe(step.input(nearby, nearby, generation, owner, "proof")))
                .toEvent("sampled-run", ++sequence, sequence, sequence)
            sampledProjection.noteBoundaryEvent(event)
            return event
        }
        fun writeSampled(row: RunDiagnosticEvent): RunEventRollingStore.AppendResult {
            val raw = RunDiagnosticEventJsonCodec.encode(row)
            val padded = RunDiagnosticEventJsonCodec.encode(row.copy(message = row.message + "x".repeat((1440 - raw.length).coerceAtLeast(0))))
            val result = sampledStore.append(lane, padded, row)
            assertEquals(RunEventRollingStore.Status.WRITTEN, result.status)
            assertTrue(RunEventRollingStore.sources(sampledDirectory).filter { it.name.startsWith("normal-") }
                .sumOf { it.length() } <= 32_000L)
            return result
        }
        for ((index, ending) in listOf(BusinessCycleBoundary.NEARBY_DYNAMIC_SAMPLE_COMPLETED,
            BusinessCycleBoundary.NEARBY_DYNAMIC_SCROLL_END).withIndex()) {
            val generation = 1L + index
            writeSampled(sampledFact(BusinessCycleBoundary.MAIN_READY, generation))
            val sampled = steps.map { if (it == BusinessCycleBoundary.NEARBY_DYNAMIC_BOTTOM) ending else it }
                .map { sampledFact(it, generation) }
            val results = sampled.map(::writeSampled)
            assertTrue(RunEventRollingStore.confirmedCycleRows(sampled))
            assertFalse(RunEventRollingStore.confirmedCycleRows(sampled.filterNot { it.result == ending.name }))
            assertEquals(nearby, results.last().publishedMainTask)
            assertEquals(if (index == 0) 0L else 5L, results.last().replacedCycleRecords)
            val published = RunEventRollingStore.sources(sampledDirectory)
                .single { it.name == "normal-latest-$nearby.jsonl" }
            assertTrue(published.readText().contains(ending.name))
            assertFalse(published.readText().contains(BusinessCycleBoundary.NEARBY_DYNAMIC_BOTTOM.name))
            assertTrue(requireNotNull(sampledStore.publishedCycle(sampled.last())).rows.any { it.result == ending.name })
        }
    }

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


class AndroidActivityWindowDiagnosticTest {
    private fun event(
        eventType: String = "TYPE_WINDOW_STATE_CHANGED",
        source: String? = "com.immomo.momo",
        clazz: String? = "com.immomo.momo.maintab.MaintabActivity",
        accepted: Boolean = true,
        running: Boolean = true,
        mode: RunMode? = RunMode.AI_REPLY
    ) = formatActivityWindowCallbackDiagnostic(
        eventTypeName = eventType,
        eventPackage = source,
        targetPackage = "com.immomo.momo",
        eventClassName = clazz,
        windowId = 116,
        callbackAccepted = accepted,
        runRequested = running,
        mode = mode,
        runGeneration = 5L,
        windowGeneration = 2L,
        sequence = 1L
    )

    @Test
    fun targetWindowStateEventIsAnEvidenceCandidateNotReadiness() {
        val log = event()
        assertTrue(log.contains("stage=SERVICE_CALLBACK"))
        assertTrue(log.contains("sourcePackage=TARGET"))
        assertTrue(log.contains("eventClass=com.immomo.momo.maintab.MaintabActivity"))
        assertTrue(log.contains("pipelineEligible=true"))
        assertTrue(log.contains("rejectReason=FORWARDED_ACTIVITY_CANDIDATE"))
        assertFalse(log.contains("RECOVERY_EXECUTION_READY"))
    }

    @Test
    fun foreignWindowCallbackDoesNotLeakSourcePackageOrActivityClass() {
        val log = event(source = "com.private.other.app",
            clazz = null, accepted = false)
        assertTrue(log.contains("sourcePackage=OTHER"))
        assertTrue(log.contains("pipelineEligible=false"))
        assertTrue(log.contains("rejectReason=CALLBACK_FILTER_REJECTED"))
        assertFalse(log.contains("com.private.other.app"))
    }

    @Test
    fun missingRunOrClassProofHasDistinctReason() {
        assertTrue(event(running = false).contains("rejectReason=RUN_NOT_REQUESTED"))
        assertTrue(event(mode = null).contains("rejectReason=MODE_UNAVAILABLE"))
        assertTrue(event(clazz = "android.widget.FrameLayout")
            .contains("rejectReason=NO_ACTIVITY_CLASS_CANDIDATE"))
        assertTrue(event(eventType = "TYPE_WINDOWS_CHANGED")
            .contains("rejectReason=WINDOW_CHANGE_ONLY"))
    }

    @Test
    fun maliciousClassTextCannotInjectLogLines() {
        val log = event(clazz = "SomeActivity\nprivate message text")
        assertTrue(log.contains("eventClass=UNAVAILABLE_OR_REDACTED"))
        assertFalse(log.contains("private message text"))
        assertFalse(log.contains("\n"))
    }
}

class AndroidMonitorLogPresenterTest {
    @Test
    fun eachPersistedLogKeepsTimestampAndRefreshesExactlyOnceAfterPersistence() {
        val trace = mutableListOf<String>()
        val persisted = mutableListOf<String>()
        val presenter = AndroidMonitorLogPresenter(
            persistLog = { persisted += it; trace += "persist" },
            refreshPresentation = { trace += "refresh" },
            timestamp = { "12:34:56.789" }
        )

        presenter.addLog("测试日志")

        assertEquals(listOf("12:34:56.789  测试日志"), persisted)
        assertEquals(listOf("persist", "refresh"), trace)
    }

    @Test
    fun explicitRefreshDoesNotPersistAnotherLog() {
        val persisted = mutableListOf<String>()
        var refreshCount = 0
        val presenter = AndroidMonitorLogPresenter(
            persistLog = persisted::add,
            refreshPresentation = { refreshCount++ },
            timestamp = { "00:00:00.000" }
        )

        presenter.refresh()

        assertEquals(emptyList<String>(), persisted)
        assertEquals(1, refreshCount)
    }
}

class ScreenshotCaptureThrottleTest {
    @Test
    fun computesDelayForAQueuedCaptureInsteadOfDroppingItImmediately() {
        var now = 10_000L
        val throttle = ScreenshotCaptureThrottle(1_100L) { now }

        assertTrue(throttle.tryAcquire())
        now += 400L
        assertEquals(700L, throttle.retryDelayMillis())
        now += 750L
        assertEquals(100L, throttle.retryDelayMillis()) // still in flight
        throttle.complete()
        assertEquals(1L, throttle.retryDelayMillis())
        assertTrue(throttle.tryAcquire())
        throttle.complete()
    }

    @Test
    fun preventsParallelAndTooFrequentScreenshotRequests() {
        var now = 5_000L
        val throttle = ScreenshotCaptureThrottle(1_100L) { now }

        assertTrue(throttle.tryAcquire())
        assertFalse(throttle.tryAcquire()) // request is still in flight
        throttle.complete()
        assertFalse(throttle.tryAcquire()) // minimum interval has not elapsed

        now += 1_100L
        assertTrue(throttle.tryAcquire())
        throttle.complete()
    }
}

class AiModelFailureDiagnosticsTest {
    private val secret = "sk-secret-never-log"
    private val privateText = "PRIVATE_CHAT_NEVER_LOG"
    private val consent = AiModelCloudConsent { true }
    private fun config(deepSeek: Boolean) = AiModelConfiguration(
        provider = if (deepSeek) AiModelServiceProvider.DEEPSEEK else AiModelServiceProvider.OPENAI,
        apiBaseUrl = "https://example.com/v1", modelName = "configured-model", apiKey = secret)
    private fun transport(deepSeek: Boolean, factory: AiHttpConnectionFactory): AiModelTransport =
        if (deepSeek) DeepSeekAiModelTransport(config(true), factory)
        else OpenAiCompatibleAiModelTransport(config(false), factory)
    private fun request() = AiModelRequest("private system", listOf(AiModelMessage(AiModelMessage.Role.USER, privateText)), requestId = "request-1")
    private fun diagnostics(deepSeek: Boolean, factory: AiHttpConnectionFactory): AiModelCallDiagnostics {
        val provider = TransportBackedAiModelProvider("test", "configured-model", transport(deepSeek, factory), consent)
        val context = ConversationContext("contact", "conversation", request().conversation, 1, 0, 0, true)
        val result = AiReplyDecisionEngine(provider, consent).decide(AiReplyDecisionInput(context, true, requestId = "request-1"))
        assertTrue(result is AiReplyEvaluation.Execution)
        val execution = result as AiReplyEvaluation.Execution
        assertEquals(AiReplyExecutionStatus.MODEL_CALL_FAILED, execution.status)
        assertEquals("MODEL_CALL_FAILED", execution.status.reasonCode)
        return execution.callDiagnostics!!
    }

    @Test fun httpRejectionsRetainExactStatusAndExistingRetryClassificationForBothProviders() {
        for (deepSeek in listOf(false, true)) for (status in listOf(400, 401, 403, 408, 429, 500, 503)) {
            val d = diagnostics(deepSeek) { FakeConnection(status, "$secret $privateText") }
            assertEquals(status, d.httpStatus)
            assertEquals(AiModelCallStage.RESPONSE_STATUS, d.stage)
            assertEquals(status in listOf(408, 429, 500, 503), d.retryable)
            assertFalse(d.logFields().contains(secret))
            assertFalse(d.logFields().contains(privateText))
            assertTrue(d.safeCode.startsWith("HTTP_"))
        }
    }

    @Test fun providerErrorTokensHelpDiagnoseUnsupportedParametersWithoutExposingErrorMessage() {
        for (deepSeek in listOf(false, true)) {
            val body = """{"error":{"code":"unsupported_parameter","type":"invalid_request_error","param":"response_format","message":"$secret $privateText"}}"""
            val d = diagnostics(deepSeek) { FakeConnection(400, body) }
            assertEquals("unsupported_parameter", d.providerErrorCode)
            assertEquals("invalid_request_error", d.providerErrorType)
            assertEquals("response_format", d.providerErrorParam)
            assertTrue(d.logFields().contains("providerErrorParam=response_format"))
            assertFalse(d.logFields().contains(secret))
            assertFalse(d.logFields().contains(privateText))
        }
    }

    @Test fun arbitraryProviderErrorFieldsAreRedactedEvenWhenTheyLookLikeTechnicalTokens() {
        for (deepSeek in listOf(false, true)) {
            val body = """{"error":{"code":"$secret","type":"$privateText","param":"$privateText"}}"""
            val d = diagnostics(deepSeek) { FakeConnection(400, body) }
            assertEquals("REDACTED", d.providerErrorCode)
            assertEquals("REDACTED", d.providerErrorType)
            assertEquals("REDACTED", d.providerErrorParam)
            assertFalse(d.logFields().contains(secret))
            assertFalse(d.logFields().contains(privateText))
        }
    }

    @Test fun timeoutAndTlsFailuresRetainUnderlyingTypesAndFailureStage() {
        for (deepSeek in listOf(false, true)) for (cause in listOf(SocketTimeoutException(secret), SSLHandshakeException(privateText))) {
            val d = diagnostics(deepSeek) { FakeConnection(200, "unused", writeFailure = cause) }
            assertEquals(AiModelCallStage.REQUEST_WRITE, d.stage)
            assertNull(d.httpStatus)
            assertTrue(d.causeTypes.contains(cause.javaClass.name))
            assertEquals(if (cause is SocketTimeoutException) "HTTP_TIMEOUT" else "HTTP_TRANSPORT_FAILED", d.safeCode)
            assertEquals(true, d.retryable)
            assertFalse(d.logFields().contains(secret))
            assertFalse(d.logFields().contains(privateText))
        }
    }

    @Test fun connectionFactoryFailureIsRecordedBeforeAConnectionExists() {
        for (deepSeek in listOf(false, true)) {
            val d = diagnostics(deepSeek) { throw UnknownHostException("$secret $privateText") }
            assertEquals(AiModelCallStage.CONNECTION_OPEN, d.stage)
            assertTrue(d.causeTypes.contains(UnknownHostException::class.java.name))
            assertNull(d.httpStatus)
            assertFalse(d.logFields().contains(secret))
        }
    }

    @Test fun malformedAndMissingChoicesResponsesAreDistinguishedFromHttpRejection() {
        for (deepSeek in listOf(false, true)) for (body in listOf("not json $privateText", "{}")) {
            val d = diagnostics(deepSeek) { FakeConnection(200, body) }
            assertEquals(200, d.httpStatus)
            assertEquals(AiModelCallStage.RESPONSE_PARSE, d.stage)
            assertEquals(if (body == "{}") "HTTP_RESPONSE_MISSING_CHOICES" else "HTTP_TRANSPORT_FAILED", d.safeCode)
            assertFalse(d.logFields().contains(privateText))
        }
    }

    @Test fun readFailureRetainsSuccessfulHttpStatusAndReadStage() {
        for (deepSeek in listOf(false, true)) {
            val d = diagnostics(deepSeek) { FakeConnection(200, "unused", readFailure = SocketTimeoutException(secret)) }
            assertEquals(200, d.httpStatus)
            assertEquals(AiModelCallStage.RESPONSE_READ, d.stage)
            assertEquals("HTTP_TIMEOUT", d.safeCode)
        }
    }

    @Test fun preparationFailureIsRecordedWithoutOpeningConnection() {
        val broken = OpenAiCompatibleAiModelTransport(config(false).copy(apiKey = "")) { error("must not connect") }
        val d = AiModelCallDiagnostics.from(broken.execute(request()).exceptionOrNull()!!)
        assertEquals("AI_MODEL_NOT_CONFIGURED", d.safeCode)
        assertEquals(AiModelCallStage.CONFIGURATION, d.stage)
        assertNull(d.httpStatus)
    }

    @Test fun emptyProviderOutputHasAnExplicitSafeCode() {
        val d = diagnostics(false) { FakeConnection(200, """{"choices":[{"message":{"content":""}}]}""") }
        assertEquals("EMPTY_MODEL_OUTPUT", d.safeCode)
        assertEquals("BLANK", d.responseContentState)
        assertEquals(true, d.retryable)
        assertFalse(d.logFields().contains(privateText))
    }

    @Test fun deepSeekEmptyResponseRetainsStatusShapeFinishReasonAndTokenCounts() {
        val response = """{"choices":[{"message":{"content":""},"finish_reason":"stop"}],"usage":{"prompt_tokens":31,"completion_tokens":0}}"""
        val d = diagnostics(true) { FakeConnection(200, response) }
        assertEquals("EMPTY_MODEL_OUTPUT", d.safeCode)
        assertEquals(AiModelCallStage.RESPONSE_PARSE, d.stage)
        assertEquals(200, d.httpStatus)
        assertEquals("BLANK", d.responseContentState)
        assertEquals("stop", d.responseFinishReason)
        assertEquals(31, d.responseInputTokens)
        assertEquals(0, d.responseOutputTokens)
        assertEquals(true, d.retryable)
        assertTrue(d.logFields().contains("finishReason=stop"))
        assertFalse(d.logFields().contains(privateText))
    }

    @Test fun deepSeekMissingOrNullContentIsDiagnosedButInvalidTypeAndLengthDoNotRetry() {
        for ((content, expected) in listOf(
            "" to "ABSENT",
            "\"content\":null," to "NULL",
            "\"content\":{\"private\":\"$privateText\"}," to "NON_STRING"
        )) {
            val response = """{"choices":[{"message":{$content"role":"assistant"},"finish_reason":"stop"}]}"""
            val d = diagnostics(true) { FakeConnection(200, response) }
            assertEquals("EMPTY_MODEL_OUTPUT", d.safeCode)
            assertEquals(expected, d.responseContentState)
            assertEquals(expected != "NON_STRING", d.retryable)
            assertFalse(d.logFields().contains(privateText))
        }
        val truncated = diagnostics(true) { FakeConnection(200, """{"choices":[{"message":{"content":""},"finish_reason":"length"}]}""") }
        assertEquals(false, truncated.retryable)
        assertEquals("length", truncated.responseFinishReason)
    }

    @Test fun unrecognizedProviderFinishReasonIsRedacted() {
        val body = """{"choices":[{"message":{"content":""},"finish_reason":"$secret $privateText"}]}"""
        val d = diagnostics(true) { FakeConnection(200, body) }
        assertEquals("REDACTED", d.responseFinishReason)
        assertFalse(d.logFields().contains(secret))
        assertFalse(d.logFields().contains(privateText))
    }


    @Test fun deepSeekHttp200ContentAndFinishReasonMatrixKeepsSafeDiagnostics() {
        data class EmptyCase(val message: String, val finish: String?, val state: String, val retry: Boolean)
        val cases = listOf(
            EmptyCase("""{"content":""}""", "stop", "BLANK", true),
            EmptyCase("""{"content":"   "}""", "stop", "BLANK", true),
            EmptyCase("""{"content":null}""", "stop", "NULL", true),
            EmptyCase("{}", null, "ABSENT", true),
            EmptyCase("""{"content":{"private":"$privateText"}}""", "stop", "NON_STRING", false),
            EmptyCase("""{"content":""}""", "length", "BLANK", false),
            EmptyCase("""{"content":null}""", "content_filter", "NULL", false),
            EmptyCase("""{"content":""}""", "tool_calls", "BLANK", false)
        )
        for (case in cases) {
            val finishField = case.finish?.let { ",\"finish_reason\":\"$it\"" } ?: ""
            val body = """{"choices":[{"message":${case.message}$finishField}],"usage":{"prompt_tokens":953,"completion_tokens":3}}"""
            val d = diagnostics(true) { FakeConnection(200, body) }
            assertEquals(case.state, d.responseContentState)
            assertEquals(case.retry, d.retryable)
            assertEquals(case.finish, d.responseFinishReason)
            assertEquals("EMPTY_MODEL_OUTPUT", d.safeCode)
            assertEquals(200, d.httpStatus)
            assertEquals(AiModelCallStage.RESPONSE_PARSE, d.stage)
            assertEquals(953, d.responseInputTokens)
            assertEquals(3, d.responseOutputTokens)
            assertFalse(d.logFields().contains(privateText))
            assertFalse(d.logFields().contains(secret))
        }
    }

    @Test fun openAiHttp200BlankAndNullAreNotBusinessWaitsAndPreserveRetryability() {
        for ((content, expectedState) in listOf("\"\"" to "BLANK", "null" to "NULL")) {
            for (finish in listOf("stop", "length")) {
                val body = """{"choices":[{"message":{"content":$content},"finish_reason":"$finish"}]}"""
                val d = diagnostics(false) { FakeConnection(200, body) }
                assertEquals("EMPTY_MODEL_OUTPUT", d.safeCode)
                assertEquals(expectedState, d.responseContentState)
                assertEquals(finish == "stop", d.retryable)
                assertEquals(finish, d.responseFinishReason)
                assertEquals(AiModelCallStage.MODEL_CALL, d.stage)
                assertFalse(d.logFields().contains(privateText))
            }
        }
    }

    @Test fun realHttp200BlankThenNullThenValidJsonUsesFinalDeepSeekCompatibilityOnly() {
        val blank = """{"choices":[{"message":{"content":"  "},"finish_reason":"stop"}],"usage":{"prompt_tokens":953,"completion_tokens":3}}"""
        val missing = """{"choices":[{"message":{"content":null},"finish_reason":"stop"}],"usage":{"prompt_tokens":953,"completion_tokens":3}}"""
        val valid = """{"choices":[{"message":{"content":"{\"action\":\"REPLY\",\"reason\":\"READY\",\"draft\":\"你好\"}"},"finish_reason":"stop"}]}"""
        // The third response is a canary: exhausting the one retry must never request it.
        // Also exercise valid structured recovery separately from both empty response shapes.
        for ((responses, expectedText) in listOf(
            listOf(blank, missing, valid) to "？？？",
            listOf(blank, valid) to "你好",
            listOf(missing, valid) to "你好"
        )) {
            val fixture = EmptyHttpRecoveryFixture(responses)
            fun assertNoInputOrSendBeforeModelResolution() {
                assertEquals(0, fixture.sendCount)
                assertEquals(0, fixture.writeCount)
            }
            assertTrue(fixture.coordinator.generateVisibleDraft(fixture.batch, fixture.snapshot))
            assertEquals(1, fixture.requests.size)
            assertNoInputOrSendBeforeModelResolution()
            assertEquals(listOf(2_500L), fixture.delays)
            fixture.step()
            assertEquals(2, fixture.requests.size)
            assertNoInputOrSendBeforeModelResolution()
            fixture.drain()
            val bodies = fixture.requests.map { it.requestBody.toString("UTF-8") }
            assertEquals(2, bodies.size)
            assertTrue(bodies.all { it.contains("\"type\":\"json_object\"") })
            assertTrue(bodies.none { it.contains("只输出最终回复文字") })
            assertFalse(fixture.delays.contains(6_000L))
            assertEquals(listOf(expectedText), fixture.sentTexts)
            assertTrue(fixture.coordinator.isSendConfirmationPending)
            assertTrue(fixture.coordinator.isConversationReturnBlocked)
            assertFalse(fixture.coordinator.generateVisibleDraft(fixture.batch, fixture.snapshot))
            assertEquals(2, fixture.requests.size)
            assertEquals(1, fixture.sendCount)
            assertEquals(if (expectedText == "？？？") 2 else 1,
                fixture.logs.count { it.startsWith("AI 模型调用失败：") })
            if (responses.first() == blank) assertTrue(fixture.logs.any { it.contains("responseContentState=BLANK") })
            if (responses.contains(missing)) assertTrue(fixture.logs.any { it.contains("responseContentState=NULL") })
            assertTrue(fixture.logs.any { it.contains("responseMode=SIMPLE_JSON") })
            assertTrue(fixture.logs.none { it.contains("responseMode=PLAIN_TEXT") })
            assertFalse(fixture.logs.joinToString("\n").contains(privateText))
            assertFalse(fixture.logs.joinToString("\n").contains(secret))

            val confirmed = ChatMessage("fresh-outgoing", ChatMessageDirection.OUTGOING,
                ChatMessageType.TEXT, expectedText, ScreenRect(0, 10, 100, 30),
                DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
            val after = fixture.batch.copy(messages = listOf(confirmed), capturedAtMillis = 101L)
            assertEquals(SendConfirmationResult.CONFIRMED, fixture.coordinator.confirmSendResult(after, fixture.snapshot))
            assertFalse(fixture.coordinator.isConversationReturnBlocked)
            assertEquals(1, fixture.sendCount)
        }
    }

    @Test fun reasoningOnlyThenStructuredPhoneDraftUsesConservativeFallback() {
        val empty = """{"choices":[{"message":{"content":"","reasoning_content":"$privateText"},"finish_reason":"stop"}]}"""
        val unsafe = """{"choices":[{"message":{"content":"{\"action\":\"REPLY\",\"reason\":\"READY\",\"reasonDetail\":\"测试\",\"draft\":\"电话13800138000\"}"},"finish_reason":"stop"}]}"""
        // An empty retry ending in a locally rejected phone draft is a no-send decision.
        // An empty retry ending in another empty response retains the conservative fallback.
        for ((responses, rejected) in listOf(
            listOf(empty, unsafe) to true,
            listOf(empty, empty) to false
        )) {
            val fixture = EmptyHttpRecoveryFixture(responses)
            assertTrue(fixture.coordinator.generateVisibleDraft(fixture.batch, fixture.snapshot))
            assertEquals(0, fixture.writeCount)
            assertEquals(0, fixture.sendCount)
            fixture.drain()
            assertEquals(2, fixture.requests.size)
            assertEquals(listOf(2_500L), fixture.delays.filter { it in listOf(2_500L, 6_000L) })
            assertTrue(fixture.logs.none { it.contains("13800138000") })
            assertEquals("", fixture.text)
            if (rejected) {
                assertTrue(fixture.logs.any { it.contains("action=WAIT") })
                assertTrue(fixture.logs.none { it.startsWith("AI 本地保守策略：") })
                assertEquals(0, fixture.writeCount)
                assertEquals(0, fixture.sendCount)
                assertTrue(fixture.sentTexts.isEmpty())
                assertFalse(fixture.coordinator.isSendConfirmationPending)
            } else {
                assertEquals(listOf("？？？"), fixture.sentTexts)
                assertEquals(1, fixture.sendCount)
                assertTrue(fixture.coordinator.isSendConfirmationPending)
                assertTrue(fixture.logs.any { it.startsWith("AI 本地保守策略：") })
            }
            assertTrue(fixture.logs.any { it.contains("responseContentState=BLANK") &&
                it.contains("reasoningContentState=PRESENT") && it.contains("finishReason=stop") })
            assertFalse(fixture.logs.any { it.contains(privateText) })
        }
    }

    @Test fun realHttp200ThreeEmptyResponsesUseConservativeFallbackAndAwaitConfirmation() {
        val blank = """{"choices":[{"message":{"content":""},"finish_reason":"stop"}]}"""
        val fixture = EmptyHttpRecoveryFixture(listOf(blank, blank, blank))
        assertTrue(fixture.coordinator.generateVisibleDraft(fixture.batch, fixture.snapshot))
        assertEquals(1, fixture.requests.size)
        assertEquals(0, fixture.writeCount)
        assertEquals(0, fixture.sendCount)
        fixture.drain()
        assertEquals(2, fixture.requests.size)
        assertEquals(listOf(2_500L), fixture.delays.filter { it in listOf(2_500L, 6_000L) })
        assertEquals("", fixture.text)
        assertEquals(listOf("？？？"), fixture.sentTexts)
        assertEquals(3, fixture.writeCount)
        assertEquals(listOf("？", "？？", "？？？"), fixture.writtenPrefixes)
        assertEquals(1, fixture.sendCount)
        assertTrue(fixture.coordinator.isSendConfirmationPending)
        assertFalse(fixture.coordinator.isPending)
        assertTrue(fixture.coordinator.isConversationReturnBlocked)
        assertEquals(1, fixture.logs.count { it.startsWith("AI 模型空输出有限恢复：") })
        assertEquals(2, fixture.logs.count { it.startsWith("AI 模型调用失败：") })
        assertTrue(fixture.logs.any { it.startsWith("AI 本地保守策略：") })
        assertFalse(fixture.logs.joinToString("\n").contains(privateText))
    }

    @Test fun coordinatorLogsCorrelatedTechnicalFailureAndNeverAttemptsInput() {
        val logs = mutableListOf<String>()
        val window = WindowRef("pkg", "activity", 7, 21)
        val snapshot = ChatPageSnapshot("pkg", "activity", ChatPageKind.CHAT_DETAIL_CANDIDATE,
            10, 1, 1, 1, 1, false, NodeTarget(window, NodePath(listOf(1))),
            NodeTarget(window, NodePath(listOf(2))), chatTitleText = "与测试对话", windowGeneration = 7)
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS,
            "pkg|21|7|conversation=${snapshot.conversationIdentityKey()}",
            listOf(ChatMessage("id", ChatMessageDirection.INCOMING, ChatMessageType.TEXT, privateText,
                ScreenRect(0, 10, 100, 30), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)),
            1, 1, false, 1L, completeTailRowBounds = ScreenRect(0, 10, 100, 30))
        var now = 100L
        val fixedId = java.util.UUID.fromString("01234567-89ab-4cde-8f01-a13900000000")
        val observedRequestIds = mutableListOf<String>()
        val coordinator = AiReplyDraftCoordinator(
            configurationRepository = object : AiModelConfigurationRepository {
                override fun load() = config(false)
                override fun save(configuration: AiModelConfiguration) = Unit
                override fun clearApiKey() = Unit
            }, cloudConsent = consent,
            personalizationRepository = object : AiReplyPersonalizationRepository {
                override fun load() = AiReplyPersonalization()
                override fun save(personalization: AiReplyPersonalization) = Unit
            }, inputPort = object : ChatDraftInputPort {
                override fun writeDraft(target: ChatDraftInputTarget, expectedText: String, text: String): ChatDraftInputResult = error("must not write")
                override fun verifyDraft(target: ChatDraftInputTarget, text: String): ChatDraftInputResult {
                    assertEquals("Only the fresh empty composer check is expected before the model call", "", text)
                    return ChatDraftInputResult(ChatDraftInputStatus.VERIFIED)
                }
            }, scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = error("must not schedule input")
            }, isAiReplyActive = { true }, onLog = { logs.add(it) },
            createGateway = { EngineBackedAiDecisionGateway(
                TransportBackedAiModelProvider("test", "configured-model", transport(false) {
                    now += 234L
                    FakeConnection(401, "$secret $privateText")
                }, consent),
                consent
            ).let { gateway ->
                object : AiDecisionGateway {
                    override fun decide(request: ModelDecisionRequest): ModelDecisionOutcome {
                        observedRequestIds.add(request.requestId)
                        return gateway.decide(request)
                    }
                }
            } }, backgroundExecutor = Executor { it.run() }, nowMillis = { now }, requestIdFactory = { fixedId })
        val accepted = coordinator.generateVisibleDraft(batch, snapshot)
        assertTrue(logs.joinToString("\n"), accepted)
        val log = logs.single { it.startsWith("AI 模型调用失败：") }
        assertTrue(log.contains("provider=OPENAI"))
        assertTrue(log.contains("modelHash="))
        assertFalse(log.contains("model=configured-model"))
        assertTrue(log.contains("elapsedMs=234"))
        assertTrue(log.contains("httpStatus=401"))
        assertTrue(log.contains("safeCode=HTTP_401_UNAUTHORIZED"))
        val requestId = log.substringAfter("requestId=").substringBefore("；")
        val expectedRequestId = observedRequestIds.single()
        assertEquals(fixedId.toString(), expectedRequestId)
        assertEquals(expectedRequestId, java.util.UUID.fromString(expectedRequestId).toString())
        assertEquals("Generated trace UUID must not be redacted", expectedRequestId, requestId)
        val executionLog = logs.single { it.startsWith("AI 程序执行状态：") }
        assertTrue(executionLog.contains("requestId=$requestId"))
        assertTrue(executionLog.contains("executionState=MODEL_CALL_FAILED"))
        assertFalse(logs.any { it.startsWith("AI 模型决策详情：") })
        assertFalse(logs.joinToString().contains("模型未提供详细解释"))
        assertFalse(logs.joinToString().contains(secret))
        assertFalse(logs.joinToString().contains(privateText))
        assertFalse(coordinator.isPending)
    }


    private inner class EmptyHttpRecoveryFixture(responseBodies: List<String>) {
        private val pendingBodies = java.util.ArrayDeque(responseBodies)
        val requests = mutableListOf<FakeConnection>()
        val delays = mutableListOf<Long>()
        val logs = mutableListOf<String>()
        val sentTexts = mutableListOf<String>()
        private val tasks = mutableListOf<() -> Unit>()
        var text = ""
        var writeCount = 0
        val writtenPrefixes = mutableListOf<String>()
        val sendCount: Int get() = sentTexts.size
        private val window = WindowRef("pkg", "activity", 7, 21)
        val snapshot = ChatPageSnapshot("pkg", "activity", ChatPageKind.CHAT_DETAIL_CANDIDATE,
            10, 1, 1, 1, 1, false, NodeTarget(window, NodePath(listOf(1))),
            NodeTarget(window, NodePath(listOf(2))), chatTitleText = "与测试对话", windowGeneration = 7)
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS,
            "pkg|21|7|conversation=${snapshot.conversationIdentityKey()}",
            listOf(ChatMessage("incoming", ChatMessageDirection.INCOMING, ChatMessageType.TEXT, privateText,
                ScreenRect(0, 10, 100, 30), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)),
            1, 1, false, 1L, completeTailRowBounds = ScreenRect(0, 10, 100, 30))
        val coordinator = AiReplyDraftCoordinator(
            configurationRepository = object : AiModelConfigurationRepository {
                override fun load() = config(true)
                override fun save(configuration: AiModelConfiguration) = Unit
                override fun clearApiKey() = Unit
            },
            cloudConsent = consent,
            personalizationRepository = object : AiReplyPersonalizationRepository {
                override fun load() = AiReplyPersonalization()
                override fun save(personalization: AiReplyPersonalization) = Unit
            },
            inputPort = object : ChatDraftInputPort {
                override fun writeDraft(target: ChatDraftInputTarget, expectedText: String, text: String): ChatDraftInputResult {
                    if (this@EmptyHttpRecoveryFixture.text != expectedText) return ChatDraftInputResult(ChatDraftInputStatus.INPUT_NOT_EMPTY)
                    this@EmptyHttpRecoveryFixture.text = text
                    writeCount++
                    writtenPrefixes += text
                    return ChatDraftInputResult(ChatDraftInputStatus.WRITTEN)
                }
                override fun verifyDraft(target: ChatDraftInputTarget, expectedText: String) =
                    ChatDraftInputResult(if (this@EmptyHttpRecoveryFixture.text == expectedText)
                        ChatDraftInputStatus.VERIFIED else ChatDraftInputStatus.TEXT_MISMATCH)
            },
            scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                    delays += delayMillis
                    tasks += task
                    return ScheduledTask { tasks.remove(task) }
                }
            },
            isAiReplyActive = { true },
            onLog = { logs.add(it) },
            createGateway = {
                EngineBackedAiDecisionGateway(
                    TransportBackedAiModelProvider(
                        "deepseek", "configured-model",
                        transport(true) {
                            val connection = FakeConnection(200, pendingBodies.removeFirst())
                            requests += connection
                            connection
                        },
                        consent
                    ),
                    consent
                )
            },
            backgroundExecutor = Executor { it.run() }, nowMillis = { 100L },
            chooseRandomInt = { min, _ -> min },
            sendPort = object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    if (text != expectedText) return ChatDraftInputResult(ChatDraftInputStatus.SEND_PRECONDITION_FAILED)
                    sentTexts += expectedText
                    text = ""
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            }
        )
        fun step() { assertTrue("Expected a scheduled task", tasks.isNotEmpty()); tasks.removeAt(0).invoke() }
        fun drain() {
            var count = 0
            while (tasks.isNotEmpty()) {
                assertTrue("Unexpected scheduling loop", ++count <= 30)
                step()
            }
        }
    }

    private class FakeConnection(private val status: Int, private val body: String,
        private val writeFailure: Exception? = null, private val readFailure: Exception? = null
    ) : HttpURLConnection(URL("https://example.com")) {
        val requestBody = ByteArrayOutputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getOutputStream(): java.io.OutputStream { writeFailure?.let { throw it }; return requestBody }
        override fun getResponseCode() = status
        override fun getInputStream(): java.io.InputStream { readFailure?.let { throw it }; return ByteArrayInputStream(body.toByteArray()) }
        override fun getErrorStream() = ByteArrayInputStream(body.toByteArray())
    }
}

class MomoChatNodeDiagnosticPolicyTest {
    @Test
    fun alternateListviewIsOnlyProbedInsideExactChatActivity() {
        assertTrue(
            MomoChatNodeDiagnosticPolicy.isAlternateMessageListRoot(
                MomoChatPageContract.CHAT_DETAIL_ACTIVITY,
                MomoChatPageContract.MESSAGE_LIST_CLASS_NAME,
                MomoChatNodeDiagnosticPolicy.ALTERNATE_MESSAGE_LIST_VIEW_ID
            )
        )
        assertFalse(
            MomoChatNodeDiagnosticPolicy.isAlternateMessageListRoot(
                "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
                MomoChatPageContract.MESSAGE_LIST_CLASS_NAME,
                MomoChatNodeDiagnosticPolicy.ALTERNATE_MESSAGE_LIST_VIEW_ID
            )
        )
        assertFalse(
            MomoChatNodeDiagnosticPolicy.isAlternateMessageListRoot(
                MomoChatPageContract.CHAT_DETAIL_ACTIVITY,
                "android.view.ViewGroup",
                MomoChatNodeDiagnosticPolicy.ALTERNATE_MESSAGE_LIST_VIEW_ID
            )
        )
    }

    @Test
    fun onlyObservedGreetingMessageContainerIdIsFlaggedAsRowCandidate() {
        assertTrue(
            MomoChatNodeDiagnosticPolicy.isGreetingMessageRowCandidate(
                MomoChatNodeDiagnosticPolicy.GREETING_MESSAGE_ROW_VIEW_ID
            )
        )
        assertFalse(
            MomoChatNodeDiagnosticPolicy.isGreetingMessageRowCandidate(
                "com.immomo.momo:id/message_chat_recycler_view"
            )
        )
    }
}

class MomoReceivedGreetingsAdmissionDiagnosticTest {
    private fun ready() = MomoReceivedGreetingsAdmissionDiagnostic(
        listConfirmed = true,
        listStructureVisible = true,
        windowTargetPresent = true,
        windowCurrent = true,
        sayHiGestureInFlight = false,
        readOnlyStage = "IDLE",
        entrySearchGestureInFlight = false
    )

    @Test fun allReadyHasNoRejectedGateAndSignalsAnAsyncRace() {
        val snapshot = ready()
        assertTrue(snapshot.rejectedGates().isEmpty())
        assertTrue(snapshot.isReadyForCurrentList())
        assertTrue(snapshot.toLogFields().contains("rejectReason=STATE_CHANGED_AFTER_REJECTION"))
    }

    @Test fun reportsEveryIndependentGateWithoutLosingOtherFailures() {
        val snapshot = MomoReceivedGreetingsAdmissionDiagnostic(
            listConfirmed = false,
            listStructureVisible = false,
            windowTargetPresent = false,
            windowCurrent = false,
            sayHiGestureInFlight = true,
            readOnlyStage = "WAITING_PROFILE",
            entrySearchGestureInFlight = true
        )
        assertFalse(snapshot.isReadyForCurrentList())
        assertEquals(
            listOf(
                "LIST_NOT_CONFIRMED", "LIST_STRUCTURE_NOT_VISIBLE", "WINDOW_TARGET_MISSING",
                "WINDOW_NOT_CURRENT", "SAYHI_GESTURE_IN_FLIGHT", "READ_ONLY_STAGE_NOT_IDLE",
                "ENTRY_SEARCH_GESTURE_IN_FLIGHT"
            ),
            snapshot.rejectedGates()
        )
        assertTrue(snapshot.toLogFields().contains("readOnlyStage=WAITING_PROFILE"))
        assertTrue(snapshot.toLogFields().contains("failedGates=LIST_NOT_CONFIRMED"))
    }

    @Test fun reportsSingleResidualStageEvenWhenPageAndWindowAreValid() {
        val snapshot = ready().copy(readOnlyStage = "PROFILE_SCROLL_PENDING")
        assertFalse(snapshot.isReadyForCurrentList())
        assertEquals(listOf("READ_ONLY_STAGE_NOT_IDLE"), snapshot.rejectedGates())
        assertTrue(snapshot.toLogFields().contains("rejectReason=READ_ONLY_STAGE_NOT_IDLE"))
        assertFalse(snapshot.toLogFields().contains("userId="))
    }
}

class SessionSampleArchiveIntegrityTest {
    @Test
    fun normalPackagerPublishesAReadBackVerifiedZipAndRetainsItsSourceDirectory() {
        val root = Files.createTempDirectory("freedom-normal-sample-seal").toFile()
        try {
            val run = File(root, "run-normal").apply { mkdirs() }
            File(run, "run.jsonl").writeText("{\"event\":\"run_finished\"}\n")
            File(run, "run_manifest.json").writeText("{\"schemaVersion\":3}")

            val archive = MomoChatSampleArchivePackager.packageVerifiedArchive(
                runDirectory = run,
                finishedAtEpochMs = 1_234L,
                warnings = emptyList()
            )

            assertTrue(archive.isFile)
            assertTrue(run.isDirectory)
            assertTrue(SessionSampleArchiveIntegrity.verifyZipAgainstEmbeddedManifest(archive).valid)
            ZipFile(archive).use { zip ->
                assertNotNull(zip.getEntry("run.jsonl"))
                assertNotNull(zip.getEntry(SessionSampleArchiveIntegrity.MANIFEST_NAME))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun writesCoverageAndHashesThenVerifiesDirectoryAndZip() {
        val root = Files.createTempDirectory("freedom-archive-integrity").toFile()
        try {
            val run = File(root, "run-1").apply { mkdirs() }
            File(run, "run.jsonl").writeText("{\"event\":\"run_started\"}\n")
            File(run, "run_manifest.json").writeText("{\"schemaVersion\":3}")
            File(run, "runtime_logs.txt").writeText("service connected\n")
            File(run, "node_trees").mkdirs()
            File(run, "node_trees/page_001.json").writeText("{}")

            val snapshot = SessionSampleArchiveIntegrity.writeManifest(
                runDirectory = run,
                runId = "run-1",
                generatedAtEpochMs = 1234L,
                warnings = emptyList()
            )

            assertTrue(SessionSampleArchiveIntegrity.verifyDirectory(run, snapshot).valid)
            val manifestText = File(run, SessionSampleArchiveIntegrity.MANIFEST_NAME).readText()
            assertTrue(manifestText.contains("runtime_logs"))
            assertTrue(manifestText.contains("node_trees"))
            assertTrue(manifestText.contains("sha256"))
            assertEquals(4, snapshot.files.size)

            val zip = File(root, "run-1.zip")
            SessionSampleArchiveIntegrity.writeDirectoryZip(run, zip)
            assertTrue(SessionSampleArchiveIntegrity.verifyZip(zip, snapshot).valid)
            assertTrue(SessionSampleArchiveIntegrity.verifyZipAgainstEmbeddedManifest(zip).valid)

            val tamperedZip = File(root, "run-1-tampered.zip")
            ZipOutputStream(tamperedZip.outputStream()).use { output ->
                run.walkTopDown().filter(File::isFile).forEach { file ->
                    val name = file.relativeTo(run).invariantSeparatorsPath
                    output.putNextEntry(ZipEntry(name))
                    if (name == "runtime_logs.txt") output.write("modified log\n".toByteArray())
                    else file.inputStream().use { it.copyTo(output) }
                    output.closeEntry()
                }
            }
            assertFalse(SessionSampleArchiveIntegrity.verifyZip(tamperedZip, snapshot).valid)
            assertFalse(SessionSampleArchiveIntegrity.verifyZipAgainstEmbeddedManifest(tamperedZip).valid)
        } finally {
            root.deleteRecursively()
        }
    }



    @Test
    fun recordsCaptureWarningsWithoutCallingTheArchiveCorrupt() {
        val root = Files.createTempDirectory("freedom-archive-warnings").toFile()
        try {
            val run = File(root, "run-3").apply { mkdirs() }
            File(run, "run.jsonl").writeText("start")
            File(run, "run_manifest.json").writeText("metadata")
            val snapshot = SessionSampleArchiveIntegrity.writeManifest(
                run, "run-3", 9000L, listOf("NODE_TREE_SAMPLE_LIMIT_REACHED")
            )
            val manifest = File(run, SessionSampleArchiveIntegrity.MANIFEST_NAME).readText()
            assertTrue(manifest.contains("HASH_INVENTORY_CREATED_WITH_CAPTURE_WARNINGS"))
            assertTrue(manifest.contains("NODE_TREE_SAMPLE_LIMIT_REACHED"))
            assertTrue(SessionSampleArchiveIntegrity.verifyDirectory(run, snapshot).valid)
        } finally {
            root.deleteRecursively()
        }
    }
}

class SessionSampleArchiveRecoveryTest {
    @Test
    fun recoversRunOwnedByPreviousProcessAndMarksArchiveAsRecovered() {
        val runs = Files.createTempDirectory("freedom-recovery-previous-process").toFile()
        try {
            val runId = "20261109-120000-123"
            val run = createRun(runs, runId)
            File(runs, ".$runId.active.json").writeText(
                "{\"runId\":\"$runId\",\"ownerProcessToken\":\"dead-process-token\"}"
            )

            val report = SessionSampleArchiveRecovery.recoverPendingRuns(runs, nowEpochMs = 10_000L)

            assertEquals(1, report.recoveredCount)
            assertEquals(0, report.failedCount)
            assertFalse(run.exists())
            assertFalse(File(runs, ".$runId.active.json").exists())
            val zip = File(runs, "$runId.zip")
            assertTrue(zip.isFile)
            ZipFile(zip).use { archive ->
                assertNotNull(archive.getEntry("run_recovery.json"))
                val recovery = archive.getInputStream(archive.getEntry("run_recovery.json"))
                    .bufferedReader().use { it.readText() }
                assertTrue(recovery.contains("PROCESS_INTERRUPTED"))
                val manifest = archive.getInputStream(archive.getEntry("archive_manifest.json"))
                    .bufferedReader().use { it.readText() }
                assertTrue(manifest.contains("PROCESS_INTERRUPTED_RECOVERED"))
            }
            val listed = requireNotNull(SessionSampleArchiveManager.inspect(zip))
            assertTrue(listed.recoveredAfterProcessRestart)
            assertTrue("进程中断后自动恢复封存" in listed.contentLabels)

            val secondPass = SessionSampleArchiveRecovery.recoverPendingRuns(runs, nowEpochMs = 20_000L)
            assertEquals(0, secondPass.recoveredCount)
            assertEquals(0, secondPass.failedCount)
        } finally {
            runs.deleteRecursively()
        }
    }



    @Test
    fun skipsRecentUnownedDirectoryButRecoversItAfterGracePeriod() {
        val runs = Files.createTempDirectory("freedom-recovery-unowned").toFile()
        try {
            val runId = "20261109-120002-125"
            val run = createRun(runs, runId)
            val now = 100_000L
            run.setLastModified(now - 1_000L)

            val recent = SessionSampleArchiveRecovery.recoverPendingRuns(
                runs, nowEpochMs = now, staleUnownedAgeMs = 30_000L
            )
            assertEquals(1, recent.skippedRecentUnownedCount)
            assertTrue(run.isDirectory)

            run.setLastModified(now - 60_000L)
            val stale = SessionSampleArchiveRecovery.recoverPendingRuns(
                runs, nowEpochMs = now, staleUnownedAgeMs = 0L
            )
            assertEquals(1, stale.recoveredCount)
            assertTrue(File(runs, "$runId.zip").isFile)
        } finally {
            runs.deleteRecursively()
        }
    }


    @Test
    fun immediatelyRecoversLegacyUnownedDirectoryFromPreviousVersion() {
        val runs = Files.createTempDirectory("freedom-recovery-legacy-unowned").toFile()
        try {
            val runId = "20261109-120006-129"
            val run = createRun(runs, runId)
            run.setLastModified(System.currentTimeMillis())

            val report = SessionSampleArchiveRecovery.recoverPendingRuns(runs)

            assertEquals(1, report.recoveredCount)
            assertFalse(run.exists())
            assertTrue(File(runs, "$runId.zip").isFile)
        } finally {
            runs.deleteRecursively()
        }
    }

    @Test
    fun recoveryAfterRunFinishedRecordIsReportedAsSealRecovery() {
        val runs = Files.createTempDirectory("freedom-recovery-seal-stage").toFile()
        try {
            val runId = "20261109-120003-126"
            val run = createRun(runs, runId)
            File(run, "run.jsonl").appendText(
                "{\"event\":\"run_finished\",\"finishedAt\":2000}\n"
            )
            File(runs, ".$runId.active.json").writeText(
                "{\"runId\":\"$runId\",\"ownerProcessToken\":\"dead-process-token\"}"
            )

            val report = SessionSampleArchiveRecovery.recoverPendingRuns(runs, nowEpochMs = 5_000L)
            assertEquals(1, report.recoveredCount)
            ZipFile(File(runs, "$runId.zip")).use { archive ->
                val recovery = archive.getInputStream(archive.getEntry("run_recovery.json"))
                    .bufferedReader().use { it.readText() }
                assertTrue(recovery.contains("ARCHIVE_SEAL_INTERRUPTED"))
            }
        } finally {
            runs.deleteRecursively()
        }
    }


    @Test
    fun cleansSourceDirectoryWhenPreviouslyPublishedZipIsSelfConsistent() {
        val runs = Files.createTempDirectory("freedom-recovery-cleanup-after-zip").toFile()
        try {
            val runId = "20261109-120004-127"
            val run = createRun(runs, runId)
            val snapshot = SessionSampleArchiveIntegrity.writeManifest(run, runId, 4_000L, emptyList())
            val zip = File(runs, "$runId.zip")
            SessionSampleArchiveIntegrity.writeDirectoryZip(run, zip)
            assertTrue(SessionSampleArchiveIntegrity.verifyZipAgainstEmbeddedManifest(zip).valid)
            File(runs, ".$runId.active.json").writeText(
                "{\"runId\":\"$runId\",\"ownerProcessToken\":\"dead-process-token\"}"
            )

            val report = SessionSampleArchiveRecovery.recoverPendingRuns(runs, nowEpochMs = 5_000L)

            assertEquals(0, report.recoveredCount)
            assertEquals(1, report.cleanedSealedCount)
            assertFalse(run.exists())
            assertTrue(zip.isFile)
            assertTrue(SessionSampleArchiveIntegrity.verifyZip(zip, snapshot).valid)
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

class RunSessionCoordinatorFailureDiagnosticsTest {
    @Test
    fun failedPageStartCleansRuntimeRecordsFailureAndKeepsUserRunIntent() {
        val state = FakeState()
        val log = FakeLog()
        val runtime = FakeRuntime(failOnStart = true)
        val coordinator = RunSessionCoordinator(
            state = state,
            runtimes = mapOf(RunMode.AI_REPLY to runtime),
            log = log
        )

        state.runRequestedState = true
        assertTrue(coordinator.synchronizeRunRequest())
        assertEquals(null, coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES"))

        assertTrue(state.runRequestedState)
        assertTrue(runtime.stopCalled)
        assertEquals(null, coordinator.currentPageRuntimeSession())
        assertEquals(null, coordinator.currentWriteRoute())
        assertEquals(null, log.finishedResult)
        assertTrue(log.exceptionEvents.contains("page_runtime_start_failed"))
    }

    private class FakeState : RunStateRepository {
        var runRequestedState = false
        override fun isRunRequested() = runRequestedState
        override fun setRunRequested(requested: Boolean): Boolean { runRequestedState = requested; return true }
    }

    private class FakeLog : RuntimeLogSink {
        val exceptionEvents = mutableListOf<String>()
        var finishedResult: String? = null
        override fun append(message: String) = Unit
        override fun recordException(component: String, eventType: String, message: String, error: Throwable) {
            exceptionEvents += eventType
        }
        override fun finishRun(result: String, reason: String) { finishedResult = result }
    }

    private class FakeRuntime(private val failOnStart: Boolean) : ModeRuntimePort {
        override val mode = RunMode.AI_REPLY
        var stopCalled = false
        override fun onRunStarted(taskId: String, retry: Boolean): Boolean {
            if (failOnStart) throw IllegalStateException("test failure")
            return true
        }
        override fun onRunStopped(reason: String) { stopCalled = true }
        override fun onAccessibilityServiceDisconnected() = Unit
        override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
        override fun onGlobalTouchEvent(event: AccessibilityEventEnvelope) = Unit
    }
}

/** D02-R3/R5/R6: bounded reconstructed evidence from actual typed producer events. */
class D02RIncidentExportTest {
    @get:Rule val folder = TemporaryFolder()

    private fun writeRun(root: File): File {
        val dir = File(root, "run-test")
        assertTrue(dir.mkdirs())
        File(dir, "diagnostic_manifest.json").writeText("""{"schemaVersion":1}""")
        val incident = File(dir, "incidents/incident-2")
        assertTrue(incident.mkdirs())
        fun typed(sequence: Long, type: String, trace: String, level: RunLogLevel,
                  origin: String? = null, details: String? = null, result: String? = null) =
            RunDiagnosticInput(type, level, RunLogCategory.TASK, "State", "safe",
                taskId = "private", traceId = trace, result = result,
                inputOrigin = origin, inputOriginEvidence = details
            ).toEvent("run-test", sequence, 1_000L + sequence * 100L, sequence * 100L)
        val before = typed(1, "DIAGNOSTIC_SCREENSHOT_OBSERVED",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", RunLogLevel.INFO,
            "OCR_BATCH_HASH", "SOURCE_CALLBACK_VERIFIED", "SAVED")
        val trigger = typed(2, "DIAGNOSTIC_OCR_OBSERVED",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", RunLogLevel.WARN,
            "OCR_BATCH_HASH", "SOURCE_CALLBACK_VERIFIED", "FAILED")
        val decision = typed(3, "EVIDENCE_STATE_DECISION", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            RunLogLevel.INFO, "STATE_MACHINE_DECISION",
            "expected=RETRY_ON_FRESH_LIST;next=RECOVER_RETRYABLE_PRIVATE_LIST",
            "RETRYABLE").copy(reason = "INCOMPLETE_UNREAD_EVIDENCE")
        val events = listOf(before, trigger, decision)
        File(dir, "events.jsonl").writeText(events.joinToString("\n") {
            RunDiagnosticEventJsonCodec.encode(it)
        } + "\n")
        File(incident, "timeline.jsonl").writeText(
            listOf("BEFORE", "TRIGGER", "AFTER").zip(events).joinToString("\n") {
                """{"phase":"${it.first}","relation":"SAME_TRACE","event":${RunDiagnosticEventJsonCodec.encode(it.second)}}"""
            } + "\n")
        File(incident, "capture.json").writeText("""{"captureStatus":"OPEN"}""")
        File(incident, "transaction.json").writeText("""{"state":"OPEN","occurrences":1}""")
        File(incident, "capture_end.json").writeText("""{"captureStatus":"RUN_ENDED"}""")
        return dir
    }

    @Test fun exportsTrueProducerReferencesAndDecisionsWithNoExtraImageCopy() {
        val dir = writeRun(folder.root)
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED")
        val evidence = JSONObject(File(dir, "incidents/incident-2/evidence.json").readText())
        val incident = JSONObject(File(dir, "incidents/incident-2/incident.json").readText())
        val index = JSONObject(File(dir, "ai_evidence/incident_index.jsonl").readLines().single())
        assertEquals("FRDM_AI_INCIDENT_EVIDENCE", incident.getString("protocol"))
        assertEquals(2, incident.getInt("protocolVersion"))
        assertTrue(incident.getBoolean("diagnosticOnly"))
        assertEquals(incident.opt("incidentSignature"), index.opt("incidentSignature"))
        assertEquals(incident.optLong("consecutiveFailures"), index.optLong("consecutiveFailures"))
        assertEquals("resource_metrics", JSONObject(
            File(dir, "ai_evidence/resource_metrics.jsonl").readText().trim()
        ).getString("recordType"))
        assertEquals(1, evidence.getJSONArray("screenshotReferences").length())
        assertEquals(1, evidence.getJSONArray("ocrReferences").length())
        val first = evidence.getJSONArray("screenshotReferences").getJSONObject(0)
        assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", first.getString("observationId"))
        assertEquals("LAST_KNOWN", first.getString("phase"))
        // The source callback is retained, but LAST_KNOWN cannot stand in for a trigger capture.
        assertEquals("MISSING", evidence.getJSONObject("screenshot").getString("status"))
        assertEquals("NO_SCREENSHOT_STATUS", evidence.getJSONObject("screenshot").getString("reason"))
        assertFalse(File(dir, "incidents/incident-2/screenshot.png").exists())
        assertEquals("SOURCE_CALLBACK_REFERENCED", evidence.getJSONObject("ocr").getString("status"))
        val trace = File(dir, "incidents/incident-2/decision_trace.jsonl").readLines()
        assertTrue(trace.any { it.contains("INCOMPLETE_UNREAD_EVIDENCE") &&
            it.contains("RECOVER_RETRYABLE_PRIVATE_LIST") })
        assertEquals(0L, File(dir, "incidents/incident-2/decision_trace_meta.json")
            .let { JSONObject(it.readText()).getLong("omitted") })
        assertTrue(File(dir, "ai_evidence/manifest.json").readText().contains("sha256"))
    }

    @Test fun filteredIncidentIncludesExactTerminalEvidenceAfterCaptureWindow() {
        val dir = File(folder.root, "late-recovery")
        assertTrue(dir.mkdirs())
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        fun recovery(seq: Long, type: String, result: String, level: RunLogLevel, generation: Long = 7L) =
            RunDiagnosticInput(type, level, RunLogCategory.TASK, "UnifiedRecovery", "safe",
                taskId = "private", traceId = "recovery-proof", result = result, requestGeneration = generation)
                .toEvent(dir.name, seq, seq * 40_000L, seq * 40_000L)
        val trigger = recovery(1L, "RECOVERY_TRANSACTION_OPENED", "RECOVERING", RunLogLevel.WARN)
        val wrong = recovery(2L, "RECOVERY_TRANSACTION_RESOLVED", "ACTIVE", RunLogLevel.INFO, 8L)
        val terminal = recovery(3L, "RECOVERY_TRANSACTION_RESOLVED", "ACTIVE", RunLogLevel.INFO)
        store.observe(trigger, emptyList())
        store.expireAt(80_000L)
        store.observe(wrong, emptyList())
        store.observe(terminal, emptyList())
        store.finish()
        File(dir, "events.jsonl").writeText(listOf(trigger, wrong, terminal).joinToString("\n") {
            RunDiagnosticEventJsonCodec.encode(it)
        } + "\n")
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 40_000L, 120_000L, "AI", "STOPPED")
        val incident = File(dir, "incidents/incident-1")
        val recovery = JSONObject(File(incident, "recovery_result.json").readText())
        assertEquals("EXACT_TERMINAL_EVENT", recovery.getString("terminalEvidenceStatus"))
        assertEquals(3L, recovery.getLong("terminalEvidenceSequence"))
        assertEquals("latest_evidence.json", recovery.getString("terminalEvidencePath"))
        // The canonical AI index is not itself the diagnostic seal. Preserve the
        // existing selected-export guard and provide the same seal fixture as writeRun.
        File(dir, "diagnostic_manifest.json").writeText("""{"schemaVersion":1}""")
        val selected = File(folder.root, "late-selection")
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 40_000L, 120_000L, "AI", "STOPPED",
            selection = RunIncidentAiExport.Selection(incidentId = "incident-1"), outputDirectory = selected)
        val pointers = File(selected, "timeline.jsonl").readLines().map { JSONObject(it).getLong("sequence") }
        assertEquals(listOf(1L, 3L), pointers)
        val index = JSONObject(File(selected, "incident_index.jsonl").readLines().single())
        assertEquals(3L, index.getLong("terminalEvidenceSequence"))
        assertEquals(File(incident, "latest_evidence.json").canonicalFile,
            File(selected, index.getString("terminalEvidencePath")).canonicalFile)

        // A mismatched terminal record must not be presented as proof of recovery.
        val latest = File(incident, "latest_evidence.json")
        latest.writeText("""{"phase":"TRANSACTION","relation":"EXACT_IDENTITY","event":${RunDiagnosticEventJsonCodec.encode(wrong.copy(sequence = 3L))}}""")
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 40_000L, 120_000L, "AI", "STOPPED")
        val mismatched = JSONObject(File(incident, "recovery_result.json").readText())
        assertEquals("RESOLVED", mismatched.getString("state")) // stored state, not invented proof
        assertEquals("MISSING_OR_MISMATCHED_TERMINAL", mismatched.getString("terminalEvidenceStatus"))
        assertEquals("NOT_VERIFIED_BUSINESS_RECOVERY", mismatched.getString("status"))
        assertTrue(mismatched.isNull("terminalEvidenceSequence"))
    }

    @Test fun filteredExportNeverReplacesCanonicalIncidentOrTimeline() {
        val dir = writeRun(folder.root)
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED")
        val canonical = File(dir, "incidents/incident-2/incident.json").readText()
        val originalIndex = File(dir, "ai_evidence/incident_index.jsonl").readText()
        val selection = RunIncidentAiExport.Selection(incidentId = "incident-2", taskId = "private")
        val filtered = File(folder.root, "selected-view")
        RunIncidentAiExport.writeSealedRun(
            dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED", selection, filtered)
        assertTrue(filtered.isDirectory)
        assertFalse(filtered.canonicalPath.startsWith(dir.canonicalPath + File.separator))
        assertTrue(File(filtered, "incident_index.jsonl").readText()
            .contains("../run-test/incidents/incident-2/incident.json"))
        assertTrue(File(filtered, "manifest.json").isFile)
        assertEquals(canonical, File(dir, "incidents/incident-2/incident.json").readText())
        assertEquals(originalIndex, File(dir, "ai_evidence/incident_index.jsonl").readText())
    }

    @Test fun combinedFiltersExcludeOtherIncidentsTasksAndTimes() {
        val dir = writeRun(folder.root)
        val source = File(dir, "events.jsonl")
        val incident = File(dir, "incidents/incident-2")
        val other = File(dir, "incidents/incident-4")
        assertTrue(other.mkdirs())
        val otherEvent = RunDiagnosticInput("OTHER_FAILURE", RunLogLevel.WARN,
            RunLogCategory.TASK, "State", "safe", taskId = "greetings")
            .toEvent(dir.name, 4L, 1_200L, 400L)
        val encoded = RunDiagnosticEventJsonCodec.encode(otherEvent)
        source.appendText(encoded + "\n")
        val unrelatedEvent = otherEvent.copy(sequence = 5L, taskId = "private")
        source.appendText(RunDiagnosticEventJsonCodec.encode(unrelatedEvent) + "\n")
        File(other, "timeline.jsonl").writeText("""{"phase":"TRIGGER","event":$encoded}""" + "\n")
        File(incident, "timeline.jsonl").appendText(
            """{"phase":"AFTER","event":$encoded}""" + "\n")
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED")
        val sealedFiles = dir.walkTopDown().filter(File::isFile)
            .associate { it.relativeTo(dir).path to it.readBytes().toList() }
        val selection = RunIncidentAiExport.Selection(
            runId = dir.name, sinceEpochMs = 1_200L, untilEpochMs = 1_200L,
            taskId = "private", incidentId = incident.name
        )
        val filtered = File(folder.root, "combined-selection")
        RunIncidentAiExport.writeSealedRun(
            dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED", selection, filtered)
        val selectedIncident = JSONObject(File(filtered, "incident_index.jsonl").readLines().single())
        val selectedEvent = JSONObject(File(filtered, "timeline.jsonl").readLines().single())
        assertEquals(incident.name, selectedIncident.getString("incidentId"))
        assertEquals(2L, selectedEvent.getLong("sequence"))
        assertEquals(source.canonicalFile,
            File(filtered, selectedEvent.getString("sourcePath")).canonicalFile)
        assertEquals(sealedFiles, dir.walkTopDown().filter(File::isFile)
            .associate { it.relativeTo(dir).path to it.readBytes().toList() })
    }

    @Test fun filteredViewEntryRetainsAllSourceAndDestinationGuards() {
        val dir = writeRun(folder.root)
        val selection = RunIncidentAiExport.Selection(incidentId = "incident-2")
        val before = dir.walkTopDown().filter(File::isFile)
            .associate { it.relativeTo(dir).path to it.readBytes().toList() }

        assertFalse(runCatching {
            RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED",
                selection = RunIncidentAiExport.Selection(), outputDirectory = File(folder.root, "empty-selection"))
        }.isSuccess)
        assertFalse(runCatching {
            RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED",
                selection = selection.copy(runId = "other-run"), outputDirectory = File(folder.root, "wrong-run"))
        }.isSuccess)
        assertFalse(runCatching {
            RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED",
                selection = selection, outputDirectory = File(dir, "nested-selection"))
        }.isSuccess)
        assertFalse(runCatching {
            RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED",
                selection = selection, outputDirectory = folder.newFolder("existing-selection"))
        }.isSuccess)
        assertEquals(before, dir.walkTopDown().filter(File::isFile)
            .associate { it.relativeTo(dir).path to it.readBytes().toList() })

        val unsealedRoot = folder.newFolder("unsealed-root")
        val unsealed = writeRun(unsealedRoot)
        assertTrue(File(unsealed, "diagnostic_manifest.json").delete())
        assertFalse(runCatching {
            RunIncidentAiExport.writeSealedRun(unsealed, unsealed.name, 1_000L, 1_900L, "AI", "STOPPED",
                selection = selection, outputDirectory = File(folder.root, "unsealed-selection"))
        }.isSuccess)
    }

    @Test fun evidenceExportRejectsWrongBatchAndPreservesActionIdentity() {
        val dir = writeRun(folder.root)
        val incident = File(dir, "incidents/incident-2")
        val timeline = File(incident, "timeline.jsonl")
        val rows = timeline.readLines().map(::JSONObject)
        val decision = rows.last().getJSONObject("event")
        decision.put("actionId", "verified-action")
        val unrelated = JSONObject(rows.first().toString())
        unrelated.getJSONObject("event").put("traceId", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
        timeline.writeText((rows + unrelated).joinToString("\n") + "\n")

        RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED")

        val evidence = JSONObject(File(incident, "evidence.json").readText())
        assertEquals(1, evidence.getJSONArray("screenshotReferences").length())
        val decisions = File(incident, "decision_trace.jsonl").readLines().map(::JSONObject)
        val exported = decisions.single { it.getString("eventType") == "EVIDENCE_STATE_DECISION" }
        assertEquals("verified-action", exported.getString("actionId"))
        assertEquals(decision.getString("eventId"), exported.getString("eventId"))
        assertEquals(decision.getString("traceId"), exported.getString("traceId"))
    }

    @Test fun ocrReferencesOnlyAnUnambiguousEarlierScreenshotCallback() {
        val dir = writeRun(folder.root)
        val incident = File(dir, "incidents/incident-2")
        val timeline = File(incident, "timeline.jsonl")
        val rows = timeline.readLines().map(::JSONObject)
        val screenshot = rows.first().getJSONObject("event")
        screenshot.put("message", "kind=SCREENSHOT;status=SAVED;sampleName=frame.png")
        rows[1].getJSONObject("event").put("result", "PARTIAL")
        timeline.writeText(rows.joinToString("\n") + "\n")

        fun export(): JSONObject {
            RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED")
            return JSONObject(File(incident, "evidence.json").readText())
        }
        fun ocr(evidence: JSONObject) = evidence.getJSONArray("ocrReferences").getJSONObject(0)
        val evidence = export()
        val reference = evidence.getJSONArray("screenshotReferences").getJSONObject(0)
        assertEquals("REFERENCE_ONLY", reference.getString("attachmentStatus"))
        assertEquals("frame.png", reference.getString("sampleArchiveFileName"))
        assertEquals("SAME_BATCH_CALLBACK", ocr(evidence).getString("screenshotLinkStatus"))
        assertEquals(1L, ocr(evidence).getLong("screenshotEventSequence"))
        assertEquals("PARTIAL", ocr(evidence).getString("status"))

        val duplicate = JSONObject(rows.first().toString())
        duplicate.getJSONObject("event").put("sequence", 0)
        timeline.writeText((listOf(duplicate) + rows).joinToString("\n") + "\n")
        assertEquals("AMBIGUOUS_CAPTURE_CALLBACK", ocr(export()).getString("screenshotLinkStatus"))

        screenshot.put("sequence", 4)
        timeline.writeText(rows.joinToString("\n") + "\n")
        assertEquals("MISSING_CAPTURE_CALLBACK", ocr(export()).getString("screenshotLinkStatus"))
    }
}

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









}

class D02RRecoveryNodeEvidenceTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun sameNodeStructureIsRetainedAfterExactRecoveryProof() {
        val dir = temp.newFolder()
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        val trigger = RunDiagnosticInput("RECOVERY_TRANSACTION_OPENED", RunLogLevel.WARN,
            RunLogCategory.TASK, "UnifiedRecovery", "start", taskId = "private",
            traceId = "recovery-1", result = "RECOVERING", requestGeneration = 1L,
            packageName = "com.immomo.momo", activityClass = "Chat", windowId = 7, pageGeneration = 4)
        store.observe(trigger.toEvent("run", 1, 100, 100), emptyList())
        val window = WindowRef("com.immomo.momo", "Chat", 4, 7)
        val node = AccessibilityNodeSnapshot(NodePath(emptyList()), "android.view.View",
            "com.immomo.momo:id/container", null, null, ScreenRect(0, 0, 100, 100),
            true, true, false, false, false, false, false, false, false, false, 0)
        fun capture(at: Long, reason: String = "RECOVERY") = store.recordPageEvidence(
            "private", 1, reason, AccessibilityTreeSnapshot(
                window, listOf(node), 1, false, capturedAtEpochMs = at, windowId = 7,
                textCapture = NodeTextCapture.NONE), triggerSequence = 1L)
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

class R10bAnomalyNodeEvidenceTest {
    @get:Rule val temp = TemporaryFolder()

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





    @Test fun anomalyOnlyRunIsRetainedAndDoesNotCopyOrdinaryLogs() {
        val runs = temp.newFolder("runs")
        val directory = File(runs, "run-1").apply { mkdirs() }
        val store = store(directory)
        assertTrue(store.recordPageEvidence("AI_REPLY_RECEIVED_GREETINGS", 3, "PAGE_ROUTE_UNCLASSIFIED", snapshot()))
        File(directory, "events.jsonl").writeText("ordinary")
        val history = temp.newFolder("history")
        assertTrue(RunIncidentHistoryStore(history).preserve(directory) {
            File(it, "diagnostic_manifest.json").writeText("test-manifest")
        })
        val original = RunIncidentEvidenceStore.pageEvidenceFiles(directory).single()
        val copy = RunIncidentEvidenceStore.pageEvidenceFiles(File(history, directory.name)).single()
        assertArrayEquals(original.readBytes(), copy.readBytes())
        assertFalse(File(history, "run-1/events.jsonl").exists())
    }
}

class RunIncidentEvidenceStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private fun event(
        sequence: Long, level: RunLogLevel = RunLogLevel.INFO,
        trace: String = "request-a", task: String = "private", run: String = "run",
        elapsed: Long = sequence * 100L, result: String? = null
    ) = RunDiagnosticEvent(
        sequence = sequence, eventId = "event-$sequence", runId = run, taskId = task, traceId = trace,
        timestampEpochMs = elapsed, elapsedRealtimeMs = elapsed, level = level,
        category = RunLogCategory.TASK, component = "Test", eventType = "test_event", message = "bounded evidence",
        result = result, severitySource = RunLogSeveritySource.PRODUCER_DECLARED
    )

    private fun store(directory: java.io.File) =
        RunIncidentEvidenceStore(directory, encode = { """{"sequence":${it.sequence}}""" })

    @Test fun triggerFreezesPriorAndLaterEvidenceWithExplicitAssociation() {
        val directory = temp.newFolder()
        val store = store(directory)
        val recent = listOf(event(1), event(2, trace = "request-b"),
            event(3, trace = "run", task = "UNKNOWN"), event(4, task = "greetings"),
            event(5, run = "other"))
        val trigger = event(6, RunLogLevel.WARN)
        store.observe(trigger, recent)
        store.observe(event(7, trace = "request-b"), emptyList())
        store.observe(event(8), emptyList())
        store.observe(event(9, trace = "run", task = "UNKNOWN"), emptyList())
        store.finish()
        val incident = java.io.File(directory, "incidents/incident-6")
        val lines = java.io.File(incident, "timeline.jsonl").readLines()
        assertEquals(listOf(1, 3, 6, 8, 9), lines.map {
            Regex("\"sequence\":(\\d+)").find(it)!!.groupValues[1].toInt()
        })
        assertTrue(lines[0].contains("SAME_TRACE"))
        assertTrue(lines[1].contains("NEARBY_UNCORRELATED"))
        assertTrue(lines[2].contains("TRIGGER"))
        assertTrue(lines[3].contains("AFTER"))
        assertTrue(java.io.File(incident, "capture_end.json").readText().contains("RUN_ENDED"))
        assertEquals(1L, store.stats.captured)
    }

    @Test fun frozenIncidentSurvivesNormalRotationAndProtectedLaneExhaustion() {
        val directory = temp.newFolder()
        val store = store(directory)
        val rolling = RunEventRollingStore(directory, 12, 4, 4, 4, 6)
        val trigger = event(2, RunLogLevel.ERROR)
        store.observe(trigger, listOf(event(1)))
        rolling.append(RunEventRollingStore.Lane.CRITICAL, "100")
        assertEquals(RunEventRollingStore.Status.BUDGET_REJECTED,
            rolling.append(RunEventRollingStore.Lane.CRITICAL, "101").status)
        for (i in 10..30) rolling.append(RunEventRollingStore.Lane.NORMAL, i.toString())
        store.observe(event(3), emptyList())
        store.finish()
        RunEventRollingStore.seal(directory) { it.toLong() }
        val timeline = java.io.File(directory, "incidents/incident-2/timeline.jsonl").readText()
        assertTrue(timeline.contains("\"sequence\":1"))
        assertTrue(timeline.contains("\"sequence\":2"))
        assertTrue(timeline.contains("\"sequence\":3"))
        assertFalse(RunEventRollingStore.sources(directory).single().readLines().contains("10"))
    }

    @Test fun severityAndWindowLimitsKeepNormalEventsOutAndReserveSevereSlots() {
        val directory = temp.newFolder()
        val store = store(directory)
        store.observe(event(1), emptyList())
        store.observe(event(2, RunLogLevel.WARN, result = "DEDUPLICATED"), emptyList())
        assertTrue(RunIncidentEvidenceStore.directories(directory).isEmpty())
        // Distinct request identities, not repeats of the same transaction.
        for (n in 10L..29L) store.observe(event(n, RunLogLevel.WARN, trace = "request-$n"), emptyList())
        assertEquals(12L, store.stats.captured)
        assertEquals(8L, store.stats.rejected)
        assertTrue(store.stats.postLimited > 0)
        // Distinct, explicit unknown failures, not merely keyed routine warnings.
        for (n in 30L..33L) {
            store.observe(event(n, RunLogLevel.WARN, trace = "unknown-$n").copy(
                eventType = "UNKNOWN_PAGE", reason = "UNKNOWN_PAGE"), emptyList())
        }
        assertEquals(16L, store.stats.captured)
        store.observe(event(34, RunLogLevel.ERROR, trace = "error-request"), emptyList())
        store.observe(event(35, RunLogLevel.FATAL, trace = "fatal-request"), emptyList())
        assertEquals(18L, store.stats.captured)
        store.finish()
    }



    @Test fun elapsedWindowAndInterruptedRecoveryDoNotClaimBusinessResolution() {
        val directory = temp.newFolder()
        val store = store(directory)
        store.observe(event(1, RunLogLevel.ERROR), emptyList())
        store.observe(event(2, elapsed = 31_000), emptyList())
        assertTrue(java.io.File(directory, "incidents/incident-1/capture_end.json").readText().contains("WINDOW_ELAPSED"))
        store.observe(event(3, RunLogLevel.ERROR, trace = "request-b", elapsed = 32_000), emptyList())
        store.observe(event(4, trace = "request-b", elapsed = 33_000), emptyList())
        assertEquals(0L, RunIncidentEvidenceStore.recoverInterrupted(directory))
        val end = java.io.File(directory, "incidents/incident-3/capture_end.json")
        val saved = end.readText()
        assertTrue(saved.contains("PROCESS_INTERRUPTED"))
        assertTrue(saved.contains("\"afterRecords\":1"))
        assertTrue(saved.contains("NOT_EVALUATED"))
        val node = File(directory, "incidents/incident-3/node_tree_status.json")
        val nodeSaved = node.readText()
        assertEquals("PROCESS_INTERRUPTED_BEFORE_NODE_STATUS_SEAL", JSONObject(nodeSaved).getString("reason"))
        assertEquals(0L, RunIncidentEvidenceStore.recoverInterrupted(directory))
        assertEquals(saved, end.readText())
        assertEquals(nodeSaved, node.readText())
    }










}

class D01cCombinedExportTest {
    @Test
    fun combinedExportIncludesAllSealedSamplesAndOnlyEligibleDiagnosticHistory() {
        val root = Files.createTempDirectory("freedom-combined-export").toFile()
        try {
            val samples = File(root, "samples").apply { mkdirs() }
            sample(samples, "first", "legacy")
            sample(samples, "second", "legacy")
            sample(samples, "third", "active")
            sample(samples, "unsealed", "active")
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
            SessionSampleArchiveManager.cleanupAfterVerifiedExport(receipt, destination.inputStream(), samples, runs) { it(setOf("active")) }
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

    private fun sample(root: File, id: String, diagnostic: String) {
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

class SessionSampleArchiveManagerTest {





    @Test
    fun listsOnlyRunDirectoriesWithActiveOwnerMarkersAsInProgress() {
        val directory = Files.createTempDirectory("freedom-sample-active").toFile()
        try {
            val activeId = "20261112-234748-11866731"
            File(directory, activeId).mkdirs()
            File(directory, ".$activeId.active.json").writeText("{}")

            val staleMarkerId = "stale-run"
            File(directory, ".$staleMarkerId.active.json").writeText("{}")

            val sealingId = "sealing-run"
            File(directory, sealingId).mkdirs()
            File(directory, ".$sealingId.active.json").writeText("{}")
            File(directory, "$sealingId.zip").writeBytes(byteArrayOf(1))

            val alreadySealedId = "sealed-run"
            File(directory, ".$alreadySealedId.active.json").writeText("{}")
            File(directory, "$alreadySealedId.zip").writeBytes(byteArrayOf(1))

            assertEquals(setOf(activeId, sealingId), SessionSampleArchiveManager.listActiveRunIds(directory))
        } finally {
            directory.deleteRecursively()
        }
    }


    @Test
    fun doesNotListPartiallyWrittenZipAsSealedWhileOwnerMarkerAndSourceDirectoryRemain() {
        val directory = Files.createTempDirectory("freedom-sample-sealing").toFile()
        try {
            val runId = "sealing-run"
            File(directory, runId).mkdirs()
            File(directory, ".$runId.active.json").writeText("{}")
            createRunArchive(
                directory = directory,
                fileName = "$runId.zip",
                runId = runId,
                startedAt = 1000L,
                finishedAt = 2000L,
                sessionLists = 1,
                chatBatches = 0,
                includeChatSamples = false
            )

            assertTrue(SessionSampleArchiveManager.listArchives(directory).any { it.runId == runId })
            assertTrue(SessionSampleArchiveManager.listSealedArchives(directory).isEmpty())

            File(directory, runId).deleteRecursively()
            File(directory, ".$runId.active.json").delete()
            assertEquals(listOf(runId), SessionSampleArchiveManager.listSealedArchives(directory).map { it.runId })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun inspectReadsRunMetadataAndOnlyListsExistingContent() {
        val directory = Files.createTempDirectory("freedom-sample-inspect").toFile()
        try {
            val archiveFile = createRunArchive(
                directory = directory,
                fileName = "20261109-090849.zip",
                runId = "20261109-090849-584662502",
                startedAt = 1_794_186_529_523L,
                finishedAt = 1_794_186_540_834L,
                sessionLists = 1,
                chatBatches = 0,
                includeChatSamples = false
            )

            val archive = SessionSampleArchiveManager.inspect(archiveFile)
            requireNotNull(archive)
            assertEquals("20261109-090849-584662502", archive.runId)
            assertEquals(11_311L, archive.durationMillis)
            assertEquals(1, archive.sessionListCount)
            assertEquals(0, archive.chatBatchCount)
            assertTrue("会话列表样本" in archive.contentLabels)
            assertFalse("聊天消息与 OCR 识别结果" in archive.contentLabels)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun completeRunArchiveListsRuntimeLogsEventTimelineAndNodeDiagnostics() {
        val directory = Files.createTempDirectory("freedom-sample-complete-evidence").toFile()
        try {
            val file = createRunArchive(
                directory = directory,
                fileName = "complete.zip",
                runId = "complete-run",
                startedAt = 1000L,
                finishedAt = 3000L,
                sessionLists = 1,
                chatBatches = 1,
                includeChatSamples = true,
                includeCompleteEvidence = true
            )
            val archive = requireNotNull(SessionSampleArchiveManager.inspect(file))
            assertTrue("归档文件清单与 SHA-256 完整性证据" in archive.contentLabels)
            assertTrue("采集数据存在截断或写入告警" in archive.contentLabels)
            assertEquals("HASH_INVENTORY_CREATED_WITH_CAPTURE_WARNINGS", archive.archiveIntegrityStatus)
            assertEquals(listOf("NODE_TREE_SAMPLE_LIMIT_REACHED"), archive.captureWarnings)
            assertTrue("本次运行日志" in archive.contentLabels)
            assertTrue("脱敏无障碍事件时间线" in archive.contentLabels)
            assertFalse("节点查找诊断" in archive.contentLabels)
            assertEquals(1, archive.nodeTreeCaptureCount)
            assertEquals(1, archive.selectorDiagnosticCount)
            assertTrue("无障碍节点树 1 份及结构差异证据" in archive.contentLabels)
            assertTrue("Selector 查询诊断 1 条" in archive.contentLabels)
        } finally {
            directory.deleteRecursively()
        }
    }


    @Test
    fun inspectLabelsProcessRecoveredArchiveWithoutMisreportingCaptureTruncation() {
        val directory = Files.createTempDirectory("freedom-sample-recovered").toFile()
        try {
            val file = File(directory, "recovered.zip")
            ZipOutputStream(file.outputStream()).use { output ->
                writeEntry(output, "run.jsonl", """
                    {"event":"run_started","runId":"recovered-run","startedAt":1000}
                    {"event":"run_recovered_after_process_restart","recoveredAtEpochMs":9000,"recoveryReason":"PROCESS_INTERRUPTED"}
                """.trimIndent() + "\n")
                writeEntry(output, "run_recovery.json", """
                    {"schemaVersion":1,"recoveredAtEpochMs":9000,"recoveryReason":"PROCESS_INTERRUPTED","collectionResumed":false}
                """.trimIndent())
                writeEntry(output, "archive_manifest.json", """
                    {"schemaVersion":1,"integrityStatus":"HASH_INVENTORY_CREATED_WITH_CAPTURE_WARNINGS","captureWarnings":["PROCESS_INTERRUPTED_RECOVERED"]}
                """.trimIndent())
            }

            val archive = requireNotNull(SessionSampleArchiveManager.inspect(file))
            assertTrue(archive.recoveredAfterProcessRestart)
            assertEquals(9_000L, archive.finishedAtMillis)
            assertTrue("进程中断后自动恢复封存" in archive.contentLabels)
            assertFalse("采集数据存在截断或写入告警" in archive.contentLabels)
        } finally {
            directory.deleteRecursively()
        }
    }


    @Test
    fun recoveryTimeDoesNotReplaceOriginalFinishedAtWhenRunHadFinishedRecord() {
        val directory = Files.createTempDirectory("freedom-sample-recovered-seal").toFile()
        try {
            val file = File(directory, "seal-recovered.zip")
            ZipOutputStream(file.outputStream()).use { output ->
                writeEntry(output, "run.jsonl", """
                    {"event":"run_started","runId":"seal-run","startedAt":1000}
                    {"event":"run_finished","finishedAt":8000,"sessionLists":1,"chatBatches":1}
                    {"event":"run_recovered_after_process_restart","recoveredAtEpochMs":9000,"recoveryReason":"ARCHIVE_SEAL_INTERRUPTED"}
                """.trimIndent() + "\n")
                writeEntry(output, "run_recovery.json", """
                    {"schemaVersion":1,"recoveredAtEpochMs":9000,"recoveryReason":"ARCHIVE_SEAL_INTERRUPTED","collectionResumed":false}
                """.trimIndent())
                writeEntry(output, "archive_manifest.json", """
                    {"schemaVersion":1,"integrityStatus":"HASH_INVENTORY_CREATED_WITH_CAPTURE_WARNINGS","captureWarnings":["PROCESS_INTERRUPTED_RECOVERED","ARCHIVE_SEAL_RESUMED_AFTER_PROCESS_RESTART"]}
                """.trimIndent())
            }

            val archive = requireNotNull(SessionSampleArchiveManager.inspect(file))
            assertEquals(8_000L, archive.finishedAtMillis)
            assertEquals(7_000L, archive.durationMillis)
            assertTrue(archive.recoveredAfterProcessRestart)
            assertFalse("采集数据存在截断或写入告警" in archive.contentLabels)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun inspectReadsPairedDiagnosticRunIdAndExportBundleIncludesReportAndEvents() {
        val directory = Files.createTempDirectory("freedom-sample-diagnostic-bundle").toFile()
        try {
            val diagnosticRunId = "diagnostic-run-123"
            val sampleFile = createRunArchive(
                directory = directory,
                fileName = "paired-run.zip",
                runId = "paired-run",
                startedAt = 1000L,
                finishedAt = 3000L,
                sessionLists = 1,
                chatBatches = 0,
                includeChatSamples = false,
                includeCompleteEvidence = true,
                diagnosticRunId = diagnosticRunId
            )
            val archive = requireNotNull(SessionSampleArchiveManager.inspect(sampleFile))
            assertEquals(diagnosticRunId, archive.diagnosticRunId)
            assertTrue("关联的运行诊断报告与事件记录（可随采集包一起导出）" in archive.contentLabels)

            val diagnosticsRuns = File(directory, "freedom_diagnostics/runs")
            val diagnosticDirectory = File(diagnosticsRuns, diagnosticRunId).apply { mkdirs() }
            File(diagnosticDirectory, "diagnostic_report.txt").writeText("run diagnostic report")
            File(diagnosticDirectory, "events.jsonl").writeText("{\"eventType\":\"test\"}\n")
            val contextEvidence = "{\"stage\":\"REQUEST_PREPARED\",\"messages\":[{\"role\":\"user\",\"content\":\"我请你\"}]}\n"
            File(diagnosticDirectory, "ai_context_diagnostics.jsonl").writeText(contextEvidence)
            File(diagnosticDirectory, "diagnostic_counters.json").writeText("{}")
            val export = File(directory, "export-bundle.zip")

            SessionSampleArchiveManager.createExportBundle(listOf(archive), diagnosticsRuns, export)

            ZipFile(export).use { bundle ->
                assertTrue(bundle.getEntry("samples/paired-run/run.jsonl") != null)
                assertTrue(bundle.getEntry("samples/paired-run/runtime_logs.txt") != null)
                assertTrue(bundle.getEntry("diagnostics/$diagnosticRunId/diagnostic_report.txt") != null)
                assertTrue(bundle.getEntry("diagnostics/$diagnosticRunId/events.jsonl") != null)
                assertEquals(contextEvidence, bundle.getInputStream(
                    bundle.getEntry("diagnostics/$diagnosticRunId/ai_context_diagnostics.jsonl"))
                    .bufferedReader(Charsets.UTF_8).use { it.readText() })
                assertTrue(bundle.getEntry("diagnostics/$diagnosticRunId/diagnostic_counters.json") != null)
                val manifest = bundle.getInputStream(bundle.getEntry("EXPORT-MANIFEST.txt"))
                    .bufferedReader().use { it.readText() }
                assertTrue(manifest.contains("报告已包含=是"))
            }
            assertTrue("原始采集 ZIP 不应被修改或删除", sampleFile.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun unifiedExportKeepsEachRunInItsOwnDirectory() {
        val directory = Files.createTempDirectory("freedom-sample-batch").toFile()
        try {
            val firstFile = createRunArchive(
                directory, "first.zip", "run-first", 1000L, 3000L, 2, 1, true
            )
            val secondFile = createRunArchive(
                directory, "second.zip", "run-second", 4000L, 7000L, 1, 0, false
            )
            val first = requireNotNull(SessionSampleArchiveManager.inspect(firstFile))
            val second = requireNotNull(SessionSampleArchiveManager.inspect(secondFile))
            val destination = File(directory, "combined.zip")

            val receipt = SessionSampleArchiveManager.createExportBundle(
                listOf(first, second), File(directory, "diagnostics/runs"), destination
            )
            assertEquals(setOf("run-first", "run-second"), receipt.sources
                .filter { it.kind == SessionSampleArchiveManager.SourceKind.SAMPLE }
                .map { it.runId }.toSet())

            ZipFile(destination).use { combined ->
                assertTrue(combined.getEntry("samples/run-first/run.jsonl") != null)
                assertTrue(combined.getEntry("samples/run-first/chat_samples.jsonl") != null)
                assertTrue(combined.getEntry("samples/run-second/run.jsonl") != null)
                assertTrue(combined.getEntry("EXPORT-MANIFEST.txt") != null)
                assertEquals("run-first-chat", combined.getInputStream(
                    combined.getEntry("samples/run-first/chat_samples.jsonl")
                ).bufferedReader().use { it.readText() })
            }
            assertTrue(firstFile.isFile)
            assertTrue(secondFile.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun unifiedExportAcceptsOneRunAndPreservesSource() {
        val directory = Files.createTempDirectory("freedom-sample-one").toFile()
        try {
            val source = createRunArchive(directory, "one.zip", "one", 1L, 2L, 0, 0, false)
            val archive = requireNotNull(SessionSampleArchiveManager.inspect(source))
            val destination = File(directory, "out.zip")
            val receipt = SessionSampleArchiveManager.createExportBundle(
                listOf(archive), File(directory, "diagnostics/runs"), destination
            )
            ZipFile(destination).use { zip ->
                assertTrue(zip.getEntry("samples/one/run.jsonl") != null)
                assertTrue(zip.getEntry("EXPORT-MANIFEST.txt") != null)
            }
            assertEquals(listOf("one"), receipt.sources.map { it.runId })
            assertTrue(source.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun unifiedExportRejectsEmptySelectionWithoutDiagnostics() {
        val directory = Files.createTempDirectory("freedom-sample-empty").toFile()
        try {
            SessionSampleArchiveManager.createExportBundle(
                emptyList(), File(directory, "diagnostics/runs"), File(directory, "out.zip")
            )
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun l11eExportIncludesRetainedIncidentHistoryWithoutClaimingNormalReportExists() {
        val directory = Files.createTempDirectory("freedom-retained-incident-export").toFile()
        try {
            val id = "diagnostic-retained"
            val sampleFile = createRunArchive(
                directory, "sample.zip", "sample", 1L, 2L, 0, 0, false,
                diagnosticRunId = id
            )
            val archive = requireNotNull(SessionSampleArchiveManager.inspect(sampleFile))
            val runs = File(directory, "freedom_diagnostics/runs").apply { mkdirs() }
            val retained = File(runs.parentFile, "incident_history/$id").apply { mkdirs() }
            File(retained, "incident_retention.json").writeText("{}")
            File(retained, "incidents/incident-1").mkdirs()
            File(retained, "incidents/incident-1/transaction.json").writeText("""{"state":"UNRESOLVED"}""")
            val destination = File(directory, "retained.zip")
            SessionSampleArchiveManager.createExportBundle(listOf(archive), runs, destination)
            ZipFile(destination).use { bundle ->
                assertTrue(bundle.getEntry("diagnostics/$id/incidents/incident-1/transaction.json") != null)
                assertTrue(bundle.getEntry("diagnostics/$id/diagnostic_report.txt") == null)
                val manifest = bundle.getInputStream(bundle.getEntry("EXPORT-MANIFEST.txt")).bufferedReader().use { it.readText() }
                assertTrue(manifest.contains("独立异常证据已打包"))
                assertTrue(manifest.contains("报告已包含=否"))
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun logOnlyBundleIncludesUnpairedSealedAndRetainedRunsButExcludesActiveHistory() {
        val directory = Files.createTempDirectory("freedom-log-only-export").toFile()
        try {
            val runs = File(directory, "freedom_diagnostics/runs").apply { mkdirs() }
            val sealed = File(runs, "normal-run").apply { mkdirs() }
            File(sealed, "diagnostic_manifest.json").writeText("{}")
            File(sealed, "events.jsonl").writeText("normal evidence")
            val active = File(runs, "active-run").apply { mkdirs() }
            File(active, "diagnostic_manifest.json").writeText("{}")
            File(active, "events.jsonl").writeText("not sealed")
            val retained = File(runs.parentFile, "incident_history/retained-run").apply { mkdirs() }
            File(retained, "incident_retention.json").writeText("{}")
            File(retained, "incidents/incident-1").mkdirs()
            File(retained, "incidents/incident-1/transaction.json").writeText("""{"state":"UNRESOLVED"}""")
            val destination = File(directory, "logs.zip")
            SessionSampleArchiveManager.createExportBundle(
                emptyList(), runs, destination, includeAllDiagnostics = true,
                recentLogText = "recent display", withSealedHistory = { copy -> copy(setOf("active-run")) }
            )
            ZipFile(destination).use { zip ->
                assertTrue(zip.getEntry("diagnostics/normal-run/events.jsonl") != null)
                assertTrue(zip.getEntry("diagnostics/active-run/events.jsonl") == null)
                assertTrue(zip.getEntry("diagnostics/retained-run/incidents/incident-1/transaction.json") != null)
                assertEquals("recent display", zip.getInputStream(zip.getEntry("recent-display.txt")).bufferedReader().use { it.readText() })
                val manifest = zip.getInputStream(zip.getEntry("EXPORT-MANIFEST.txt")).bufferedReader().use { it.readText() }
                assertTrue(manifest.contains("运行尚未封存，本次未打包"))
            }
            assertTrue(File(sealed, "events.jsonl").isFile)
            assertTrue(File(retained, "incidents/incident-1/transaction.json").isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun allHistoryExportDeduplicatesIdenticalIncidentCopiesAndPreservesDifferentEvidence() {
        val directory = Files.createTempDirectory("freedom-incident-export-dedup").toFile()
        try {
            val runs = File(directory, "freedom_diagnostics/runs").apply { mkdirs() }
            val history = File(runs.parentFile, "incident_history").apply { mkdirs() }
            for (id in listOf("same-run", "different-run")) {
                val primary = File(runs, id).apply { mkdirs() }
                val retained = File(history, id).apply { mkdirs() }
                File(primary, "diagnostic_manifest.json").writeText("{}")
                File(primary, "events.jsonl").writeText("canonical")
                File(primary, "event_segments").mkdirs()
                File(primary, "event_segments/normal-1.jsonl").writeText("duplicate")
                File(retained, "incident_retention.json").writeText("{}")
                for (source in listOf(primary, retained)) {
                    File(source, "incidents/incident-1").mkdirs()
                    File(source, "incidents/incident-1/transaction.json").writeText("original")
                }
                if (id == "different-run") {
                    File(retained, "incidents/incident-1/transaction.json").writeText("independent")
                }
            }
            val destination = File(directory, "logs.zip")
            SessionSampleArchiveManager.createExportBundle(emptyList(), runs, destination, includeAllDiagnostics = true)
            ZipFile(destination).use { zip ->
                assertTrue(zip.getEntry("diagnostics/same-run/incidents/incident-1/transaction.json") != null)
                assertTrue(zip.getEntry("incident_history/same-run/incidents/incident-1/transaction.json") == null)
                assertTrue(zip.getEntry("incident_history/different-run/incidents/incident-1/transaction.json") != null)
                assertTrue(zip.getEntry("diagnostics/same-run/event_segments/normal-1.jsonl") == null)
                assertTrue(zip.getEntry("diagnostics/same-run/events.jsonl") != null)
            }
        } finally {
            directory.deleteRecursively()
        }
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
