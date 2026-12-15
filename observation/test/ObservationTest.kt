package com.freedom.observation

import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationFaultRequest
import com.freedom.observation.api.ObservationFaultScene
import com.freedom.observation.api.ObservationExitState
import com.freedom.observation.api.ObservationRejectReason
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationNature
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationFailureClass
import com.freedom.observation.event.ObservationIncident
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationCaptureState
import com.freedom.observation.event.ObservationException
import com.freedom.observation.event.ObservationIncidentState
import com.freedom.observation.event.ObservationMetric
import com.freedom.observation.event.ObservationCycle
import com.freedom.observation.event.ObservationCyclePhase
import java.security.MessageDigest
import com.freedom.observation.event.ObservationAttachment
import com.freedom.observation.event.AttachmentAvailability
import com.freedom.observation.storage.ObservationStore
import java.io.File
import com.freedom.observation.logging.ObservationPipeline
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Test

class ObservationTest {
    private data class TestRoundIdentity(
        val correlation: ObservationCorrelation,
        val cycle: ObservationCycle
    )

    private fun testRound(root: String, leaf: String? = null, generation: Long = 7) = TestRoundIdentity(
        ObservationCorrelation(runId = "run-$generation", generation = generation,
            taskId = root, transactionId = leaf),
        ObservationCycle("private-messages", root, ObservationCyclePhase.STEP)
    )

    private fun ObservationRecord.inRound(identity: TestRoundIdentity?): ObservationRecord =
        if (identity == null) this else inRound(identity.correlation, identity.cycle)

    private fun ObservationRecord.Companion.fromInput(
        identity: TestRoundIdentity,
        requestId: String,
        expectedLength: Int,
        confirmedLength: Int,
        attempted: Int,
        unverified: Boolean,
        status: String? = null,
        started: Boolean = false,
        readReason: String? = null,
        queryStage: String? = null,
        nature: ObservationNature = ObservationNature.NORMAL
    ): ObservationRecord = fromInput(requestId, expectedLength, confirmedLength, attempted, unverified,
        status, started, readReason, queryStage, nature).inRound(identity)

    private class FakeClock : ObservationPipeline.Clock {
        private val elapsed = AtomicLong(10)
        override fun wallTimeMillis() = 1_700_000_000_000L + elapsed.get()
        override fun elapsedTimeNanos() = elapsed.addAndGet(10)
    }

    private fun record(message: String = "safe summary", level: ObservationLevel = ObservationLevel.INFO) =
        ObservationRecord(level, "app.lifecycle", "started", ObservationResult.SUCCESS, message = message, nonSensitiveContentConfirmed = true)




    @Test fun sourceSemanticsSurvivePersistenceRestartAndUnifiedExport() {
        val dir = Files.createTempDirectory("obs-source-export").toFile()
        val producer = Observation(dir, FakeClock())
        var reader: Observation? = null
        val root = "a".repeat(64)
        val leaf = "b".repeat(64)
        val scope = testRound(root, leaf)
        val owner = ObservationCorrelation(runId = "run-7", generation = 7, taskId = root,
            transactionId = leaf)
        val fields = (1..19).map { ObservationRecord.diagnosticKey("sampleMs" + it) to it.toString() }
        val grouped = ObservationRecord.groupedObservationFields(
            ObservationRecord.fromAi("REPLY", "OPENAI", 1, "17",
                ObservationCorrelation(taskId = "ai-task", actionId = "ai-request"),
                nature = ObservationNature.NORMAL).inRound(scope),
            fields
        )
        val faultGroups = ObservationRecord.groupedObservationFields(
            ObservationRecord.fromAi("TIMEOUT", "OPENAI", 1, "19",
                ObservationCorrelation(taskId = "independent-task", actionId = "independent-request"),
                nature = ObservationNature.FAULT),
            fields
        )
        val inputRequest = "input-export"
        val inputEnd = ObservationRecord.fromInput(scope, inputRequest, 6, 6, 2, false, "COMPLETE")
        val facts = listOf(
            ObservationRecord.fromLifecycle("started"),
            ObservationRecord.fromUi("export.path", false, "No destination selected", cancelled = true),
            ObservationRecord.fromFloating("permission.denied", false, "OVERLAY_PERMISSION_REQUIRED"),
            ObservationRecord.fromRuntime("ADMISSION", "SUCCESS", null, owner, emptyMap(),
                ObservationNature.NORMAL, null, businessId = "private-messages")
        ) + grouped + listOf(
            ObservationRecord.fromInput(scope, inputRequest, 6, 0, 0, false, started = true),
            ObservationRecord.fromInput(scope, inputRequest, 6, 3, 1, false),
            inputEnd,
            ObservationRecord.fromMessage(null, "FRAME_READY",
                owner.copy(pageIdentity = "page-24", windowIdentity = "window-3"),
                "BEFORE_INPUT", 1, null, 2, normalProgressEvidence = true).inRound(scope),
            ObservationRecord.fromMessage("SENT", "SEND_CONFIRMED", owner, null, null, null, null,
                normalProgressEvidence = true).inRound(scope),
            ObservationRecord.fromRuntime("OWNERSHIP_RELEASED", "SUCCESS", null, owner, emptyMap(),
                ObservationNature.NORMAL, null, businessId = "private-messages", roundOutcome = "COMPLETE"),
            ObservationRecord.fromStorage("CAPACITY_REACHED", ObservationCorrelation(taskId = "storage-task"), false),
            ObservationRecord.fromAccessibility("QUERY_REJECTED", "PLATFORM_ERROR",
                ObservationCorrelation(generation = 1),
                mapOf("configuration_generation" to "2", "count" to "1"), false),
            ObservationRecord.fromRuntime("UNKNOWN_EVENT", "UNKNOWN", "INVALIDATION_ONLY",
                ObservationCorrelation(runId = "run-8", generation = 8, taskId = "other-task", transactionId = "other-leaf"),
                mapOf("event_origin" to "UNKNOWN"), ObservationNature.UNKNOWN, null)
        ) + faultGroups
        try {
            val admitted = facts.map { fact ->
                val accepted = producer.submit(fact) as ObservationSubmission.Accepted
                assertNull(accepted.association.get(5, TimeUnit.SECONDS).rejection)
                accepted.eventId to fact
            }
            assertEquals(facts.size, admitted.map { it.first }.distinct().size)
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                (producer.submit(ObservationRecord.fromUi("settings.accessibility.status", true,
                    "Authorization: Bearer test-credential")) as ObservationSubmission.Rejected).reason)
            producer.close()
            assertTrue(producer.awaitTermination())
            val reopened = Observation(dir, FakeClock())
            reader = reopened
            val done = CountDownLatch(1)
            val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            reopened.export { result.set(it); done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            val exported = result.get()
            assertEquals(ObservationExportStatus.SUCCESS, exported.status)
            ZipFile(checkNotNull(exported.file)).use { zip ->
                val lines = archiveLines(zip)
                assertTrue(lines.none { it.contains("test-credential") })
                val events = lines.map(ObservationCodec::decode)
                val byId = events.groupBy { it.eventId }
                for ((id, fact) in admitted) {
                    val event = checkNotNull(byId[id]).single()
                    assertEquals(fact.component, event.component)
                    assertEquals(fact.eventType, event.eventType)
                    assertEquals(fact.result, event.result)
                    assertEquals(fact.level, event.level)
                    assertEquals(fact.nature, event.nature)
                    assertEquals(fact.reason, event.reason)
                    assertEquals(fact.message, event.message)
                    assertEquals(fact.correlation, event.correlation)
                    assertEquals(fact.attributes, event.attributes.filterKeys { it in fact.attributes })
                    fact.cycle?.let { cycle ->
                        assertEquals(cycle.kind, event.attributes["obs_cycle_kind"])
                        assertEquals(cycle.id, event.attributes["obs_cycle_id"])
                        assertEquals(cycle.phase.name, event.attributes["obs_cycle_phase"])
                    }
                    if (fact === inputEnd) {
                        val metric = checkNotNull(event.metric)
                        assertEquals("observed_operation_duration", metric.name)
                        assertEquals("ms", metric.unit)
                        assertTrue(metric.value > 0.0)
                    } else {
                        assertEquals(fact.metric, event.metric)
                    }
                    if (fact.nature == ObservationNature.FAULT) {
                        assertEquals(ObservationFailureClass.UNKNOWN, checkNotNull(event.incident).failureClass)
                    }
                }
                val sourceEvents = admitted.map { byId.getValue(it.first).single() }
                assertEquals(ObservationNature.entries.toSet(), sourceEvents.mapNotNull { it.nature }.toSet())
                for (group in listOf(grouped, faultGroups)) {
                    val groupEvents = admitted.filter { (_, fact) -> group.any { it === fact } }
                        .map { byId.getValue(it.first).single() }
                    assertEquals(group.size, groupEvents.size)
                    assertEquals(fields.toMap(), groupEvents.flatMap { it.attributes.entries }
                        .associate { it.key to it.value }.filterKeys { it.startsWith("sample_ms") })
                    assertEquals(group.count { it.metric != null }, groupEvents.count { it.metric != null })
                    assertEquals(group.count { it.nature == ObservationNature.FAULT },
                        groupEvents.count { it.nature == ObservationNature.FAULT })
                    assertEquals(group.first().correlation, groupEvents.first().correlation)
                    assertTrue(groupEvents.all { it.correlation == group.first().correlation })
                }
                assertEquals("VALID", sourceEvents.single { it.eventType == "OWNERSHIP_RELEASED" }
                    .attributes["obs_cycle_commit"])
            }
        } finally {
            producer.close()
            producer.awaitTermination()
            reader?.let { it.close(); it.awaitTermination() }
            dir.deleteRecursively()
        }
    }

    @Test fun sourceInputSemanticsPreserveProgressAndExplicitFault() {
        val dir = Files.createTempDirectory("obs-source-input-semantics").toFile()
        val root = "a".repeat(64)
        val leaf = "b".repeat(64)
        val scope = testRound(root, leaf)
        val owner = ObservationCorrelation(runId = "run-7", generation = 7, taskId = root,
            transactionId = leaf)
        try {
            Observation(dir, FakeClock(), startWorker = false).use { observation ->
                assertTrue(observation.submit(ObservationRecord(
                    ObservationLevel.INFO, "runtime.foundation", "ADMISSION", ObservationResult.SUCCESS,
                    correlation = owner, nonSensitiveContentConfirmed = true
                )).isAccepted())
                fun check(fact: ObservationRecord, request: String, type: String,
                    result: ObservationResult, nature: ObservationNature, counts: Map<String, String>,
                    phase: Map<String, String>, reason: String? = null): ObservationEvent {
                    val receipt = observation.submit(fact) as ObservationSubmission.Accepted
                    val event = observation.recent().single { it.eventId == receipt.eventId }
                    assertEquals("input.execution", event.component)
                    assertEquals(type, event.eventType)
                    assertEquals(reason, event.reason)
                    assertEquals(result, event.result)
                    assertEquals(if (result == ObservationResult.SUCCESS || result == ObservationResult.CANCELLED)
                        ObservationLevel.INFO else ObservationLevel.WARN, event.level)
                    assertEquals(nature, event.nature)
                    assertEquals(owner.copy(requestId = request), event.correlation)
                    assertEquals(ObservationCycle("private-messages", root, ObservationCyclePhase.STEP), fact.cycle)
                    assertEquals(counts + phase, fact.attributes)
                    assertEquals(counts + phase, event.attributes.filterKeys { it in counts || it in phase })
                    assertEquals("", event.message)
                    return event
                }
                fun counts(confirmed: Int, attempted: Int, unverified: Boolean) = mapOf(
                    "expected_utf16_length" to "6", "confirmed_utf16_length" to confirmed.toString(),
                    "attempted_segments" to attempted.toString(), "last_write_unverified" to unverified.toString()
                )
                val request = "input-progress"
                check(ObservationRecord.fromInput(scope, request, 6, 0, 0, false, started = true),
                    request, "INPUT_STARTED", ObservationResult.UNKNOWN, ObservationNature.NORMAL,
                    counts(0, 0, false), mapOf("wait_phase" to "STARTED",
                        "wait_object" to "INPUT_PROGRESS", "wait_reason" to "INPUT_STARTED"))
                check(ObservationRecord.fromInput(scope, request, 6, 3, 1, false),
                    request, "INPUT_SEGMENT_CONFIRMED", ObservationResult.SUCCESS, ObservationNature.NORMAL,
                    counts(3, 1, false), mapOf("wait_phase" to "PROGRESSED", "wait_stage" to "SEGMENT_CONFIRMED"))
                val complete = check(ObservationRecord.fromInput(scope, request, 6, 6, 2, false, "COMPLETE"),
                    request, "INPUT_RESULT", ObservationResult.SUCCESS, ObservationNature.NORMAL,
                    counts(6, 2, false), mapOf("wait_phase" to "ENDED", "wait_end_reason" to "COMPLETE"), "COMPLETE")
                assertEquals("observed_operation_duration", complete.metric?.name)
                assertTrue(checkNotNull(complete.metric).value > 0.0)

                val results = mapOf(
                    "INVALID_REQUEST" to ObservationResult.FAILURE, "BUSY" to ObservationResult.UNKNOWN,
                    "NOT_WRITTEN" to ObservationResult.FAILURE, "PARTIAL" to ObservationResult.FAILURE,
                    "TARGET_LOST" to ObservationResult.UNKNOWN, "CONTENT_CONFLICT" to ObservationResult.FAILURE,
                    "CANCELLED" to ObservationResult.CANCELLED, "UNKNOWN" to ObservationResult.UNKNOWN,
                    "READ_UNAVAILABLE" to ObservationResult.UNKNOWN
                )
                for ((status, result) in results) {
                    val id = "input-" + status.lowercase()
                    val nature = when (status) {
                        "PARTIAL", "CONTENT_CONFLICT" -> ObservationNature.ANOMALY
                        else -> ObservationNature.NORMAL
                    }
                    val event = check(ObservationRecord.fromInput(scope, id, 6, 3, 2, true, status,
                        nature = nature),
                        id, "INPUT_RESULT", result,
                        nature, counts(3, 2, true),
                        mapOf("wait_phase" to "ENDED", "wait_end_reason" to status), status)
                    assertNull(event.incident)
                    assertNull(event.metric)
                }
                val fault = check(ObservationRecord.fromInput(scope, "input-fault", 6, 3, 2, true,
                    "UNKNOWN", nature = ObservationNature.FAULT), "input-fault", "INPUT_RESULT", ObservationResult.UNKNOWN,
                    ObservationNature.FAULT, counts(3, 2, true),
                    mapOf("wait_phase" to "ENDED", "wait_end_reason" to "UNKNOWN"), "UNKNOWN")
                assertEquals(ObservationFailureClass.UNKNOWN, checkNotNull(fault.incident).failureClass)
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun sourceUiAndFloatingSemanticsPreserveActualResultsWithoutDeclaringFaults() {
        val dir = Files.createTempDirectory("obs-source-ui-semantics").toFile()
        try {
            Observation(dir, FakeClock(), startWorker = false).use { observation ->
                fun check(fact: ObservationRecord, component: String, type: String,
                    result: ObservationResult, level: ObservationLevel, message: String = "",
                    reason: String? = null) {
                    val receipt = observation.submit(fact) as ObservationSubmission.Accepted
                    val event = observation.recent().single { it.eventId == receipt.eventId }
                    assertEquals(component, event.component)
                    assertEquals(type, event.eventType)
                    assertEquals(result, event.result)
                    assertEquals(level, event.level)
                    assertEquals(message, event.message)
                    assertEquals(reason, event.reason)
                    assertEquals(ObservationNature.NORMAL, event.nature)
                    assertNull(event.incident)
                    assertEquals(ObservationCorrelation(), event.correlation)
                }
                for (name in listOf("created", "started", "resumed", "paused", "stopped", "destroyed")) {
                    check(ObservationRecord.fromLifecycle(name), "app.lifecycle", name,
                        ObservationResult.SUCCESS, ObservationLevel.INFO, "Main host lifecycle: $name")
                }
                check(ObservationRecord.fromUi("target.launch.request", true, "LAUNCH_REQUEST_SUBMITTED"),
                    "app.ui", "target.launch.request", ObservationResult.SUCCESS, ObservationLevel.INFO,
                    "LAUNCH_REQUEST_SUBMITTED")
                check(ObservationRecord.fromUi("target.launch", false, "TARGET_LAUNCH_DENIED"),
                    "app.ui", "target.launch", ObservationResult.FAILURE, ObservationLevel.WARN,
                    "TARGET_LAUNCH_DENIED")
                check(ObservationRecord.fromUi("floating.permission", false, "Overlay permission not granted",
                    cancelled = true), "app.ui", "floating.permission", ObservationResult.CANCELLED,
                    ObservationLevel.INFO, "Overlay permission not granted")
                check(ObservationRecord.fromUi("export.path", false, "No destination selected", cancelled = true),
                    "app.ui", "export.path", ObservationResult.CANCELLED, ObservationLevel.INFO, "No destination selected")
                check(ObservationRecord.fromUi("export.saved", true, "ZIP saved and verified; source cleanup incomplete"),
                    "app.ui", "export.saved", ObservationResult.SUCCESS, ObservationLevel.INFO,
                    "ZIP saved and verified; source cleanup incomplete")
                for ((event, reason) in listOf("window.attached" to "WINDOW_ADDED",
                    "window.detached" to "SERVICE_DESTROYED")) {
                    check(ObservationRecord.fromFloating(event, true, reason), "app.floating", event,
                        ObservationResult.SUCCESS, ObservationLevel.INFO, reason = reason)
                }
                for ((event, reason) in listOf("permission.revoked" to "OVERLAY_PERMISSION_REVOKED",
                    "permission.denied" to "OVERLAY_PERMISSION_REQUIRED", "window.failed" to "RuntimeException",
                    "menu.failed" to "RuntimeException", "window.remove_failed" to "RuntimeException")) {
                    check(ObservationRecord.fromFloating(event, false, reason), "app.floating", event,
                        ObservationResult.FAILURE, ObservationLevel.WARN, reason = reason)
                }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun sourceRoundIdentityProjectionRejectsConflictingOrigins() {
        val root = "a".repeat(64)
        val leaf = "b".repeat(64)
        val original = ObservationRecord.fromAi("ATTEMPT", "OPENAI", 1, null,
            ObservationCorrelation(taskId = "task-1", actionId = "request-1", pageIdentity = "page-24"),
            nature = ObservationNature.NORMAL)
        val identity = testRound(root, leaf)
        val scoped = original.inRound(identity)
        assertEquals(ObservationCorrelation(runId = "run-7", generation = 7, taskId = root,
            transactionId = leaf, actionId = "request-1", pageIdentity = "page-24", traceId = "task-1"),
            scoped.correlation)
        assertEquals(ObservationCycle("private-messages", root, ObservationCyclePhase.STEP), scoped.cycle)
        assertEquals(original.copy(correlation = scoped.correlation, cycle = scoped.cycle), scoped)
        assertEquals(scoped, scoped.inRound(identity))
        val rootOnly = original.inRound(testRound(root))
        assertNull(rootOnly.correlation.transactionId)
        assertEquals(root, rootOnly.correlation.taskId)
        val existingTrace = original.copy(correlation = original.correlation.copy(traceId = "original-trace"))
        assertEquals("original-trace", existingTrace.inRound(testRound(root)).correlation.traceId)
        assertEquals(leaf, scoped.inRound(testRound(root)).correlation.transactionId)
        assertSame(original, original.inRound(null))
        assertSame(scoped, scoped.inRound(testRound(root, leaf, generation = 8)))
        assertSame(scoped, scoped.inRound(testRound(root, "c".repeat(64))))
        assertSame(scoped, scoped.inRound(identity.correlation,
            ObservationCycle("private-messages", "c".repeat(64), ObservationCyclePhase.STEP)))
    }


    @Test fun sourceFieldGroupingPreservesBoundariesIdentityAndSingleFaultMetric() {
        val directory = Files.createTempDirectory("obs-source-field-groups").toFile()
        val root = "a".repeat(64)
        val leaf = "b".repeat(64)
        val original = ObservationRecord.fromAi("TIMEOUT", "OPENAI", 1, "17",
            ObservationCorrelation(taskId = "task-1", actionId = "request-1"), nature = ObservationNature.FAULT)
        val supplied = (1..25).map { ObservationRecord.diagnosticKey("sampleMs" + it) to it.toString() }
        assertEquals("sample_ms1", supplied.first().first)
        assertEquals("httpstage", ObservationRecord.diagnosticKey("HTTPStage"))
        assertEquals("decode_ms", ObservationRecord.diagnosticKey("decodeMs"))
        try {
            Observation(directory, FakeClock(), startWorker = false).use { observation ->
                for ((record, limit) in listOf(original to 16,
                    original.inRound(testRound(root, leaf)) to 11)) {
                    val within = supplied.take(limit - record.attributes.size)
                    val single = ObservationRecord.groupedObservationFields(record, within).single()
                    assertEquals(record.copy(attributes = record.attributes + within.toMap()), single)
                    val firstOverflow = ObservationRecord.groupedObservationFields(record,
                        supplied.take(within.size + 1))
                    assertTrue(firstOverflow.size > 1)
                    val groups = ObservationRecord.groupedObservationFields(record, supplied)
                    assertTrue(groups.size > 1)
                    assertEquals(supplied.toMap(), groups.flatMap { it.attributes.entries }
                        .associate { it.key to it.value }.filterKeys { it.startsWith("sample_ms") })
                    assertEquals(1, groups.count { it.faultClass != null })
                    assertEquals(1, groups.count { it.metric != null })
                    assertEquals(ObservationNature.FAULT, groups.first().nature)
                    assertEquals(record.metric, groups.first().metric)
                    for ((index, group) in groups.withIndex()) {
                        assertEquals(record.correlation, group.correlation)
                        assertEquals(record.cycle, group.cycle)
                        assertEquals(record.level, group.level)
                        assertEquals(record.result, group.result)
                        assertEquals(record.reason, group.reason)
                        assertTrue(group.attributes.size <= limit)
                        assertEquals((index + 1).toString(), group.attributes["metric_group"])
                        assertEquals("OPENAI", group.attributes["provider"])
                        assertEquals("1", group.attributes["attempt"])
                        if (index > 0) {
                            assertEquals(ObservationNature.NORMAL, group.nature)
                            assertNull(group.faultClass)
                            assertNull(group.metric)
                        }
                        val accepted = observation.submit(group) as ObservationSubmission.Accepted
                        assertNull(accepted.association.join().rejection)
                        val event = observation.recent().single { it.eventId == accepted.eventId }
                        assertEquals(group.nature, event.nature)
                        assertEquals(group.correlation, event.correlation)
                        assertEquals(group.metric, event.metric)
                    }
                }
                // A nearly full base must not silently discard the fields that
                // were moved out of the repeated base.
                val wideBase = original.copy(attributes = original.attributes +
                    (1..13).associate { "base_" + it to it.toString() })
                val wideGroups = ObservationRecord.groupedObservationFields(wideBase, supplied)
                assertTrue(wideGroups.all { it.attributes.size <= 16 })
                assertEquals(wideBase.attributes + supplied.toMap(),
                    wideGroups.flatMap { it.attributes.entries }.associate { it.key to it.value }
                        .filterKeys { it != "metric_group" })
                // Existing privacy checks remain authoritative after conversion.
                val sensitive = ObservationRecord.groupedObservationFields(original, listOf("password" to "unsafe")).single()
                assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                    (observation.submit(sensitive) as ObservationSubmission.Rejected).reason)
            }
        } finally { directory.deleteRecursively() }
    }

    @Test fun sourceAiSemanticsPreserveTransportDecisionAndFaultSeparation() {
        val root = Files.createTempDirectory("obs-ai-source-semantics").toFile()
        val scope = ObservationCorrelation(taskId = "task-1", actionId = "request-1")
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                val starts = listOf("HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED",
                    "HTTP_RESPONSE_HEADERS_REQUESTED", "HTTP_RESPONSE_BODY_READING")
                val ends = listOf("HTTP_OUTPUT_STREAM_READY", "HTTP_REQUEST_BODY_WRITTEN",
                    "HTTP_RESPONSE_HEADERS_RECEIVED", "HTTP_RESPONSE_BODY_READ")
                val anomalies = listOf("HTTP_401", "HTTP_403", "HTTP_404", "HTTP_408", "HTTP_413",
                    "HTTP_429", "HTTP_5XX", "HTTP_OTHER", "TIMEOUT", "TRANSPORT",
                    "RESPONSE_TOO_LARGE", "EMPTY_OUTPUT", "INVALID_PROTOCOL")
                fun check(code: String, result: ObservationResult, level: ObservationLevel,
                    nature: ObservationNature, transport: Boolean = false, fault: Boolean = false) {
                    val record = ObservationRecord.fromAi(code, "OPENAI", 2, "17", scope,
                        nature = nature, transportStage = transport)
                    val receipt = observation.submit(record) as ObservationSubmission.Accepted
                    val event = observation.recent().single { it.eventId == receipt.eventId }
                    assertEquals(if (transport) "MODEL_TRANSPORT_STAGE" else "MODEL_ATTEMPT", event.eventType)
                    assertEquals(code, event.reason)
                    assertEquals(scope, event.correlation)
                    assertEquals(mapOf("provider" to "OPENAI", "attempt" to "2"), event.attributes)
                    assertEquals(ObservationMetric("ai_attempt_duration", 17.0, "ms"), event.metric)
                    assertEquals(result, event.result)
                    assertEquals(level, event.level)
                    assertEquals(nature, event.nature)
                    assertEquals(fault, event.incident != null)
                }
                starts.forEach { check(it, ObservationResult.UNKNOWN, ObservationLevel.INFO, ObservationNature.NORMAL, true) }
                ends.forEach { check(it, ObservationResult.SUCCESS, ObservationLevel.INFO, ObservationNature.NORMAL, true) }
                check("ATTEMPT", ObservationResult.UNKNOWN, ObservationLevel.INFO, ObservationNature.NORMAL)
                listOf("REPLY", "LOCAL_FALLBACK").forEach { check(it, ObservationResult.SUCCESS, ObservationLevel.INFO, ObservationNature.NORMAL) }
                listOf("WAIT", "DO_NOT_REPLY").forEach { check(it, ObservationResult.UNKNOWN, ObservationLevel.WARN, ObservationNature.NORMAL) }
                check("CANCELLED", ObservationResult.CANCELLED, ObservationLevel.WARN, ObservationNature.NORMAL)
                anomalies.forEach { check(it, ObservationResult.FAILURE, ObservationLevel.WARN, ObservationNature.ANOMALY) }
                check("TIMEOUT", ObservationResult.FAILURE, ObservationLevel.WARN, ObservationNature.FAULT, fault = true)
                val missing = ObservationRecord.fromAi("WAIT", null, 0, "-1", scope, nature = ObservationNature.NORMAL)
                assertNull(missing.metric)
                assertEquals(mapOf("attempt" to "0"), missing.attributes)
            }
        } finally { root.deleteRecursively() }
    }


    @Test fun sourceStorageSemanticsKeepCapacityAndTaskFailureDistinctFromConfirmedFault() {
        val root = Files.createTempDirectory("obs-storage-source-semantics").toFile()
        val scope = ObservationCorrelation(taskId = "task-1", actionId = "dispatch-1")
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                var originalIncident: ObservationIncident? = null
                for (kind in listOf("OBSERVATION_SAVED", "TASK_CLAIMED", "DRAFT_PREPARED", "DISPATCH_RESERVED",
                    "SEND_CONFIRMED", "TASK_FAILED", "TASK_COMPLETED", "STORAGE_FAILED", "CAPACITY_REACHED", "HISTORY_EXPIRED")) {
                    val fault = kind == "STORAGE_FAILED"
                    val failure = kind in setOf("TASK_FAILED", "STORAGE_FAILED", "CAPACITY_REACHED")
                    val receipt = observation.submit(ObservationRecord.fromStorage(kind, scope, fault)) as ObservationSubmission.Accepted
                    val event = observation.recent().single { it.eventId == receipt.eventId }
                    assertEquals("conversation.storage", event.component)
                    assertEquals(kind, event.eventType)
                    assertEquals(scope, event.correlation)
                    assertEquals(if (failure) ObservationLevel.WARN else ObservationLevel.INFO, event.level)
                    assertEquals(if (failure) ObservationResult.FAILURE else if (kind == "DISPATCH_RESERVED")
                        ObservationResult.UNKNOWN else ObservationResult.SUCCESS, event.result)
                    assertEquals(if (fault) ObservationNature.FAULT else ObservationNature.NORMAL, event.nature)
                    if (fault) {
                        originalIncident = checkNotNull(event.incident)
                        assertEquals(1, originalIncident.occurrenceCount)
                    } else if (originalIncident == null) {
                        assertNull(event.incident)
                    } else {
                        // Same operation, normal follow-up: retain the existing
                        // incident identity without declaring or counting another fault.
                        val followup = checkNotNull(event.incident)
                        assertEquals(originalIncident.incidentId, followup.incidentId)
                        assertEquals(originalIncident.occurrenceCount, followup.occurrenceCount)
                    }
                }
                val unrelated = scope.copy(taskId = "task-2", actionId = "dispatch-2")
                for (kind in listOf("CAPACITY_REACHED", "TASK_FAILED")) {
                    val receipt = observation.submit(ObservationRecord.fromStorage(kind, unrelated, false))
                        as ObservationSubmission.Accepted
                    val event = observation.recent().single { it.eventId == receipt.eventId }
                    assertEquals(unrelated, event.correlation)
                    assertEquals(ObservationNature.NORMAL, event.nature)
                    assertEquals(ObservationResult.FAILURE, event.result)
                    assertNull(event.incident)
                }
            }
        } finally { root.deleteRecursively() }
    }


    @Test fun sourceMessageSemanticsKeepFrameEvidenceAndTransactionOutcomeSeparate() {
        val root = Files.createTempDirectory("obs-message-source-semantics").toFile()
        val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "task-1",
            transactionId = "leaf-1", pageIdentity = "page-1", windowIdentity = "window-3")
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                for (reason in listOf("FRAME_READY", "FRAME_REUSED", "FRAME_MESSAGES_REUSED", "FRAME_MESSAGES_ALIGNED",
                    "OCR_REUSED", "OCR_REUSED_PARTIAL", "FRAME_UNAVAILABLE")) {
                    val normalProgressEvidence = reason != "FRAME_UNAVAILABLE"
                    val receipt = observation.submit(ObservationRecord.fromMessage(null, reason, scope, "READY", 1, 2, 3,
                        normalProgressEvidence))
                        as ObservationSubmission.Accepted
                    val event = observation.recent().single { it.eventId == receipt.eventId }
                    assertEquals("FRAME_EVIDENCE", event.eventType)
                    assertEquals(scope, event.correlation)
                    assertEquals(ObservationLevel.INFO, event.level)
                    assertEquals(if (normalProgressEvidence) ObservationResult.SUCCESS else ObservationResult.UNKNOWN, event.result)
                    assertEquals(mapOf("frame_phase" to "READY", "frame_attempt" to "1", "receipt_sample" to "2", "row_index" to "3"), event.attributes)
                    assertEquals(ObservationNature.NORMAL, event.nature)
                }
                for (outcome in listOf("SENT", "ALREADY_COMPLETED", "NO_REPLY", "FAILED", "RETRYABLE", "CANCELLED",
                    "SEND_UNKNOWN", "IN_PROGRESS", "IDENTITY_UNAVAILABLE")) {
                    val success = outcome in setOf("SENT", "ALREADY_COMPLETED")
                    val receipt = observation.submit(ObservationRecord.fromMessage(outcome, "RESULT", scope, "READY", 1, 2, 3,
                        success))
                        as ObservationSubmission.Accepted
                    val event = observation.recent().single { it.eventId == receipt.eventId }
                    assertEquals(outcome, event.eventType)
                    assertEquals(scope.copy(pageIdentity = null, windowIdentity = null), event.correlation)
                    assertTrue(event.attributes.isEmpty())
                    assertEquals(if (success) ObservationLevel.INFO else if (outcome == "SEND_UNKNOWN")
                        ObservationLevel.ERROR else ObservationLevel.WARN, event.level)
                    assertEquals(if (success) ObservationResult.SUCCESS else when (outcome) {
                        "FAILED" -> ObservationResult.FAILURE
                        "CANCELLED" -> ObservationResult.CANCELLED
                        else -> ObservationResult.UNKNOWN
                    }, event.result)
                    assertEquals(ObservationNature.NORMAL, event.nature)
                    assertNull(event.incident)
                }
            }
        } finally { root.deleteRecursively() }
    }


    @Test fun sourceRuntimeSemanticsPreserveDeferralUnknownAndExplicitFault() {
        val root = Files.createTempDirectory("obs-runtime-source-semantics").toFile()
        val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "task-1", transactionId = "leaf-1")
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                fun check(record: ObservationRecord, nature: ObservationNature, result: ObservationResult,
                    level: ObservationLevel, incidentExpected: Boolean = nature == ObservationNature.FAULT) {
                    val receipt = observation.submit(record) as ObservationSubmission.Accepted
                    val event = observation.recent().single { it.eventId == receipt.eventId }
                    assertEquals(scope, event.correlation)
                    assertEquals(nature, event.nature)
                    assertEquals(result, event.result)
                    assertEquals(level, event.level)
                    assertEquals(incidentExpected, event.incident != null)
                }
                for (reason in listOf("GREETINGS_ROUND_CAPACITY", "PROFILE_ID_MISSING", "PROFILE_AVATAR_UNAVAILABLE",
                    "SCROLL_REGION_UNAVAILABLE", "SCROLL_CAPABILITY_UNCONFIRMED", "SELECTED_ROW_NOT_ACTIONABLE",
                    "BEFORE_INPUT_UNAVAILABLE", "BEFORE_SEND_UNAVAILABLE", "CONVERSATION_CHANGED",
                    "COORDINATES_UNAVAILABLE", "FINAL_EVIDENCE_STALE", "DYNAMIC_OCR_REQUEST_CANCELLED")) {
                    check(ObservationRecord.fromRuntime("PAGE_ISSUE", "UNKNOWN", reason, scope, emptyMap(), ObservationNature.NORMAL, null),
                        ObservationNature.NORMAL, ObservationResult.UNKNOWN, ObservationLevel.WARN)
                }
                check(ObservationRecord.fromRuntime("PAGE_ISSUE", "FAILURE", "PAGE_CHANGED", scope, emptyMap(), ObservationNature.ANOMALY, null),
                    ObservationNature.ANOMALY, ObservationResult.FAILURE, ObservationLevel.WARN)
                check(ObservationRecord.fromRuntime("ACTION_RESULT", "FAILURE", "ENGINE_FAILURE", scope, emptyMap(), ObservationNature.ANOMALY, "FAILED"),
                    ObservationNature.ANOMALY, ObservationResult.FAILURE, ObservationLevel.WARN)
                check(ObservationRecord.fromRuntime("UNKNOWN_EVENT", "UNKNOWN", "INVALIDATION_ONLY", scope,
                    mapOf("event_origin" to "UNKNOWN"), ObservationNature.UNKNOWN, null),
                    ObservationNature.UNKNOWN, ObservationResult.UNKNOWN, ObservationLevel.WARN)
                check(ObservationRecord.fromRuntime("PAGE_ISSUE", "FAILURE", "PROFILE_ID_MISSING", scope, emptyMap(), ObservationNature.FAULT, null),
                    ObservationNature.FAULT, ObservationResult.FAILURE, ObservationLevel.WARN)
                // Neither a familiar deferral reason nor a failed outcome may override the source nature.
                check(ObservationRecord.fromRuntime("PAGE_ISSUE", "UNKNOWN", "BEFORE_INPUT_UNAVAILABLE",
                    scope, emptyMap(), ObservationNature.ANOMALY, null),
                    ObservationNature.ANOMALY, ObservationResult.UNKNOWN, ObservationLevel.WARN)
                // An ordinary fact can remain linked to an already-open Incident without becoming a fault.
                check(ObservationRecord.fromRuntime("PAGE_ISSUE", "UNKNOWN", "SOURCE_DEFERRAL",
                    scope, emptyMap(), ObservationNature.NORMAL, null),
                    ObservationNature.NORMAL, ObservationResult.UNKNOWN, ObservationLevel.WARN,
                    incidentExpected = true)
                for ((phase, result) in listOf(ObservationCyclePhase.ABORT to ObservationResult.CANCELLED,
                    ObservationCyclePhase.DEFERRED to ObservationResult.UNKNOWN)) {
                    check(ObservationRecord.fromRuntime("OWNERSHIP_RELEASED", "SUCCESS", "RELEASED", scope,
                        emptyMap(), ObservationNature.NORMAL, null, businessId = "business",
                        roundOutcome = if (phase == ObservationCyclePhase.DEFERRED) "DEFERRED" else null),
                        ObservationNature.NORMAL, result, ObservationLevel.INFO)
                }
            }
        } finally { root.deleteRecursively() }
    }


    @Test fun runtimeArchiveLabelsFollowOnlyAuthorityFacts() {
        val root = Files.createTempDirectory("obs-runtime-archive-labels").toFile()
        val owner = ObservationCorrelation(runId = "run-1", generation = 1,
            taskId = "task-1", transactionId = "leaf-1", actionId = "action-1")
        val platform = mapOf("connection_generation" to "2", "configuration_generation" to "3",
            "window_revision" to "4")
        data class Case(val kind: String, val outcome: String, val fault: Boolean,
                        val series: String?, val boundary: String?)
        val cases = listOf(
            Case("PAGE_UNAVAILABLE", "FAILURE", true, "PAGE_SUPPLY", null),
            Case("PAGE_UNAVAILABLE", "UNKNOWN", false, null, null),
            Case("PAGE_AVAILABLE", "SUCCESS", false, "PAGE_SUPPLY", "SERIES_RECOVERED"),
            Case("CHILD_RESULT_CONSUMED", "FAILURE", false, null, "TRANSACTION_ENDED"),
            Case("CHILD_RESULT_REJECTED", "FAILURE", true, null, null),
            Case("ACTION_CHANNEL_RELEASED", "SUCCESS", false, null, "ACTION_ENDED"),
            Case("ACTION_RESULT", "UNKNOWN", true, null, null),
            Case("STOPPED", "SUCCESS", false, null, "RUN_ENDED"),
            Case("STARTED", "SUCCESS", false, null, null)
        )
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                for ((index, item) in cases.withIndex()) {
                    // Independent source identities avoid cross-case incident association.
                    val scope = owner.copy(runId = "run-${index + 1}", generation = index + 1L)
                    val record = ObservationRecord.fromRuntime(item.kind, item.outcome, null,
                        scope, platform, if (item.fault) ObservationNature.FAULT else ObservationNature.NORMAL, null)
                    val accepted = observation.submit(record) as ObservationSubmission.Accepted
                    val event = observation.recent().single { it.eventId == accepted.eventId }
                    assertEquals(scope, event.correlation)
                    assertEquals(item.kind, event.eventType)
                    assertEquals(ObservationResult.valueOf(item.outcome), event.result)
                    assertEquals(item.fault, event.nature == ObservationNature.FAULT)
                    assertEquals(item.series, event.attributes["fault_series"])
                    assertEquals(item.boundary, event.attributes["fault_boundary"])
                    for ((key, value) in platform) assertEquals(value, event.attributes[key])
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun runtimeSourceWaitAndCycleLabelsPreserveAuthorityAndMissingFacts() {
        val root = Files.createTempDirectory("obs-runtime-source-wait-cycle").toFile()
        val leaf = ObservationCorrelation(runId = "run-1", generation = 1,
            taskId = "root-1", transactionId = "leaf-1")
        val action = leaf.copy(actionId = "action-1")
        val request = leaf.copy(requestId = "request-1")
        fun fact(kind: String, outcome: String = "SUCCESS", reason: String? = null,
                 owner: ObservationCorrelation = action, waitObject: String? = null,
                 limit: Long? = null, round: String? = null, childResult: String? = null) =
            ObservationRecord.fromRuntime(kind, outcome, reason, owner, emptyMap(), ObservationNature.NORMAL, null,
                businessId = "dynamic-browsing", roundOutcome = round, childResultStatus = childResult,
                waitObject = waitObject, waitLimitMs = limit)
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                val records = listOf(
                    fact("ADMISSION", owner = leaf) to emptyMap(),
                    fact("ACTION_REQUESTED") to mapOf("wait_phase" to "STARTED",
                        "wait_object" to "GESTURE_RESULT", "wait_reason" to "ACTION_RESERVED"),
                    fact("ACTION_DISPATCHED") to mapOf("wait_phase" to "CHANGED",
                        "wait_stage" to "PLATFORM_DISPATCHED"),
                    fact("ACTION_RECEIPT_WAIT_STARTED", limit = 3000) to mapOf("wait_phase" to "CHANGED",
                        "wait_stage" to "PLATFORM_CALLBACK_WAIT", "wait_limit_ms" to "3000"),
                    fact("ACTION_RESULT", "UNKNOWN", "RESULT_UNKNOWN") to mapOf("wait_phase" to "ENDED",
                        "wait_end_reason" to "RESULT_UNKNOWN"),
                    fact("WAIT_STARTED", "UNKNOWN", "REQUESTED", request, "AI_GENERATION") to
                        mapOf("wait_phase" to "STARTED", "wait_object" to "AI_GENERATION", "wait_reason" to "REQUESTED"),
                    fact("WAIT_ENDED", "SUCCESS", "REPLY", request) to
                        mapOf("wait_phase" to "ENDED", "wait_end_reason" to "REPLY"),
                    fact("CHILD_RESULT_CONSUMED", "SUCCESS", "COMPLETED", leaf, childResult = "COMPLETED") to
                        mapOf("child_result_status" to "COMPLETED", "fault_boundary" to "TRANSACTION_ENDED"),
                    fact("OWNERSHIP_RELEASED", owner = leaf, round = "COMPLETE") to emptyMap()
                )
                for ((record, expected) in records) {
                    assertEquals(expected, record.attributes)
                    val receipt = observation.submit(record) as ObservationSubmission.Accepted
                    assertNull(receipt.association.join().rejection)
                    val event = observation.recent().single { it.eventId == receipt.eventId }
                    assertEquals(record.correlation, event.correlation)
                    assertEquals(record.result, event.result)
                    assertEquals(expected, event.attributes.filterKeys { it in expected })
                    assertNull(event.incident)
                    assertEquals(record.cycle?.phase?.name, event.attributes["obs_cycle_phase"])
                }
                assertEquals(ObservationCyclePhase.START, records.first().first.cycle?.phase)
                assertEquals(ObservationCyclePhase.COMPLETE, records.last().first.cycle?.phase)
                assertEquals(ObservationCyclePhase.STEP, fact("ADMISSION", "UNKNOWN").cycle?.phase)
                assertNull(fact("PAGE_SNAPSHOT").cycle)
                assertNull(fact("ADMISSION", owner = leaf.copy(taskId = null)).cycle)
                val deferred = fact("OWNERSHIP_RELEASED", owner = leaf, round = "DEFERRED")
                val aborted = fact("OWNERSHIP_RELEASED", owner = leaf)
                assertEquals(ObservationCyclePhase.DEFERRED, deferred.cycle?.phase)
                assertEquals(ObservationResult.UNKNOWN, deferred.result)
                assertEquals(ObservationCyclePhase.ABORT, aborted.cycle?.phase)
                assertEquals(ObservationResult.CANCELLED, aborted.result)
                assertEquals(mapOf("wait_phase" to "ENDED", "wait_end_reason" to "UNKNOWN"),
                    fact("ACTION_RESULT", "UNKNOWN", " ").attributes)
                assertEquals(mapOf("wait_phase" to "ENDED", "wait_end_reason" to "ENGINE_REJECTED"),
                    fact("ACTION_SUBMISSION", "FAILURE", "ENGINE_REJECTED").attributes)
                assertTrue(fact("ACTION_SUBMISSION", "FAILURE", "ACTION_CHANNEL_BUSY").attributes.isEmpty())
                assertTrue(fact("WAIT_STARTED", "UNKNOWN", "REQUESTED", leaf, "AI_GENERATION", 9000).attributes.isEmpty())
                assertTrue(fact("ACTION_REQUESTED", owner = action.copy(transactionId = null)).attributes.isEmpty())
                val partial = ObservationRecord.fromRuntime("ACTION_RESULT", "UNKNOWN", null,
                    action, emptyMap(), ObservationNature.NORMAL, "UNKNOWN", generatedGestureStart = 20f to 30f)
                assertEquals("20.0,30.0", partial.attributes["generated_gesture_start_px"])
                assertNull(partial.attributes["generated_gesture_end_px"])
                assertNull(partial.attributes["generated_gesture_dx_px"])
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun runtimeActionResultFitsOriginalCapacityWithoutRedundantFacts() {
        val root = Files.createTempDirectory("obs-action-result-budget").toFile()
        val owner = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
            transactionId = "leaf-1", actionId = "action-1", pageIdentity = "page-8",
            windowIdentity = "window-3")
        val context = mapOf("connection_generation" to "1", "configuration_generation" to "1",
            "window_revision" to "42")
        // Replay the former calibration producer's three extra attributes only as
        // regression input. They are not reintroduced into the production host.
        val formerCalibration = context + mapOf("calibration_band" to "4",
            "generated_gesture_safe_width_px" to "527.0", "generated_gesture_duration_ms" to "520")
        fun result(fields: Map<String, String>, action: ObservationCorrelation = owner,
                   status: String = "COMPLETED", reason: String = status,
                   physicalReason: String? = reason, outcome: String = "SUCCESS") =
            ObservationRecord.fromRuntime("ACTION_RESULT", outcome, reason, action, fields,
                ObservationNature.NORMAL, status, businessId = "dynamic-browsing",
                gestureReason = physicalReason, generatedGestureStart = 600f to 800f,
                generatedGestureEnd = 92f to 807f)
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                val compact = result(formerCalibration)
                assertEquals(11, compact.attributes.size)
                assertEquals(ObservationCyclePhase.STEP, compact.cycle?.phase)
                // The exact former source shape must still be rejected by the unchanged limit.
                val previous = compact.copy(attributes = compact.attributes + mapOf(
                    "gesture_reason" to "COMPLETED", "generated_gesture_dx_px" to "-508.0"))
                assertEquals(13, previous.attributes.size)
                assertEquals(ObservationRejectReason.INVALID_INPUT,
                    ObservationCodec.validate(previous, submitting = true))
                assertNull(ObservationCodec.validate(compact, submitting = true))
                val accepted = observation.submit(compact) as ObservationSubmission.Accepted
                assertNull(accepted.association.join().rejection)
                val event = observation.recent().single { it.eventId == accepted.eventId }
                assertEquals(owner, event.correlation)
                assertEquals(ObservationResult.SUCCESS, event.result)
                assertEquals("COMPLETED", event.reason)
                assertEquals("COMPLETED", event.attributes["gesture_status"])
                assertEquals("ENDED", event.attributes["wait_phase"])
                assertEquals("COMPLETED", event.attributes["wait_end_reason"])
                assertEquals("600.0,800.0", event.attributes["generated_gesture_start_px"])
                assertEquals("92.0,807.0", event.attributes["generated_gesture_end_px"])
                assertNull(event.attributes["generated_gesture_dx_px"])
                assertNull(event.attributes["gesture_reason"])
                for ((key, value) in formerCalibration) assertEquals(value, event.attributes[key])

                // A distinct physical cause is not interchangeable with runtime status.
                val failed = result(context, owner.copy(actionId = "action-2"), "FAILED",
                    "FAILED", "platform_dispatch_exception", "FAILURE")
                assertEquals("platform_dispatch_exception", failed.attributes["gesture_reason"])
                val failure = observation.submit(failed) as ObservationSubmission.Accepted
                assertNull(failure.association.join().rejection)
                assertEquals("platform_dispatch_exception", observation.recent()
                    .single { it.eventId == failure.eventId }.attributes["gesture_reason"])
                val absent = result(context, owner.copy(actionId = "action-3"), physicalReason = null)
                assertNull(absent.attributes["gesture_reason"])
                assertEquals(0L, observation.stats().invalidInputs)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun sourceAccessibilitySemanticsPreserveActualReadAndConfigurationResults() {
        val root = Files.createTempDirectory("obs-accessibility-source-semantics").toFile()
        val scope = ObservationCorrelation(generation = 1)
        val attributes = mapOf("configuration_generation" to "2", "count" to "1")
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                fun check(kind: String, reason: String?, result: ObservationResult, level: ObservationLevel,
                    nature: ObservationNature, fault: Boolean = false) {
                    val receipt = observation.submit(ObservationRecord.fromAccessibility(kind, reason, scope, attributes, fault))
                        as ObservationSubmission.Accepted
                    val event = observation.recent().single { it.eventId == receipt.eventId }
                    assertEquals("accessibility.foundation", event.component)
                    assertEquals(kind, event.eventType)
                    assertEquals(reason, event.reason)
                    assertEquals(scope, event.correlation)
                    assertEquals(attributes, event.attributes)
                    assertEquals(result, event.result)
                    assertEquals(level, event.level)
                    assertEquals(nature, event.nature)
                    assertEquals(fault, event.incident != null)
                }
                listOf("CONNECTED", "CONFIGURATION_APPLIED", "INTERRUPTED", "DISCONNECTED").forEach {
                    check(it, null, ObservationResult.SUCCESS, ObservationLevel.INFO, ObservationNature.NORMAL)
                }
                check("CONFIGURATION_FAILED", "PLATFORM_ERROR", ObservationResult.FAILURE, ObservationLevel.WARN, ObservationNature.FAULT, true)
                check("SCREENSHOT_REJECTED", "PLATFORM_ERROR", ObservationResult.FAILURE, ObservationLevel.WARN, ObservationNature.NORMAL)
                listOf("PLATFORM_ERROR", "CALLER_THREAD", "SUBSCRIBER_LIMIT").forEach {
                    check("QUERY_REJECTED", it, ObservationResult.FAILURE, ObservationLevel.WARN, ObservationNature.ANOMALY)
                }
                check("QUERY_REJECTED", "NOT_CONNECTED", ObservationResult.UNKNOWN, ObservationLevel.WARN, ObservationNature.NORMAL)
                check("QUERY_PARTIAL", "BUDGET_NODES", ObservationResult.UNKNOWN, ObservationLevel.WARN, ObservationNature.NORMAL)
                check("EVENT_OVERFLOW", null, ObservationResult.UNKNOWN, ObservationLevel.WARN, ObservationNature.ANOMALY)
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun rollingPageSnapshotsKeepOrderBoundCapacityAndExportActualNodes() {
        val root = Files.createTempDirectory("obs-node-roll").toFile()
        val observation = Observation(root, FakeClock())
        fun awaitWritten(count: Long) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (observation.stats().processed < count && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(observation.stats().processed >= count)
        }
        try {
            for (i in 1..36) {
                val fact = ObservationRecord(ObservationLevel.INFO, "runtime.foundation", "PAGE_SNAPSHOT",
                    if (i == 36) ObservationResult.UNKNOWN else ObservationResult.SUCCESS,
                    reason = if (i == 36) "BUDGET_NODES" else null,
                    correlation = ObservationCorrelation(runId = "run-1", generation = 1,
                        pageIdentity = "page-$i", windowIdentity = "window-3"),
                    attributes = mapOf("window_revision" to i.toString()),
                    nonSensitiveContentConfirmed = true)
                val accepted = observation.submit(fact, nodes = {
                    com.freedom.observation.api.ObservationFaultNode(
                        "android.view.View", null, com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10),
                        true, false, emptyList(), false, false, true, false, false, false, false,
                        null, null, null, null, text = "page $i")
                }) as ObservationSubmission.Accepted
                assertNull(accepted.association.join().incidentId)
                awaitWritten(i.toLong())
            }
            val normal = File(root, "normal")
            assertEquals(32, normal.listFiles().orEmpty().count { it.name.contains("--nodes-") })
            assertEquals(32, normal.listFiles().orEmpty().count { it.name.startsWith("attachment-") })
            assertTrue(normal.listFiles().orEmpty().sumOf { it.length() } <= 4L * 1024 * 1024)
            assertTrue(File(root, "incidents").listFiles().orEmpty().isEmpty())
            val done = CountDownLatch(1)
            val exported = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            observation.export { exported.set(it); done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            val result = exported.get()
            assertEquals(ObservationExportStatus.SUCCESS, result.status)
            ZipFile(checkNotNull(result.file)).use { zip ->
                val events = archiveLines(zip).map(ObservationCodec::decode)
                assertEquals((5..36).map { "page-$it" }, events.map { it.correlation.pageIdentity })
                assertEquals("BUDGET_NODES", events.last().reason)
                assertTrue(events.all { it.incident == null && it.attachments.single().availability == AttachmentAvailability.AVAILABLE })
                assertTrue(events.all { it.metric?.name == "node_encode_duration" && it.metric.unit == "ms" && it.metric.value >= 0.0 })
                val manifest = com.google.gson.JsonParser.parseString(zip.getInputStream(zip.getEntry("manifest.json"))
                    .bufferedReader().use { it.readText() }).asJsonObject
                assertEquals("ARCHIVE_CAPACITY_ACCOUNTING_AT_MANIFEST_CREATION", manifest["storageUsageScope"].asString)
                assertTrue(manifest["storageUsage"].asJsonObject["rollingNodeBytes"].asLong > 0L)
                val last = events.last().attachments.single()
                val json = zip.getInputStream(zip.getEntry(checkNotNull(last.path))).bufferedReader().use { it.readText() }
                assertTrue(json.contains("page 36"))
            }
            assertTrue(result.confirmSaved())
            assertTrue(normal.listFiles().orEmpty().none { it.name.startsWith("attachment-") || it.name.contains("--nodes-") })
        } finally {
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    /** Store-level fixture: no background timing or synthetic export delay is needed. */
    private fun persistRollingNode(store: ObservationStore, session: String, sequence: Long, padding: Int = 0,
                                   scope: ObservationCorrelation = ObservationCorrelation()): ObservationEvent {
        val bytes = """{"class":"android.view.View","text":"page $sequence ${"x".repeat(padding)}","children":[]}""".toByteArray(Charsets.UTF_8)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val attachment = ObservationAttachment("node-tree", "node-tree.json", "application/json",
            bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
        val event = ObservationEvent(1, UUID.randomUUID().toString(), session, sequence, 100 + sequence, sequence,
            ObservationLevel.INFO, "runtime.foundation", "PAGE_SNAPSHOT", ObservationResult.SUCCESS, null, "",
            scope.copy(pageIdentity = "page-$sequence", windowIdentity = "window-3"), null,
            emptyMap(), null, null, null, listOf(attachment))
        val persisted = store.persistAttachments(event, mapOf("node-tree" to bytes))
        assertEquals("Node $sequence must retain its payload", AttachmentAvailability.AVAILABLE,
            persisted.attachments.single().availability)
        val result = store.append(persisted, normal = true)
        assertTrue(result is ObservationStore.AppendResult.Written || result is ObservationStore.AppendResult.Rolled)
        assertArrayEquals(bytes, store.readAttachment(persisted, "node-tree"))
        return persisted
    }

    @Test fun ordinaryLogEvidencePressureCannotEvictRollingNodes() {
        val root = Files.createTempDirectory("obs-node-log-pressure").toFile()
        try {
            val store = ObservationStore(root)
            val session = UUID.randomUUID().toString()
            store.openSession(session)
            val node = persistRollingNode(store, session, 1L)
            val bytes = ByteArray(2 * 1024 * 1024) { 7 }
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val attachment = ObservationAttachment("sample", "sample.bin", "application/octet-stream",
                bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
            for (sequence in 2L..6L) {
                val event = ObservationEvent(1, UUID.randomUUID().toString(), session, sequence, 100 + sequence,
                    sequence, ObservationLevel.INFO, "runtime.foundation", "NORMAL_EVIDENCE", ObservationResult.SUCCESS,
                    null, "", ObservationCorrelation(), null, emptyMap(), null, null, null, listOf(attachment))
                val persisted = store.persistAttachments(event, mapOf("sample" to bytes))
                assertEquals(AttachmentAvailability.AVAILABLE, persisted.attachments.single().availability)
                val result = store.append(persisted, normal = true)
                assertTrue(result is ObservationStore.AppendResult.Written || result is ObservationStore.AppendResult.Rolled)
            }
            assertNotNull("Ordinary evidence pressure must not delete the independent node payload",
                store.readAttachment(node, "node-tree"))
            val retained = store.snapshotSessions().flatMap { snapshot ->
                snapshot.use { it.records().map { line -> line.event }.toList() }
            }
            assertTrue(retained.any { it.eventId == node.eventId })
            store.sealSession()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun nodeCapacityPressureCannotEvictOrdinaryEvidenceAcrossRestart() {
        val root = Files.createTempDirectory("obs-node-capacity-isolation").toFile()
        try {
            val store = ObservationStore(root)
            val session = UUID.randomUUID().toString()
            store.openSession(session)
            val bytes = ByteArray(2 * 1024 * 1024) { 7 }
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val attachment = ObservationAttachment("sample", "sample.bin", "application/octet-stream",
                bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
            val logs = (1L..3L).map { sequence ->
                val event = ObservationEvent(1, UUID.randomUUID().toString(), session, sequence, 100 + sequence,
                    sequence, ObservationLevel.INFO, "runtime.foundation", "NORMAL_EVIDENCE", ObservationResult.SUCCESS,
                    null, "", ObservationCorrelation(), null, emptyMap(), null, null, null, listOf(attachment))
                val persisted = store.persistAttachments(event, mapOf("sample" to bytes))
                assertEquals(AttachmentAvailability.AVAILABLE, persisted.attachments.single().availability)
                assertTrue(store.append(persisted, true) is ObservationStore.AppendResult.Written)
                persisted
            }
            val nodes = (4L..13L).map { persistRollingNode(store, session, it, 600 * 1024) }
            assertNull(store.readAttachment(nodes.first(), "node-tree"))
            assertNotNull(store.readAttachment(nodes.last(), "node-tree"))
            logs.forEach { assertArrayEquals(bytes, store.readAttachment(it, "sample")) }
            store.sealSession()
            val reopened = ObservationStore(root)
            reopened.openSession(UUID.randomUUID().toString())
            logs.forEach { assertArrayEquals(bytes, reopened.readAttachment(it, "sample")) }
            assertNotNull(reopened.readAttachment(nodes.last(), "node-tree"))
            reopened.sealSession()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun normalLogAndNodePersistenceDoNotAcquireEachOthersStorageLock() {
        val root = Files.createTempDirectory("obs-storage-lock-isolation").toFile()
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val store = ObservationStore(root)
            val session = UUID.randomUUID().toString()
            store.openSession(session)
            val node = synchronized(store) {
                executor.submit<ObservationEvent> { persistRollingNode(store, session, 1L) }
                    .get(5, TimeUnit.SECONDS)
            }
            val log = ObservationEvent(1, UUID.randomUUID().toString(), session, 2, 102, 2,
                ObservationLevel.INFO, "runtime.foundation", "NORMAL_EVIDENCE", ObservationResult.SUCCESS,
                null, "", ObservationCorrelation(), null, emptyMap(), null, null, null, emptyList())
            store.withNodeStorage {
                val result = executor.submit<ObservationStore.AppendResult> { store.append(log, normal = true) }
                    .get(5, TimeUnit.SECONDS)
                assertTrue(result is ObservationStore.AppendResult.Written)
            }
            assertNotNull(store.readAttachment(node, "node-tree"))
            val retained = store.snapshotSessions().flatMap { snapshot ->
                snapshot.use { it.records().map { line -> line.event }.toList() }
            }
            assertEquals(listOf(node.eventId, log.eventId), retained.map { it.eventId })
            store.sealSession()
        } finally {
            executor.shutdownNow()
            root.deleteRecursively()
        }
    }

    @Test fun rollingNodesContinueWhileExportSnapshotIsOpen() {
        val root = Files.createTempDirectory("obs-node-export-pressure").toFile()
        try {
            val store = ObservationStore(root)
            val session = UUID.randomUUID().toString()
            store.openSession(session)
            val initial = (1L..32L).map { persistRollingNode(store, session, it) }
            val firstBytes = checkNotNull(store.readAttachment(initial.first(), "node-tree"))
            val snapshots = store.snapshotSessions()
            val selected = try {
                // Complete a full second ring while the first ring is still selected.
                for (sequence in 33L..65L) persistRollingNode(store, session, sequence)
                assertNull(store.readAttachment(initial.first(), "node-tree"))
                val export = snapshots.single()
                val events = export.records().map { it.event }.toList()
                assertEquals(initial.map { it.eventId }, events.map { it.eventId })
                assertArrayEquals(firstBytes, export.readNodeAttachment(events.first(), "node-tree"))
                export.rewind()
                assertEquals(initial.map { it.eventId }, export.records().map { it.event.eventId }.toList())
                assertArrayEquals(firstBytes, export.readNodeAttachment(events.first(), "node-tree"))
                assertTrue(events.all { export.readNodeAttachment(it, "node-tree") != null })
                events
            } finally {
                snapshots.forEach { it.close() }
            }
            assertNull(snapshots.single().readNodeAttachment(initial.first(), "node-tree"))
            assertTrue(store.purgeExported(mapOf(session to ObservationStore.ExportCutoff(
                nodeSequence = 32L, nodeGroups = selected.associate { it.eventId to "normal" }))))
            val retained = store.snapshotSessions().flatMap { snapshot ->
                snapshot.use { it.records().map { line -> line.event }.toList() }
            }
            assertEquals((34L..65L).toList(), retained.filter { it.eventType == "PAGE_SNAPSHOT" }.map { it.sequence })
            assertTrue(retained.all { store.readAttachment(it, "node-tree") != null })
            store.sealSession()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun exportOfNormalNodeCannotConsumeItsLaterFaultArchive() {
        val root = Files.createTempDirectory("obs-export-node-promotion").toFile()
        try {
            val store = ObservationStore(root)
            val session = UUID.randomUUID().toString()
            store.openSession(session)
            val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
                transactionId = "child-1", windowIdentity = "window-3")
            val node = persistRollingNode(store, session, 1L, scope = scope)
            val bytes = checkNotNull(store.readAttachment(node, "node-tree"))
            val selected = store.snapshotSessions().single()
            val incident = ObservationIncident(UUID.randomUUID().toString(), "a".repeat(64),
                ObservationFailureClass.UNKNOWN, "PAGE_FAULT", firstSequence = 2L,
                firstWallTimeMillis = 1_700_000_000_000L)
            val fault = ObservationEvent(1, UUID.randomUUID().toString(), session, 2L,
                1_700_000_000_000L, 2L, ObservationLevel.WARN, "runtime.foundation",
                "PAGE_FAULT", ObservationResult.FAILURE, null, "", scope, null, emptyMap(),
                null, incident, null, emptyList())
            selected.use {
                assertTrue(store.append(store.prepareCycle(fault), false) is ObservationStore.AppendResult.Written)
                assertEquals(listOf(node.eventId), it.records().map { line -> line.event.eventId }.toList())
                assertArrayEquals(bytes, it.readNodeAttachment(node, "node-tree"))
            }
            assertTrue(store.purgeExported(mapOf(session to ObservationStore.ExportCutoff(
                nodeSequence = 1L, nodeGroups = mapOf(node.eventId to "normal")))))
            val archived = store.snapshotSessions().flatMap { snapshot ->
                snapshot.use { it.records().toList() }
            }
            assertEquals(listOf(node.eventId, fault.eventId), archived.map { it.event.eventId })
            assertTrue(archived.all { it.archiveGroup.startsWith("incidents/") })
            assertArrayEquals(bytes, store.readAttachment(node, "node-tree"))
            store.sealSession()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun repeatedNodeBytesSharePhysicalStorageAndSurviveRollingAndExportPrefixCleanup() {
        val root = Files.createTempDirectory("obs-shared-normal-nodes").toFile()
        val observation = Observation(root, FakeClock())
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
        val node = com.freedom.observation.api.ObservationFaultNode(
            "android.view.View", null, bounds, true, false, emptyList(),
            false, false, true, false, false, false, false, null, null, null, null, text = "same node")
        var submitted = 0L
        fun page(index: Int, label: String = "same node"): ObservationSubmission.Accepted {
            val accepted = observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "PAGE_SNAPSHOT", ObservationResult.SUCCESS, correlation = ObservationCorrelation(runId = "run-1",
                    generation = 1, pageIdentity = "page-$index", windowIdentity = "window-3"),
                attributes = mapOf("window_revision" to index.toString(), "captured_elapsed_ms" to "ms$index"),
                nonSensitiveContentConfirmed = true), nodes = { node.copy(text = label) }) as ObservationSubmission.Accepted
            submitted++
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (observation.stats().processed < submitted && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(observation.stats().processed >= submitted)
            return accepted
        }
        fun payloads() = File(root, "normal").listFiles().orEmpty().filter { it.name.startsWith("attachment-") }
        try {
            for (index in 1..36) page(index)
            assertEquals(1, payloads().size)
            assertEquals(32, File(root, "normal").listFiles().orEmpty().count { it.name.contains("--nodes-") })
            val different = page(37, "changed node")
            assertEquals(2, payloads().size)
            val done = CountDownLatch(1)
            val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            observation.export { result.set(it); done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            val archive = result.get()
            assertEquals(ObservationExportStatus.SUCCESS, archive.status)
            ZipFile(checkNotNull(archive.file)).use { zip ->
                val events = archiveLines(zip).map(ObservationCodec::decode)
                assertEquals((6..37).map { "page-$it" }, events.map { it.correlation.pageIdentity })
                assertEquals(32, events.map { it.eventId }.distinct().size)
                assertEquals((6..37).map { "ms$it" }, events.map { it.attributes["captured_elapsed_ms"] })
                assertTrue(events.all { it.attachments.single().availability == AttachmentAvailability.AVAILABLE })
                assertEquals(2, events.map { it.attachments.single().path }.distinct().size)
                assertEquals(different.eventId, events.last().eventId)
            }
            val later = page(38)
            assertTrue(archive.confirmSaved())
            assertEquals(1, payloads().size)
            val stored = ObservationStore(root)
            val retained = stored.snapshotSessions().flatMap { snap ->
                snap.use { it.records().map { line -> line.event }.toList() }
            }.single()
            assertEquals(later.eventId, retained.eventId)
            assertTrue(String(checkNotNull(stored.readAttachment(retained, "node-tree")), Charsets.UTF_8).contains("same node"))
        } finally {
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun sharedNodeFreezeKeepsOtherOwnersAndRestartPreservesBothArchives() {
        val root = Files.createTempDirectory("obs-shared-node-freeze").toFile()
        val store = ObservationStore(root)
        val session = UUID.randomUUID().toString()
        store.openSession(session)
        val bytes = """{"text":"safe node"}""".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val attachment = ObservationAttachment("node-tree", "node-tree.json", "application/json",
            bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
        val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
            transactionId = "child-1", windowIdentity = "window-3")
        fun page(seq: Long, owner: ObservationCorrelation): ObservationEvent {
            val event = ObservationEvent(1, UUID.randomUUID().toString(), session, seq,
                1_700_000_000_000L, seq, ObservationLevel.INFO, "runtime.foundation",
                "PAGE_SNAPSHOT", ObservationResult.SUCCESS, null, "", owner.copy(pageIdentity = "page-$seq"), null,
                mapOf("captured_elapsed_ms" to "ms$seq"), null, null, null, listOf(attachment))
            val persisted = store.persistAttachments(event, mapOf("node-tree" to bytes))
            assertEquals(AttachmentAvailability.AVAILABLE, persisted.attachments.single().availability)
            assertTrue(store.append(persisted, true) is ObservationStore.AppendResult.Written)
            return persisted
        }
        try {
            val first = page(1, scope)
            val second = page(2, scope)
            val unrelated = page(3, scope.copy(taskId = "other-task", transactionId = "other-child"))
            assertEquals(1, File(root, "normal").listFiles().orEmpty().count { it.name.startsWith("attachment-") })
            val incident = ObservationIncident(UUID.randomUUID().toString(), "a".repeat(64),
                ObservationFailureClass.UNKNOWN, "PAGE_FAULT", firstSequence = 4,
                firstWallTimeMillis = 1_700_000_000_000L)
            val fault = ObservationEvent(1, UUID.randomUUID().toString(), session, 4,
                1_700_000_000_000L, 4, ObservationLevel.WARN, "runtime.foundation",
                "PAGE_FAULT", ObservationResult.FAILURE, null, "", scope, null, emptyMap(),
                null, incident, null, emptyList())
            assertTrue(store.append(store.prepareCycle(fault), false) is ObservationStore.AppendResult.Written)
            val frozen = File(root, "incidents").listFiles().orEmpty().single()
            assertEquals(2, frozen.listFiles().orEmpty().count { it.name.contains("--nodes-") })
            assertEquals(1, frozen.listFiles().orEmpty().count { it.name.startsWith("attachment-") })
            assertEquals(1, File(root, "normal").listFiles().orEmpty().count { it.name.startsWith("attachment-") })
            for (event in listOf(first, second, unrelated)) assertArrayEquals(bytes, store.readAttachment(event, "node-tree"))
            assertTrue(store.purgeExported(mapOf(session to ObservationStore.ExportCutoff(nodeSequence = 1,
                nodeGroups = mapOf(first.eventId to "incidents/${frozen.name}")))))
            assertEquals(1, frozen.listFiles().orEmpty().count { it.name.startsWith("attachment-") })
            assertArrayEquals(bytes, store.readAttachment(second, "node-tree"))
            store.sealSession()
            val restored = ObservationStore(root)
            restored.openSession(UUID.randomUUID().toString())
            assertArrayEquals(bytes, restored.readAttachment(second, "node-tree"))
            assertArrayEquals(bytes, restored.readAttachment(unrelated, "node-tree"))
            assertTrue(restored.purgeExported(mapOf(session to ObservationStore.ExportCutoff(nodeSequence = 3,
                nodeGroups = mapOf(second.eventId to "incidents/${frozen.name}", unrelated.eventId to "normal")))))
            assertTrue(File(root, "normal").listFiles().orEmpty().none { it.name.startsWith("attachment-") })
            assertTrue(frozen.listFiles().orEmpty().none { it.name.startsWith("attachment-") })
            restored.sealSession()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun nodeWriterRetainsLatestPendingWhileLogsContinueAndExportKeepsLateNode() {
        val root = Files.createTempDirectory("obs-node-independent").toFile()
        val observation = Observation(root, FakeClock())
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicLong()
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
        val node = com.freedom.observation.api.ObservationFaultNode(
            "android.view.View", null, bounds, true, false, emptyList(),
            false, false, true, false, false, false, false, null, null, null, null, text = "safe node")
        fun page(index: Int): ObservationSubmission.Accepted {
            val fact = ObservationRecord(ObservationLevel.INFO, "runtime.foundation", "PAGE_SNAPSHOT",
                ObservationResult.SUCCESS, correlation = ObservationCorrelation(runId = "run-1",
                    generation = 1, pageIdentity = "page-$index", windowIdentity = "window-3"),
                attributes = mapOf("window_revision" to index.toString()), nonSensitiveContentConfirmed = true)
            return observation.submit(fact, nodes = {
                calls.incrementAndGet()
                if (index == 1) {
                    entered.countDown()
                    check(release.await(15, TimeUnit.SECONDS))
                }
                node.copy(text = "page $index")
            }) as ObservationSubmission.Accepted
        }
        fun awaitProcessed(count: Long) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (observation.stats().processed < count && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(observation.stats().processed >= count)
        }
        try {
            val first = page(1)
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1")
            val start = observation.submit(record("round start").copy(correlation = scope,
                cycle = ObservationCycle("private-messages", "root-1", ObservationCyclePhase.START))) as ObservationSubmission.Accepted
            val second = page(2)
            val latest = page(3)
            val log = observation.submit(record("log after nodes").copy(correlation = scope,
                cycle = ObservationCycle("private-messages", "root-1", ObservationCyclePhase.COMPLETE))) as ObservationSubmission.Accepted
            awaitProcessed(2)
            assertEquals(0L, observation.stats().nodeProcessingDrops)
            assertEquals(1L, observation.stats().normalNodeSuperseded)
            assertEquals(1L, calls.get())
            val done = CountDownLatch(1)
            val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            observation.export { result.set(it); done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            val archive = result.get()
            assertEquals(ObservationExportStatus.SUCCESS, archive.status)
            ZipFile(checkNotNull(archive.file)).use { zip ->
                val events = archiveLines(zip).map(ObservationCodec::decode)
                assertEquals(listOf(start.eventId, log.eventId), events.map { it.eventId })
                assertEquals("VALID", events.last().attributes["obs_cycle_commit"])
            }
            release.countDown()
            awaitProcessed(4)
            assertTrue(archive.confirmSaved())
            val retained = ObservationStore(root).snapshotSessions().flatMap { snap ->
                snap.use { it.records().map { line -> line.event }.toList() }
            }
            assertEquals(setOf(first.eventId, latest.eventId), retained.map { it.eventId }.toSet())
            assertTrue(retained.none { it.eventId == second.eventId })
            assertTrue(retained.all { it.attachments.single().availability == AttachmentAvailability.AVAILABLE })
            assertEquals(2L, calls.get())
        } finally {
            release.countDown()
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun pendingNodeCanFreezeWithOriginalFaultAfterLogPersistence() {
        val root = Files.createTempDirectory("obs-late-node-freeze").toFile()
        val observation = Observation(root, FakeClock())
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
            transactionId = "child-1", pageIdentity = "page-1", windowIdentity = "window-3")
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
        val node = com.freedom.observation.api.ObservationFaultNode(
            "android.view.View", null, bounds, true, false, emptyList(),
            false, false, true, false, false, false, false, null, null, null, null, text = "safe node")
        try {
            val page = observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "PAGE_SNAPSHOT", ObservationResult.SUCCESS, correlation = scope,
                nonSensitiveContentConfirmed = true), nodes = {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                node
            }) as ObservationSubmission.Accepted
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            val fault = observation.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                "PAGE_FAULT", ObservationResult.FAILURE, correlation = scope,
                faultClass = ObservationFailureClass.UNKNOWN)) as ObservationSubmission.Accepted
            fun awaitCount(count: Long) {
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (observation.stats().processed < count && System.nanoTime() < deadline) Thread.sleep(5)
                assertTrue(observation.stats().processed >= count)
            }
            awaitCount(1)
            release.countDown()
            awaitCount(2)
            val incident = File(root, "incidents").listFiles().orEmpty().single()
            val frozen = incident.listFiles().orEmpty().filter { it.name.contains("--nodes-") }
                .flatMap { it.readLines().map(ObservationCodec::decode) }
            assertEquals(listOf(page.eventId), frozen.map { it.eventId })
            assertEquals(AttachmentAvailability.AVAILABLE, frozen.single().attachments.single().availability)
            assertNotNull(fault.association.join().incidentId)
        } finally {
            release.countDown()
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun faultFreezesRetainedPriorNodesAndReusesExactPayloadWithoutAbsorbingLaterPages() {
        val root = Files.createTempDirectory("obs-freeze-nodes").toFile()
        val observation = Observation(root, FakeClock())
        val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
            transactionId = "child-1", windowIdentity = "window-3")
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 100, 100)
        val node = com.freedom.observation.api.ObservationFaultNode(
            "android.view.View", null, bounds, true, false, emptyList(),
            false, false, true, false, false, false, false, null, null, null, null, text = "original")
        fun awaitWritten(sequence: Long) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (observation.stats().processed < sequence && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(observation.stats().processed >= sequence)
        }
        fun page(version: Long, task: String = "root-1", transaction: String = "child-1"): ObservationSubmission.Accepted {
            val accepted = observation.submit(ObservationRecord(
                ObservationLevel.INFO, "runtime.foundation", "PAGE_SNAPSHOT", ObservationResult.SUCCESS,
                correlation = scope.copy(taskId = task, transactionId = transaction, pageIdentity = "page-$version"),
                attributes = mapOf("captured_elapsed_ms" to "ms$version", "window_revision" to version.toString(),
                    "connection_generation" to "1", "configuration_generation" to "1"),
                nonSensitiveContentConfirmed = true
            ), nodes = { node.copy(text = "page $version") }) as ObservationSubmission.Accepted
            awaitWritten(accepted.sequence)
            return accepted
        }
        val release = CountDownLatch(1)
        try {
            val before = page(1, transaction = "earlier-child")
            val unrelated = page(2, task = "other-task")
            // These facts crowd the old node out of the incident's short event-reference list.
            for (i in 1..40) {
                val accepted = observation.submit(record("step $i").copy(correlation = scope))
                    as ObservationSubmission.Accepted
                awaitWritten(accepted.sequence)
            }
            val exact = page(3)
            val entered = CountDownLatch(1)
            val captures = AtomicLong(0)
            val occurrence = System.nanoTime()
            observation.installSceneSource(nodeReader = { _, _ ->
                captures.incrementAndGet()
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                ObservationFaultScene(windowId = 3, windowBounds = bounds, pageVersion = 3,
                    nodes = { node.copy(text = "page 3") }, captureStartedAtNanos = occurrence + 4_000_000L,
                    capturedRevision = 3, finishedRevision = 3, nodeCapturedElapsedMillis = 3)
            }) { _, _ -> ObservationFaultScene(screenshotReason = "PLATFORM_ERROR") }
            val fault = observation.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                "PAGE_FAULT", ObservationResult.FAILURE, reason = "TEST_FAULT",
                correlation = scope.copy(pageIdentity = "page-3"),
                attributes = mapOf("connection_generation" to "1", "configuration_generation" to "1",
                    "window_revision" to "3"), nonSensitiveContentConfirmed = true,
                faultClass = ObservationFailureClass.UNKNOWN), ObservationFaultRequest(occurrence)) as ObservationSubmission.Accepted
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            awaitWritten(fault.sequence)
            val later = page(4)
            release.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (observation.recent().none { it.eventType == "PAGE_FAULT_SCENE" &&
                    it.attributes["node_ref_seq"] == "seq${exact.sequence}" } &&
                System.nanoTime() < deadline) Thread.sleep(5)
            val scene = observation.recent().single { it.eventType == "PAGE_FAULT_SCENE" && it.attributes["scene_part"] == "NODES" }
            awaitWritten(scene.sequence)
            assertEquals(1L, captures.get())
            assertEquals(fault.eventId, scene.correlation.parentEventId)
            assertEquals("seq${exact.sequence}", scene.attributes["node_ref_seq"])
            assertEquals("seq${fault.sequence}", scene.attributes["fault_seq"])
            assertEquals("ms3", scene.attributes["node_capture_elapsed_ms"])
            assertEquals("ms${occurrence / 1_000_000L}", scene.attributes["fault_elapsed_ms"])
            assertEquals("PRIOR_SNAPSHOT", scene.attributes["node_origin"])
            assertEquals("4", scene.attributes["capture_delay_ms"])
            assertEquals("PLATFORM_ERROR", observation.recent().single { it.eventType == "PAGE_FAULT_SCENE" &&
                it.attributes["scene_part"] == "SCREENSHOT" }.attachments.single().missingReason)
            val incident = File(root, "incidents").listFiles().orEmpty().single()
            val frozen = incident.listFiles().orEmpty().filter { it.name.contains("--nodes-") }
                .flatMap { it.readLines().map(ObservationCodec::decode) }
            assertEquals(setOf(before.eventId, exact.eventId), frozen.map { it.eventId }.toSet())
            assertEquals(2, incident.listFiles().orEmpty().count { it.name.startsWith("attachment-") })
            val normal = File(root, "normal").listFiles().orEmpty().filter { it.name.contains("--nodes-") }
                .flatMap { it.readLines().map(ObservationCodec::decode) }
            assertEquals(setOf(unrelated.eventId, later.eventId), normal.map { it.eventId }.toSet())

            val done = CountDownLatch(1)
            val exported = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            observation.export { exported.set(it); done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            val result = exported.get()
            assertEquals(ObservationExportStatus.SUCCESS, result.status)
            ZipFile(checkNotNull(result.file)).use { zip ->
                val events = archiveLines(zip).map(ObservationCodec::decode)
                val source = events.single { it.eventId == exact.eventId }.attachments.single()
                val captured = events.single { it.eventId == scene.eventId }.attachments.single { it.attachmentId == "node-tree" }
                assertEquals(AttachmentAvailability.AVAILABLE, captured.availability)
                assertEquals(source.sha256, captured.sha256)
                assertEquals(source.path, captured.path)
                assertTrue(zip.getInputStream(zip.getEntry(checkNotNull(captured.path))).bufferedReader()
                    .use { it.readText() }.contains("page 3"))
            }
            assertTrue(result.confirmSaved())
            assertTrue(File(root, "incidents").walkTopDown().none { it.isFile && it.name.startsWith("attachment-") })
        } finally {
            release.countDown()
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun explicitFaultEvidencePreservesOutcomeAndReadsOnce() {
        val dir = Files.createTempDirectory("obs-admission-evidence").toFile()
        try {
            Observation(dir, FakeClock(), startWorker = false).use { observation ->
                val read = CountDownLatch(1)
                val calls = AtomicLong(0)
                val now = System.nanoTime()
                val fact = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "ADMISSION",
                    ObservationResult.UNKNOWN, reason = "automatic:INBOX_SEARCH_STRUCTURE",
                    correlation = ObservationCorrelation(runId = "run-1", generation = 1L, windowIdentity = "window-3"),
                    attributes = mapOf("connection_generation" to "1", "configuration_generation" to "1",
                        "window_revision" to "1"), nonSensitiveContentConfirmed = true)
                val evidence = ObservationFaultRequest(now) {
                    calls.incrementAndGet()
                    read.countDown()
                    ObservationFaultScene(nodeReason = "BUSY", screenshotReason = "BUSY")
                }
                // Ordinary admission observations are not incidents or capture requests.
                val waiting = observation.submit(fact) as ObservationSubmission.Accepted
                assertNull(waiting.association.join().incidentId)
                assertFalse(waiting.association.join().captureScene)
                assertEquals(0L, calls.get())
                val authorized = fact.copy(eventType = "PAGE_FAULT", reason = "TEST_FAULT",
                    faultClass = ObservationFailureClass.UNKNOWN,
                    correlation = fact.correlation.copy(taskId = "task-1", transactionId = "transaction-1"))
                val first = observation.submit(authorized, evidence) as ObservationSubmission.Accepted
                assertTrue(first.association.join().captureScene)
                assertTrue(read.await(2, TimeUnit.SECONDS))
                val deadline = System.nanoTime() + 2_000_000_000L
                while (observation.recent().none { it.eventType == "PAGE_FAULT_SCENE" && it.attributes["scene_part"] == "SCREENSHOT" } &&
                    System.nanoTime() < deadline) Thread.sleep(10)
                assertTrue(observation.recent().any { it.eventType == "PAGE_FAULT_SCENE" && it.attributes["scene_part"] == "SCREENSHOT" })
                assertTrue(observation.recent().any { it.result == ObservationResult.UNKNOWN && it.eventType == "ADMISSION" })
                assertFalse(observation.recent().any { it.eventType == "ADMISSION" && it.incident != null })
                assertTrue(observation.recent().any { it.result == ObservationResult.UNKNOWN && it.eventType == "PAGE_FAULT" && it.incident != null })
                assertEquals(1L, calls.get())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun sourceScenePolicyPreservesOriginalScopeAndExactContext() {
        val scope = ObservationCorrelation(runId = "run-7", generation = 7,
            taskId = "task-1", transactionId = "leaf-1", pageIdentity = "page-3")
        val empty = ObservationCorrelation()
        val at = System.nanoTime()
        fun input(status: String, fault: Boolean = false): ObservationRecord {
            val nature = when {
                fault -> ObservationNature.FAULT
                status == "PARTIAL" || status == "CONTENT_CONFLICT" -> ObservationNature.ANOMALY
                else -> ObservationNature.NORMAL
            }
            return ObservationRecord.fromInput("input-1", 6, 3, 2, true, status, nature = nature)
                .inRound(testRound("a".repeat(64), "b".repeat(64)))
        }
        fun runtime(kind: String, owner: ObservationCorrelation, reason: String? = "SOURCE_ISSUE",
                    nature: ObservationNature = ObservationNature.ANOMALY, gestureStatus: String? = null) =
            ObservationRecord.fromRuntime(kind, "UNKNOWN", reason, owner, emptyMap(), nature, gestureStatus)
        val ocr = ObservationRecord(ObservationLevel.WARN, "ocr.host", "OCR_CLIENT_REQUEST_FINISHED",
            ObservationResult.FAILURE, reason = "BIND_REJECTED", correlation = scope,
            nonFaultNature = ObservationNature.ANOMALY, nonSensitiveContentConfirmed = true)
        val cases = listOf(
            input("PARTIAL") to true,
            input("CONTENT_CONFLICT") to true,
            input("UNKNOWN", fault = true) to true,
            input("UNKNOWN") to false,
            input("CANCELLED") to false,
            input("PARTIAL").copy(eventType = "INPUT_SEGMENT_CONFIRMED") to false,
            ocr to true,
            ocr.copy(faultClass = ObservationFailureClass.UNKNOWN) to true,
            ocr.copy(correlation = scope.copy(transactionId = null)) to false,
            ocr.copy(correlation = empty, faultClass = ObservationFailureClass.UNKNOWN) to false,
            ocr.copy(nonFaultNature = ObservationNature.NORMAL) to false,
            runtime("PAGE_ISSUE", scope) to true,
            runtime("PAGE_ISSUE", empty.copy(transactionId = "leaf-1")) to true,
            runtime("PAGE_ISSUE", empty.copy(taskId = "task-1")) to true,
            runtime("PAGE_ISSUE", empty.copy(pageIdentity = "page-3")) to true,
            runtime("PAGE_ISSUE", empty.copy(windowIdentity = "window-3")) to false,
            runtime("PAGE_ISSUE", scope, "BEFORE_INPUT_UNAVAILABLE", ObservationNature.NORMAL) to false,
            runtime("ACTION_RESULT", scope, gestureStatus = "FAILED") to true,
            runtime("ACTION_RESULT", empty, gestureStatus = "FAILED") to false,
            runtime("PAGE_ISSUE", scope, nature = ObservationNature.FAULT) to false,
            runtime("ADMISSION", scope, nature = ObservationNature.FAULT) to false,
            ocr.copy(component = "ai.generation") to false
        )
        for ((fact, expected) in cases) {
            val root = Files.createTempDirectory("obs-source-scene-policy").toFile()
            val observation = Observation(root, FakeClock(), startWorker = false)
            val called = CountDownLatch(2)
            val screenshot = AtomicReference<Pair<ObservationCorrelation, Long>>()
            val nodes = AtomicReference<Pair<ObservationCorrelation, Long>>()
            val reads = AtomicLong(0)
            try {
                observation.installSceneSource(nodeReader = { origin, time ->
                    nodes.set(origin to time)
                    reads.incrementAndGet()
                    called.countDown()
                    ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE")
                }) { origin, time ->
                    screenshot.set(origin to time)
                    reads.incrementAndGet()
                    called.countDown()
                    ObservationFaultScene(screenshotReason = "PLATFORM_ERROR")
                }
                val accepted = observation.submit(fact, occurredAtNanos = at) as ObservationSubmission.Accepted
                assertNull(accepted.association.join().rejection)
                val event = observation.recent().single { it.eventId == accepted.eventId }
                assertEquals(fact.nature, event.nature)
                assertEquals(fact.result, event.result)
                assertEquals(fact.correlation, event.correlation)
                assertEquals(expected, event.attributes.containsKey("scene_state"))
                if (expected) {
                    assertEquals("REQUESTED", event.attributes["scene_state"])
                    assertTrue(called.await(2, TimeUnit.SECONDS))
                    assertEquals(fact.correlation to at, nodes.get())
                    assertEquals(fact.correlation to at, screenshot.get())
                }
                observation.close()
                assertTrue(observation.awaitTermination())
                assertEquals("capture count for ${fact.component}/${fact.eventType}/${fact.reason}",
                    if (expected) 2L else 0L, reads.get())
            } finally {
                observation.close()
                observation.awaitTermination()
                root.deleteRecursively()
            }
        }
        // Explicit source context overrides fallback time and supplies exactly one screenshot read.
        val root = Files.createTempDirectory("obs-exact-source-context").toFile()
        val observation = Observation(root, FakeClock(), startWorker = false)
        val calls = AtomicLong(0)
        val defaultCalls = AtomicLong(0)
        val nodeTime = AtomicLong(0)
        val called = CountDownLatch(2)
        try {
            observation.installSceneSource(nodeReader = { _, time ->
                nodeTime.set(time)
                called.countDown()
                ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE")
            }) { _, _ ->
                defaultCalls.incrementAndGet()
                ObservationFaultScene(screenshotReason = "BUSY")
            }
            val incorrectlyClassifiedUnknown = runtime("UNKNOWN_EVENT", scope)
                .copy(attributes = mapOf("event_origin" to "UNKNOWN"))
            val rejected = observation.submit(incorrectlyClassifiedUnknown, ObservationFaultRequest(at) {
                calls.incrementAndGet()
                called.countDown()
                ObservationFaultScene(screenshotReason = "PLATFORM_ERROR")
            }, occurredAtNanos = at + 1000000) as ObservationSubmission.Rejected
            assertEquals(ObservationRejectReason.INVALID_INPUT, rejected.reason)
            assertEquals(0L, calls.get())

            val unknown = runtime("UNKNOWN_EVENT", scope, nature = ObservationNature.UNKNOWN)
                .copy(attributes = mapOf("event_origin" to "UNKNOWN"))
            val receipt = observation.submit(unknown, ObservationFaultRequest(at) {
                calls.incrementAndGet()
                called.countDown()
                ObservationFaultScene(screenshotReason = "PLATFORM_ERROR")
            }, occurredAtNanos = at + 1000000) as ObservationSubmission.Accepted
            assertNull(receipt.association.join().incidentId)
            assertTrue(called.await(2, TimeUnit.SECONDS))
            assertEquals(at, nodeTime.get())
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (observation.recent().count { it.correlation.parentEventId == receipt.eventId } < 2 &&
                System.nanoTime() < deadline) Thread.sleep(5)
            val parts = observation.recent().filter { it.correlation.parentEventId == receipt.eventId }
            assertEquals(setOf("NODES", "SCREENSHOT"), parts.map { it.attributes["scene_part"] }.toSet())
            assertTrue(parts.all { it.attributes["trigger_elapsed_ms"] == "ms${at / 1_000_000L}" })
            assertTrue(parts.all { it.incident == null })
            assertEquals(1L, calls.get())
            assertEquals(0L, defaultCalls.get())
        } finally {
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
    }

    @Test fun declaredPageFaultUsesInstalledSceneSourceWithoutSecondCallerReader() {
        val root = Files.createTempDirectory("obs-input-fault-source").toFile()
        val observation = Observation(root, FakeClock(), startWorker = false)
        val calls = AtomicLong(0)
        val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
            transactionId = "leaf-1", requestId = "input-1")
        val occurredAt = System.nanoTime()
        val received = AtomicReference<Pair<ObservationCorrelation, Long>>()
        try {
            observation.installSceneSource(nodeReader = { _, _ -> ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE") }) { origin, at ->
                calls.incrementAndGet()
                received.set(origin to at)
                ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE", screenshotReason = "PLATFORM_ERROR")
            }
            val unknown = ObservationRecord(ObservationLevel.WARN, "input.execution", "INPUT_RESULT",
                ObservationResult.UNKNOWN, reason = "UNKNOWN", correlation = scope,
                attributes = mapOf("attempted_segments" to "1", "last_write_unverified" to "true"),
                cycle = ObservationCycle("private-messages", "root-1", ObservationCyclePhase.STEP),
                nonSensitiveContentConfirmed = true)
            val normal = observation.submit(unknown, occurredAtNanos = occurredAt) as ObservationSubmission.Accepted
            assertNull(normal.association.join().incidentId)
            assertFalse(normal.association.join().captureScene)
            assertEquals(0L, calls.get())
            val actual = observation.submit(unknown.copy(faultClass = ObservationFailureClass.UNKNOWN),
                occurredAtNanos = occurredAt) as ObservationSubmission.Accepted
            assertNotNull(actual.association.join().incidentId)
            assertTrue(actual.association.join().captureScene)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (observation.recent().none { it.eventType == "PAGE_FAULT_SCENE" && it.attributes["scene_part"] == "SCREENSHOT" } &&
                System.nanoTime() < deadline) Thread.sleep(5)
            val scene = observation.recent().single { it.eventType == "PAGE_FAULT_SCENE" && it.attributes["scene_part"] == "SCREENSHOT" }
            assertEquals(scope to occurredAt, received.get())
            assertEquals(1L, calls.get())
            assertEquals(actual.eventId, scene.correlation.parentEventId)
            assertEquals(actual.association.join().incidentId, scene.incident?.incidentId)
            assertEquals("PLATFORM_ERROR", scene.attachments.single { it.attachmentId == "screenshot" }.missingReason)
        } finally {
            observation.close()
            root.deleteRecursively()
        }
    }

    @Test fun liveFaultNodesAndScreenshotAreDispatchedAndSavedIndependently() {
        for (blockNodes in listOf(false, true)) {
            val root = Files.createTempDirectory("obs-independent-fault-parts").toFile()
            val observation = Observation(root, ObservationPipeline.SystemClock)
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
            val node = com.freedom.observation.api.ObservationFaultNode("android.view.View", null, bounds,
                true, false, emptyList(), false, false, true, false, false, false, false,
                null, null, null, null, text = "live target")
            fun blocked() {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
            }
            try {
                observation.installSceneSource(nodeReader = { _, _ ->
                    if (blockNodes) blocked()
                    ObservationFaultScene(windowId = 3, windowBounds = bounds, nodes = { node },
                        nodeCapturedLive = true, nodeCapturedElapsedMillis = 20,
                        capturedRevision = 4, finishedRevision = 4)
                }) { _, _ ->
                    if (!blockNodes) blocked()
                    ObservationFaultScene(windowId = 3, screenshotReason = "PLATFORM_ERROR")
                }
                val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                    "PAGE_FAULT", ObservationResult.FAILURE, reason = "TEST_FAULT",
                    correlation = ObservationCorrelation(runId = "run-1", generation = 1,
                        taskId = "task-1", transactionId = "leaf-1"),
                    faultClass = ObservationFailureClass.UNKNOWN,
                    nonSensitiveContentConfirmed = true)
                val submission = observation.submit(trigger, ObservationFaultRequest(System.nanoTime()))
                assertTrue("Expected accepted fault trigger, got $submission", submission is ObservationSubmission.Accepted)
                val parent = submission as ObservationSubmission.Accepted
                assertNotNull(parent.association.join().incidentId)
                assertTrue(parent.association.join().captureScene)
                assertTrue(entered.await(2, TimeUnit.SECONDS))
                val firstPart = if (blockNodes) "SCREENSHOT" else "NODES"
                fun part(name: String) = observation.recent().firstOrNull {
                    it.correlation.parentEventId == parent.eventId && it.attributes["scene_part"] == name &&
                        it.attachments.none { a -> a.missingReason == "PENDING_PERSISTENCE" }
                }
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                while (part(firstPart) == null && System.nanoTime() < deadline) Thread.sleep(5)
                val first = requireNotNull(part(firstPart))
                assertEquals(parent.association.join().incidentId, first.incident?.incidentId)
                if (blockNodes) {
                    assertEquals("PLATFORM_ERROR", first.attachments.single().missingReason)
                } else {
                    assertEquals("ACTIVE_CAPTURE", first.attributes["node_origin"])
                    assertEquals(AttachmentAvailability.AVAILABLE, first.attachments.single().availability)
                }
                assertNull(part(if (blockNodes) "NODES" else "SCREENSHOT"))
                release.countDown()
                val otherPart = if (blockNodes) "NODES" else "SCREENSHOT"
                val otherDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                while (part(otherPart) == null && System.nanoTime() < otherDeadline) Thread.sleep(5)
                assertNotNull(part(otherPart))
            } finally {
                release.countDown()
                observation.close()
                observation.awaitTermination()
                root.deleteRecursively()
            }
        }
    }

    @Test fun queuedMissingSceneIsNotPublishedBeforeItsAssociation() {
        val root = Files.createTempDirectory("obs-scene-association-publication").toFile()
        val observation = Observation(root, ObservationPipeline.SystemClock)
        val releaseScreenshot = CountDownLatch(1)
        val releaseNodes = CountDownLatch(1)
        val pipeline = Observation::class.java.getDeclaredField("pipeline").apply { isAccessible = true }.get(observation)
        val incidentLock = pipeline.javaClass.getDeclaredField("incidentLock").apply { isAccessible = true }.get(pipeline)
        try {
            observation.installSceneSource(nodeReader = { _, _ ->
                check(releaseNodes.await(10, TimeUnit.SECONDS))
                ObservationFaultScene(nodeReason = "PLATFORM_ERROR")
            }) { _, _ ->
                check(releaseScreenshot.await(10, TimeUnit.SECONDS))
                ObservationFaultScene(screenshotReason = "PLATFORM_ERROR")
            }
            val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                "PAGE_FAULT", ObservationResult.FAILURE, reason = "TEST_FAULT",
                correlation = ObservationCorrelation(runId = "run-1", generation = 1,
                    taskId = "task-1", transactionId = "leaf-1"),
                faultClass = ObservationFailureClass.UNKNOWN, nonSensitiveContentConfirmed = true)
            val parent = observation.submit(trigger, ObservationFaultRequest(System.nanoTime()))
                as ObservationSubmission.Accepted
            val incident = requireNotNull(parent.association.get(5, TimeUnit.SECONDS).incidentId)
            // Pause the existing association owner after the trigger is resolved.
            // The screenshot is still read and admitted without waiting for it.
            synchronized(incidentLock) {
                releaseScreenshot.countDown()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                while (observation.stats().accepted < 2 && System.nanoTime() < deadline) Thread.sleep(5)
                assertEquals(2L, observation.stats().accepted)
                assertTrue(observation.recent().none {
                    it.correlation.parentEventId == parent.eventId && it.attributes["scene_part"] == "SCREENSHOT"
                })
            }
            fun screenshot() = observation.recent().singleOrNull {
                it.correlation.parentEventId == parent.eventId && it.attributes["scene_part"] == "SCREENSHOT"
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (screenshot() == null && System.nanoTime() < deadline) Thread.sleep(5)
            val scene = requireNotNull(screenshot())
            assertEquals(incident, scene.incident?.incidentId)
            assertEquals("PLATFORM_ERROR", scene.attachments.single().missingReason)
            assertTrue(observation.recent().none {
                it.correlation.parentEventId == parent.eventId && it.attributes["scene_part"] == "NODES"
            })
        } finally {
            releaseScreenshot.countDown()
            releaseNodes.countDown()
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
    }

    @Test fun independentScenePartsRequireSamePersistedTriggerAndCompleteNodeTree() {
        val incidents = com.freedom.observation.incident.ObservationIncidents()
        val owner = ObservationIncident(UUID.randomUUID().toString(), "a".repeat(64),
            ObservationFailureClass.UNKNOWN, "PAGE_FAULT")
        val parent = UUID.randomUUID().toString()
        val session = UUID.randomUUID().toString()
        val node = ObservationAttachment("node-tree", "node-tree.json", "application/json", 1,
            "a".repeat(64), AttachmentAvailability.AVAILABLE)
        val screenshot = ObservationAttachment("screenshot", "screenshot.jpg", "image/jpeg", 1,
            "b".repeat(64), AttachmentAvailability.AVAILABLE)
        fun part(name: String, attachment: ObservationAttachment, sequence: Long) = ObservationEvent(
            1, UUID.randomUUID().toString(), session, sequence, 1_700_000_000_000L, sequence,
            ObservationLevel.INFO, "runtime.foundation", "PAGE_FAULT_SCENE", ObservationResult.SUCCESS,
            null, "", ObservationCorrelation(parentEventId = parent), null, mapOf("scene_part" to name),
            null, owner, null, listOf(attachment))
        val n = part("NODES", node, 2)
        val s = part("SCREENSHOT", screenshot, 3)
        assertTrue(incidents.completeScene(s, listOf(n)))
        assertTrue(incidents.completeScene(n, listOf(s)))
        assertFalse(incidents.completeScene(s, emptyList()))
        assertFalse(incidents.completeScene(s, listOf(n.copy(
            correlation = n.correlation.copy(parentEventId = UUID.randomUUID().toString())))))
        assertFalse(incidents.completeScene(s, listOf(n.copy(
            incident = owner.copy(incidentId = UUID.randomUUID().toString())))))
        assertFalse(incidents.completeScene(s, listOf(n.copy(
            attributes = n.attributes + ("node_read" to "BUDGET_NODES")))))
        assertFalse(incidents.completeScene(s, listOf(n.copy(attachments = listOf(
            node.copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "PENDING_PERSISTENCE"))))))
    }

    @Test fun explicitAndUnknownCaptureAttemptsSurviveFullLogQueue() {
        for ((unknown, automatic) in listOf(false to false, true to false, false to true)) {
            val root = Files.createTempDirectory("obs-capture-full").toFile()
            try {
                Observation(root, FakeClock(), queueCapacity = 1, reservedCapacity = 1, startWorker = false).use { observation ->
                    repeat(2) { assertTrue(observation.submit(record("queue $it", ObservationLevel.ERROR)) is ObservationSubmission.Accepted) }
                    val called = CountDownLatch(1)
                    val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "task-1", transactionId = "leaf-1")
                    val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                        if (unknown) "UNKNOWN_EVENT" else if (automatic) "PAGE_ISSUE" else "PAGE_FAULT",
                        ObservationResult.UNKNOWN, correlation = scope,
                        attributes = if (unknown) mapOf("event_origin" to "UNKNOWN") else emptyMap(),
                        nonSensitiveContentConfirmed = true,
                        faultClass = if (unknown || automatic) null else ObservationFailureClass.UNKNOWN)
                    val rejected = if (automatic) {
                        observation.installSceneSource(nodeReader = { _, _ ->
                            ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE")
                        }) { _, _ ->
                            called.countDown()
                            ObservationFaultScene(screenshotReason = "BUSY")
                        }
                        observation.submit(trigger, occurredAtNanos = System.nanoTime())
                    } else observation.submit(trigger, ObservationFaultRequest(System.nanoTime()) {
                        called.countDown()
                        ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE", screenshotReason = "BUSY")
                    })
                    assertTrue(rejected is ObservationSubmission.Rejected)
                    assertEquals(ObservationRejectReason.QUEUE_FULL, (rejected as ObservationSubmission.Rejected).reason)
                    assertTrue(called.await(2, TimeUnit.SECONDS))
                }
            } finally { root.deleteRecursively() }
        }
    }

    @Test fun rejectedTriggerPreservesIndependentSceneWithoutInventingIncident() {
        val root = Files.createTempDirectory("obs-capture-unlinked").toFile()
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "task-1",
                    transactionId = "leaf-1", actionId = "action-1")
                val existing = observation.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                    "PAGE_FAULT", ObservationResult.UNKNOWN, correlation = scope,
                    faultClass = ObservationFailureClass.UNKNOWN)) as ObservationSubmission.Accepted
                assertNotNull(existing.association.join().incidentId)
                val calls = AtomicLong(0)
                val request = ObservationFaultRequest(System.nanoTime()) {
                    calls.incrementAndGet()
                    ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE", screenshotReason = "PLATFORM_ERROR")
                }
                val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "UNKNOWN_EVENT",
                    ObservationResult.UNKNOWN, message = "token=private", correlation = scope,
                    attributes = mapOf("event_origin" to "UNKNOWN"), nonSensitiveContentConfirmed = true)
                assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                    (observation.submit(trigger, request) as ObservationSubmission.Rejected).reason)
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                while (observation.recent().none { it.eventType == "PAGE_PREPRESERVED_SCENE" && it.attributes["scene_part"] == "SCREENSHOT" } &&
                    System.nanoTime() < deadline) Thread.sleep(5)
                val scene = observation.recent().single { it.eventType == "PAGE_PREPRESERVED_SCENE" && it.attributes["scene_part"] == "SCREENSHOT" }
                assertEquals("SENSITIVE_INPUT", scene.attributes["trigger_rejection"])
                assertEquals("UNKNOWN_EVENT", scene.attributes["trigger_type"])
                assertEquals("PLATFORM_ERROR", scene.attachments.single { it.attachmentId == "screenshot" }.missingReason)
                assertNull(scene.correlation.parentEventId)
                assertNull(scene.incident)
                assertTrue(observation.recent().none { it.eventType == "UNKNOWN_EVENT" })
                assertEquals(1L, calls.get())
                val invalid = trigger.copy(message = "", attributes = mapOf("event_origin" to "OTHER"))
                assertEquals(ObservationRejectReason.INVALID_INPUT,
                    (observation.submit(invalid, request) as ObservationSubmission.Rejected).reason)
                assertEquals(1L, calls.get())
            }
        } finally { root.deleteRecursively() }
    }

    /** Regression target: a source's stop fact must not wait for another event's admission work. */

    @Test fun allHostFactProjectionsShareDeferredValidationWithoutChangingGeneralSubmission() {
        val dir = Files.createTempDirectory("obs-all-host-handoff").toFile()
        val observation = Observation(dir, FakeClock())
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val once = java.util.concurrent.atomic.AtomicBoolean(true)
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        val root = "a".repeat(64)
        val leaf = "b".repeat(64)
        val scope = testRound(root, leaf)
        val owner = ObservationCorrelation(runId = "run-7", generation = 7, taskId = root, transactionId = leaf)
        val access = ObservationRecord.fromAccessibility("QUERY_REJECTED", "PLATFORM_ERROR",
            ObservationCorrelation(generation = 1), mapOf("configuration_generation" to "2", "count" to "1"), false)
        val ai = ObservationRecord.fromAi("REPLY", "OPENAI", 1, "17",
            ObservationCorrelation(taskId = "ai-task", actionId = "ai-request"),
            nature = ObservationNature.NORMAL).inRound(scope)
        val inputStart = ObservationRecord.fromInput(scope, "input-test", 6, 0, 0, false, started = true)
        val inputProgress = ObservationRecord.fromInput(scope, "input-test", 6, 3, 1, false)
        val inputEnd = ObservationRecord.fromInput(scope, "input-test", 6, 6, 2, false, "COMPLETE")
        val message = ObservationRecord.fromMessage(null, "FRAME_READY", owner.copy(pageIdentity = "page-24"),
            "BEFORE_INPUT", 1, null, 2, normalProgressEvidence = true).inRound(scope)
        val ui = ObservationRecord.fromUi("export.path", false, "No destination selected", cancelled = true)
        val lifecycle = ObservationRecord.fromLifecycle("started")
        val floating = ObservationRecord.fromFloating("permission.denied", false, "OVERLAY_PERMISSION_REQUIRED")
        val facts = listOf(access, ai, inputStart, inputProgress, inputEnd, message, ui, lifecycle, floating)
        try {
            val admission = observation.submit(ObservationRecord.fromRuntime("ADMISSION", "SUCCESS",
                null, owner, emptyMap(), ObservationNature.NORMAL, null, businessId = "private-messages"), runtimeHandoff = true)
                as ObservationSubmission.Accepted
            assertNull(admission.association.get(5, TimeUnit.SECONDS).rejection)
            val first = access.copy(attributes = object : Map<String, String> by access.attributes {
                override val entries: Set<Map.Entry<String, String>>
                    get() {
                        if (Thread.currentThread().stackTrace.any {
                                it.className.endsWith(".ObservationCodec") && it.methodName == "validate"
                            } && once.compareAndSet(true, false)) {
                            entered.countDown()
                            check(release.await(30, TimeUnit.SECONDS))
                        }
                        return access.attributes.entries
                    }
            })
            val initial = executor.submit<ObservationSubmission> {
                observation.submit(first, runtimeHandoff = true)
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val blocked = initial.get(5, TimeUnit.SECONDS) as ObservationSubmission.Accepted
            val remaining = executor.submit<List<ObservationSubmission.Accepted>> {
                facts.drop(1).map { observation.submit(it, runtimeHandoff = true) as ObservationSubmission.Accepted }
            }.get(5, TimeUnit.SECONDS)
            val receipts = listOf(blocked) + remaining
            assertTrue(receipts.zipWithNext().all { it.first.sequence < it.second.sequence })
            assertTrue(receipts.none { it.association.isDone })
            assertTrue(observation.recent().none { event -> receipts.any { it.eventId == event.eventId } })
            val sensitive = ai.copy(attributes = ai.attributes + ("message_body" to "synthetic-private-value"))
            val immediate = observation.submit(sensitive) as ObservationSubmission.Rejected
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT, immediate.reason)
            val deferred = observation.submit(sensitive, runtimeHandoff = true) as ObservationSubmission.Accepted
            release.countDown()
            receipts.forEach { assertNull(it.association.get(5, TimeUnit.SECONDS).rejection) }
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                deferred.association.get(5, TimeUnit.SECONDS).rejection)
            val persisted = observation.recent()
            receipts.zip(facts).forEach { (receipt, fact) ->
                val actual = persisted.single { it.eventId == receipt.eventId }
                assertEquals(fact.component, actual.component)
                assertEquals(fact.eventType, actual.eventType)
                assertEquals(fact.correlation, actual.correlation)
                assertEquals(fact.result, actual.result)
                assertEquals(fact.message, actual.message)
                assertEquals(fact.nature, actual.nature)
                assertTrue(actual.attributes.entries.containsAll(fact.attributes.entries))
                if (fact.metric != null) assertEquals(fact.metric, actual.metric)
            }
            assertTrue(persisted.none { it.eventId == deferred.eventId })
            val end = persisted.single { it.eventId == receipts[4].eventId }
            assertEquals("observed_operation_duration", end.metric?.name)
        } finally {
            release.countDown()
            executor.shutdownNow()
            observation.close()
            assertTrue(observation.awaitTermination())
            dir.deleteRecursively()
        }
    }

    @Test fun runtimeHandoffRetainsOriginalCapacityAndWaitLifecycleDuringValidation() {
        val root = Files.createTempDirectory("obs-runtime-handoff").toFile()
        val pipeline = ObservationPipeline(root, FakeClock(), 2, 1, true)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val once = java.util.concurrent.atomic.AtomicBoolean(true)
        val leaf = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
            transactionId = "leaf-1")
        val request = leaf.copy(requestId = "wait-1")
        fun fact(kind: String, owner: ObservationCorrelation, outcome: String = "SUCCESS",
                 reason: String? = null, fields: Map<String, String> = emptyMap(),
                 waitObject: String? = null, nature: ObservationNature = ObservationNature.NORMAL) = ObservationRecord.fromRuntime(
            kind, outcome, reason, owner, fields, nature, null, waitObject = waitObject)
        fun handoff(record: ObservationRecord) = pipeline.submit(record, runtimeHandoff = true)
        fun validated(receipt: ObservationSubmission.Accepted) {
            assertNull(receipt.association.get(5, TimeUnit.SECONDS).rejection)
        }
        try {
            val admitted = handoff(fact("ADMISSION", leaf)) as ObservationSubmission.Accepted
            validated(admitted)
            val wait = fact("WAIT_STARTED", request, "UNKNOWN", "WAITING", waitObject = "AI_GENERATION")
            val attributes = wait.attributes
            val stalled = wait.copy(attributes = object : Map<String, String> by attributes {
                override val entries: Set<Map.Entry<String, String>>
                    get() {
                        if (Thread.currentThread().stackTrace.any {
                                it.className.endsWith(".ObservationCodec") && it.methodName == "validate"
                            } && once.compareAndSet(true, false)) {
                            entered.countDown()
                            check(release.await(15, TimeUnit.SECONDS))
                        }
                        return attributes.entries
                    }
            })
            val waiting = handoff(stalled) as ObservationSubmission.Accepted
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(waiting.association.isDone)
            assertTrue(pipeline.recent(0, 256).none { it.eventId == waiting.eventId })
            val first = handoff(fact("EXECUTION_STARTED", leaf.copy(requestId = "step-1"),
                "UNKNOWN", "DRIVER_INVOCATION_STARTED")) as ObservationSubmission.Accepted
            val second = handoff(fact("EXECUTION_STARTED", leaf.copy(requestId = "step-2"),
                "UNKNOWN", "DRIVER_INVOCATION_STARTED")) as ObservationSubmission.Accepted
            val ended = handoff(fact("WAIT_ENDED", request, reason = "RESULT_RECEIVED"))
            assertEquals(ObservationRejectReason.QUEUE_FULL, (ended as ObservationSubmission.Rejected).reason)
            val unknown = handoff(fact("UNKNOWN_EVENT", leaf, "UNKNOWN", "INVALIDATION_ONLY",
                mapOf("event_origin" to "UNKNOWN"), nature = ObservationNature.UNKNOWN)) as ObservationSubmission.Accepted
            assertEquals(3, pipeline.stats().queueDepth)
            assertEquals(1L, pipeline.stats().queueDrops)
            assertEquals(4, pipeline.stats().eventQueueCapacity)
            assertTrue(listOf(admitted, waiting, first, second, unknown).map { it.sequence }
                .zipWithNext().all { it.first < it.second })
            release.countDown()
            listOf(waiting, first, second, unknown).forEach(::validated)
            val actual = pipeline.recent(0, 256).single { it.eventId == unknown.eventId }
            assertNull(actual.attributes["observed_object"])
            assertNull(actual.attributes["observed_elapsed_ms"])
            assertEquals(ObservationNature.UNKNOWN, actual.nature)
            assertNull(actual.incident)
            val unsafeWait = handoff(fact("WAIT_STARTED", leaf.copy(requestId = "unsafe-wait"),
                "UNKNOWN", "WAITING", waitObject = "4155550123"))
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                (unsafeWait as ObservationSubmission.Rejected).reason)
            val noUnsafeContext = handoff(fact("UNKNOWN_EVENT", leaf, "UNKNOWN", "INVALIDATION_ONLY",
                mapOf("event_origin" to "UNKNOWN"), nature = ObservationNature.UNKNOWN)) as ObservationSubmission.Accepted
            validated(noUnsafeContext)
            assertNull(pipeline.recent(0, 256).single { it.eventId == noUnsafeContext.eventId }
                .attributes["observed_object"])
            val rejected = handoff(fact("PAGE_ISSUE", leaf, "UNKNOWN", "BEFORE_INPUT_UNAVAILABLE",
                mapOf("message_body" to "synthetic-private-value"))) as ObservationSubmission.Accepted
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                rejected.association.get(5, TimeUnit.SECONDS).rejection)
            assertTrue(pipeline.recent(0, 256).none { it.eventId == rejected.eventId })
            assertEquals(2L, pipeline.stats().invalidInputs)
            val next = handoff(fact("STOPPED", leaf, reason = "USER_STOP")) as ObservationSubmission.Accepted
            validated(next)
            assertTrue(next.sequence > rejected.sequence)
        } finally {
            release.countDown()
            pipeline.close()
            assertTrue(pipeline.awaitTermination(5000))
            root.deleteRecursively()
        }
    }

    @Test fun runtimeAdmissionPreservesLifecycleAndFaultsDuringPublicationLockContention() {
        val root = Files.createTempDirectory("obs-runtime-contention").toFile()
        val pipeline = ObservationPipeline(root, FakeClock(), 32, 8, true)
        val owner = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
            transactionId = "parent-1")
        val child = owner.copy(transactionId = "child-1")
        val request = child.copy(requestId = "wait-1")
        val next = ObservationCorrelation(runId = "run-2", generation = 2, taskId = "root-2",
            transactionId = "parent-2")
        fun fact(kind: String, scope: ObservationCorrelation, outcome: String = "SUCCESS",
                 reason: String? = null, fields: Map<String, String> = emptyMap(),
                 nature: ObservationNature = ObservationNature.NORMAL, waitObject: String? = null,
                 roundOutcome: String? = null) = ObservationRecord.fromRuntime(
            kind, outcome, reason, scope, fields, nature, null,
            businessId = scope.taskId?.let { "private-messages" }, roundOutcome = roundOutcome,
            waitObject = waitObject)
        fun unknown(scope: ObservationCorrelation) = fact("UNKNOWN_EVENT", scope, "UNKNOWN",
            "INVALIDATION_ONLY", mapOf("event_origin" to "UNKNOWN"), ObservationNature.UNKNOWN)
        val records = listOf(
            fact("ADMISSION", owner),
            fact("CHILD_AUTHORIZED", child, fields = mapOf("parent_transaction_id" to "parent-1")),
            fact("WAIT_STARTED", request, "UNKNOWN", "WAITING", waitObject = "AI_GENERATION"),
            unknown(child),
            fact("WAIT_ENDED", request, reason = "RESULT_RECEIVED"),
            unknown(child),
            fact("PAGE_FAULT", child, "FAILURE", "PROFILE_ID_MISSING", nature = ObservationNature.FAULT),
            fact("ACTION_CHANNEL_RELEASED", child.copy(actionId = "action-1")),
            fact("CHILD_RESULT_CONSUMED", child, fields = mapOf("parent_transaction_id" to "parent-1")),
            fact("WAIT_STARTED", owner.copy(requestId = "parent-wait"), "UNKNOWN", "WAITING",
                waitObject = "OCR_RECOGNITION"),
            fact("STOPPED", owner.copy(taskId = null, transactionId = null), reason = "USER_STOP"),
            fact("OWNERSHIP_RELEASED", owner, roundOutcome = "DEFERRED"),
            unknown(owner),
            fact("STARTED", next.copy(taskId = null, transactionId = null)),
            fact("ADMISSION", next),
            unknown(next)
        )
        val publication = ObservationPipeline::class.java.getDeclaredField("lock").apply { isAccessible = true }
            .get(pipeline) as java.util.concurrent.locks.ReentrantLock
        val producer = java.util.concurrent.FutureTask {
            records.map { pipeline.submit(it, runtimeHandoff = true) }
        }
        val thread = Thread(producer).apply { isDaemon = true }
        try {
            val receipts = try {
                publication.lock()
                thread.start()
                // The writer cannot publish while this real monitor is occupied.
                // Available capacity must accept every fact, not report false QUEUE_FULL.
                producer.get(5, TimeUnit.SECONDS).map { it as ObservationSubmission.Accepted }
            } finally {
                publication.unlock()
            }
            assertTrue(receipts.map { it.sequence }.zipWithNext().all { it.first < it.second })
            receipts.forEach { assertNull(it.association.get(5, TimeUnit.SECONDS).rejection) }
            val events = pipeline.recent(0, 256)
            fun event(index: Int) = events.single { it.eventId == receipts[index].eventId }
            assertEquals("AI_GENERATION", event(3).attributes["observed_object"])
            assertEquals("observed_operation_duration", event(4).metric?.name)
            assertNull(event(5).attributes["observed_object"])
            assertNotNull(receipts[6].association.get(5, TimeUnit.SECONDS).incidentId)
            assertEquals(ObservationNature.FAULT, event(6).nature)
            assertEquals("ACTION_CHANNEL_RELEASED", event(7).eventType)
            assertEquals("CHILD_RESULT_CONSUMED", event(8).eventType)
            assertEquals("STOPPED", event(10).eventType)
            assertEquals("OWNERSHIP_RELEASED", event(11).eventType)
            assertNull(event(12).attributes["observed_object"])
            assertEquals(2L, event(15).correlation.generation)
            assertNull(event(15).attributes["observed_object"])
            assertEquals(0L, pipeline.stats().queueDrops)
        } finally {
            thread.join(5000)
            pipeline.close()
            assertTrue(pipeline.awaitTermination(5000))
            root.deleteRecursively()
        }
    }

    @Test fun runtimeHandoffPreservesIndependentSceneAfterDeferredTriggerRejection() {
        val root = Files.createTempDirectory("obs-runtime-rejected-scene").toFile()
        val observation = Observation(root, FakeClock())
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val once = java.util.concurrent.atomic.AtomicBoolean(true)
        val screenshotRead = CountDownLatch(1)
        val nodeRead = CountDownLatch(1)
        val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
            transactionId = "leaf-1", pageIdentity = "page-1", windowIdentity = "window-3")
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
        val node = com.freedom.observation.api.ObservationFaultNode("android.view.View", null, bounds,
            true, false, emptyList(), false, false, true, false, false, false, false,
            null, null, null, null, text = "live target")
        val ordinary = ObservationRecord.fromRuntime("EXECUTION_STARTED", "UNKNOWN",
            "DRIVER_INVOCATION_STARTED", scope, mapOf("window_revision" to "1"), ObservationNature.NORMAL, null)
        val fields = ordinary.attributes
        val stalled = ordinary.copy(attributes = object : Map<String, String> by fields {
            override val entries: Set<Map.Entry<String, String>>
                get() {
                    if (Thread.currentThread().stackTrace.any {
                            it.className.endsWith(".ObservationCodec") && it.methodName == "validate"
                        } && once.compareAndSet(true, false)) {
                        entered.countDown()
                        check(release.await(15, TimeUnit.SECONDS))
                    }
                    return fields.entries
                }
        })
        try {
            observation.installSceneSource(nodeReader = { _, _ ->
                nodeRead.countDown()
                ObservationFaultScene(windowId = 3, windowBounds = bounds, nodes = { node },
                    nodeCapturedLive = true, capturedRevision = 1, finishedRevision = 1)
            }) { _, _ ->
                screenshotRead.countDown()
                ObservationFaultScene(windowId = 3, screenshotReason = "PLATFORM_ERROR")
            }
            val waiting = observation.submit(stalled, runtimeHandoff = true) as ObservationSubmission.Accepted
            assertTrue("Existing writer must reach actual validation", entered.await(5, TimeUnit.SECONDS))
            val trigger = ObservationRecord.fromRuntime("PAGE_ISSUE", "UNKNOWN", "SCROLL_NO_PROGRESS",
                scope, mapOf("message_body" to "synthetic-private-value"), ObservationNature.ANOMALY, null)
            assertEquals(ObservationNature.ANOMALY, trigger.nature)
            val parent = observation.submit(trigger, occurredAtNanos = System.nanoTime(),
                runtimeHandoff = true) as ObservationSubmission.Accepted
            assertTrue(parent.sequence > waiting.sequence)
            assertTrue("Screenshot read must begin before final trigger validation",
                screenshotRead.await(2, TimeUnit.SECONDS))
            assertTrue("Independent node read must begin before final trigger validation",
                nodeRead.await(2, TimeUnit.SECONDS))
            assertFalse(parent.association.isDone)
            assertTrue(observation.recent().none { it.eventId == parent.eventId })
            release.countDown()
            assertNull(waiting.association.get(5, TimeUnit.SECONDS).rejection)
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                parent.association.get(5, TimeUnit.SECONDS).rejection)
            fun scenes() = observation.recent().filter {
                it.eventType == "PAGE_PREPRESERVED_SCENE" &&
                    it.attributes["trigger_type"] == "PAGE_ISSUE" &&
                    it.attachments.none { attachment -> attachment.missingReason == "PENDING_PERSISTENCE" }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (scenes().size < 2 && System.nanoTime() < deadline) Thread.sleep(5)
            val parts = scenes()
            assertEquals(setOf("NODES", "SCREENSHOT"), parts.map { it.attributes["scene_part"] }.toSet())
            assertEquals(2, parts.size)
            assertTrue(parts.all {
                it.attributes["trigger_rejection"] == "SENSITIVE_INPUT" &&
                    it.correlation.parentEventId == null && it.incident == null &&
                    it.correlation.generation == scope.generation &&
                    it.correlation.transactionId == scope.transactionId
            })
            val screenshot = parts.single { it.attributes["scene_part"] == "SCREENSHOT" }
            assertEquals("PLATFORM_ERROR", screenshot.attachments.single().missingReason)
            val nodes = parts.single { it.attributes["scene_part"] == "NODES" }
            assertEquals(AttachmentAvailability.AVAILABLE, nodes.attachments.single().availability)
            assertNotNull(nodes.attachments.single().sha256)
            assertTrue(observation.recent().none { it.eventId == parent.eventId })
        } finally {
            release.countDown()
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
    }

    @Test fun runtimeHandoffRejectsUnvalidatedNodeBeforeEncoding() {
        val root = Files.createTempDirectory("obs-runtime-node-handoff").toFile()
        val observation = Observation(root, FakeClock())
        val reads = AtomicLong()
        val scope = ObservationCorrelation(runId = "run-1", generation = 1,
            pageIdentity = "page-1", windowIdentity = "window-3")
        val valid = ObservationRecord.fromRuntime("PAGE_SNAPSHOT", "SUCCESS", null, scope,
            mapOf("window_revision" to "1"), ObservationNature.NORMAL, null)
        fun node(): com.freedom.observation.api.ObservationFaultNode {
            reads.incrementAndGet()
            return com.freedom.observation.api.ObservationFaultNode(
                "android.view.View", null, com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10),
                true, false, emptyList(), false, false, true, false, false, false, false,
                null, null, null, null, text = "valid node")
        }
        try {
            val invalid = observation.submit(valid.copy(attributes = mapOf(
                "message_body" to "synthetic-private-value")), nodes = ::node,
                runtimeHandoff = true) as ObservationSubmission.Accepted
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                invalid.association.get(5, TimeUnit.SECONDS).rejection)
            assertEquals(0L, reads.get())
            assertTrue(observation.recent().none { it.eventId == invalid.eventId })
            val accepted = observation.submit(valid, nodes = ::node, runtimeHandoff = true)
                as ObservationSubmission.Accepted
            assertNull(accepted.association.get(5, TimeUnit.SECONDS).rejection)
            observation.close()
            assertTrue(observation.awaitTermination())
            val event = observation.recent().single { it.eventId == accepted.eventId }
            assertEquals(scope, event.correlation)
            assertEquals(1L, reads.get())
            assertEquals(AttachmentAvailability.AVAILABLE, event.attachments.single().availability)
            assertEquals(1L, observation.stats().invalidInputs)
            assertTrue(observation.recent().none { it.eventId == invalid.eventId })
        } finally {
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
    }

    @Test fun sourceSubmissionDoesNotWaitForOccupiedEventAdmission() {
        val root = Files.createTempDirectory("obs-source-admission-isolation").toFile()
        val blockNext = AtomicLong(0L)
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val secondEntered = CountDownLatch(1)
        val secondReturned = CountDownLatch(1)
        val firstResult = AtomicReference<ObservationSubmission>()
        val secondResult = AtomicReference<ObservationSubmission>()
        val clock = object : ObservationPipeline.Clock {
            override fun wallTimeMillis(): Long {
                if (blockNext.compareAndSet(1L, 0L)) {
                    firstEntered.countDown()
                    check(releaseFirst.await(10, TimeUnit.SECONDS))
                }
                return 1_700_000_000_000L
            }
            override fun elapsedTimeNanos() = System.nanoTime()
        }
        val observation = Observation(root, clock)
        val first = Thread {
            firstResult.set(observation.submit(record("ordinary event")))
        }
        val second = Thread {
            secondEntered.countDown()
            try {
                secondResult.set(observation.submit(ObservationRecord(
                    ObservationLevel.INFO, "runtime.foundation", "STOPPED",
                    ObservationResult.SUCCESS, reason = "USER_STOP",
                    correlation = ObservationCorrelation(runId = "run-1", generation = 1),
                    nonSensitiveContentConfirmed = true
                )))
            } finally {
                secondReturned.countDown()
            }
        }
        try {
            blockNext.set(1L)
            first.start()
            assertTrue("Controlled event must enter admission", firstEntered.await(5, TimeUnit.SECONDS))
            second.start()
            assertTrue("Stop fact producer must start", secondEntered.await(5, TimeUnit.SECONDS))
            assertTrue("Stop fact submission must return while unrelated event work is still occupied",
                secondReturned.await(2, TimeUnit.SECONDS))
            assertTrue("An available queue must not discard the stop fact",
                secondResult.get() is ObservationSubmission.Accepted)
            val stop = secondResult.get() as ObservationSubmission.Accepted
            assertTrue(observation.recent().any {
                it.eventId == stop.eventId && it.eventType == "STOPPED" &&
                    it.correlation.generation == 1L
            })
        } finally {
            releaseFirst.countDown()
            first.join(5000)
            second.join(5000)
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
        assertFalse(first.isAlive)
        assertFalse(second.isAlive)
        assertTrue(firstResult.get() is ObservationSubmission.Accepted)
    }

    @Test fun sourceStopDoesNotWaitForUnrelatedIncidentPreparation() {
        val root = Files.createTempDirectory("obs-incident-admission-isolation").toFile()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val stopReturned = CountDownLatch(1)
        val faultResult = AtomicReference<ObservationSubmission>()
        val stopResult = AtomicReference<ObservationSubmission>()
        val observation = Observation(root, FakeClock())
        val pipeline = Observation::class.java.getDeclaredField("pipeline").apply { isAccessible = true }.get(observation)
        val incidents = pipeline.javaClass.getDeclaredField("incidents").apply { isAccessible = true }.get(pipeline)
        val blockOnce = java.util.concurrent.atomic.AtomicBoolean(true)
        val active = object : LinkedHashMap<String, Any>() {
            override fun get(key: String): Any? {
                // The source Map is now detached at admission. Pause the actual
                // stateful Incident lookup on its worker, not source validation.
                if (blockOnce.compareAndSet(true, false)) {
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                }
                return super.get(key)
            }
        }
        incidents.javaClass.getDeclaredField("active").apply { isAccessible = true }.set(incidents, active)
        val fault = Thread {
            faultResult.set(observation.submit(ObservationRecord(
                ObservationLevel.WARN, "runtime.foundation", "PAGE_UNAVAILABLE",
                ObservationResult.FAILURE, reason = "PLATFORM_ERROR",
                correlation = ObservationCorrelation(runId = "run-1", generation = 1,
                    taskId = "root-1", transactionId = "leaf-1"),
                attributes = mapOf("fault_series" to "PAGE_SUPPLY"), faultClass = ObservationFailureClass.UNKNOWN,
                nonSensitiveContentConfirmed = true
            )))
        }
        val stop = Thread {
            try {
                stopResult.set(observation.submit(ObservationRecord(
                    ObservationLevel.INFO, "runtime.foundation", "STOPPED",
                    ObservationResult.SUCCESS, reason = "USER_STOP",
                    correlation = ObservationCorrelation(runId = "run-1", generation = 1),
                    nonSensitiveContentConfirmed = true
                )))
            } finally {
                stopReturned.countDown()
            }
        }
        try {
            fault.start()
            assertTrue("Must reach actual incident preparation", entered.await(5, TimeUnit.SECONDS))
            stop.start()
            assertTrue("A source stop must not await unrelated incident processing",
                stopReturned.await(2, TimeUnit.SECONDS))
            assertTrue("Free capacity must accept the stop fact",
                stopResult.get() is ObservationSubmission.Accepted)
            fault.join(2000)
            assertFalse("Fault receipt must be returned before association completes", fault.isAlive)
            val initial = faultResult.get() as ObservationSubmission.Accepted
            assertFalse(initial.association.isDone)
            release.countDown()
            fault.join(5000)
            stop.join(5000)
            assertFalse(fault.isAlive)
            assertFalse(stop.isAlive)
            val acceptedFault = faultResult.get() as ObservationSubmission.Accepted
            val acceptedStop = stopResult.get() as ObservationSubmission.Accepted
            assertNotNull(acceptedFault.association.get(5, TimeUnit.SECONDS).incidentId)
            assertNull(acceptedStop.association.get(5, TimeUnit.SECONDS).rejection)
            val facts = observation.recent()
            assertNotNull(facts.single { it.eventId == acceptedFault.eventId }.incident)
            assertEquals("STOPPED", facts.single { it.eventId == acceptedStop.eventId }.eventType)
            assertEquals(0L, observation.stats().queueDrops)
        } finally {
            release.countDown()
            fault.join(5000)
            stop.join(5000)
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
    }

    @Test fun captureStartsWhileTriggerLogAdmissionIsStillRunning() {
        val root = Files.createTempDirectory("obs-capture-before-log").toFile()
        val logEntered = CountDownLatch(1)
        val releaseLog = CountDownLatch(1)
        val captureEntered = CountDownLatch(1)
        val nodeEncodingEntered = CountDownLatch(1)
        val submitted = AtomicReference<ObservationSubmission>()
        val clock = object : ObservationPipeline.Clock {
            override fun wallTimeMillis(): Long {
                logEntered.countDown()
                check(releaseLog.await(5, TimeUnit.SECONDS))
                return 1_700_000_000_000L
            }
            override fun elapsedTimeNanos() = System.nanoTime()
        }
        val observation = Observation(root, clock, startWorker = false)
        val node = com.freedom.observation.api.ObservationFaultNode(
            "android.view.View", null, com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10),
            true, false, emptyList(), false, false, true, false, false, false, false,
            null, null, null, null, text = "safe node")
        observation.installSceneSource(nodeReader = { _, _ ->
            ObservationFaultScene(nodes = {
                nodeEncodingEntered.countDown()
                node
            }, nodeCapturedLive = true)
        }) { _, _ ->
            ObservationFaultScene(screenshotReason = "BUSY")
        }
        val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "PAGE_FAULT",
            ObservationResult.UNKNOWN, faultClass = ObservationFailureClass.UNKNOWN,
            nonSensitiveContentConfirmed = true)
        val producer = Thread {
            submitted.set(observation.submit(trigger, ObservationFaultRequest(System.nanoTime()) {
                captureEntered.countDown()
                ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE", screenshotReason = "BUSY")
            }))
        }
        try {
            producer.start()
            assertTrue(logEntered.await(2, TimeUnit.SECONDS))
            assertTrue(captureEntered.await(2, TimeUnit.SECONDS))
            assertTrue("Detached node encoding must not await the trigger's incident result",
                nodeEncodingEntered.await(2, TimeUnit.SECONDS))
            assertNull(submitted.get())
            releaseLog.countDown()
            producer.join(5000)
            assertFalse(producer.isAlive)
            assertTrue(submitted.get() is ObservationSubmission.Accepted)
            val parent = submitted.get() as ObservationSubmission.Accepted
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (observation.recent().count { it.correlation.parentEventId == parent.eventId } < 2 &&
                System.nanoTime() < deadline) Thread.sleep(5)
            val parts = observation.recent().filter { it.correlation.parentEventId == parent.eventId }
            assertEquals(setOf("NODES", "SCREENSHOT"), parts.map { it.attributes["scene_part"] }.toSet())
            assertTrue(parts.all {
                it.incident?.incidentId == parent.association.join().incidentId &&
                    it.attributes["fault_seq"] == "seq${parent.sequence}"
            })
            val nodes = parts.single { it.attributes["scene_part"] == "NODES" }
            assertNotNull(nodes.attachments.single().sha256)
            assertTrue(nodes.attachments.single().sizeBytes > 0)
        } finally {
            releaseLog.countDown()
            producer.join(5000)
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
    }

    // WAITING alone can mean a capture is still awaiting its parent event.
    // Both workers use SynchronousQueue; a new request is admissible only
    // when their executor is waiting for the next task, not inside a task.
    private fun awaitingCaptureTask(thread: Thread?): Boolean =
        thread != null && thread.stackTrace.any {
            it.className == "java.util.concurrent.ThreadPoolExecutor" && it.methodName == "getTask"
        } && thread.state == Thread.State.WAITING

    @Test fun representativeRetentionDoesNotSuppressExplicitCaptureAttempt() {
        val root = Files.createTempDirectory("obs-capture-representative").toFile()
        try {
            Observation(root, FakeClock()).use { observation ->
                val calls = AtomicLong(0)
                val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "task-1",
                    transactionId = "leaf-1", actionId = "action-1")
                val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "PAGE_FAULT",
                    ObservationResult.UNKNOWN, correlation = scope, faultClass = ObservationFailureClass.UNKNOWN,
                    nonSensitiveContentConfirmed = true)
                val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
                val node = com.freedom.observation.api.ObservationFaultNode("android.view.View", null, bounds,
                    true, false, emptyList(), false, false, true, false, false, false, false,
                    null, null, null, null, text = "safe node")
                val nodeThread = AtomicReference<Thread>()
                val imageThread = AtomicReference<Thread>()
                observation.installSceneSource(nodeReader = { _, _ ->
                    nodeThread.set(Thread.currentThread())
                    val index = calls.getAndIncrement()
                    ObservationFaultScene(nodes = { node.copy(text = "safe node $index") }, nodeCapturedLive = true)
                }) { _, _ ->
                    imageThread.set(Thread.currentThread())
                    ObservationFaultScene(screenshotReason = "PLATFORM_ERROR")
                }
                repeat(3) {
                    val accepted = observation.submit(trigger, ObservationFaultRequest(System.nanoTime())) as ObservationSubmission.Accepted
                    assertTrue(accepted.association.join().captureScene)
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                    fun persisted() = observation.recent().singleOrNull { it.eventType == "PAGE_FAULT_SCENE" && it.attributes["scene_part"] == "NODES" &&
                        it.correlation.parentEventId == accepted.eventId &&
                        it.attachments.single { a -> a.attachmentId == "node-tree" }.availability == AttachmentAvailability.AVAILABLE }
                    while (persisted() == null && System.nanoTime() < deadline) Thread.sleep(5)
                    val scene = requireNotNull(persisted())
                    assertEquals(accepted.association.join().incidentId, scene.incident?.incidentId)
                    fun screenshot() = observation.recent().singleOrNull { it.eventType == "PAGE_FAULT_SCENE" &&
                        it.attributes["scene_part"] == "SCREENSHOT" && it.correlation.parentEventId == accepted.eventId }
                    while (screenshot() == null && System.nanoTime() < deadline) Thread.sleep(5)
                    assertEquals("PLATFORM_ERROR", requireNotNull(screenshot()).attachments.single().missingReason)
                    while ((!awaitingCaptureTask(nodeThread.get()) || !awaitingCaptureTask(imageThread.get())) &&
                        System.nanoTime() < deadline) Thread.sleep(5)
                    assertTrue("Node worker must await its next task", awaitingCaptureTask(nodeThread.get()))
                    assertTrue("Screenshot worker must await its next task", awaitingCaptureTask(imageThread.get()))
                    assertNotNull(scene.attachments.single { it.attachmentId == "node-tree" }.sha256)
                }
                val nodes = observation.recent().filter { it.eventType == "PAGE_FAULT_SCENE" && it.attributes["scene_part"] == "NODES" }
                    .map { it.attachments.single { a -> a.attachmentId == "node-tree" }.sha256 }
                assertEquals(3, nodes.distinct().size)
                assertEquals(3L, calls.get())
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun busyCaptureRejectsWithoutQueueingOrRetrying() {
        val root = Files.createTempDirectory("obs-capture-no-queue").toFile()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicLong(0)
        val observation = Observation(root, FakeClock(), startWorker = false)
        try {
            val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "task-1",
                transactionId = "leaf-1")
            val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "UNKNOWN_EVENT",
                ObservationResult.UNKNOWN, correlation = scope,
                attributes = mapOf("event_origin" to "UNKNOWN"), nonSensitiveContentConfirmed = true)
            val first = observation.submit(trigger, ObservationFaultRequest(System.nanoTime()) {
                calls.incrementAndGet()
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE", screenshotReason = "PLATFORM_ERROR")
            }) as ObservationSubmission.Accepted
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            val busy = observation.submit(trigger, ObservationFaultRequest(System.nanoTime()) {
                calls.incrementAndGet()
                ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE", screenshotReason = "PLATFORM_ERROR")
            }) as ObservationSubmission.Accepted
            val missing = observation.recent().single { it.eventId == busy.eventId }
            assertTrue(missing.attributes["scene_state"] in setOf("CAPTURE_BUSY_SCREENSHOT", "CAPTURE_BUSY_BOTH"))
            assertTrue(observation.recent().none { it.eventType == "PAGE_PREPRESERVED_SCENE" && it.attributes["scene_part"] == "SCREENSHOT" &&
                it.correlation.parentEventId == busy.eventId })
            assertEquals(1L, calls.get())
            release.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (observation.recent().none { it.eventType == "PAGE_PREPRESERVED_SCENE" && it.attributes["scene_part"] == "SCREENSHOT" &&
                    it.correlation.parentEventId == first.eventId } && System.nanoTime() < deadline) Thread.sleep(5)
            assertEquals("PLATFORM_ERROR", observation.recent().single { it.eventType == "PAGE_PREPRESERVED_SCENE" && it.attributes["scene_part"] == "SCREENSHOT" &&
                it.correlation.parentEventId == first.eventId }.attachments.single { it.attachmentId == "screenshot" }.missingReason)
            assertEquals(1L, calls.get())
        } finally {
            release.countDown()
            observation.close()
            root.deleteRecursively()
        }
    }

    @Test fun bothBusyCaptureLanesReportOnOriginalTriggerWithoutSecondAdmission() {
        val root = Files.createTempDirectory("obs-both-lanes-busy").toFile()
        val entered = CountDownLatch(2)
        val release = CountDownLatch(1)
        val calls = AtomicLong(0)
        val producerClockCalls = AtomicLong(0)
        val producer = Thread.currentThread()
        val clock = object : ObservationPipeline.Clock {
            override fun elapsedTimeNanos() = System.nanoTime()
            override fun wallTimeMillis(): Long {
                if (Thread.currentThread() === producer) producerClockCalls.incrementAndGet()
                return 1_700_000_000_000L
            }
        }
        val observation = Observation(root, clock, startWorker = false)
        fun block(): ObservationFaultScene {
            calls.incrementAndGet()
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            return ObservationFaultScene(nodeReason = "PLATFORM_ERROR", screenshotReason = "PLATFORM_ERROR")
        }
        try {
            observation.installSceneSource(nodeReader = { _, _ -> block() }) { _, _ -> block() }
            val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
                transactionId = "leaf-1", actionId = "action-1")
            val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "PAGE_FAULT",
                ObservationResult.FAILURE, correlation = scope, faultClass = ObservationFailureClass.UNKNOWN,
                nonSensitiveContentConfirmed = true)
            val first = observation.submit(trigger, ObservationFaultRequest(System.nanoTime()))
                as ObservationSubmission.Accepted
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            val before = producerClockCalls.get()
            val busy = observation.submit(trigger.copy(correlation = scope.copy(actionId = "action-2")),
                ObservationFaultRequest(System.nanoTime())) as ObservationSubmission.Accepted
            assertEquals(before + 1, producerClockCalls.get())
            val pending = observation.recent()
            assertEquals(setOf(first.eventId, busy.eventId), pending.map { it.eventId }.toSet())
            val fault = pending.single { it.eventId == busy.eventId }
            assertEquals("CAPTURE_BUSY_BOTH", fault.attributes["scene_state"])
            assertNotNull(fault.incident)
            assertNotEquals(ObservationCaptureState.COMPLETE, fault.incident?.captureState)
            assertEquals(2L, calls.get())
            release.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (observation.recent().count { it.correlation.parentEventId == first.eventId } < 2 &&
                System.nanoTime() < deadline) Thread.sleep(5)
            val after = observation.recent()
            assertEquals(setOf("NODES", "SCREENSHOT"), after.filter { it.correlation.parentEventId == first.eventId }
                .map { it.attributes["scene_part"] }.toSet())
            assertTrue(after.none { it.correlation.parentEventId == busy.eventId })
            assertEquals(2L, calls.get())
        } finally {
            release.countDown()
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
    }

    @Test fun blockedEvidenceProcessingDoesNotDelayCaptureAndPressureIsReported() {
        val root = Files.createTempDirectory("obs-capture-processing-isolation").toFile()
        val processingEntered = CountDownLatch(1)
        val releaseProcessing = CountDownLatch(1)
        val captureThread = AtomicReference<Thread>()
        val screenshotThread = AtomicReference<Thread>()
        val captures = AtomicLong(0)
        val conversions = AtomicLong(0)
        val observation = Observation(root, FakeClock())
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
        val node = com.freedom.observation.api.ObservationFaultNode("android.view.View", null, bounds,
            true, false, emptyList(), false, false, true, false, false, false, false,
            null, null, null, null, text = "safe node")
        fun awaitCaptureIdle(accepted: ObservationSubmission.Accepted) {
            // A waiting screenshot worker may still refer to the previous capture.
            // Confirm this trigger's screenshot result before observing worker readiness.
            fun screenshotResult() = observation.recent().singleOrNull {
                it.correlation.parentEventId == accepted.eventId && it.attributes["scene_part"] == "SCREENSHOT"
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while ((screenshotResult() == null || !awaitingCaptureTask(captureThread.get()) ||
                    !awaitingCaptureTask(screenshotThread.get())) &&
                System.nanoTime() < deadline) Thread.sleep(5)
            val screenshot = requireNotNull(screenshotResult()) {
                "Screenshot result must belong to capture ${accepted.eventId}"
            }
            assertEquals("PLATFORM_ERROR", screenshot.attachments.single { it.attachmentId == "screenshot" }.missingReason)
            assertTrue("Node worker must await its next task", awaitingCaptureTask(captureThread.get()))
            assertTrue("Screenshot worker must await its next task", awaitingCaptureTask(screenshotThread.get()))
        }
        val nodeRead = AtomicReference<() -> ObservationFaultScene>()
        observation.installSceneSource(nodeReader = { _, _ -> requireNotNull(nodeRead.get()).invoke() }) { _, _ ->
            screenshotThread.set(Thread.currentThread())
            ObservationFaultScene(screenshotReason = "PLATFORM_ERROR")
        }
        fun capture(index: Int, formal: Boolean = false): ObservationSubmission.Accepted {
            val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "task-1",
                transactionId = "leaf-1", actionId = "action-$index")
            val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                if (formal) "PAGE_FAULT" else "UNKNOWN_EVENT",
                ObservationResult.UNKNOWN, correlation = scope,
                faultClass = if (formal) ObservationFailureClass.UNKNOWN else null,
                attributes = if (formal) emptyMap() else mapOf("event_origin" to "UNKNOWN"),
                nonSensitiveContentConfirmed = true)
            val entered = CountDownLatch(1)
            val occurrence = System.nanoTime()
            nodeRead.set {
                captureThread.set(Thread.currentThread())
                captures.incrementAndGet()
                entered.countDown()
                ObservationFaultScene(windowId = 3, windowBounds = bounds, pageVersion = 1,
                    nodes = {
                        conversions.incrementAndGet()
                        if (index == 1) {
                            processingEntered.countDown()
                            check(releaseProcessing.await(10, TimeUnit.SECONDS))
                        }
                        node
                    }, screenshotReason = "PLATFORM_ERROR", captureStartedAtNanos = occurrence + 4_000_000L,
                    capturedRevision = 1, finishedRevision = 1, nodeCapturedElapsedMillis = 3)
            }
            val accepted = observation.submit(trigger, ObservationFaultRequest(occurrence)) as ObservationSubmission.Accepted
            assertTrue("capture $index must start independently", entered.await(3, TimeUnit.SECONDS))
            val sceneState = observation.recent().single { it.eventId == accepted.eventId }
                .attributes["scene_state"].orEmpty()
            assertFalse("capture $index must not be rejected as busy: $sceneState", sceneState.startsWith("CAPTURE_BUSY"))
            awaitCaptureIdle(accepted)
            return accepted
        }
        try {
            val first = capture(1)
            assertTrue(processingEntered.await(3, TimeUnit.SECONDS))
            val second = capture(2)
            val third = capture(3)
            val formalFirst = capture(4, formal = true)
            val formalSecond = capture(5, formal = true)
            assertEquals(5L, captures.get())
            assertEquals(1L, conversions.get())
            assertEquals(1L, observation.stats().sceneProcessingDrops)
            val dropped = observation.recent().single { it.eventType == "PAGE_PREPRESERVED_SCENE" && it.attributes["scene_part"] == "NODES" &&
                it.correlation.parentEventId == third.eventId }
            assertEquals("EVIDENCE_PROCESSING_BUSY", dropped.attachments.single { it.attachmentId == "node-tree" }.missingReason)
            assertEquals("PLATFORM_ERROR", observation.recent().single {
                it.attributes["scene_part"] == "SCREENSHOT" && it.correlation.parentEventId == third.eventId
            }.attachments.single { it.attachmentId == "screenshot" }.missingReason)
            assertEquals("ms3", dropped.attributes["node_capture_elapsed_ms"])
            assertNotNull(formalFirst.association.join().incidentId)
            assertNotNull(formalSecond.association.join().incidentId)
            // Ordinary logs remain writable while evidence processing is stalled.
            val ordinary = observation.submit(record("independent log")) as ObservationSubmission.Accepted
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (observation.stats().processed < ordinary.sequence &&
                System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(observation.stats().processed >= ordinary.sequence)
            assertTrue(observation.recent().any { it.eventId == ordinary.eventId })
            releaseProcessing.countDown()
            val finished = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            val successful = setOf(first.eventId, second.eventId, formalFirst.eventId, formalSecond.eventId)
            fun stored() = observation.recent().filter { it.eventType in setOf("PAGE_PREPRESERVED_SCENE", "PAGE_FAULT_SCENE") &&
                it.correlation.parentEventId in successful &&
                it.attachments.any { a -> a.attachmentId == "node-tree" && a.availability == AttachmentAvailability.AVAILABLE } }
            while (stored().size < 4 && System.nanoTime() < finished) Thread.sleep(5)
            val scenes = stored()
            assertEquals(successful, scenes.map { it.correlation.parentEventId }.toSet())
            assertTrue(scenes.none { it.correlation.parentEventId == third.eventId })
            assertEquals(4L, conversions.get())
            for (scene in scenes) {
                assertEquals("4", scene.attributes["capture_delay_ms"])
                assertNotNull(scene.attributes["capture_read_ms"]?.toLongOrNull())
                assertEquals("ms3", scene.attributes["node_capture_elapsed_ms"])
                assertEquals("PLATFORM_ERROR", observation.recent().single {
                    it.attributes["scene_part"] == "SCREENSHOT" && it.correlation.parentEventId == scene.correlation.parentEventId
                }.attachments.single { it.attachmentId == "screenshot" }.missingReason)
            }
            val done = CountDownLatch(1)
            val exported = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            observation.export { exported.set(it); done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            val result = exported.get()
            assertEquals(ObservationExportStatus.SUCCESS, result.status)
            ZipFile(checkNotNull(result.file)).use { zip ->
                val manifest = zip.getInputStream(zip.getEntry("manifest.json")).bufferedReader().use { it.readText() }
                assertTrue(Regex("\"sceneProcessingDrops\"\\s*:\\s*1").containsMatchIn(manifest))
            }
        } finally {
            releaseProcessing.countDown()
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun retiredThresholdCannotEnterLiveQueue() {
        val root = Files.createTempDirectory("obs-retired-threshold").toFile()
        try {
            ObservationPipeline(root, FakeClock(), 1, 1, false).use { pipeline ->
                val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "task-1", transactionId = "leaf-1")
                assertTrue(pipeline.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                    "ADMISSION", ObservationResult.SUCCESS, correlation = scope)) is ObservationSubmission.Accepted)
                assertTrue(pipeline.submit(record("fill reserved", ObservationLevel.ERROR)) is ObservationSubmission.Accepted)
                val retired = ObservationRecord(ObservationLevel.WARN, "observation.wait",
                    "WAIT_OBSERVATION_THRESHOLD", ObservationResult.UNKNOWN, correlation = scope,
                    nonFaultNature = ObservationNature.ANOMALY)
                assertEquals(ObservationRejectReason.INVALID_INPUT,
                    (pipeline.submit(retired) as ObservationSubmission.Rejected).reason)
                assertEquals(2L, pipeline.stats().accepted)
                assertTrue(pipeline.recent(0, 256).none { it.eventType == retired.eventType || it.incident != null })
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun faultNodeTreePreservesLabelsHierarchyAndSensitiveFieldBoundary() {
        val dir = Files.createTempDirectory("obs-node-evidence").toFile()
        try {
            Observation(dir, FakeClock(), startWorker = false).use { observation ->
                val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 100, 100)
                val node = com.freedom.observation.api.ObservationFaultNode(
                    "android.widget.TextView", "com.example.target:id/title", bounds,
                    true, true, emptyList(), false, false, true, false,
                    false, false, false, null, null, true, true, "消息", "打开会话")
                val root = node.copy(originalChildCount = 4, depth = 0, indexInParent = -1,
                    boundsInParent = bounds, checkable = false, focused = true, actionIds = listOf(16, 4096),
                    children = listOf(node.copy(editable = true, text = "draft", indexInParent = 0),
                    node.copy(password = true, text = "secret123"),
                    node.copy(text = "password: abc123"),
                    node.copy(text = "下一页", truncated = true, originalChildCount = 2, indexInParent = 3,
                        classNameRead = "COMPLETE", viewIdRead = "COMPLETE", textRead = "TRUNCATED",
                        contentDescriptionRead = "NOT_REQUESTED", childGaps = listOf(
                            com.freedom.observation.api.ObservationFaultNode.ChildGap(0, 1, "NODE_UNAVAILABLE"),
                            com.freedom.observation.api.ObservationFaultNode.ChildGap(1, 2, "BUDGET_NODES")))))
                val bytes = observation.sceneNodes(root)
                val json = com.google.gson.JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject
                assertEquals("消息", json.get("text").asString)
                assertEquals("打开会话", json.get("contentDescription").asString)
                val children = json.getAsJsonArray("children")
                assertEquals(4, children.size())
                assertEquals(4, json.get("originalChildCount").asInt)
                assertEquals(0, json.get("depth").asInt)
                assertEquals(-1, json.get("indexInParent").asInt)
                assertTrue(json.get("focused").asBoolean)
                assertEquals(4096, json.getAsJsonArray("actionIds")[1].asInt)
                assertEquals(2, children[3].asJsonObject.get("originalChildCount").asInt)
                assertEquals(3, children[3].asJsonObject.get("indexInParent").asInt)
                assertTrue(children[0].asJsonObject.get("text").isJsonNull)
                assertTrue(children[1].asJsonObject.get("text").isJsonNull)
                assertEquals("[REDACTED]", children[2].asJsonObject.get("text").asString)
                assertEquals("下一页", children[3].asJsonObject.get("text").asString)
                assertTrue(children[3].asJsonObject.get("truncated").asBoolean)
                val limited = children[3].asJsonObject
                assertEquals("COMPLETE", limited.get("classNameRead").asString)
                assertEquals("COMPLETE", limited.get("viewIdRead").asString)
                assertEquals("TRUNCATED", limited.get("textRead").asString)
                assertEquals("NOT_REQUESTED", limited.get("contentDescriptionRead").asString)
                val gaps = limited.getAsJsonArray("childGaps")
                assertEquals(2, gaps.size())
                assertEquals(0, gaps[0].asJsonObject.get("firstIndex").asInt)
                assertEquals(1, gaps[0].asJsonObject.get("endIndexExclusive").asInt)
                assertEquals("NODE_UNAVAILABLE", gaps[0].asJsonObject.get("reason").asString)
                assertEquals(1, gaps[1].asJsonObject.get("firstIndex").asInt)
                assertEquals(2, gaps[1].asJsonObject.get("endIndexExclusive").asInt)
                assertEquals("BUDGET_NODES", gaps[1].asJsonObject.get("reason").asString)
                assertFalse(bytes.toString(Charsets.UTF_8).contains("secret123"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun nodeMetadataCapacityKeepsActualReadReasonAndReportsAttachmentBudgetInExport() {
        val directory = Files.createTempDirectory("obs-node-attachment-limit").toFile()
        val observation = Observation(directory, ObservationPipeline.SystemClock)
        try {
            val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 100, 100)
            val bare = com.freedom.observation.api.ObservationFaultNode(
                "android.widget.TextView", "com.example.target:id/body", bounds,
                true, false, emptyList(), true, false, true, false,
                false, false, false, null, null, null, null,
                text = "甲".repeat(350), originalChildCount = 1)
            val rich = bare.copy(classNameRead = "COMPLETE", viewIdRead = "COMPLETE",
                textRead = "COMPLETE", contentDescriptionRead = "NOT_REQUESTED",
                childGaps = listOf(com.freedom.observation.api.ObservationFaultNode.ChildGap(0, 1, "NODE_UNAVAILABLE")))
            val limit = 4 * 1024 * 1024
            val bareSize = observation.sceneNodes(bare).size
            val richBytes = observation.sceneNodes(rich)
            assertTrue(richBytes.size > bareSize)
            // Use actual production UTF-8 byte counts, not node-count heuristics.
            // The same near-limit tree fits with unrecorded metadata but exceeds
            // the unchanged limit with complete source metadata and child gaps.
            val count = (limit - 1024) / (bareSize + 1)
            assertTrue(count in 1..4999)
            val base = bare.copy(text = null, originalChildCount = count, children = List(count) { bare })
            val oldBytes = observation.sceneNodes(base)
            assertTrue(oldBytes.size in (limit - 8192)..limit)
            val oversized = base.copy(children = List(count) { rich })
            val overflow = runCatching { observation.sceneNodes(oversized) }.exceptionOrNull()
            assertTrue(overflow is IllegalArgumentException)
            assertEquals("Node attachment exceeds 4 MiB", overflow?.message)
            // Ordinary page evidence also uses the real asynchronous node writer.
            val normal = observation.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                "PAGE_SNAPSHOT", ObservationResult.UNKNOWN, reason = "EVIDENCE_UNKNOWN",
                stage = "NODE_TRUNCATION_REASON_UNKNOWN",
                correlation = ObservationCorrelation(runId = "run-1", generation = 1,
                    pageIdentity = "page-1", windowIdentity = "window-3"),
                nonSensitiveContentConfirmed = true), nodes = { oversized }) as ObservationSubmission.Accepted
            val normalDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
            fun ordinary() = observation.recent().singleOrNull { it.eventId == normal.eventId &&
                it.attachments.singleOrNull()?.missingReason == "ATTACHMENT_BUDGET" }
            while (ordinary() == null && System.nanoTime() < normalDeadline) Thread.sleep(10)
            assertEquals("EVIDENCE_UNKNOWN", checkNotNull(ordinary()).reason)
            assertEquals("NODE_TRUNCATION_REASON_UNKNOWN", checkNotNull(ordinary()).stage)

            val nodeWorker = AtomicReference<Thread>()
            val screenshotWorker = AtomicReference<Thread>()
            val next = AtomicReference(rich)
            observation.installSceneSource(nodeReader = { _, _ ->
                nodeWorker.set(Thread.currentThread())
                val actual = next.get()
                ObservationFaultScene(windowId = 3, windowBounds = bounds, nodes = { actual },
                    nodePartial = true, nodeReason = "NODE_UNAVAILABLE", nodeStage = "TREE_TRAVERSAL",
                    capturedRevision = 1, finishedRevision = 1, nodeCapturedLive = true,
                    nodeCapturedElapsedMillis = System.nanoTime() / 1_000_000L)
            }) { _, _ ->
                screenshotWorker.set(Thread.currentThread())
                ObservationFaultScene(screenshotReason = "PLATFORM_ERROR")
            }
            fun capture(index: Int): ObservationEvent {
                val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                    "PAGE_FAULT", ObservationResult.FAILURE, reason = "PLATFORM_ERROR",
                    correlation = ObservationCorrelation(runId = "run-1", generation = 1,
                        taskId = "task-$index", transactionId = "leaf-$index", actionId = "action-$index"),
                    faultClass = ObservationFailureClass.UNKNOWN, nonSensitiveContentConfirmed = true)
                val parent = observation.submit(trigger, ObservationFaultRequest(System.nanoTime())) as ObservationSubmission.Accepted
                val association = parent.association.join()
                assertNotNull(association.incidentId)
                assertTrue(association.captureScene)
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
                // recent() also includes queued/in-flight events. Capture worker
                // idleness does not mean their attachment has been persisted.
                fun scenes() = observation.recent().filter { it.correlation.parentEventId == parent.eventId &&
                    it.attachments.none { a -> a.missingReason == "PENDING_PERSISTENCE" } }
                while ((scenes().size < 2 || !awaitingCaptureTask(nodeWorker.get()) ||
                        !awaitingCaptureTask(screenshotWorker.get()) ||
                        (scenes().maxOfOrNull { it.sequence } ?: Long.MAX_VALUE) > observation.stats().processed
                    ) && System.nanoTime() < deadline) Thread.sleep(10)
                val scenes = scenes()
                assertEquals(setOf("NODES", "SCREENSHOT"), scenes.map { it.attributes["scene_part"] }.toSet())
                assertTrue(scenes.all { it.incident?.incidentId == association.incidentId })
                assertTrue(observation.stats().processed >= scenes.maxOf { it.sequence })
                val actual = scenes.single { it.attributes["scene_part"] == "NODES" }
                assertEquals("NODE_UNAVAILABLE", actual.attributes["node_read"])
                assertEquals("TREE_TRAVERSAL", actual.attributes["node_stage"])
                assertEquals(ObservationResult.UNKNOWN, actual.result)
                return actual
            }
            val available = capture(1)
            assertEquals("Small node must persist: ${available.attachments.single()}",
                AttachmentAvailability.AVAILABLE, available.attachments.single().availability)
            next.set(oversized)
            val refused = capture(2)
            assertEquals(AttachmentAvailability.NOT_AVAILABLE, refused.attachments.single().availability)
            assertEquals("ATTACHMENT_BUDGET", refused.attachments.single().missingReason)
            assertEquals(0L, refused.attachments.single().sizeBytes)
            val done = CountDownLatch(1)
            val exported = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            observation.export { exported.set(it); done.countDown() }
            assertTrue(done.await(15, TimeUnit.SECONDS))
            assertEquals(ObservationExportStatus.SUCCESS, exported.get().status)
            ZipFile(checkNotNull(exported.get().file)).use { zip ->
                val events = archiveLines(zip).map(ObservationCodec::decode)
                val normalExport = events.single { it.eventId == normal.eventId }
                assertEquals("EVIDENCE_UNKNOWN", normalExport.reason)
                assertEquals("NODE_TRUNCATION_REASON_UNKNOWN", normalExport.stage)
                assertEquals("ATTACHMENT_BUDGET", normalExport.attachments.single().missingReason)
                val kept = events.single { it.eventId == available.eventId }
                val missing = events.single { it.eventId == refused.eventId }
                assertEquals("NODE_UNAVAILABLE", kept.attributes["node_read"])
                assertEquals("TREE_TRAVERSAL", kept.attributes["node_stage"])
                assertEquals("NODE_UNAVAILABLE", missing.attributes["node_read"])
                assertEquals("TREE_TRAVERSAL", missing.attributes["node_stage"])
                assertEquals("ATTACHMENT_BUDGET", missing.attachments.single().missingReason)
                assertNull(missing.attachments.single().path)
                val entry = zip.getEntry(checkNotNull(kept.attachments.single().path))
                assertNotNull(entry)
                assertArrayEquals(richBytes, zip.getInputStream(entry).readBytes())
                val json = com.google.gson.JsonParser.parseString(richBytes.toString(Charsets.UTF_8)).asJsonObject
                assertEquals("COMPLETE", json["textRead"].asString)
                assertEquals("NODE_UNAVAILABLE", json["childGaps"].asJsonArray[0].asJsonObject["reason"].asString)
            }
        } finally {
            observation.close()
            assertTrue(observation.awaitTermination())
            directory.deleteRecursively()
        }
    }

    @Test fun generatedIncidentUuidDoesNotBecomeSensitivePhoneText() {
        val dir = Files.createTempDirectory("obs-incident-uuid").toFile()
        try {
            Observation(dir, FakeClock(), startWorker = false).use { observation ->
                // Valid generated UUIDv4 whose numeric prefix matches the phone detector.
                val id = "12345678-1234-4abc-8def-abcdefabcdef"
                val parent = observation.submit(record()) as ObservationSubmission.Accepted
                val scene = ObservationRecord(
                    ObservationLevel.WARN, "runtime.foundation", "PAGE_FAULT_SCENE",
                    ObservationResult.UNKNOWN,
                    correlation = ObservationCorrelation(parentEventId = parent.eventId),
                    attributes = mapOf("scene_incident_id" to id),
                    nonSensitiveContentConfirmed = true
                )
                assertTrue(observation.submit(scene).isAccepted())
                val event = observation.recent().last()
                assertEquals(id, event.attributes["scene_incident_id"])
                assertEquals(parent.eventId, event.correlation.parentEventId)
                assertEquals(event, ObservationCodec.decode(ObservationCodec.encode(event)))
                // No exception for untyped values, missing parent, another field/event,
                // or sensitive free text even on a correctly typed scene.
                val rejected = listOf(
                    scene.copy(attributes = mapOf("scene_incident_id" to "415-555-0123")),
                    scene.copy(attributes = mapOf("scene_incident_id" to "token=do-not-store")),
                    scene.copy(correlation = ObservationCorrelation()),
                    scene.copy(eventType = "other"),
                    scene.copy(attributes = mapOf("mode" to id)),
                    scene.copy(message = "Call 415 555 0123"),
                    scene.copy(nonSensitiveContentConfirmed = false)
                )
                rejected.forEach { invalid ->
                    assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                        (observation.submit(invalid) as ObservationSubmission.Rejected).reason)
                }
                assertEquals(2L, observation.stats().accepted)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun independentSourceWaitDurationIgnoresRepeatedStarts() {
        val root = Files.createTempDirectory("obs-leaf-watch").toFile()
        val elapsed = AtomicLong(0)
        val clock = object : ObservationPipeline.Clock {
            override fun wallTimeMillis() = 1_700_000_000_000L
            override fun elapsedTimeNanos() = elapsed.get()
        }
        try {
            ObservationPipeline(root, clock, 128, 16, false).use { pipeline ->
                val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
                    transactionId = "parent-1")
                val child = scope.copy(transactionId = "child-1")
                fun fact(type: String, owner: ObservationCorrelation, fields: Map<String, String> = emptyMap()) {
                    assertTrue(pipeline.submit(ObservationRecord(ObservationLevel.INFO, "transactions.action",
                        type, ObservationResult.SUCCESS, correlation = owner, attributes = fields,
                        nonSensitiveContentConfirmed = true)) is ObservationSubmission.Accepted)
                }
                fun tick(ms: Long) {
                    elapsed.addAndGet(TimeUnit.MILLISECONDS.toNanos(ms))
                }
                fun start(owner: ObservationCorrelation) = fact("WAIT_STARTED", owner, mapOf(
                    "wait_phase" to "STARTED", "wait_object" to "PARENT_RESULT", "wait_reason" to "WAITING"))
                fun end(owner: ObservationCorrelation) = fact("WAIT_ENDED", owner, mapOf(
                    "wait_phase" to "ENDED", "wait_end_reason" to "RESULT_RECEIVED"))
                fun lastMetric() = pipeline.recent(0, 256).last().metric
                fun round(owner: ObservationCorrelation, phase: ObservationCyclePhase) {
                    val result = if (phase == ObservationCyclePhase.ABORT) ObservationResult.CANCELLED
                        else ObservationResult.SUCCESS
                    val event = when (phase) {
                        ObservationCyclePhase.START -> "ROUND_STARTED"
                        ObservationCyclePhase.ABORT -> "ROUND_ABORTED"
                        else -> "ROUND_COMPLETE"
                    }
                    assertTrue(pipeline.submit(ObservationRecord(ObservationLevel.INFO,
                        "business.private-messages", event, result, correlation = owner,
                        cycle = ObservationCycle("private-messages", checkNotNull(owner.taskId), phase),
                        nonSensitiveContentConfirmed = true)) is ObservationSubmission.Accepted)
                }
                val parentWait = scope.copy(requestId = "parent-wait")
                val childWait = child.copy(requestId = "child-wait")
                round(scope, ObservationCyclePhase.START)
                start(parentWait)
                tick(6000)
                start(childWait)
                tick(5000)
                start(parentWait)
                end(parentWait)
                assertEquals(ObservationMetric("observed_operation_duration", 11000.0, "ms"), lastMetric())
                tick(35000)
                end(childWait)
                assertEquals(ObservationMetric("observed_operation_duration", 40000.0, "ms"), lastMetric())
                end(childWait)
                assertNull(lastMetric())
                start(parentWait)
                tick(1000)
                end(parentWait)
                assertEquals(ObservationMetric("observed_operation_duration", 1000.0, "ms"), lastMetric())
                round(scope, ObservationCyclePhase.COMPLETE)
                val next = scope.copy(runId = "run-2", generation = 2, taskId = "root-2", transactionId = "parent-2")
                val nextWait = next.copy(requestId = "new-wait")
                round(next, ObservationCyclePhase.START)
                start(nextWait)
                round(scope, ObservationCyclePhase.ABORT)
                tick(10000)
                end(nextWait)
                assertEquals(ObservationMetric("observed_operation_duration", 10000.0, "ms"), lastMetric())
                start(nextWait)
                round(next, ObservationCyclePhase.ABORT)
                end(nextWait)
                assertNull(lastMetric())
                assertTrue(pipeline.recent(0, 256).all { it.nature == ObservationNature.NORMAL && it.incident == null })
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun waitFactsPreserveActualLimitsAndIndependentDurations() {
        val root = Files.createTempDirectory("obs-real-wait").toFile()
        val elapsed = AtomicLong(0)
        val clock = object : ObservationPipeline.Clock {
            override fun wallTimeMillis() = 1_700_000_000_000L
            override fun elapsedTimeNanos() = elapsed.get()
        }
        try {
            ObservationPipeline(root, clock, 128, 16, false).use { pipeline ->
                val leaf = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1", transactionId = "leaf-1")
                val physical = leaf.copy(actionId = "action-1")
                val caller = physical.copy(requestId = "navigation-1")
                fun fact(type: String, scope: ObservationCorrelation, fields: Map<String, String> = emptyMap(),
                         component: String = "runtime.foundation") {
                    assertTrue(pipeline.submit(ObservationRecord(ObservationLevel.INFO, component, type,
                        ObservationResult.SUCCESS, correlation = scope, attributes = fields,
                        nonSensitiveContentConfirmed = true)) is ObservationSubmission.Accepted)
                }
                fun start(scope: ObservationCorrelation, obj: String, limit: String? = null) {
                    fact("WAIT_STARTED", scope, mapOf("wait_phase" to "STARTED",
                        "wait_object" to obj, "wait_reason" to "REQUESTED") +
                        (limit?.let { mapOf("wait_limit_ms" to it) } ?: emptyMap()))
                }
                fun end(scope: ObservationCorrelation) = fact("WAIT_ENDED", scope,
                    mapOf("wait_phase" to "ENDED", "wait_end_reason" to "RESULT_RECEIVED"))
                fun tick(ms: Long) {
                    elapsed.addAndGet(TimeUnit.MILLISECONDS.toNanos(ms))
                }
                fun checkDuration(ms: Double) = assertEquals(ObservationMetric("observed_operation_duration", ms, "ms"),
                    pipeline.recent(0, 256).last().metric)
                fact("ADMISSION", leaf)
                start(physical, "GESTURE_RESULT")
                start(caller, "TRANSACTION_ACTION_RECEIPT", "8000")
                tick(1000)
                val budget = mapOf("wait_phase" to "CHANGED", "wait_stage" to "PLATFORM_CALLBACK_WAIT",
                    "wait_limit_ms" to "3000")
                fact("ACTION_RECEIPT_WAIT_STARTED", physical, budget)
                tick(1000)
                fact("ACTION_RECEIPT_WAIT_STARTED", physical, budget)
                tick(2000)
                end(physical)
                checkDuration(4000.0)
                tick(8000)
                end(caller)
                checkDuration(12000.0)
                val ocr = leaf.copy(requestId = "ocr-1")
                val ai = leaf.copy(requestId = "ai-1")
                start(ocr, "OCR_RECOGNITION", "60000")
                start(ai, "AI_GENERATION")
                tick(10000)
                end(ocr)
                checkDuration(10000.0)
                end(ai)
                checkDuration(10000.0)
                val events = pipeline.recent(0, 256)
                assertEquals("3000", events.last { it.eventType == "ACTION_RECEIPT_WAIT_STARTED" }.attributes["wait_limit_ms"])
                assertEquals("60000", events.single { it.eventType == "WAIT_STARTED" && it.correlation == ocr }.attributes["wait_limit_ms"])
                assertNull(events.single { it.eventType == "WAIT_STARTED" && it.correlation == ai }.attributes["wait_limit_ms"])
                assertTrue(events.all { it.nature == ObservationNature.NORMAL && it.incident == null })
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun inputProgressPreservesOriginalOperationDuration() {
        val root = Files.createTempDirectory("obs-input-progress").toFile()
        val elapsed = AtomicLong(0L)
        val clock = object : ObservationPipeline.Clock {
            override fun wallTimeMillis() = 1_700_000_000_000L
            override fun elapsedTimeNanos() = elapsed.get()
        }
        try {
            ObservationPipeline(root, clock, 128, 16, false).use { pipeline ->
                val leaf = ObservationCorrelation(runId = "run-1", generation = 1,
                    taskId = "root-1", transactionId = "leaf-1")
                val input = leaf.copy(requestId = "input-1")
                fun submit(type: String, owner: ObservationCorrelation, fields: Map<String, String>,
                           component: String = "input.execution") {
                    assertTrue(pipeline.submit(ObservationRecord(ObservationLevel.INFO, component,
                        type, ObservationResult.SUCCESS, correlation = owner, attributes = fields,
                        nonSensitiveContentConfirmed = true)) is ObservationSubmission.Accepted)
                }
                fun tick(ms: Long) {
                    elapsed.addAndGet(TimeUnit.MILLISECONDS.toNanos(ms))
                }
                val progress = mapOf("wait_phase" to "PROGRESSED", "wait_stage" to "SEGMENT_CONFIRMED")
                submit("ADMISSION", leaf, emptyMap(), "runtime.foundation")
                submit("INPUT_STARTED", input, mapOf("wait_phase" to "STARTED",
                    "wait_object" to "INPUT_PROGRESS", "wait_reason" to "INPUT_STARTED"))
                repeat(4) {
                    tick(3000)
                    submit("INPUT_SEGMENT_CONFIRMED", input, progress)
                }
                tick(9000)
                submit("INPUT_SEGMENT_CONFIRMED", input.copy(requestId = "other-input"), progress)
                tick(1250)
                tick(3000)
                submit("INPUT_SEGMENT_CONFIRMED", input, progress)
                tick(10000)
                submit("INPUT_RESULT", input, mapOf("wait_phase" to "ENDED", "wait_end_reason" to "COMPLETE"))
                val result = pipeline.recent(0, 256).single { it.eventType == "INPUT_RESULT" }
                assertEquals(ObservationMetric("observed_operation_duration", 35250.0, "ms"), result.metric)
                submit("INPUT_RESULT", input.copy(requestId = "other-input"),
                    mapOf("wait_phase" to "ENDED", "wait_end_reason" to "COMPLETE"))
                assertNull(pipeline.recent(0, 256).last().metric)
                tick(9999)
                assertTrue(pipeline.recent(0, 256).all { it.nature == ObservationNature.NORMAL && it.incident == null })
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun retiredThresholdHistoryRemainsDecodable() {
        val root = Files.createTempDirectory("obs-retired-history").toFile()
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                assertTrue(observation.submit(record()).isAccepted())
                val previous = observation.recent().single().copy(
                    component = "observation.wait", eventType = "WAIT_OBSERVATION_THRESHOLD",
                    level = ObservationLevel.WARN, result = ObservationResult.UNKNOWN,
                    nature = ObservationNature.ANOMALY, reason = "EVIDENCE_PRESERVATION_THRESHOLD",
                    attributes = mapOf("observed_object" to "AI_GENERATION", "observed_elapsed_ms" to "10400",
                        "observation_threshold_ms" to "10000", "trigger_delay_ms" to "400", "timer_entry_delay_ms" to "100"),
                    metric = ObservationMetric("wait_threshold_delay", 400.0, "ms"))
                assertEquals(previous, ObservationCodec.decode(ObservationCodec.encode(previous)))
                val legacy = previous.copy(schemaVersion = 1, nature = null)
                assertEquals(legacy, ObservationCodec.decode(ObservationCodec.encode(legacy)))
                assertEquals(ObservationRejectReason.INVALID_INPUT, (observation.submit(ObservationRecord(
                    ObservationLevel.WARN, previous.component, previous.eventType, previous.result,
                    reason = previous.reason, attributes = previous.attributes, metric = previous.metric,
                    nonFaultNature = ObservationNature.ANOMALY, nonSensitiveContentConfirmed = true),
                    ObservationFaultRequest(System.nanoTime())) as ObservationSubmission.Rejected).reason)
                assertEquals(1L, observation.stats().accepted)
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun sourceAnomalyStartsCaptureWhileOrdinaryEventAdmissionIsBlocked() {
        val root = Files.createTempDirectory("obs-wait-lock-isolation").toFile()
        val blockNext = AtomicLong(0L)
        val logEntered = CountDownLatch(1)
        val releaseLog = CountDownLatch(1)
        val captureEntered = CountDownLatch(1)
        val clock = object : ObservationPipeline.Clock {
            override fun wallTimeMillis(): Long {
                if (blockNext.compareAndSet(1L, 0L)) {
                    logEntered.countDown()
                    check(releaseLog.await(5, TimeUnit.SECONDS))
                }
                return 1_700_000_000_000L
            }
            override fun elapsedTimeNanos() = System.nanoTime()
        }
        val observation = Observation(root, clock)
        val leaf = ObservationCorrelation(runId = "run-1", generation = 1,
            taskId = "root-1", transactionId = "leaf-1")
        val producer = Thread { observation.submit(record("ordinary blocked log")) }
        val sourceResult = AtomicReference<ObservationSubmission>()
        val source = Thread {
            sourceResult.set(observation.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                "PAGE_ISSUE", ObservationResult.UNKNOWN, correlation = leaf.copy(requestId = "short"),
                nonSensitiveContentConfirmed = true),
                occurredAtNanos = System.nanoTime()))
        }
        try {
            observation.installSceneSource(nodeReader = { _, _ -> ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE") }) { origin, _ ->
                if (origin.requestId == "short") captureEntered.countDown()
                ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE", screenshotReason = "PLATFORM_ERROR")
            }
            assertTrue(observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "ADMISSION", ObservationResult.SUCCESS, correlation = leaf)) is ObservationSubmission.Accepted)
            assertTrue(observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "WAIT_STARTED", ObservationResult.UNKNOWN, correlation = leaf.copy(requestId = "short"),
                attributes = mapOf("wait_phase" to "STARTED", "wait_object" to "OCR_RECOGNITION",
                    "wait_reason" to "REQUESTED", "wait_limit_ms" to "500"),
                nonSensitiveContentConfirmed = true)) is ObservationSubmission.Accepted)
            blockNext.set(1L)
            producer.start()
            assertTrue(logEntered.await(2, TimeUnit.SECONDS))
            // Passing a source-reported budget does not create a capture.
            assertFalse(captureEntered.await(750, TimeUnit.MILLISECONDS))
            // Actual source anomaly still dispatches before ordinary event admission.
            source.start()
            assertTrue(captureEntered.await(2, TimeUnit.SECONDS))
            releaseLog.countDown()
            source.join(5000)
            assertFalse("Source submission must finish after releasing log admission", source.isAlive)
            val result = sourceResult.get()
            assertTrue("Source anomaly must be accepted: $result", result is ObservationSubmission.Accepted)
        } finally {
            releaseLog.countDown()
            producer.join(5000)
            source.join(5000)
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
    }

    @Test fun waitWithoutFurtherSourceFactsDoesNotGenerateAnomaly() {
        val root = Files.createTempDirectory("obs-no-timer-wake").toFile()
        val capture = CountDownLatch(1)
        val observation = Observation(root, ObservationPipeline.SystemClock)
        try {
            observation.installSceneSource(nodeReader = { _, _ ->
                capture.countDown()
                ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE")
            }) { _, _ ->
                capture.countDown()
                ObservationFaultScene(screenshotReason = "PLATFORM_ERROR")
            }
            val leaf = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1", transactionId = "leaf-1")
            val request = leaf.copy(requestId = "short")
            assertTrue(observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "ADMISSION", ObservationResult.SUCCESS, correlation = leaf)) is ObservationSubmission.Accepted)
            assertTrue(observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "WAIT_STARTED", ObservationResult.UNKNOWN, correlation = request,
                attributes = mapOf("wait_phase" to "STARTED", "wait_object" to "OCR_RECOGNITION",
                    "wait_reason" to "REQUESTED", "wait_limit_ms" to "20"),
                nonSensitiveContentConfirmed = true)) is ObservationSubmission.Accepted)
            assertFalse(capture.await(250, TimeUnit.MILLISECONDS))
            assertTrue(observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "WAIT_ENDED", ObservationResult.SUCCESS, correlation = request,
                attributes = mapOf("wait_phase" to "ENDED", "wait_end_reason" to "RESULT_RECEIVED"),
                nonSensitiveContentConfirmed = true)) is ObservationSubmission.Accepted)
            val events = observation.recent()
            assertTrue(events.all { it.nature == ObservationNature.NORMAL && it.incident == null })
            val result = events.single { it.eventType == "WAIT_ENDED" }
            assertEquals("observed_operation_duration", result.metric?.name)
            assertTrue(requireNotNull(result.metric).value >= 20.0)
        } finally {
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun sourceAnomalyPreservesSceneOnceAndPromotesOnlyMatchingConfirmedFault() {
        val root = Files.createTempDirectory("obs-prepreserve").toFile()
        val observation = Observation(root, ObservationPipeline.SystemClock)
        val captures = AtomicLong(0)
        val leaf = ObservationCorrelation(runId = "run-1", generation = 1,
            taskId = "root-1", transactionId = "child-1")
        val operation = leaf.copy(actionId = "action-1")
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
        val node = com.freedom.observation.api.ObservationFaultNode("android.view.View", null, bounds,
            true, false, emptyList(), false, false, true, false, false, false, false,
            null, null, null, null, text = "safe scene")
        fun awaitScene(): ObservationEvent {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (observation.recent().filter { it.eventType == "PAGE_PREPRESERVED_SCENE" }
                    .map { it.attributes["scene_part"] }.toSet() != setOf("NODES", "SCREENSHOT") &&
                System.nanoTime() < deadline) Thread.sleep(5)
            return observation.recent().single { it.eventType == "PAGE_PREPRESERVED_SCENE" && it.attributes["scene_part"] == "NODES" }
        }
        fun awaitWritten(sequence: Long) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (observation.stats().processed < sequence && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(observation.stats().processed >= sequence)
        }
        try {
            observation.installSceneSource(nodeReader = { origin, _ ->
                assertEquals(operation, origin)
                captures.incrementAndGet()
                ObservationFaultScene(windowId = 3, windowBounds = bounds, pageVersion = 4,
                    nodes = { node }, screenshotReason = "PLATFORM_ERROR", capturedRevision = 5,
                    finishedRevision = 5, nodeCapturedElapsedMillis = 1, nodeCapturedLive = true)
            }) { _, _ -> ObservationFaultScene(screenshotReason = "PLATFORM_ERROR") }
            observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "ADMISSION", ObservationResult.SUCCESS, correlation = leaf))
            val submission = observation.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                "PAGE_ISSUE", ObservationResult.UNKNOWN, correlation = operation,
                nonSensitiveContentConfirmed = true),
                occurredAtNanos = System.nanoTime())
            assertTrue("Source anomaly must be accepted: $submission", submission is ObservationSubmission.Accepted)
            val submitted = submission as ObservationSubmission.Accepted
            val scene = awaitScene()
            awaitWritten(scene.sequence)
            val persisted = observation.recent().single { it.eventId == scene.eventId }
            val trigger = observation.recent().single { it.eventId == submitted.eventId }
            assertNull(trigger.incident)
            assertNull(persisted.incident)
            assertEquals(trigger.eventId, persisted.correlation.parentEventId)
            assertEquals("seq${trigger.sequence}", persisted.attributes["trigger_seq"])
            assertNull(persisted.attributes["fault_seq"])
            assertEquals(AttachmentAvailability.AVAILABLE, persisted.attachments.single { it.attachmentId == "node-tree" }.availability)
            assertEquals("PLATFORM_ERROR", observation.recent().single {
                it.attributes["scene_part"] == "SCREENSHOT" && it.correlation.parentEventId == trigger.eventId
            }.attachments.single().missingReason)
            assertTrue(File(root, "incidents").listFiles().orEmpty().isEmpty())
            assertTrue(File(root, "anomaly").listFiles().orEmpty().any { it.name.contains("--evidence-") })
            val unrelated = observation.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                "PAGE_FAULT", ObservationResult.FAILURE, reason = "OTHER_ACTION",
                correlation = leaf.copy(actionId = "action-2"), faultClass = ObservationFailureClass.UNKNOWN))
                as ObservationSubmission.Accepted
            awaitWritten(unrelated.sequence)
            assertFalse(observation.recent().single { it.eventId == unrelated.eventId }.incident!!.evidenceEventIds.contains(scene.eventId))
            val confirmed = observation.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                "PAGE_FAULT", ObservationResult.FAILURE, reason = "ACTUAL_FAILURE",
                correlation = operation, faultClass = ObservationFailureClass.UNKNOWN))
                as ObservationSubmission.Accepted
            awaitWritten(confirmed.sequence)
            val fault = observation.recent().single { it.eventId == confirmed.eventId }
            assertTrue(scene.eventId in fault.incident!!.evidenceEventIds)
            assertTrue(trigger.eventId in fault.incident!!.evidenceEventIds)
            assertEquals(1L, captures.get())
            assertTrue(File(root, "incidents").walkTopDown().any { it.isFile && it.name.contains("--evidence-") })
        } finally {
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun latePrepreservationKeepsItsTriggerAndRequiresExactFaultOperation() {
        val root = Files.createTempDirectory("obs-late-prepreserve").toFile()
        try {
            ObservationPipeline(root, FakeClock(), 128, 16, false).use { pipeline ->
                val origin = ObservationCorrelation(runId = "run-1", generation = 1,
                    taskId = "root-1", transactionId = "child-1", requestId = "ocr-1")
                val trigger = pipeline.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                    "PAGE_ISSUE", ObservationResult.UNKNOWN, correlation = origin))
                    as ObservationSubmission.Accepted
                val fault = pipeline.submit(ObservationRecord(ObservationLevel.WARN, "ocr.host",
                    "OCR_CLIENT_REQUEST_FINISHED", ObservationResult.FAILURE, correlation = origin,
                    faultClass = ObservationFailureClass.UNKNOWN)) as ObservationSubmission.Accepted
                fun scene(scope: ObservationCorrelation) = pipeline.submit(ObservationRecord(
                    ObservationLevel.WARN, "runtime.foundation", "PAGE_PREPRESERVED_SCENE",
                    ObservationResult.UNKNOWN, correlation = scope.copy(parentEventId = trigger.eventId),
                    attributes = mapOf("scene_state" to "FINISHED", "trigger_seq" to "seq${trigger.sequence}")),
                    authorizedFaultEvidence = true) as ObservationSubmission.Accepted
                val unrelated = scene(origin.copy(transactionId = "other-child"))
                assertNull(unrelated.association.join().incidentId)
                val exact = scene(origin)
                assertEquals(fault.association.join().incidentId, exact.association.join().incidentId)
                val event = pipeline.recent(0, 256).single { it.eventId == exact.eventId }
                assertEquals(trigger.eventId, event.correlation.parentEventId)
                assertEquals(fault.association.join().incidentId, event.incident?.incidentId)
                assertFalse(exact.association.join().captureScene)
                assertEquals(1, pipeline.recent(0, 256).mapNotNull { it.incident?.incidentId }.distinct().size)

                val second = origin.copy(requestId = "ocr-2")
                val anomaly = pipeline.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                    "PAGE_ISSUE", ObservationResult.UNKNOWN, correlation = second)) as ObservationSubmission.Accepted
                val unrelatedAnomaly = pipeline.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                    "PAGE_ISSUE", ObservationResult.UNKNOWN, correlation = second.copy(requestId = "ocr-other")))
                    as ObservationSubmission.Accepted
                val laterFault = pipeline.submit(ObservationRecord(ObservationLevel.WARN, "ocr.host",
                    "OCR_CLIENT_REQUEST_FINISHED", ObservationResult.FAILURE, correlation = second,
                    faultClass = ObservationFailureClass.UNKNOWN)) as ObservationSubmission.Accepted
                fun lateAnomaly(parent: ObservationSubmission.Accepted, scope: ObservationCorrelation) =
                    pipeline.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                        "PAGE_PREPRESERVED_SCENE", ObservationResult.UNKNOWN,
                        correlation = scope.copy(parentEventId = parent.eventId),
                        attributes = mapOf("scene_state" to "FINISHED", "trigger_seq" to "seq${parent.sequence}")),
                        authorizedFaultEvidence = true) as ObservationSubmission.Accepted
                assertNull(lateAnomaly(unrelatedAnomaly, second.copy(requestId = "ocr-other")).association.join().incidentId)
                assertEquals(laterFault.association.join().incidentId, lateAnomaly(anomaly, second).association.join().incidentId)
                val later = pipeline.recent(0, 256).single { it.eventId == laterFault.eventId }
                assertTrue(anomaly.eventId in later.incident!!.evidenceEventIds)
                assertFalse(unrelatedAnomaly.eventId in later.incident!!.evidenceEventIds)
                assertEquals(ObservationRejectReason.INVALID_INPUT, (pipeline.submit(ObservationRecord(
                    ObservationLevel.INFO, "runtime.foundation", "PAGE_PREPRESERVED_SCENE",
                    ObservationResult.UNKNOWN, correlation = origin.copy(parentEventId = trigger.eventId)))
                    as ObservationSubmission.Rejected).reason)
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun priorSnapshotSelectionPreservesExactMaskAndSeparateHistoricalEvidence() {
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
        val node = com.freedom.observation.api.ObservationFaultNode("android.view.View", null, bounds,
            true, false, emptyList(), false, false, true, false, false, false, false,
            null, null, null, null, text = "prior snapshot")
        val reads = AtomicLong(0)
        val prior = { reads.incrementAndGet(); node }
        val screenshot = ObservationFaultScene(windowId = 3, windowBounds = bounds, pageVersion = 4,
            screenshotReason = "PLATFORM_ERROR", captureStartedAtNanos = 2_000_000L,
            capturedRevision = 5, finishedRevision = 5)
        fun select(scene: ObservationFaultScene, event: String = "UNKNOWN_EVENT",
                   partial: String? = null) =
            scene.withPriorSnapshot(event, 3, 4L, 5L, 17L, partial, prior)
        val exact = select(screenshot)
        assertSame(prior, exact.nodes)
        assertNull(exact.priorNodes)
        assertNull(exact.nodeReason)
        assertFalse(exact.nodePartial)
        assertFalse(exact.nodeCapturedLive)
        assertEquals(17L, exact.nodeCapturedElapsedMillis)
        val partial = select(screenshot, partial = "BUDGET_NODES")
        val staged = screenshot.withPriorSnapshot("UNKNOWN_EVENT", 3, 4L, 5L, 17L,
            "BUDGET_FIELD", prior, priorQueryStage = "TREE_TRAVERSAL")
        assertEquals("TREE_TRAVERSAL", staged.nodeStage)
        assertNull(screenshot.copy(pageVersion = null).withPriorSnapshot("UNKNOWN_EVENT", 3, 4L, 5L, 17L,
            "BUDGET_FIELD", prior, priorQueryStage = "TREE_TRAVERSAL").nodeStage)
        assertSame(prior, partial.nodes)
        assertNull(partial.priorNodes)
        assertTrue(partial.nodePartial)
        assertEquals("BUDGET_NODES", partial.nodeReason)
        for (different in listOf(
            screenshot.copy(windowId = 8),
            screenshot.copy(pageVersion = 9),
            screenshot.copy(pageVersion = null),
            screenshot.copy(capturedRevision = 6),
            screenshot.copy(finishedRevision = 6),
            screenshot.copy(capturedRevision = null),
            screenshot.copy(finishedRevision = null)
        )) {
            val historical = select(different, partial = "BUDGET_NODES")
            assertNull(historical.nodes)
            assertSame(prior, historical.priorNodes)
            assertEquals("NO_EXACT_PRIOR_NODE", historical.nodeReason)
            assertFalse(historical.nodePartial)
            assertFalse(historical.nodeCapturedLive)
            assertNull(historical.nodeCapturedElapsedMillis)
            // The original screenshot is not rejected or relabelled to match
            // the prior tree. All actual platform metadata is unchanged.
            assertEquals(different, historical.copy(priorNodes = null, nodeReason = different.nodeReason))
            for (event in listOf("PAGE_ISSUE", "PAGE_FAULT", "ACTION_RESULT")) {
                val unrelated = select(different, event)
                assertNull(unrelated.nodes)
                assertNull(unrelated.priorNodes)
                assertEquals("NO_EXACT_PRIOR_NODE", unrelated.nodeReason)
            }
        }
        val absent = screenshot.withPriorSnapshot("UNKNOWN_EVENT", null, null, null, null, null, null)
        assertNull(absent.nodes)
        assertNull(absent.priorNodes)
        assertEquals("NO_EXACT_PRIOR_NODE", absent.nodeReason)
        assertEquals(0L, reads.get())
        assertSame(node, exact.nodes!!.invoke())
        assertSame(node, select(screenshot.copy(pageVersion = null)).priorNodes!!.invoke())
        assertEquals(2L, reads.get())
    }

    @Test fun unknownEventPreservesPriorNodesIndependentlyOfWaitAndFault() {
        val root = Files.createTempDirectory("obs-unknown-scene").toFile()
        val observation = Observation(root, ObservationPipeline.SystemClock)
        val captures = AtomicLong(0)
        val leaf = ObservationCorrelation(runId = "run-1", generation = 1,
            taskId = "root-1", transactionId = "child-1")
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
        val prior = com.freedom.observation.api.ObservationFaultNode("android.view.View", null, bounds,
            true, false, emptyList(), false, false, true, false, false, false, false,
            null, null, null, null, text = "previously observed")
        val event = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "UNKNOWN_EVENT",
            ObservationResult.UNKNOWN, reason = "INVALIDATION_ONLY",
            correlation = leaf.copy(traceId = "event-77", pageIdentity = "page-4", windowIdentity = "window-3"),
            attributes = mapOf("event_origin" to "UNKNOWN", "event_type" to "4194304",
                "event_uptime_ms" to "ms17", "event_revision" to "6", "captured_elapsed_ms" to "ms1"),
            nonSensitiveContentConfirmed = true)
        try {
            observation.installSceneSource(nodeReader = { _, _ ->
                ObservationFaultScene(nodeReason = "NO_EXACT_PRIOR_NODE")
            }) { _, _ -> error("The request-specific screenshot reader must be used") }
            observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "ADMISSION", ObservationResult.SUCCESS, correlation = leaf))
            observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "WAIT_STARTED", ObservationResult.UNKNOWN, correlation = leaf.copy(requestId = "ai-1"),
                attributes = mapOf("wait_phase" to "STARTED", "wait_object" to "AI_GENERATION",
                    "wait_reason" to "AI_GENERATION_REQUESTED"), nonSensitiveContentConfirmed = true))
            val accepted = observation.submit(event, ObservationFaultRequest(System.nanoTime()) {
                captures.incrementAndGet()
                ObservationFaultScene(windowId = 3, windowBounds = bounds, pageVersion = null,
                    screenshotReason = "PLATFORM_ERROR", capturedRevision = 6, finishedRevision = 6)
                    .withPriorSnapshot(event.eventType, 3, 4L, 5L, 1L, null, prior = { prior })
            }) as ObservationSubmission.Accepted
            assertNull(accepted.association.join().incidentId)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while ((observation.recent().none { it.eventType == "PAGE_PREPRESERVED_SCENE" &&
                    it.attachments.any { a -> a.attachmentId == "prior-node-tree" &&
                        a.availability == AttachmentAvailability.AVAILABLE } } ||
                    observation.recent().none { it.eventType == "PAGE_PREPRESERVED_SCENE" &&
                        it.attributes["scene_part"] == "NODES" }) &&
                System.nanoTime() < deadline) Thread.sleep(5)
            val events = observation.recent()
            val trigger = events.single { it.eventId == accepted.eventId }
            val scene = events.single { it.eventType == "PAGE_PREPRESERVED_SCENE" && it.attributes["scene_part"] == "SCREENSHOT" }
            assertEquals("UNKNOWN", trigger.attributes["event_origin"])
            assertEquals("AI_GENERATION", trigger.attributes["observed_object"])
            assertNotNull(trigger.attributes["observed_elapsed_ms"])
            assertEquals("page-4", trigger.correlation.pageIdentity)
            assertEquals("event-77", scene.correlation.traceId)
            assertEquals(accepted.eventId, scene.correlation.parentEventId)
            assertEquals("UNKNOWN_EVENT", scene.attributes["capture_trigger"])
            assertEquals("CURRENT_TARGET_AFTER_UNKNOWN_EVENT", scene.attributes["scene_relation"])
            assertNull(scene.correlation.pageIdentity)
            assertEquals("NO_EXACT_PRIOR_NODE", events.single {
                it.eventType == "PAGE_PREPRESERVED_SCENE" && it.attributes["scene_part"] == "NODES"
            }.attachments.single { it.attachmentId == "node-tree" }.missingReason)
            assertEquals(AttachmentAvailability.AVAILABLE,
                scene.attachments.single { it.attachmentId == "prior-node-tree" }.availability)
            assertEquals("PLATFORM_ERROR", scene.attachments.single { it.attachmentId == "screenshot" }.missingReason)
            assertTrue(events.none { it.eventType == "WAIT_OBSERVATION_THRESHOLD" })
            assertTrue(events.all { it.incident == null })
            assertEquals(1L, captures.get())
            assertEquals(ObservationRejectReason.INVALID_INPUT, (observation.submit(event.copy(
                faultClass = ObservationFailureClass.UNKNOWN)) as ObservationSubmission.Rejected).reason)
            val end = observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation",
                "WAIT_ENDED", ObservationResult.SUCCESS, correlation = leaf.copy(requestId = "ai-1"),
                attributes = mapOf("wait_phase" to "ENDED", "wait_end_reason" to "REPLY"),
                nonSensitiveContentConfirmed = true))
            assertTrue(end is ObservationSubmission.Accepted)
        } finally {
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }


    @Test fun delayedUnknownAdmissionKeepsObservedWaitBeforeChildHandoff() {
        val root = Files.createTempDirectory("obs-unknown-wait-causal-order").toFile()
        val elapsed = AtomicLong(0)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val clock = object : ObservationPipeline.Clock {
            override fun wallTimeMillis(): Long {
                if (Thread.currentThread().name == "obs-delayed-unknown") {
                    entered.countDown()
                    check(release.await(15, TimeUnit.SECONDS))
                }
                return 1_700_000_000_000L
            }
            override fun elapsedTimeNanos() = elapsed.get()
        }
        val pipeline = ObservationPipeline(root, clock, 32, 8, true)
        val parent = ObservationCorrelation(runId = "run-1", generation = 1,
            taskId = "root-1", transactionId = "parent-1")
        val child = parent.copy(transactionId = "child-1")
        fun fact(type: String, owner: ObservationCorrelation, fields: Map<String, String> = emptyMap(),
            result: ObservationResult = ObservationResult.SUCCESS) = ObservationRecord(
            ObservationLevel.INFO, "runtime.foundation", type, result, correlation = owner,
            attributes = fields, nonSensitiveContentConfirmed = true)
        fun start(owner: ObservationCorrelation, objectCode: String) = fact("WAIT_STARTED", owner,
            mapOf("wait_phase" to "STARTED", "wait_object" to objectCode, "wait_reason" to "WAITING"))
        fun unknown(owner: ObservationCorrelation) = fact("UNKNOWN_EVENT", owner,
            mapOf("event_origin" to "UNKNOWN"), ObservationResult.UNKNOWN)
        val result = AtomicReference<ObservationSubmission>()
        val producer = Thread({ result.set(pipeline.submit(unknown(parent))) }, "obs-delayed-unknown")
        try {
            assertTrue(pipeline.submit(fact("ADMISSION", parent)).isAccepted())
            val request = parent.copy(requestId = "parent-wait")
            assertTrue(pipeline.submit(start(request, "AI_GENERATION")).isAccepted())
            elapsed.set(TimeUnit.MILLISECONDS.toNanos(1250))
            producer.start()
            assertTrue("Unknown fact must pass source wait observation before delayed preparation",
                entered.await(5, TimeUnit.SECONDS))
            elapsed.set(TimeUnit.MILLISECONDS.toNanos(2000))
            val ended = pipeline.submit(fact("WAIT_ENDED", request,
                mapOf("wait_phase" to "ENDED", "wait_end_reason" to "RESULT_RECEIVED"))) as ObservationSubmission.Accepted
            assertTrue(pipeline.submit(fact("CHILD_AUTHORIZED", child,
                mapOf("parent_transaction_id" to "parent-1"))).isAccepted())
            assertTrue(pipeline.submit(start(child.copy(requestId = "child-wait"), "OCR_RECOGNITION")).isAccepted())
            elapsed.set(TimeUnit.MILLISECONDS.toNanos(3000))
            release.countDown()
            producer.join(5000)
            assertFalse(producer.isAlive)
            val delayed = result.get() as ObservationSubmission.Accepted
            assertNull(delayed.association.get(5, TimeUnit.SECONDS).rejection)
            val childUnknown = pipeline.submit(unknown(child)) as ObservationSubmission.Accepted
            val staleUnknown = pipeline.submit(unknown(parent)) as ObservationSubmission.Accepted
            val facts = pipeline.recent(0, 256)
            assertEquals(ObservationMetric("observed_operation_duration", 2000.0, "ms"),
                facts.single { it.eventId == ended.eventId }.metric)
            val original = facts.single { it.eventId == delayed.eventId }
            assertTrue(delayed.sequence > ended.sequence)
            assertEquals(parent, original.correlation)
            assertEquals("AI_GENERATION", original.attributes["observed_object"])
            assertEquals("1250", original.attributes["observed_elapsed_ms"])
            val current = facts.single { it.eventId == childUnknown.eventId }
            assertEquals("OCR_RECOGNITION", current.attributes["observed_object"])
            assertEquals("1000", current.attributes["observed_elapsed_ms"])
            val stale = facts.single { it.eventId == staleUnknown.eventId }
            assertNull(stale.attributes["observed_object"])
            assertNull(stale.attributes["observed_elapsed_ms"])
            assertTrue(listOf(original, current, stale).all {
                it.nature == ObservationNature.UNKNOWN && it.incident == null
            })
            assertEquals(0L, pipeline.stats().queueDrops)
        } finally {
            release.countDown()
            producer.join(5000)
            pipeline.close()
            assertTrue(pipeline.awaitTermination(5000))
            root.deleteRecursively()
        }
    }

    @Test fun pageAnomalyUsesSharedCaptureWithoutRequiringMatchingEvidence() {
        val root = Files.createTempDirectory("obs-page-anomaly").toFile()
        val observation = Observation(root, ObservationPipeline.SystemClock)
        val release = CountDownLatch(1)
        val reads = CountDownLatch(2)
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
        val node = com.freedom.observation.api.ObservationFaultNode("android.view.View", null, bounds,
            true, false, emptyList(), false, false, true, false, false, false, false,
            null, null, null, null, text = "observed page")
        val fact = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "PAGE_ISSUE",
            ObservationResult.UNKNOWN, reason = "CURRENT_TEXT_NOT_PROVEN",
            correlation = ObservationCorrelation(runId = "run-1", generation = 1,
                taskId = "root-1", transactionId = "child-1", pageIdentity = "page-4"),
            nonSensitiveContentConfirmed = true)
        try {
            observation.installSceneSource(nodeReader = { _, _ ->
                reads.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                ObservationFaultScene(windowId = 8, pageVersion = 5,
                    capturedRevision = 7, finishedRevision = 8, nodeCapturedElapsedMillis = 20,
                    nodeCapturedLive = true, nodes = { node }, nodePartial = true, nodeReason = "BUDGET_NODES")
            }) { _, _ ->
                reads.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                ObservationFaultScene(windowId = 9, pageVersion = null,
                    capturedRevision = 9, finishedRevision = 10, screenshotReason = "PLATFORM_ERROR")
            }
            val normal = observation.submit(fact.copy(nonFaultNature = ObservationNature.NORMAL),
                ObservationFaultRequest(System.nanoTime())) as ObservationSubmission.Accepted
            assertEquals(2L, reads.count)
            val anomaly = observation.submit(fact, ObservationFaultRequest(System.nanoTime())) as ObservationSubmission.Accepted
            assertNull(anomaly.association.join().incidentId)
            assertTrue(reads.await(5, TimeUnit.SECONDS))
            release.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            fun scenes() = observation.recent().filter { it.eventType == "PAGE_PREPRESERVED_SCENE" }
            while ((scenes().size < 2 || scenes().any { event ->
                    event.attachments.any { it.missingReason == "PENDING_PERSISTENCE" }
                }) && System.nanoTime() < deadline) Thread.sleep(5)
            val parts = scenes()
            assertEquals(2, parts.size)
            assertTrue(parts.all { it.correlation.parentEventId == anomaly.eventId &&
                it.attributes["capture_trigger"] == "PAGE_ISSUE" && it.incident == null })
            assertTrue(parts.none { it.correlation.parentEventId == normal.eventId })
            val tree = parts.single { it.attributes["scene_part"] == "NODES" }
            val screen = parts.single { it.attributes["scene_part"] == "SCREENSHOT" }
            assertEquals("window-8", tree.correlation.windowIdentity)
            assertEquals("page-5", tree.correlation.pageIdentity)
            assertEquals("CURRENT_TARGET_AFTER_ANOMALY", tree.attributes["scene_relation"])
            assertEquals("BUDGET_NODES", tree.attributes["node_read"])
            assertEquals("7", tree.attributes["capture_start_revision"])
            assertEquals("8", tree.attributes["capture_end_revision"])
            assertEquals(AttachmentAvailability.AVAILABLE, tree.attachments.single().availability)
            assertEquals("window-9", screen.correlation.windowIdentity)
            assertNull(screen.correlation.pageIdentity)
            assertEquals("CURRENT_TARGET_AFTER_ANOMALY", screen.attributes["scene_relation"])
            assertEquals("PLATFORM_ERROR", screen.attachments.single().missingReason)
        } finally {
            release.countDown()
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun nonFaultArchivesKeepSeparateOwnersAcrossRestartAndExport() {
        val root = Files.createTempDirectory("obs-nature-archives").toFile()
        val producer = Observation(root, FakeClock())
        var reader: Observation? = null
        try {
            val normal = producer.submit(record().copy(eventType = "NORMAL_SAMPLE")) as ObservationSubmission.Accepted
            val unknownFact = record().copy(eventType = "UNKNOWN_EVENT", result = ObservationResult.UNKNOWN,
                attributes = mapOf("event_origin" to "UNKNOWN"))
            assertTrue(producer.submit(unknownFact).isAccepted())
            val unknown = producer.submit(unknownFact) as ObservationSubmission.Accepted
            val bytes = "actual evidence".toByteArray()
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val anomaly = producer.submit(record().copy(eventType = "PAGE_ISSUE", result = ObservationResult.UNKNOWN,
                attachments = listOf(ObservationAttachment("sample", "sample.bin", "application/octet-stream",
                    bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)),
                attachmentContents = mapOf("sample" to bytes))) as ObservationSubmission.Accepted
            val fault = producer.submit(record().copy(eventType = "CONFIRMED_FAULT", result = ObservationResult.FAILURE,
                faultClass = ObservationFailureClass.UNKNOWN)) as ObservationSubmission.Accepted
            producer.close()
            assertTrue(producer.awaitTermination())
            val owners = partFiles(root).flatMap { file ->
                file.readLines().map { ObservationCodec.decode(it).eventId to file.parentFile.name }
            }.toMap()
            assertEquals("normal", owners[normal.eventId])
            assertEquals("unknown", owners[unknown.eventId])
            assertEquals("anomaly", owners[anomaly.eventId])
            assertTrue(owners[fault.eventId]?.startsWith("incident_") == true)

            val reopened = Observation(root, FakeClock())
            reader = reopened
            val done = CountDownLatch(1)
            val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            reopened.export { result.set(it); done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            val exported = result.get()
            assertEquals(ObservationExportStatus.SUCCESS, exported.status)
            ZipFile(checkNotNull(exported.file)).use { zip ->
                val normalEvents = zip.getInputStream(zip.getEntry("normal/events.jsonl")).bufferedReader().readLines()
                    .map(ObservationCodec::decode)
                val unknownEvents = zip.getInputStream(zip.getEntry("unknown/events.jsonl")).bufferedReader().readLines()
                    .map(ObservationCodec::decode)
                val anomalyEvents = zip.getInputStream(zip.getEntry("anomaly/events.jsonl")).bufferedReader().readLines()
                    .map(ObservationCodec::decode)
                assertTrue(normalEvents.any { it.eventId == normal.eventId })
                assertEquals(listOf(unknown.eventId), unknownEvents.map { it.eventId })
                assertEquals(listOf(anomaly.eventId), anomalyEvents.map { it.eventId })
                val manifest = com.google.gson.JsonParser.parseString(zip.getInputStream(zip.getEntry("manifest.json"))
                    .bufferedReader().use { it.readText() }).asJsonObject
                assertEquals("PERSISTED_SEMANTIC_EVENTS_NOT_RAW_NOTIFICATIONS", manifest["archiveSummaryCountingUnit"].asString)
                val summaries = manifest["archiveSummaries"].asJsonArray.map { it.asJsonObject }
                assertEquals(2, summaries.size)
                val unknownSummary = summaries.single { it["groupId"].asString == unknownEvents.single().archiveSummary!!.groupId }
                assertEquals(2L, unknownSummary["occurrenceCount"].asLong)
                assertEquals(0L, unknownSummary["captureFailureCount"].asLong)
                val attachment = anomalyEvents.single().attachments.single()
                assertTrue(checkNotNull(attachment.path).startsWith("anomaly/attachments/"))
                assertArrayEquals(bytes, zip.getInputStream(zip.getEntry(attachment.path)).readBytes())
                val all = archiveLines(zip).map(ObservationCodec::decode)
                assertEquals(all.size, all.map { it.eventId }.distinct().size)
            }
            assertTrue(exported.confirmSaved())
            assertTrue(File(root, "unknown").listFiles().orEmpty().isEmpty())
            assertTrue(File(root, "anomaly").listFiles().orEmpty().isEmpty())
        } finally {
            producer.close()
            producer.awaitTermination()
            reader?.close()
            reader?.awaitTermination()
            root.deleteRecursively()
        }
    }

    @Test fun sameTypeArchiveKeepsCumulativeCountsAndLastUsableEvidence() {
        val root = Files.createTempDirectory("obs-type-roll").toFile()
        var pipeline = ObservationPipeline(root, FakeClock(), 128, 16, true)
        fun records() = partFiles(root).flatMap { file -> file.readLines().map(ObservationCodec::decode) }
        val source = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "PAGE_ISSUE",
            ObservationResult.UNKNOWN, reason = "CURRENT_TEXT_NOT_PROVEN", nonSensitiveContentConfirmed = true)
        fun trigger(reason: String = checkNotNull(source.reason), busy: Boolean = false): ObservationSubmission.Accepted =
            pipeline.submit(source.copy(reason = reason, attributes = mapOf("scene_state" to
                if (busy) "CAPTURE_BUSY_BOTH" else "REQUESTED")), captureRequested = true) as ObservationSubmission.Accepted
        fun scene(parent: ObservationSubmission.Accepted, part: String, payload: String?) {
            val id = if (part == "NODES") "node-tree" else "screenshot"
            val bytes = payload?.toByteArray()
            val hash = bytes?.let { MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { b -> "%02x".format(b) } }
            val attachment = ObservationAttachment(id, if (part == "NODES") "node-tree.json" else "screenshot.jpg",
                if (part == "NODES") "application/json" else "image/jpeg", bytes?.size?.toLong() ?: 0L, hash,
                if (bytes == null) AttachmentAvailability.NOT_AVAILABLE else AttachmentAvailability.AVAILABLE,
                if (bytes == null) "PLATFORM_ERROR" else null)
            val result = pipeline.submit(ObservationRecord(ObservationLevel.WARN, source.component,
                "PAGE_PREPRESERVED_SCENE", if (bytes == null) ObservationResult.UNKNOWN else ObservationResult.SUCCESS,
                correlation = ObservationCorrelation(parentEventId = parent.eventId),
                attributes = mapOf("scene_state" to "FINISHED", "scene_part" to part,
                    "capture_trigger" to source.eventType, "capture_nature" to "ANOMALY", "trigger_seq" to "seq${parent.sequence}"),
                attachments = listOf(attachment), attachmentContents = if (bytes == null) emptyMap() else mapOf(id to bytes)),
                authorizedFaultEvidence = true)
            assertTrue(result is ObservationSubmission.Accepted)
        }
        fun awaitWritten(count: Long) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (pipeline.stats().processed < count && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(pipeline.stats().processed >= count)
        }
        fun latest() = records().mapNotNull { it.archiveSummary }
            .maxWithOrNull(compareBy<com.freedom.observation.event.ObservationArchiveSummary> { it.occurrenceCount }
                .thenBy { it.captureFailureCount })!!
        try {
            val a = trigger()
            scene(a, "NODES", "{}")
            scene(a, "SCREENSHOT", "first image")
            awaitWritten(3)
            val initial = latest()
            val b = trigger()
            scene(b, "NODES", null)
            scene(b, "SCREENSHOT", null)
            awaitWritten(6)
            assertEquals(2L, latest().occurrenceCount)
            assertEquals(1L, latest().captureFailureCount)
            assertEquals(initial.firstWallTimeMillis, latest().firstWallTimeMillis)
            assertEquals(2, records().count { it.correlation.parentEventId == a.eventId &&
                it.attachments.any { item -> item.availability == AttachmentAvailability.AVAILABLE } })

            val c = trigger()
            scene(c, "NODES", "{\"new\":true}")
            scene(c, "SCREENSHOT", null)
            val d = trigger(busy = true)
            trigger("DIFFERENT_PAGE_ISSUE", busy = true)
            awaitWritten(11)
            assertEquals(4L, latest().occurrenceCount)
            assertEquals(3L, latest().captureFailureCount)
            val retained = records()
            assertTrue(retained.any { it.eventId == d.eventId })
            assertTrue(retained.none { it.correlation.parentEventId == a.eventId && it.attributes["scene_part"] == "NODES" })
            assertTrue(retained.any { it.correlation.parentEventId == a.eventId && it.attributes["scene_part"] == "SCREENSHOT" })
            assertTrue(retained.any { it.correlation.parentEventId == c.eventId && it.attributes["scene_part"] == "NODES" })
            assertEquals(2, retained.mapNotNull { it.archiveSummary?.groupId }.distinct().size)
            val e = trigger()
            scene(e, "NODES", "{\"latest\":true}")
            scene(e, "SCREENSHOT", "latest image")
            awaitWritten(14)
            assertEquals(5L, latest().occurrenceCount)
            assertEquals(3L, latest().captureFailureCount)
            assertTrue(records().none { it.eventId == a.eventId || it.eventId == b.eventId ||
                it.eventId == c.eventId || it.correlation.parentEventId in setOf(a.eventId, b.eventId, c.eventId) })
            pipeline.close()
            assertTrue(pipeline.awaitTermination(5000))

            pipeline = ObservationPipeline(root, FakeClock(), 128, 16, true)
            trigger(busy = true)
            awaitWritten(1)
            pipeline.close()
            assertTrue(pipeline.awaitTermination(5000))
            assertEquals(6L, latest().occurrenceCount)
            assertEquals(4L, latest().captureFailureCount)
            assertEquals(initial.firstWallTimeMillis, latest().firstWallTimeMillis)
        } finally {
            pipeline.close()
            pipeline.awaitTermination(5000)
            root.deleteRecursively()
        }
    }

    @Test fun archiveCapacityEvictsWholeRollingGroupRatherThanOlderCount() {
        val root = Files.createTempDirectory("obs-archive-pressure").toFile()
        try {
            val store = ObservationStore(root)
            val session = UUID.randomUUID().toString()
            store.openSession(session)
            fun event(sequence: Long, reason: String, attributes: Map<String, String> = emptyMap()) =
                ObservationEvent(ObservationCodec.SCHEMA_VERSION, UUID.randomUUID().toString(), session, sequence,
                    100 + sequence, sequence, ObservationLevel.WARN, "runtime.foundation", "PAGE_ISSUE",
                    ObservationResult.UNKNOWN, reason, "", ObservationCorrelation(), null, attributes,
                    null, null, null, emptyList(), nature = ObservationNature.ANOMALY)
            fun append(input: ObservationEvent): ObservationEvent {
                val (fact, prior) = store.prepareArchive(input)
                val result = store.append(fact, false, archivePrior = prior)
                assertTrue(result is ObservationStore.AppendResult.Written || result is ObservationStore.AppendResult.Rolled)
                return fact
            }
            val first = append(event(1, "OLD_GROUP", mapOf("scene_state" to "REQUESTED")))
            val second = append(event(2, "OLD_GROUP", mapOf("scene_state" to "CAPTURE_BUSY_BOTH")))
            val group = first.archiveSummary!!.groupId
            assertEquals(2L, second.archiveSummary!!.occurrenceCount)
            val oldParts = partFiles(root).filter { it.name.contains(group) }
            assertEquals(2, oldParts.size)
            oldParts.forEach { assertTrue(it.setLastModified(1000L)) }
            for (sequence in 3L..193L) append(event(sequence, "TYPE_$sequence"))
            val retained = partFiles(root)
            assertTrue(retained.none { it.name.contains(group) })
            assertTrue(retained.size <= 192)
            val next = append(event(194, "OLD_GROUP"))
            assertEquals(1L, next.archiveSummary!!.occurrenceCount)
            store.sealSession()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun savedArchivePrefixKeepsOutstandingCaptureAndLaterIncidentOwnership() {
        val root = Files.createTempDirectory("obs-archive-export-prefix").toFile()
        try {
            val store = ObservationStore(root)
            val session = UUID.randomUUID().toString()
            store.openSession(session)
            val (trigger, prior) = store.prepareArchive(ObservationEvent(ObservationCodec.SCHEMA_VERSION,
                UUID.randomUUID().toString(), session, 1, 100, 1, ObservationLevel.WARN,
                "runtime.foundation", "PAGE_ISSUE", ObservationResult.UNKNOWN, "PAGE_NOT_PROVEN", "",
                ObservationCorrelation(), null, mapOf("scene_state" to "REQUESTED"), null, null, null,
                emptyList(), nature = ObservationNature.ANOMALY))
            assertTrue(store.append(trigger, false, archivePrior = prior) is ObservationStore.AppendResult.Written)
            fun scene(sequence: Long, part: String): ObservationEvent {
                val id = if (part == "NODES") "node-tree" else "screenshot"
                val (fact, scenePrior) = store.prepareArchive(trigger.copy(eventId = UUID.randomUUID().toString(),
                    sequence = sequence, wallTimeMillis = 100 + sequence, elapsedTimeNanos = sequence,
                    eventType = "PAGE_PREPRESERVED_SCENE", reason = null, nature = ObservationNature.NORMAL,
                    correlation = ObservationCorrelation(parentEventId = trigger.eventId),
                    attributes = mapOf("capture_trigger" to "PAGE_ISSUE", "capture_nature" to "ANOMALY",
                        "scene_part" to part, "scene_state" to "FINISHED"),
                    attachments = listOf(ObservationAttachment(id, "$id.bin", "application/octet-stream", 0,
                        availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "PLATFORM_ERROR")),
                    archiveSummary = null))
                assertTrue(store.append(fact, false, archivePrior = scenePrior) is ObservationStore.AppendResult.Written)
                return fact
            }
            val nodes = scene(2, "NODES")
            val cutoff = ObservationStore.ExportCutoff(logSequence = 2,
                logGroups = mapOf(trigger.eventId to "anomaly", nodes.eventId to "anomaly"))
            assertTrue(store.purgeExported(mapOf(session to cutoff)))
            assertTrue(store.retainsLog(trigger.eventId))
            assertTrue(store.retainsLog(nodes.eventId))
            val screen = scene(3, "SCREENSHOT")
            assertEquals(1L, screen.archiveSummary!!.occurrenceCount)
            assertEquals(1L, screen.archiveSummary!!.captureFailureCount)

            val fault = trigger.copy(eventId = UUID.randomUUID().toString(), sequence = 4,
                wallTimeMillis = 104, elapsedTimeNanos = 4, eventType = "PAGE_FAULT", nature = ObservationNature.FAULT,
                result = ObservationResult.FAILURE, attributes = emptyMap(), archiveSummary = null,
                incident = ObservationIncident(UUID.randomUUID().toString(), "a".repeat(64),
                    ObservationFailureClass.UNKNOWN, "PAGE_FAULT", firstSequence = 4,
                    firstWallTimeMillis = 104, evidenceEventIds = listOf(trigger.eventId)))
            assertTrue(store.append(store.prepareCycle(fault), false) is ObservationStore.AppendResult.Written)
            assertTrue(store.purgeExported(mapOf(session to cutoff)))
            val remaining = store.snapshotSessions().flatMap { snapshot -> snapshot.use { it.records().toList() } }
            assertTrue(remaining.any { it.event.eventId == trigger.eventId && it.archiveGroup.startsWith("incidents/") })
            assertTrue(remaining.none { it.event.eventId == nodes.eventId })
            assertTrue(remaining.any { it.event.eventId == screen.eventId })
            store.sealSession()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun waitFactsUseOriginalOwnerAndPreserveUnconfirmedResults() {
        val root = Files.createTempDirectory("obs-wait-contract").toFile()
        try {
            Observation(root, FakeClock(), startWorker = false).use { observation ->
                val origin = ObservationCorrelation(runId = "run-7", generation = 7,
                    taskId = "root-7", transactionId = "child-7", actionId = "action-7")
                val start = record().copy(component = "runtime.foundation", eventType = "ACTION_REQUESTED",
                    correlation = origin, attributes = mapOf("wait_phase" to "STARTED",
                        "wait_object" to "GESTURE_RESULT", "wait_reason" to "ACTION_RESERVED"))
                val change = start.copy(eventType = "ACTION_DISPATCHED",
                    attributes = mapOf("wait_phase" to "CHANGED", "wait_stage" to "PLATFORM_DISPATCHED",
                        "wait_limit_ms" to "3000"))
                val end = start.copy(eventType = "ACTION_RESULT", result = ObservationResult.UNKNOWN,
                    attributes = mapOf("wait_phase" to "ENDED", "wait_end_reason" to "RESULT_UNKNOWN"))
                for (fact in listOf(start, change, end)) {
                    val result = observation.submit(fact) as ObservationSubmission.Accepted
                    assertNull(result.association.join().incidentId)
                    assertFalse(result.association.join().captureScene)
                }
                val events = observation.recent()
                assertEquals(listOf("STARTED", "CHANGED", "ENDED"), events.map { it.attributes["wait_phase"] })
                assertTrue(events.all { it.correlation == origin && it.incident == null })
                assertEquals(ObservationResult.UNKNOWN, events.last().result)
                assertTrue(events.zipWithNext().all { (a, b) -> a.elapsedTimeNanos <= b.elapsedTimeNanos })
                assertTrue(events.all { ObservationCodec.decode(ObservationCodec.encode(it)) == it })
                for (bad in listOf(
                    start.copy(correlation = origin.copy(transactionId = null)),
                    start.copy(correlation = origin.copy(actionId = null)),
                    start.copy(attributes = start.attributes - "wait_object"),
                    start.copy(attributes = start.attributes - "wait_phase"),
                    start.copy(faultClass = ObservationFailureClass.UNKNOWN),
                    change.copy(attributes = mapOf("wait_phase" to "CHANGED")),
                    change.copy(attributes = change.attributes + ("wait_limit_ms" to "-1")),
                    end.copy(attributes = mapOf("wait_phase" to "ENDED"))
                )) {
                    assertEquals(ObservationRejectReason.INVALID_INPUT,
                        (observation.submit(bad) as ObservationSubmission.Rejected).reason)
                }
                assertEquals(3, observation.recent().size)
                // An explicitly confirmed fault at the actual end is independent
                // from the waiting contract; elapsed time never declares it.
                val confirmed = observation.submit(end.copy(result = ObservationResult.FAILURE,
                    faultClass = ObservationFailureClass.UNKNOWN)) as ObservationSubmission.Accepted
                assertNotNull(confirmed.association.join().incidentId)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun scopedActionReceiptPreservesGeometryAndEndsPhysicalWaitWithinEventBudget() {
        val root = Files.createTempDirectory("obs-action-contract").toFile()
        val elapsed = AtomicLong(0L)
        val clock = object : ObservationPipeline.Clock {
            override fun wallTimeMillis() = 1_700_000_000_000L
            override fun elapsedTimeNanos() = elapsed.get()
        }
        try {
            ObservationPipeline(root, clock, 128, 16, false).use { pipeline ->
                val leaf = ObservationCorrelation(runId = "run-1", generation = 1,
                    taskId = "root-1", transactionId = "leaf-1")
                val action = leaf.copy(actionId = "action-1")
                val cycle = ObservationCycle("dynamic-browsing", "root-1", ObservationCyclePhase.STEP)
                val scope = mapOf("connection_generation" to "1", "configuration_generation" to "2",
                    "window_revision" to "3")
                val intent = mapOf("gesture_kind" to "HORIZONTAL_PAGING", "gesture_direction" to "LEFT",
                    "requested_gesture_bounds" to "0,100,1000,1800", "requested_gesture_duration_ms" to "300")
                val actual = mapOf("gesture_status" to "COMPLETED", "gesture_reason" to "completed",
                    "generated_gesture_start_px" to "850.0,700.0", "generated_gesture_end_px" to "150.0,702.0")
                fun fact(type: String, correlation: ObservationCorrelation, attributes: Map<String, String> = emptyMap()) =
                    ObservationRecord(ObservationLevel.INFO, "runtime.foundation", type, ObservationResult.SUCCESS,
                        correlation = correlation, attributes = attributes, cycle = cycle,
                        nonSensitiveContentConfirmed = true)
                val start = ObservationRecord.fromRuntime("ACTION_REQUESTED", "SUCCESS", null,
                    action, scope, ObservationNature.NORMAL, null, businessId = "dynamic-browsing",
                    gestureKind = "HORIZONTAL_PAGING", gestureDirection = "LEFT",
                    gestureBounds = com.freedom.observation.api.ObservationFaultBounds(0, 100, 1000, 1800),
                    gestureDurationMs = 300)
                val end = ObservationRecord.fromRuntime("ACTION_RESULT", "SUCCESS", "COMPLETED",
                    action, scope, ObservationNature.NORMAL, "COMPLETED", businessId = "dynamic-browsing",
                    gestureKind = "HORIZONTAL_PAGING", gestureDirection = "LEFT",
                    gestureBounds = com.freedom.observation.api.ObservationFaultBounds(0, 100, 1000, 1800),
                    gestureDurationMs = 300, gestureReason = "completed",
                    generatedGestureStart = 850f to 700f, generatedGestureEnd = 150f to 702f)
                assertEquals(scope + intent + mapOf("wait_phase" to "STARTED",
                    "wait_object" to "GESTURE_RESULT", "wait_reason" to "ACTION_RESERVED"), start.attributes)
                assertEquals(scope + actual + mapOf("wait_phase" to "ENDED",
                    "wait_end_reason" to "COMPLETED"), end.attributes)
                assertEquals(cycle, start.cycle)
                assertEquals(cycle, end.cycle)
                assertEquals(ObservationRejectReason.INVALID_INPUT,
                    ObservationCodec.validate(end.copy(attributes = end.attributes + intent), submitting = true))
                assertEquals(ObservationRejectReason.INVALID_INPUT,
                    ObservationCodec.validate(end.copy(eventType = "OTHER",
                        attributes = end.attributes + intent), submitting = true))
                assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                    ObservationCodec.validate(end.copy(attributes = end.attributes +
                        ("password" to "not-allowed")), submitting = true))
                // A confirmed result needs one more observation-owned scene marker before submission.
                assertNull(ObservationCodec.validate(end.copy(result = ObservationResult.UNKNOWN,
                    faultClass = ObservationFailureClass.UNKNOWN,
                    attributes = end.attributes + ("scene_state" to "REQUESTED")), submitting = true))
                val admission = ObservationRecord.fromRuntime("ADMISSION", "SUCCESS", null,
                    leaf, emptyMap(), ObservationNature.NORMAL, null, businessId = "dynamic-browsing")
                assertEquals(cycle.copy(phase = ObservationCyclePhase.START), admission.cycle)
                assertTrue(pipeline.submit(admission) is ObservationSubmission.Accepted)
                assertTrue(pipeline.submit(start) is ObservationSubmission.Accepted)
                val waiting = ObservationRecord.fromRuntime("ACTION_RECEIPT_WAIT_STARTED", "SUCCESS", null,
                    action, scope, ObservationNature.NORMAL, null, businessId = "dynamic-browsing", waitLimitMs = 3000)
                assertEquals(scope + mapOf("wait_phase" to "CHANGED", "wait_stage" to "PLATFORM_CALLBACK_WAIT",
                    "wait_limit_ms" to "3000"), waiting.attributes)
                assertTrue(pipeline.submit(waiting) is ObservationSubmission.Accepted)
                // Match the actual host's segment projection, not the retired combined
                // intent/result payload. Neither segment event ends the command's wait.
                val segmentFields = scope + mapOf("gesture_segment_index" to "0",
                    "gesture_segment_elapsed_ms" to "ms100", "gesture_segment_duration_ms" to "200",
                    "gesture_plan_duration_ms" to "600")
                val dispatched = ObservationRecord.fromRuntime("ACTION_SEGMENT_DISPATCHED", "SUCCESS", null,
                    action, segmentFields, ObservationNature.NORMAL, null, businessId = "dynamic-browsing",
                    generatedGestureStart = 850f to 700f, generatedGestureEnd = 150f to 702f)
                val segmentResult = ObservationRecord.fromRuntime("ACTION_SEGMENT_RESULT", "SUCCESS", "COMPLETED",
                    action, segmentFields + mapOf("gesture_segment_elapsed_ms" to "ms300",
                        "gesture_segment_status" to "COMPLETED"),
                    ObservationNature.NORMAL, null, businessId = "dynamic-browsing")
                assertEquals(segmentFields + actual.filterKeys { it.startsWith("generated_gesture_") },
                    dispatched.attributes)
                assertEquals(segmentFields + mapOf("gesture_segment_elapsed_ms" to "ms300",
                    "gesture_segment_status" to "COMPLETED"), segmentResult.attributes)
                for (segment in listOf(dispatched, segmentResult)) {
                    assertEquals(cycle, segment.cycle)
                    assertNull(ObservationCodec.validate(segment, submitting = true))
                    // Preserve the long elapsed value without relaxing phone-like number screening.
                    val longElapsed = segment.copy(attributes = segment.attributes +
                        ("gesture_segment_elapsed_ms" to "ms123456789"))
                    assertNull(ObservationCodec.validate(longElapsed, submitting = true))
                    assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                        ObservationCodec.validate(longElapsed.copy(attributes = longElapsed.attributes +
                            ("gesture_segment_elapsed_ms" to "123456789")), submitting = true))
                    assertEquals(ObservationRejectReason.INVALID_INPUT,
                        ObservationCodec.validate(segment.copy(attributes = segment.attributes +
                            (1..(12 - segment.attributes.size)).associate { "extra_$it" to "v" }), submitting = true))
                    assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                        ObservationCodec.validate(segment.copy(attributes = segment.attributes +
                            ("password" to "not-allowed")), submitting = true))
                    assertTrue(pipeline.submit(segment) is ObservationSubmission.Accepted)
                    val stored = pipeline.recent(0, 256).single { it.eventType == segment.eventType }
                    assertEquals(action, stored.correlation)
                    assertEquals(segment.attributes, stored.attributes.filterKeys { it in segment.attributes })
                    assertEquals(cycle.id, stored.attributes["obs_cycle_id"])
                    assertFalse("wait_phase" in stored.attributes)
                    assertFalse("fault_boundary" in stored.attributes)
                    assertNull(stored.incident)
                    assertEquals(stored, ObservationCodec.decode(ObservationCodec.encode(stored)))
                }
                elapsed.set(TimeUnit.MILLISECONDS.toNanos(1000))
                assertTrue(pipeline.submit(end) is ObservationSubmission.Accepted)
                elapsed.set(TimeUnit.MILLISECONDS.toNanos(4000))
                assertTrue(pipeline.recent(0, 256).none { it.eventType == "WAIT_OBSERVATION_THRESHOLD" })
                val receipt = pipeline.recent(0, 256).single { it.eventType == "ACTION_RESULT" }
                assertEquals(action, receipt.correlation)
                assertEquals(actual, receipt.attributes.filterKeys { it in actual })
                // The exported endpoints retain the displacement without a redundant attribute.
                assertFalse("generated_gesture_dx_px" in receipt.attributes)
                val startX = checkNotNull(receipt.attributes["generated_gesture_start_px"]).substringBefore(',').toFloat()
                val endX = checkNotNull(receipt.attributes["generated_gesture_end_px"]).substringBefore(',').toFloat()
                assertEquals(-700f, endX - startX, 0f)
                assertEquals("ENDED", receipt.attributes["wait_phase"])
                assertEquals(ObservationMetric("observed_operation_duration", 1000.0, "ms"), receipt.metric)
                assertEquals(receipt, ObservationCodec.decode(ObservationCodec.encode(receipt)))
                val obstruction = mapOf("blocked_window_id" to "8", "blocked_window_type" to "2",
                    "blocked_window_layer" to "4", "blocked_window_bounds" to "0,0,20,20",
                    "action_area_bounds" to "0,0,100,100", "blocked_root_owner" to "OTHER",
                    "blocked_visualization" to "title=false;marker=false;verified=false")
                assertNull(ObservationCodec.validate(fact("ACTION_GUARD_DENIED", action, scope + obstruction),
                    submitting = true))
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun structuredEventRoundTripsAndRejectsSensitiveText() {
        val dir = Files.createTempDirectory("obs-codec").toFile()
        Observation(dir, FakeClock(), startWorker = false).use { observation ->
            assertTrue(observation.submit(record().copy(attributes = mapOf("mode" to "safe"))).isAccepted())
            val event = observation.recent().single()
            val encoded = ObservationCodec.encode(event)
            assertEquals(event, ObservationCodec.decode(encoded))
            assertEquals(ObservationNature.NORMAL, event.nature)
            val legacy = event.copy(schemaVersion = 1, nature = null)
            assertEquals(legacy, ObservationCodec.decode(ObservationCodec.encode(legacy)))
            val exact = event.copy(sequence = 9_007_199_254_740_993L,
                message = "Unicode 中文 \"quote\" \\ \n", correlation = ObservationCorrelation(generation = Long.MAX_VALUE))
            assertEquals(exact, ObservationCodec.decode(ObservationCodec.encode(exact)))
            assertArrayEquals((encoded + "\n").toByteArray(Charsets.UTF_8), ObservationCodec.encodeLine(event))
            runCatching { (event.attributes as MutableMap)["mode"] = "caller-change" }
            assertEquals("safe", observation.recent().single().attributes["mode"])
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                (observation.submit(record("token=do-not-store")) as ObservationSubmission.Rejected).reason)
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                (observation.submit(record("private@example.test")) as ObservationSubmission.Rejected).reason)
            val cases = listOf(
                record().copy(level = ObservationLevel.ERROR, result = ObservationResult.FAILURE) to ObservationNature.NORMAL,
                record().copy(result = ObservationResult.UNKNOWN) to ObservationNature.NORMAL,
                record().copy(result = ObservationResult.CANCELLED) to ObservationNature.NORMAL,
                record().copy(eventType = "UNKNOWN_EVENT", result = ObservationResult.UNKNOWN,
                    attributes = mapOf("event_origin" to "UNKNOWN")) to ObservationNature.UNKNOWN,
                record().copy(eventType = "PAGE_ISSUE", result = ObservationResult.UNKNOWN) to ObservationNature.ANOMALY,
                record().copy(eventType = "PAGE_ISSUE", reason = "GREETINGS_ROUND_CAPACITY",
                    result = ObservationResult.UNKNOWN, nonFaultNature = ObservationNature.NORMAL) to ObservationNature.NORMAL,
                record().copy(eventType = "source.problem", result = ObservationResult.FAILURE,
                    nonFaultNature = ObservationNature.ANOMALY) to ObservationNature.ANOMALY,
                record().copy(eventType = "PAGE_FAULT", result = ObservationResult.FAILURE,
                    faultClass = ObservationFailureClass.UNKNOWN) to ObservationNature.FAULT
            )
            assertEquals(ObservationRejectReason.INVALID_INPUT,
                ObservationCodec.validate(record().copy(nonFaultNature = ObservationNature.FAULT), submitting = true))
            cases.forEach { (fact, expected) ->
                assertTrue(observation.submit(fact).isAccepted())
                val stored = observation.recent().last()
                assertEquals(expected, stored.nature)
                assertEquals(fact.result, stored.result)
                assertEquals(expected, ObservationCodec.decode(ObservationCodec.encode(stored)).nature)
                assertEquals(expected == ObservationNature.FAULT, stored.incident != null)
            }
        }
        dir.deleteRecursively()
    }

    @Test fun accessibilityStateFactsAreAcceptedWithoutWeakeningCredentialProtection() {
        val dir = Files.createTempDirectory("obs-accessibility-state").toFile()
        try {
            Observation(dir, FakeClock(), startWorker = false).use { observation ->
                listOf("GRANTED", "NOT_GRANTED", "UNKNOWN").forEach { state ->
                    val known = state != "UNKNOWN"
                    val fact = ObservationRecord.fromUi(
                        "settings.accessibility.status", known, "Accessibility state $state"
                    )
                    assertTrue(observation.submit(fact).isAccepted())
                    val stored = observation.recent().last()
                    assertEquals(fact.message, stored.message)
                    assertEquals(fact.result, stored.result)
                    assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                        (observation.submit(fact.copy(message = "Authorization: $state")) as ObservationSubmission.Rejected).reason)
                }
                assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                    (observation.submit(record("Authorization: Bearer test-credential")) as ObservationSubmission.Rejected).reason)
                assertEquals(3, observation.recent().size)
                assertEquals(4L, observation.stats().invalidInputs)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun deferredEncodingPreservesExactEventSizeAdmission() {
        val root = Files.createTempDirectory("obs-deferred-encoding").toFile()
        val observation = Observation(root, FakeClock(), startWorker = false)
        try {
            val ordinary = observation.submit(record("ordinary \\ quoted \" text"))
            assertTrue(ordinary is ObservationSubmission.Accepted)
            val first = observation.recent().single()
            assertTrue(ObservationCodec.encodedSizeBound(first) <= ObservationCodec.MAX_EVENT_BYTES)
            assertTrue(ObservationCodec.encodeLine(first).size - 1 <= ObservationCodec.encodedSizeBound(first))
            val prepared = ObservationCodec.prepareAdmissionTextSizes(first)
            // Actual queue-owned values may differ from the prepared template.
            // Compare the exact admission byte count with the existing encoder,
            // including generated fields, numeric width, repeat and UTF-8 escapes.
            val varied = first.copy(
                sequence = 123456789L, wallTimeMillis = 1700000000000L, elapsedTimeNanos = 987654321L,
                message = "中文😀 \\\\ \\\" \\u2028\\u2029",
                attributes = mapOf("obs_cycle_kind" to "cycle", "observed_elapsed_ms" to "123456"),
                repeat = com.freedom.observation.event.ObservationRepeat(2, 123456788L, 1699999999999L, 123L),
                metric = ObservationMetric("observed_operation_duration", 1.25, "ms"),
                attachments = listOf(ObservationAttachment("sample", "sample.bin", "application/octet-stream", 1,
                    availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "PENDING_PERSISTENCE"))
            )
            for (event in listOf(first, varied)) {
                assertEquals((ObservationCodec.encodeLine(event).size - 1).toLong(),
                    ObservationCodec.exactEncodedSize(event, prepared))
                assertEquals((ObservationCodec.encodeLine(event).size - 1).toLong(),
                    ObservationCodec.exactEncodedSize(event, ObservationCodec.prepareAdmissionTextSizes(event)))
            }
            // A loose size proof must not reject a valid record. It still receives
            // the exact original JSON size check when the upper bound is too large.
            val ascii = record("a".repeat(2048)).copy(
                attributes = (0 until 16).associate { "field_$it" to "b".repeat(128) })
            assertTrue(observation.submit(ascii) is ObservationSubmission.Accepted)
            val second = observation.recent().last()
            assertTrue(ObservationCodec.encodedSizeBound(second) > ObservationCodec.MAX_EVENT_BYTES)
            assertTrue(ObservationCodec.encodeLine(second).size - 1 <= ObservationCodec.MAX_EVENT_BYTES)
            assertEquals((ObservationCodec.encodeLine(second).size - 1).toLong(),
                ObservationCodec.exactEncodedSize(second, ObservationCodec.prepareAdmissionTextSizes(second)))
            // Escaping can exceed the byte limit even when each source field
            // is individually within its permitted character count.
            val escaped = ascii.copy(message = "\u2028".repeat(2048),
                attributes = (0 until 16).associate { "field_$it" to "\u2028".repeat(128) })
            val escapedEvent = second.copy(message = escaped.message, attributes = escaped.attributes)
            assertEquals((ObservationCodec.encodeLine(escapedEvent).size - 1).toLong(),
                ObservationCodec.exactEncodedSize(escapedEvent, ObservationCodec.prepareAdmissionTextSizes(escapedEvent)))
            assertEquals(ObservationRejectReason.INVALID_INPUT,
                (observation.submit(escaped) as ObservationSubmission.Rejected).reason)
            assertEquals(listOf(1L, 2L), observation.recent().map { it.sequence })
            assertEquals(2L, observation.stats().accepted)
        } finally {
            observation.close()
            root.deleteRecursively()
        }
    }


    @Test fun exactAdmissionPreservesByteLimitIncludingOneByteOver() {
        val root = Files.createTempDirectory("obs-exact-byte-limit").toFile()
        val clock = object : ObservationPipeline.Clock {
            override fun wallTimeMillis() = 1_700_000_000_000L
            override fun elapsedTimeNanos() = 0L
        }
        try {
            Observation(root, clock, startWorker = false).use { observation ->
                val emptyFields = (0 until 16).associate { "field_$it" to "" }
                val source = record("").copy(attributes = emptyFields)
                assertTrue(observation.submit(source).isAccepted())
                val template = observation.recent().single().copy(message = "\u2028".repeat(2048))
                for (target in (ObservationCodec.MAX_EVENT_BYTES - 1)..(ObservationCodec.MAX_EVENT_BYTES + 1)) {
                    // Independent actual encoder constructs the byte-exact fixture.
                    // Generated IDs have constant width and sequences stay one digit.
                    val nextSequence = observation.stats().accepted + 1
                    val base = template.copy(sequence = nextSequence)
                    var remaining = target - (ObservationCodec.encodeLine(base).size - 1)
                    assertTrue(remaining >= 0)
                    val fields = emptyFields.mapValues {
                        val escaped = minOf(remaining / 6, 128)
                        remaining -= escaped * 6
                        val ascii = minOf(remaining, 128 - escaped)
                        remaining -= ascii
                        "\u2028".repeat(escaped) + "a".repeat(ascii)
                    }
                    assertEquals(0, remaining)
                    val event = base.copy(attributes = fields)
                    assertEquals(target, ObservationCodec.encodeLine(event).size - 1)
                    assertEquals(target.toLong(), ObservationCodec.exactEncodedSize(event,
                        ObservationCodec.prepareAdmissionTextSizes(event)))
                    val result = observation.submit(source.copy(message = event.message, attributes = fields))
                    if (target <= ObservationCodec.MAX_EVENT_BYTES) {
                        val accepted = result as ObservationSubmission.Accepted
                        assertEquals(nextSequence, accepted.sequence)
                        assertNull(accepted.association.join().rejection)
                        val actual = observation.recent().single { it.eventId == accepted.eventId }
                        assertEquals(target, ObservationCodec.encodeLine(actual).size - 1)
                        assertEquals(actual, ObservationCodec.decode(ObservationCodec.encode(actual)))
                    } else {
                        assertEquals(ObservationRejectReason.INVALID_INPUT,
                            (result as ObservationSubmission.Rejected).reason)
                    }
                }
                assertEquals(3L, observation.stats().accepted)
                assertEquals(listOf(1L, 2L, 3L), observation.recent().map { it.sequence })
                val next = observation.submit(record("after rejection")) as ObservationSubmission.Accepted
                assertEquals(4L, next.sequence)
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun codecRejectsUnknownFieldsOversizeRecordsAndUnsafeAttachmentNames() {
        val dir = Files.createTempDirectory("obs-contract").toFile()
        Observation(dir, FakeClock(), startWorker = false).use { observation ->
            observation.submit(record())
            val event = observation.recent().single()
            val encoded = ObservationCodec.encode(event)
            assertThrows(IllegalArgumentException::class.java) {
                ObservationCodec.decode(encoded.dropLast(1) + ",\"unknown\":true}")
            }
            assertThrows(IllegalArgumentException::class.java) {
                ObservationCodec.decode(" ".repeat(ObservationCodec.MAX_EVENT_BYTES + 1))
            }
            val malformed = listOf(
                encoded.dropLast(1) + ",\"sequence\":1}",
                encoded.replace("\"runId\":null", "\"runId\":null,\"runId\":null"),
                encoded.replace("\"sequence\":${event.sequence}", "\"sequence\":1.5"),
                encoded.replace("\"schemaVersion\":${event.schemaVersion}", "\"schemaVersion\":4294967297"),
                encoded.replace(",\"nature\":\"NORMAL\"", ""),
                encoded.replace("\"nature\":\"NORMAL\"", "\"nature\":\"UNDECLARED\""),
                encoded + " {}",
                encoded.dropLast(1) + ",\"extra\":" + "[".repeat(1024) + "0" + "]".repeat(1024) + "}"
            )
            malformed.forEach { invalid ->
                assertNotEquals(encoded, invalid)
                assertTrue("Invalid JSON must fail without a JVM Error", runCatching {
                    ObservationCodec.decode(invalid)
                }.exceptionOrNull() is Exception)
            }
            val unsafeAttachment = record().copy(attachments = listOf(ObservationAttachment(
                "attachment-1", "../private", "text/plain", 32, availability = AttachmentAvailability.NOT_AVAILABLE,
                missingReason = "NOT_AUTHORIZED")))
            assertEquals(ObservationRejectReason.INVALID_INPUT,
                (observation.submit(unsafeAttachment) as ObservationSubmission.Rejected).reason)
        }
        dir.deleteRecursively()
    }

    @Test fun queueReservesCapacityForImportantEventsAndBoundsTimeline() {
        val dir = Files.createTempDirectory("obs-queue").toFile()
        Observation(dir, FakeClock(), queueCapacity = 2, reservedCapacity = 2, startWorker = false).use { observation ->
            assertTrue(observation.submit(record("one")).isAccepted())
            assertTrue(observation.submit(record("two")).isAccepted())
            assertEquals(ObservationRejectReason.QUEUE_FULL,
                (observation.submit(record("three")) as ObservationSubmission.Rejected).reason)
            assertEquals(ObservationRejectReason.QUEUE_FULL,
                (observation.submit(record("ordinary warning", ObservationLevel.WARN)) as ObservationSubmission.Rejected).reason)
            val notInScope = ObservationAttachment("sample", "sample.bin", "application/octet-stream", 0,
                availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "NOT_IN_SCOPE")
            assertEquals(ObservationRejectReason.QUEUE_FULL,
                (observation.submit(record("ordinary placeholder").copy(attachments = listOf(notInScope))) as ObservationSubmission.Rejected).reason)
            assertTrue(observation.submit(record("urgent", ObservationLevel.ERROR)).isAccepted())
            assertTrue(observation.submit(record("missing scene").copy(eventType = "PAGE_FAULT_SCENE",
                result = ObservationResult.UNKNOWN, attachments = listOf(notInScope.copy(missingReason = "CAPTURE_BUSY")))).isAccepted())
            assertEquals(4, observation.recent().size)
            assertEquals(3, observation.stats().queueDrops)
        }
        dir.deleteRecursively()
    }


    @Test fun rejectedWaitEndAndRoundAbortStillRetireSourceWaitContext() {
        for (terminal in listOf("WAIT_ENDED", "ROUND_ABORTED")) {
            val root = Files.createTempDirectory("obs-rejected-source-terminal").toFile()
            try {
                ObservationPipeline(root, FakeClock(), 2, 1, false).use { pipeline ->
                    val leaf = ObservationCorrelation(runId = "run-1", generation = 1,
                        taskId = "root-1", transactionId = "leaf-1")
                    val request = leaf.copy(requestId = "wait-1")
                    fun fact(type: String, owner: ObservationCorrelation, fields: Map<String, String> = emptyMap(),
                        result: ObservationResult = ObservationResult.SUCCESS) = ObservationRecord(
                        ObservationLevel.INFO, "transactions.action", type, result, correlation = owner,
                        attributes = fields, nonSensitiveContentConfirmed = true)
                    fun round(phase: ObservationCyclePhase) = ObservationRecord(
                        ObservationLevel.INFO, "business.private-messages",
                        if (phase == ObservationCyclePhase.START) "ROUND_STARTED" else "ROUND_ABORTED",
                        if (phase == ObservationCyclePhase.START) ObservationResult.SUCCESS else ObservationResult.CANCELLED,
                        correlation = leaf, cycle = ObservationCycle("private-messages",
                            checkNotNull(leaf.taskId), phase), nonSensitiveContentConfirmed = true)
                    assertTrue(pipeline.submit(round(ObservationCyclePhase.START)).isAccepted())
                    assertTrue(pipeline.submit(fact("WAIT_STARTED", request, mapOf(
                        "wait_phase" to "STARTED", "wait_object" to "AI_GENERATION",
                        "wait_reason" to "WAITING"))).isAccepted())
                    val end = if (terminal == "WAIT_ENDED") fact(terminal, request,
                        mapOf("wait_phase" to "ENDED", "wait_end_reason" to "RESULT_RECEIVED"))
                    else round(ObservationCyclePhase.ABORT)
                    assertEquals(ObservationRejectReason.QUEUE_FULL,
                        (pipeline.submit(end) as ObservationSubmission.Rejected).reason)
                    // The important-event reserve is still free. No false wait
                    // context may be attached to the next admitted unknown fact.
                    val unknown = pipeline.submit(fact("UNKNOWN_EVENT", leaf,
                        mapOf("event_origin" to "UNKNOWN"), ObservationResult.UNKNOWN)) as ObservationSubmission.Accepted
                    val facts = pipeline.recent(0, 256)
                    val observed = facts.single { it.eventId == unknown.eventId }
                    assertEquals(3L, unknown.sequence)
                    assertEquals(3L, pipeline.stats().accepted)
                    assertEquals(1L, pipeline.stats().queueDrops)
                    assertNull(observed.attributes["observed_object"])
                    assertNull(observed.attributes["observed_elapsed_ms"])
                    assertEquals(ObservationNature.UNKNOWN, observed.nature)
                    assertNull(observed.incident)
                    assertTrue(facts.none { it.eventType == terminal })
                }
            } finally { root.deleteRecursively() }
        }
    }

    @Test fun fatalFactRetainsReservedAdmissionWhenAllNormalAndImportantSlotsAreFull() {
        val root = Files.createTempDirectory("obs-fatal-reserve").toFile()
        try {
            Observation(root, FakeClock(), queueCapacity = 1, reservedCapacity = 1, startWorker = false).use { observation ->
                val ordinary = observation.submit(record("prior normal")) as ObservationSubmission.Accepted
                val important = observation.submit(record("prior important", ObservationLevel.ERROR)) as ObservationSubmission.Accepted
                assertEquals(ObservationRejectReason.QUEUE_FULL, (observation.submit(
                    record("another important", ObservationLevel.ERROR)) as ObservationSubmission.Rejected).reason)
                val fatal = observation.submit(ObservationRecord(
                    ObservationLevel.FATAL, "app.uncaught", "thread.uncaught", ObservationResult.FAILURE,
                    reason = "UNCAUGHT_EXCEPTION",
                    exception = ObservationException.capture(IllegalStateException(), "uncaught", uncaught = true),
                    faultClass = ObservationFailureClass.CRASH, nonSensitiveContentConfirmed = true
                )) as ObservationSubmission.Accepted
                val event = observation.recent().single { it.eventId == fatal.eventId }
                assertNotNull(event.incident)
                assertTrue(event.incident!!.evidenceEventIds.containsAll(listOf(ordinary.eventId, important.eventId)))
                assertEquals(3, observation.recent().size)
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun scenePayloadPressureKeepsAssociatedMissingEvidenceFactWithoutRetry() {
        val root = Files.createTempDirectory("obs-scene-payload-pressure").toFile()
        try {
            ObservationPipeline(root, FakeClock(), 8, 4, false).use { pipeline ->
                val bytes = ByteArray(4 * 1024 * 1024) { 7 }
                val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it) }
                val attachment = ObservationAttachment("node-tree", "node-tree.json", "application/json",
                    bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
                val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
                    transactionId = "leaf-1")
                val trigger = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "PAGE_FAULT",
                    ObservationResult.UNKNOWN, correlation = scope, faultClass = ObservationFailureClass.UNKNOWN,
                    nonSensitiveContentConfirmed = true, attributes = mapOf("scene_state" to "REQUESTED"))
                val first = pipeline.submit(trigger) as ObservationSubmission.Accepted
                val second = pipeline.submit(trigger.copy(correlation = scope.copy(requestId = "second"))) as ObservationSubmission.Accepted
                fun scene(parent: ObservationSubmission.Accepted, origin: ObservationCorrelation) = ObservationRecord(
                    ObservationLevel.INFO, "runtime.foundation", "PAGE_FAULT_SCENE", ObservationResult.SUCCESS,
                    correlation = origin.copy(parentEventId = parent.eventId),
                    attributes = mapOf("scene_part" to "NODES"), attachments = listOf(attachment),
                    attachmentContents = mapOf("node-tree" to bytes))
                val saved = pipeline.submit(scene(first, scope), authorizedFaultEvidence = true) as ObservationSubmission.Accepted
                val missing = pipeline.submit(scene(second, scope.copy(requestId = "second")),
                    authorizedFaultEvidence = true) as ObservationSubmission.Accepted
                val events = pipeline.recent(0, 256)
                val pending = events.single { it.eventId == saved.eventId }
                assertEquals("PENDING_PERSISTENCE", pending.attachments.single().missingReason)
                val lost = events.single { it.eventId == missing.eventId }
                assertEquals(second.eventId, lost.correlation.parentEventId)
                assertEquals(second.association.join().incidentId, lost.incident?.incidentId)
                assertEquals(ObservationResult.UNKNOWN, lost.result)
                assertEquals("EVIDENCE_QUEUE_PAYLOAD_LIMIT", lost.attachments.single().missingReason)
                assertEquals(hash, lost.attachments.single().sha256)
                assertEquals(1L, pipeline.stats().sceneProcessingDrops)
                assertEquals(0L, pipeline.stats().queueDrops)
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun acceptedBoundaryRetainsEveryTerminalEvenWhenQueueHasOnlyOneSlot() {
        val root = Files.createTempDirectory("obs-terminal-batch").toFile()
        Observation(root, FakeClock(), queueCapacity = 1, reservedCapacity = 2, startWorker = false).use { observation ->
            val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1")
            val failure = record("fault", ObservationLevel.WARN).copy(
                result = ObservationResult.FAILURE, faultClass = ObservationFailureClass.UNKNOWN,
                correlation = scope.copy(transactionId = "child-1"))
            val first = observation.submit(failure) as ObservationSubmission.Accepted
            val second = observation.submit(failure.copy(correlation = scope.copy(transactionId = "child-2")))
                as ObservationSubmission.Accepted
            val boundary = observation.submit(record("round deferred").copy(
                correlation = scope, cycle = ObservationCycle("private-messages", "root-1",
                    ObservationCyclePhase.DEFERRED))) as ObservationSubmission.Accepted
            val terminals = observation.recent().filter { it.eventType == "incident.round_ended" }
            assertEquals(setOf(first.association.join().incidentId, second.association.join().incidentId), terminals.map { it.incident!!.incidentId }.toSet())
            assertTrue(terminals.all { it.correlation.parentEventId == boundary.eventId &&
                it.incident!!.finishReason == "ROUND_DEFERRED" })
            assertEquals(listOf(4L, 5L), terminals.map { it.sequence })
            assertEquals(5L, observation.stats().accepted)
            assertEquals(0L, observation.stats().queueDrops)
        }
        root.deleteRecursively()
    }

    @Test fun terminalReservationKeepsFollowingSourceIdentityAndCount() {
        val root = Files.createTempDirectory("obs-terminal-order").toFile()
        Observation(root, FakeClock(), startWorker = false).use { observation ->
            val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1")
            val first = observation.submit(record("fault", ObservationLevel.WARN).copy(
                result = ObservationResult.FAILURE, faultClass = ObservationFailureClass.UNKNOWN,
                correlation = scope.copy(transactionId = "child-1"))) as ObservationSubmission.Accepted
            val boundary = observation.submit(record("round deferred").copy(
                correlation = scope, cycle = ObservationCycle("private-messages", "root-1",
                    ObservationCyclePhase.DEFERRED))) as ObservationSubmission.Accepted
            val next = observation.submit(record("next source")) as ObservationSubmission.Accepted
            val timeline = observation.recent()
            val terminal = timeline.single { it.eventType == "incident.round_ended" }
            assertEquals(first.association.join().incidentId, terminal.incident!!.incidentId)
            assertEquals(boundary.eventId, terminal.correlation.parentEventId)
            assertTrue(boundary.sequence < terminal.sequence && terminal.sequence < next.sequence)
            assertEquals(timeline.size, timeline.map { it.sequence }.distinct().size)
            assertEquals(4L, observation.stats().accepted)
        }
        root.deleteRecursively()
    }

    @Test fun realtimeSubscriptionIsNotExposed() {
        assertFalse(Observation::class.java.methods.any { it.name == "subscribe" })
    }

    @Test fun concurrentSubmissionsHaveUniqueMonotonicSequenceNumbers() {
        val dir = Files.createTempDirectory("obs-concurrent").toFile()
        val observation = Observation(dir, FakeClock(), queueCapacity = 512, reservedCapacity = 128, startWorker = false)
        val threads = (0 until 8).map { worker -> Thread {
            repeat(40) { observation.submit(record("worker-$worker")) }
        }.apply { start() } }
        threads.forEach(Thread::join)
        val accepted = observation.recent(limit = 256)
        assertEquals(256, accepted.size)
        assertEquals(accepted.size, accepted.map(ObservationEvent::sequence).distinct().size)
        assertEquals(accepted.map(ObservationEvent::sequence).sorted(), accepted.map(ObservationEvent::sequence))
        assertEquals(320L, observation.stats().accepted)
        observation.close()
        assertTrue("observation writer did not terminate", observation.awaitTermination())
        dir.deleteRecursively()
    }


    @Test fun concurrentPayloadPressurePreservesBudgetReceiptsAndDetachedBytes() {
        val root = Files.createTempDirectory("obs-concurrent-payload-budget").toFile()
        val observation = Observation(root, FakeClock(), queueCapacity = 16, reservedCapacity = 8)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val start = CountDownLatch(1)
        val ready = CountDownLatch(8)
        val done = CountDownLatch(8)
        val blockOnce = java.util.concurrent.atomic.AtomicBoolean(true)
        val pipeline = Observation::class.java.getDeclaredField("pipeline").apply { isAccessible = true }.get(observation)
        val incidents = pipeline.javaClass.getDeclaredField("incidents").apply { isAccessible = true }.get(pipeline)
        val active = object : LinkedHashMap<String, Any>() {
            override fun get(key: String): Any? {
                if (blockOnce.compareAndSet(true, false)) {
                    entered.countDown()
                    check(release.await(15, TimeUnit.SECONDS))
                }
                return super.get(key)
            }
        }
        incidents.javaClass.getDeclaredField("active").apply { isAccessible = true }.set(incidents, active)
        val bytes = ByteArray(2 * 1024 * 1024) { 7 }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val attachment = ObservationAttachment("sample", "sample.bin", "application/octet-stream",
            bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
        val results = java.util.concurrent.atomic.AtomicReferenceArray<ObservationSubmission>(8)
        val threads = (0 until 8).map { index -> Thread {
            ready.countDown()
            try {
                check(start.await(5, TimeUnit.SECONDS))
                results.set(index, observation.submit(record("payload-$index").copy(
                    attachments = listOf(attachment), attachmentContents = mapOf("sample" to bytes))))
            } finally { done.countDown() }
        } }
        val vm = java.lang.Runtime.getRuntime()
        fun heapUsed() = vm.totalMemory() - vm.freeMemory()
        try {
            val first = observation.submit(ObservationRecord(ObservationLevel.WARN, "runtime.foundation",
                "PAGE_FAULT", ObservationResult.FAILURE, faultClass = ObservationFailureClass.UNKNOWN,
                correlation = ObservationCorrelation(runId = "run-1", generation = 1,
                    taskId = "root-1", transactionId = "leaf-1"),
                attributes = mapOf("fault_series" to "PAGE_SUPPLY"),
                nonSensitiveContentConfirmed = true)) as ObservationSubmission.Accepted
            assertTrue("Must pause actual writer association", entered.await(5, TimeUnit.SECONDS))
            assertFalse(first.association.isDone)
            threads.forEach(Thread::start)
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            val before = heapUsed()
            var peak = before
            start.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (done.count != 0L && System.nanoTime() < deadline) {
                peak = maxOf(peak, heapUsed())
                Thread.sleep(1)
            }
            assertTrue("All concurrent submissions must return while the writer remains stalled",
                done.await(0, TimeUnit.MILLISECONDS))
            peak = maxOf(peak, heapUsed())
            threads.forEach { it.join(5000) }
            val receipts = (0 until 8).map { checkNotNull(results.get(it)) }
            val accepted = receipts.filterIsInstance<ObservationSubmission.Accepted>()
            val rejected = receipts.filterIsInstance<ObservationSubmission.Rejected>()
            assertEquals(3, accepted.size)
            assertEquals(5, rejected.size)
            assertTrue(rejected.all { it.reason == ObservationRejectReason.QUEUE_FULL })
            assertEquals(3, accepted.map { it.sequence }.distinct().size)
            assertEquals(Observation.MAX_ATTACHMENT_BYTES, observation.stats().queuedAttachmentBytes)
            assertEquals(5L, observation.stats().queueDrops)
            assertFalse(first.association.isDone)
            println("C3-01 concurrent payload pressure: producers=8, sourceBytes=" + bytes.size +
                ", heapBefore=" + before + ", sampledHeapPeak=" + peak + ", heapAfter=" + heapUsed() +
                ", queuedAttachmentBytes=" + observation.stats().queuedAttachmentBytes)
            // Mutation after acceptance must not affect detached evidence.
            bytes.fill(9)
            release.countDown()
            accepted.forEach { assertNull(it.association.get(5, TimeUnit.SECONDS).rejection) }
            observation.close()
            assertTrue(observation.awaitTermination())
            assertEquals(0L, observation.stats().queuedAttachmentBytes)
            val store = ObservationStore(root)
            for (receipt in accepted) {
                val event = observation.recent().single { it.eventId == receipt.eventId }
                assertEquals(AttachmentAvailability.AVAILABLE, event.attachments.single().availability)
                val saved = checkNotNull(store.readAttachment(event, "sample"))
                assertEquals(bytes.size, saved.size)
                assertTrue(saved.all { it == 7.toByte() })
            }
        } finally {
            start.countDown()
            release.countDown()
            threads.forEach { it.join(5000) }
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
    }

    @Test fun wallClockJumpsDoNotReorderSessionSequenceOrMonotonicElapsedTime() {
        val dir = Files.createTempDirectory("obs-time-jump").toFile()
        val wall = AtomicLong(10_000)
        val elapsed = AtomicLong(1_000)
        val clock = object : ObservationPipeline.Clock {
            override fun wallTimeMillis() = wall.get()
            override fun elapsedTimeNanos() = elapsed.addAndGet(100)
        }
        Observation(dir, clock, startWorker = false).use { observation ->
            observation.submit(record("before clock change"))
            wall.set(1)
            observation.submit(record("after clock change"))
            val events = observation.recent()
            assertEquals(listOf(1L, 2L), events.map { it.sequence })
            assertEquals(listOf(100L, 200L), events.map { it.elapsedTimeNanos })
            assertTrue(events[0].wallTimeMillis > events[1].wallTimeMillis)
        }
        dir.deleteRecursively()
    }

    @Test fun unfinishedSessionRestoresValidPrefixAndReportsUnknownExit() {
        val dir = Files.createTempDirectory("obs-recovery").toFile()
        val source = Observation(dir, FakeClock(), startWorker = false)
        source.submit(record())
        val event = source.recent().single()
        val sessionDir = File(dir, "sessions/${event.processSessionId}").apply { mkdirs() }
        File(sessionDir, "session.open").writeText("open\n")
        val afterCorruption = event.copy(eventId = UUID.randomUUID().toString(), sequence = 2)
        File(sessionDir, "normal-00000000000000000001.jsonl").writeText(
            ObservationCodec.encode(event) + "\n{broken-tail\n" + ObservationCodec.encode(afterCorruption) + "\n"
        )
        source.close()
        assertTrue("source writer did not terminate", source.awaitTermination())

        val store = ObservationStore(dir)
        val restored = store.openSession(UUID.randomUUID().toString())
        val prefix = store.snapshotSessions().flatMap { snap ->
            snap.use { it.records(prefixOnly = true).map { line -> line.event }.toList() }
        }
        assertEquals(listOf(event), prefix)
        assertEquals(ObservationExitState.CORRUPT_TAIL, restored.single().state)
        assertEquals(1, restored.single().corruptLines)
        store.sealSession()
        dir.deleteRecursively()
    }

    @Test fun normalCloseSealsPersistedSessionAndRestartIsIdempotent() {
        val dir = Files.createTempDirectory("obs-seal").toFile()
        val first = Observation(dir, FakeClock())
        assertTrue(first.submit(record()).isAccepted())
        first.close()
        assertTrue("first writer did not terminate", first.awaitTermination())
        val firstSession = File(dir, "sessions").listFiles()!!.single()
        assertTrue(File(firstSession, "session.sealed").isFile)
        assertFalse(File(firstSession, "session.open").exists())
        assertEquals(1, retainedEvents(firstSession).size)

        val second = Observation(dir, FakeClock())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (second.recoveryReport().isEmpty() && System.nanoTime() < deadline) Thread.sleep(5)
        assertEquals(ObservationExitState.NORMAL, second.recoveryReport().single().state)
        assertEquals(1, second.recoveryReport().single().recoveredEvents)
        second.close()
        assertTrue("second writer did not terminate", second.awaitTermination())
        assertEquals(1, File(dir, "sessions").listFiles()!!.size)
        assertEquals(1, partFiles(dir).size)
        assertTrue(firstSession.listFiles()!!.none { it.name.endsWith(".jsonl") })
        dir.deleteRecursively()
    }

    @Test fun storageFailureDoesNotRejectOrBlockEventSubmission() {
        val parent = Files.createTempDirectory("obs-failure").toFile()
        val notDirectory = File(parent, "file").apply { writeText("x") }
        val observation = Observation(notDirectory, FakeClock())
        assertTrue(observation.submit(record()).isAccepted())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (observation.stats().persistenceFailures == 0L && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue(observation.stats().persistenceFailures >= 1)
        assertEquals(1, observation.stats().accepted)
        assertEquals(1, observation.recent().size)
        observation.close()
        assertTrue("observation writer did not terminate", observation.awaitTermination())
        parent.deleteRecursively()
    }

    @Test fun interruptedClosedMarkerIsNotMisreportedAsCrash() {
        val root = Files.createTempDirectory("obs-unknown-exit").toFile()
        val id = UUID.randomUUID().toString()
        val directory = File(root, "sessions/$id").apply { mkdirs() }
        File(directory, "session.open").writeText("open\n")
        File(directory, "normal-00000000000000000001.jsonl").writeText(ObservationCodec.encode(
            ObservationEvent(1, UUID.randomUUID().toString(), id, 1, 100, 1, ObservationLevel.ERROR,
                "worker", "failure", ObservationResult.FAILURE, null, "safe", ObservationCorrelation(), null,
                emptyMap(), null, ObservationIncident(UUID.randomUUID().toString(), "e".repeat(64), ObservationFailureClass.UNKNOWN, "worker"),
                null, emptyList())
        ) + "\n")
        val restored = ObservationStore(root).openSession(UUID.randomUUID().toString())
        assertEquals(ObservationExitState.UNKNOWN_EXIT, restored.single().state)
        assertEquals(1, restored.single().recoveredEvents)
        assertNull(restored.single().missingReason)
        assertEquals(1, restored.single().interruptedIncidentIds.size)
        assertFalse(restored.single().incidentIndexLimited)
        root.deleteRecursively()
    }

    @Test fun recoveryDistinguishesMissingEmptyAndUnreadableEventFiles() {
        val root = Files.createTempDirectory("obs-recovery-forms").toFile()
        val missingId = UUID.randomUUID().toString()
        File(root, "sessions/$missingId").apply { mkdirs() }.let { File(it, "session.open").writeText("open\n") }
        val emptyId = UUID.randomUUID().toString()
        File(root, "sessions/$emptyId").apply { mkdirs() }.also {
            File(it, "normal-00000000000000000001.jsonl").writeText("")
            File(it, "session.sealed").writeText("sealed\n")
        }
        val unreadableId = UUID.randomUUID().toString()
        File(root, "sessions/$unreadableId").apply { mkdirs() }.also {
            File(it, "normal-00000000000000000001.jsonl").mkdirs()
        }
        val report = ObservationStore(root).openSession(UUID.randomUUID().toString()).associateBy { it.sessionId }
        assertEquals(ObservationExitState.EVENT_FILE_MISSING, report.getValue(missingId).state)
        assertEquals("EVENT_FILE_MISSING", report.getValue(missingId).missingReason)
        assertEquals(ObservationExitState.EMPTY, report.getValue(emptyId).state)
        assertEquals(ObservationExitState.UNREADABLE, report.getValue(unreadableId).state)
        root.deleteRecursively()
    }

    @Test fun onlySubmitIsExposedAsPublicEventWriteMethodAndClosedCallsRejectQuickly() {
        assertEquals(1, Observation::class.java.methods.count { it.name == "submit" })
        val root = Files.createTempDirectory("obs-only-writer").toFile()
        val observation = Observation(root, FakeClock(), queueCapacity = 1, reservedCapacity = 1, startWorker = false)
        assertTrue(observation.submit(record("one")).isAccepted())
        val started = System.nanoTime()
        assertEquals(ObservationRejectReason.QUEUE_FULL,
            (observation.submit(record("two")) as ObservationSubmission.Rejected).reason)
        assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(1))
        observation.close()
        assertTrue("observation writer did not terminate", observation.awaitTermination())
        assertEquals(ObservationRejectReason.CLOSED,
            (observation.submit(record("closed")) as ObservationSubmission.Rejected).reason)
        root.deleteRecursively()
    }

    @Test fun globalNormalRetentionRollsAcrossProcessRestartsWithoutSessionQuotas() {
        val root = Files.createTempDirectory("obs-global-retention").toFile()
        val attributes = (0 until 16).associate { "field_$it" to "v".repeat(128) }
        val oldest = UUID.randomUUID().toString()
        val newest = UUID.randomUUID().toString()
        val sessions = listOf(oldest, UUID.randomUUID().toString(), newest)
        var lastEvent: ObservationEvent? = null
        for (id in sessions) {
            val store = ObservationStore(root)
            store.openSession(id)
            var bytes = 0L
            var sequence = 0L
            while (bytes < 3L * 1024 * 1024) {
                sequence++
                val event = ObservationEvent(1, UUID.randomUUID().toString(), id, sequence,
                    100, sequence, ObservationLevel.INFO, "telemetry", "normal", ObservationResult.SUCCESS,
                    null, "m".repeat(2048), ObservationCorrelation(), null, attributes, null, null, null, emptyList())
                val encoded = ObservationCodec.encodeLine(event)
                val result = store.append(event, true, encoded)
                assertTrue(result is ObservationStore.AppendResult.Written || result is ObservationStore.AppendResult.Rolled)
                bytes += encoded.size
                lastEvent = event
            }
            store.sealSession()
        }
        val normal = File(root, "normal")
        assertTrue(normal.isDirectory)
        assertTrue(normal.listFiles()!!.sumOf { it.length() } <= 8L * 1024 * 1024)
        assertTrue(File(root, "sessions").listFiles()!!.all { dir -> dir.listFiles()!!.none { it.name.endsWith(".jsonl") } })
        assertTrue(File(root, "incidents").listFiles().orEmpty().isEmpty())
        assertTrue(retainedEvents(File(root, "sessions/$oldest")).first().sequence > 1)
        assertEquals(lastEvent, retainedEvents(File(root, "sessions/$newest")).last())
        root.deleteRecursively()
    }

    @Test fun normalSessionRollsOldestOrdinaryEventsWithinEightMiB() {
        val root = Files.createTempDirectory("obs-session-roll").toFile()
        val id = UUID.randomUUID().toString()
        val session = File(root, "sessions/$id").apply { mkdirs() }
        val attributes = (0 until 16).associate { "field_$it" to "v".repeat(128) }
        val attachments = (0 until 8).map { index -> ObservationAttachment("attachment-$index", "a".repeat(128),
            "application/octet-stream", 0, availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "NOT_IN_SCOPE") }
        val sample = ObservationEvent(1, UUID.randomUUID().toString(), id, 1, 100, 10, ObservationLevel.INFO,
            "telemetry", "sample", ObservationResult.SUCCESS, null, "m".repeat(2048), ObservationCorrelation(), null,
            attributes, null, null, null, attachments)
        // Exercise actual segment writes, not a prepared mixed-file fixture.
        session.delete()
        val store = ObservationStore(root)
        store.openSession(id)
        val pinned = sample.copy(eventId = UUID.randomUUID().toString(), sequence = 1)
        val incident = ObservationIncident(UUID.randomUUID().toString(), "a".repeat(64), ObservationFailureClass.UNKNOWN,
            "sample", evidenceEventIds = listOf(pinned.eventId))
        val fault = sample.copy(eventId = UUID.randomUUID().toString(), sequence = 2, level = ObservationLevel.ERROR, incident = incident)
        assertTrue(store.append(pinned, normal = true) is ObservationStore.AppendResult.Written)
        val original = partFiles(root, id).single { it.name.substringAfter("--").startsWith("normal-") }
        val originalBytes = original.readBytes()
        assertTrue(store.append(store.prepareCycle(fault), normal = false) is ObservationStore.AppendResult.Written)
        val frozen = partFiles(root, id).single { it.name.substringAfter("--").startsWith("frozen-") }
        assertFalse(original.exists())
        assertArrayEquals(originalBytes, frozen.readBytes())
        var sequence = 2L
        var rolled = 0L
        var totalBytes = 0L
        while (totalBytes < 8L * 1024 * 1024 + 256 * 1024) {
            sequence++
            val event = sample.copy(eventId = UUID.randomUUID().toString(), sequence = sequence)
            val bytes = ObservationCodec.encodeLine(event)
            totalBytes += bytes.size
            val result = store.append(event, normal = true, bytes = bytes)
            when (result) {
                is ObservationStore.AppendResult.Rolled -> rolled += result.droppedNormalEvents
                ObservationStore.AppendResult.Written -> Unit
                else -> fail("Ordinary segment write rejected: $result")
            }
        }
        assertTrue(rolled > 0)
        assertTrue(File(root, "normal").listFiles()!!.sumOf { it.length() } <= 8L * 1024 * 1024)
        val events = retainedEvents(session)
        assertTrue(events.size < sequence)
        assertTrue(events.any { it.eventId == pinned.eventId })
        assertTrue(events.any { it.eventId == fault.eventId })
        assertEquals(sequence, events.last().sequence)
        assertArrayEquals(originalBytes, frozen.readBytes())
        val missingScene = sample.copy(eventId = UUID.randomUUID().toString(), sequence = sequence + 1,
            eventType = "PAGE_FAULT_SCENE", result = ObservationResult.UNKNOWN,
            attachments = listOf(attachments.first().copy(missingReason = "CAPTURE_BUSY")))
        assertTrue(store.append(missingScene, normal = true) is ObservationStore.AppendResult.Written)
        assertTrue(File(root, "normal").listFiles().orEmpty().filter { it.name.endsWith(".jsonl") }
            .flatMap { it.readLines().map(ObservationCodec::decode) }.any { it.eventId == missingScene.eventId })
        assertEquals(1, File(root, "incidents").listFiles().orEmpty().size)
        assertFalse(File(session, "events.roll").exists())
        assertFalse(File(session, "events.jsonl").exists())
        store.sealSession()
        root.deleteRecursively()
    }

    @Test fun storageRejectsSessionRootPathEscape() {
        val root = Files.createTempDirectory("obs-path-root").toFile()
        val outside = Files.createTempDirectory("obs-path-outside").toFile()
        Files.createSymbolicLink(File(root, "sessions").toPath(), outside.toPath())
        try {
            ObservationStore(root).openSession(UUID.randomUUID().toString())
            fail("symbolic storage root must be rejected")
        } catch (_: IllegalArgumentException) {
            assertTrue(outside.listFiles().isNullOrEmpty())
        }
        root.deleteRecursively()
        outside.deleteRecursively()
    }

    @Test fun exceptionCaptureClassifiesWithoutStoringThrowableMessageOrPath() {
        val captured = ObservationException.capture(IllegalArgumentException("token=private /home/user/data"), "read.profile")
        assertEquals(ObservationFailureClass.UNKNOWN, captured.failureClass)
        assertEquals(ObservationFailureClass.UNKNOWN,
            ObservationException.capture(java.io.IOException("ignored"), "read.profile").failureClass)
        assertEquals(ObservationFailureClass.PERMANENT,
            ObservationException.capture(IllegalArgumentException("ignored"), "read.profile",
                failureClass = ObservationFailureClass.PERMANENT).failureClass)
        assertEquals("IllegalArgumentException", captured.errorCode)
        assertFalse(captured.frames.any { it.contains("/home") || it.contains("\\") })
        assertEquals(captured, ObservationException.capture(IllegalArgumentException("different secret"), "read.profile"))
        assertEquals(ObservationFailureClass.CANCELLED,
            ObservationException.capture(java.util.concurrent.CancellationException("ignored"), "read.profile",
                failureClass = ObservationFailureClass.CANCELLED).failureClass)
        assertEquals(ObservationFailureClass.UNKNOWN,
            ObservationException.capture(java.util.concurrent.CancellationException("ignored"), "read.profile").failureClass)
        assertEquals(ObservationFailureClass.CRASH,
            ObservationException.capture(IllegalStateException("ignored"), "read.profile", uncaught = true).failureClass)
    }

    @Test fun incidentsAggregateOnlyWithKnownMatchingCorrelationAndKeepEvidence() {
        val dir = Files.createTempDirectory("obs-incidents").toFile()
        Observation(dir, FakeClock(), startWorker = false).use { observation ->
            val correlation = ObservationCorrelation(taskId = "task-1", transactionId = "txn-1")
            observation.submit(record("before").copy(correlation = correlation))
            val failure = ObservationException.capture(IllegalStateException("secret payload"), "read.profile")
            fun failureRecord(c: ObservationCorrelation?) = ObservationRecord(ObservationLevel.ERROR, "profile.reader", "read.failed",
                ObservationResult.FAILURE, message = "read failure", correlation = c ?: ObservationCorrelation(), exception = failure, faultClass = ObservationFailureClass.UNKNOWN, nonSensitiveContentConfirmed = true)
            observation.submit(failureRecord(correlation))
            observation.submit(failureRecord(correlation))
            observation.submit(failureRecord(ObservationCorrelation(taskId = "task-2", transactionId = "txn-1")))
            observation.submit(failureRecord(null))
            observation.submit(failureRecord(null))
            val incidents = observation.recent().mapNotNull { it.incident }
            assertEquals(2, incidents[1].occurrenceCount)
            assertEquals(incidents[0].incidentId, incidents[1].incidentId)
            assertEquals(ObservationCaptureState.PARTIAL, incidents[0].captureState)
            assertEquals("POST_EVIDENCE_PENDING", incidents[0].missingReason)
            assertNotEquals(incidents[1].incidentId, incidents[2].incidentId)
            assertNotEquals(incidents[3].incidentId, incidents[4].incidentId)
            assertTrue(incidents[0].evidenceEventIds.size >= 2)
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                (observation.submit(record("password=not-allowed")) as ObservationSubmission.Rejected).reason)
        }
        dir.deleteRecursively()
    }

    @Test fun incidentSessionEndIsExplicitlyInterruptedAndNotBusinessRecovery() {
        val dir = Files.createTempDirectory("obs-incident-close").toFile()
        val observation = Observation(dir, FakeClock())
        val correlation = ObservationCorrelation(requestId = "request-1")
        observation.submit(record("before").copy(correlation = correlation))
        observation.submit(ObservationRecord(ObservationLevel.ERROR, "worker", "failed", ObservationResult.FAILURE,
            message = "operation failed", correlation = correlation, nonSensitiveContentConfirmed = true,
            exception = ObservationException.capture(IllegalStateException("hidden"), "execute"),
            faultClass = ObservationFailureClass.UNKNOWN))
        observation.close()
        assertTrue("observation writer did not terminate", observation.awaitTermination())
        val ending = observation.recent().last()
        val session = File(dir, "sessions/${ending.processSessionId}")
        assertTrue(File(session, "session.sealed").isFile)
        assertFalse(File(session, "session.open").exists())
        assertEquals("incident.interrupted", ending.eventType)
        assertEquals(ObservationIncidentState.INTERRUPTED, ending.incident!!.state)
        assertEquals("OBSERVATION_SESSION_CLOSED", ending.incident.finishReason)
        assertEquals(ObservationResult.UNKNOWN, ending.result)
        dir.deleteRecursively()
    }

    @Test fun elapsedAndHeapMetricsAreStructuredAndBounded() {
        val dir = Files.createTempDirectory("obs-metrics").toFile()
        Observation(dir, FakeClock(), startWorker = false).use { observation ->
            val elapsed = record().copy(metric = ObservationMetric("duration", 1_000_000.0, "ns"))
            val heap = record().copy(metric = ObservationMetric("managed_heap_used", 1024.0, "bytes_heap_used"))
            assertTrue(observation.submit(elapsed).isAccepted())
            assertTrue(observation.submit(heap).isAccepted())
            val metrics = observation.recent().mapNotNull { it.metric }
            assertEquals("duration", metrics[0].name)
            assertTrue(metrics[0].value > 0)
            assertEquals("ns", metrics[0].unit)
            assertEquals("managed_heap_used", metrics[1].name)
            assertEquals("bytes_heap_used", metrics[1].unit)
        }
        dir.deleteRecursively()
    }

    @Test fun exportProducesVerifiedZipWithSingleEventAuthority() {
        val root = Files.createTempDirectory("obs-export").toFile()
        val producer = Observation(root, FakeClock())
        val correlation = ObservationCorrelation(runId = "run-1", taskId = "task-1")
        producer.submit(record("started").copy(correlation = correlation))
        producer.submit(ObservationRecord(ObservationLevel.ERROR, "profile.reader", "read.failed", ObservationResult.FAILURE,
            message = "read failed", correlation = correlation, nonSensitiveContentConfirmed = true,
            exception = ObservationException.capture(IllegalStateException("secret"), "read"),
            faultClass = ObservationFailureClass.UNKNOWN))
        producer.submit(record().copy(metric = ObservationMetric("duration", 500_000.0, "ns")))
        producer.close()
        assertTrue("producer writer did not terminate", producer.awaitTermination())
        val priorSession = requireNotNull(producer.stats().processSessionId)
        // A pre-G09 checkpoint retains its exact historical mixed semantics.
        File(root, "sessions/$priorSession/losses.csv").writeText("0,54,0,0,0,98,0,0,0,29\n")

        val reader = Observation(root, FakeClock())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (reader.recoveryReport().isEmpty() && System.nanoTime() < deadline) Thread.sleep(5)
        val done = CountDownLatch(1)
        val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
        reader.export { result.set(it); done.countDown() }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(ObservationExportStatus.SUCCESS, result.get().status)
        val archive = result.get().file!!
        ZipFile(archive).use { zip ->
            assertNotNull(zip.getEntry("manifest.json"))
            val names = zip.entries().toList().map { it.name }
            assertEquals(3, names.size)
            assertTrue(names.containsAll(listOf("manifest.json", "normal/events.jsonl")))
            assertEquals(1, names.count { it.matches(Regex("incidents/incident_[0-9]{8}_[0-9]{6}_[0-9]{3}(?:_[0-9]+)?/events\\.jsonl")) })
            val events = archiveLines(zip)
            assertTrue(events.size >= 4)
            assertTrue(events.none { it.contains("secret") })
            val decoded = events.map(ObservationCodec::decode)
            assertTrue(decoded.any { it.incident != null })
            assertTrue(decoded.any { it.metric?.name == "duration" })
            val manifest = zip.getInputStream(zip.getEntry("manifest.json")).bufferedReader().readText()
            assertTrue(manifest.contains("sha256"))
            assertTrue(manifest.contains("sessionId"))
            assertTrue(manifest.contains("\"startupRecovery\""))
            assertTrue(manifest.contains("\"state\":\"NORMAL\""))
            val json = com.google.gson.JsonParser.parseString(manifest).asJsonObject
            assertEquals("CURRENT_PROCESS_AT_EXPORT_REQUEST", json["lostScope"].asString)
            assertEquals(reader.stats().processSessionId, json["lostProcessSessionId"].asString)
            assertEquals("CURRENT_PROCESS_AT_EXPORT_REQUEST", json["performanceScope"].asString)
            assertEquals(reader.stats().processSessionId, json["performanceProcessSessionId"].asString)
            val performance = json["performance"].asJsonObject
            assertEquals(0, performance["eventQueueDepth"].asInt)
            assertTrue(performance["eventQueueCapacity"].asInt > 0)
            assertEquals(0L, performance["queuedAndInFlightAttachmentBytes"].asLong)
            assertTrue(performance["managedHeapUsedBytes"].asLong >= 0L)
            assertTrue(performance["managedHeapCommittedBytes"].asLong > 0L)
            assertTrue(performance["managedHeapMaxBytes"].asLong > 0L)
            assertEquals("ARCHIVE_CAPACITY_ACCOUNTING_AT_MANIFEST_CREATION", json["storageUsageScope"].asString)
            val usage = json["storageUsage"].asJsonObject
            assertTrue(usage["faultLogBytes"].asLong > 0L)
            assertTrue(usage["archiveAndSessionMetadataBytesExcludingRollingNodes"].asLong > 0L)
            assertEquals(0L, json["lost"].asJsonObject["invalidInputs"].asLong)
            val history = json["sessions"].asJsonArray.map { it.asJsonObject }
                .single { it["sessionId"].asString == priorSession }
            assertEquals(1, history["lossCheckpointVersion"].asInt)
            assertEquals("SESSION_CUMULATIVE_AT_LAST_CHECKPOINT", history["lossCheckpointScope"].asString)
            assertEquals(listOf(0L,54L,0L,0L,0L,98L,0L,0L,0L,29L),
                history["lossCheckpoint"].asJsonArray.map { it.asLong })
            assertEquals(0L, json["retired"].asJsonObject["normalNodeSuperseded"].asLong)
            assertFalse(json["lost"].asJsonObject.has("normalCycleRetired"))
        }
        assertTrue(archive.delete())
        reader.close()
        assertTrue("reader writer did not terminate", reader.awaitTermination())
        root.deleteRecursively()
    }

    @Test fun confirmedExportRemovesOnlySavedPrefixAndItsPayloads() {
        val root = Files.createTempDirectory("obs-consume-export").toFile()
        val producer = Observation(root, FakeClock())
        val payload = byteArrayOf(1, 2, 3)
        val hash = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
        val item = ObservationAttachment("scene", "scene.bin", "application/octet-stream", payload.size.toLong(),
            hash, AttachmentAvailability.AVAILABLE)
        assertTrue(producer.submit(record("historical").copy(attachments = listOf(item),
            attachmentContents = mapOf("scene" to payload))).isAccepted())
        producer.close()
        assertTrue(producer.awaitTermination())
        val historical = producer.recent().single()
        val reader = Observation(root, FakeClock())
        fun awaitWritten(count: Long) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (reader.stats().processed < count && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(reader.stats().processed >= count)
        }
        fun export(): com.freedom.observation.api.ObservationExportResult {
            val latch = CountDownLatch(1)
            val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            reader.export { result.set(it); latch.countDown() }
            assertTrue(latch.await(10, TimeUnit.SECONDS))
            return result.get().also { assertEquals(ObservationExportStatus.SUCCESS, it.status) }
        }
        try {
            assertTrue(reader.submit(record("before snapshot")).isAccepted())
            awaitWritten(1)
            val before = reader.recent().single()
            val failedSave = export()
            assertArrayEquals(payload, ObservationStore(root).readAttachment(historical, "scene"))
            assertTrue(checkNotNull(failedSave.file).delete()) // no destination confirmation
            assertTrue(retainedEvents(File(root, "sessions/${before.processSessionId}")).any { it.eventId == before.eventId })
            val saved = export()
            assertTrue(reader.submit(record("after snapshot")).isAccepted())
            awaitWritten(2)
            val later = reader.recent().last()
            assertTrue(saved.confirmSaved())
            assertFalse(saved.confirmSaved()) // one-use confirmation
            assertTrue(checkNotNull(saved.file).delete())
            assertFalse(File(root, "sessions/${historical.processSessionId}").exists())
            assertNull(ObservationStore(root).readAttachment(historical, "scene"))
            assertEquals(listOf(later.eventId), retainedEvents(File(root, "sessions/${later.processSessionId}")).map { it.eventId })
            assertEquals(listOf(later.eventId), reader.recent().map { it.eventId })
            val next = export()
            ZipFile(checkNotNull(next.file)).use { zip ->
                val events = archiveLines(zip).map(ObservationCodec::decode)
                assertEquals(listOf(later.eventId), events.map { it.eventId })
            }
            assertTrue(checkNotNull(next.file).delete())
        } finally {
            reader.close()
            assertTrue(reader.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun exportFailureDoesNotReportFileAndCleansPartialOutput() {
        val parent = Files.createTempDirectory("obs-export-failure").toFile()
        val rootFile = File(parent, "not-a-directory").apply { writeText("private") }
        val observation = Observation(rootFile, FakeClock())
        val done = CountDownLatch(1)
        val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
        observation.export { result.set(it); done.countDown() }
        assertTrue(done.await(3, TimeUnit.SECONDS))
        assertEquals(ObservationExportStatus.FAILED, result.get().status)
        assertNull(result.get().file)
        observation.close()
        assertTrue("observation writer did not terminate", observation.awaitTermination())
        parent.deleteRecursively()
    }

    @Test fun exportCancellationStopsAndRemovesTemporaryArchive() {
        val root = Files.createTempDirectory("obs-export-cancel").toFile()
        val id = UUID.randomUUID().toString()
        val session = File(root, "sessions/$id").apply { mkdirs() }
        File(session, "session.sealed").writeText("sealed\n")
        File(session, "segments.format").writeText("global-segments-v2\n")
        // Cancellation is not a legacy migration test. Seed the existing global layout.
        val normal = File(root, "normal").apply { mkdirs() }
        val sample = ObservationEvent(1, UUID.randomUUID().toString(), id, 1, 10, 1, ObservationLevel.INFO,
            "test", "sample", ObservationResult.SUCCESS, null, "x".repeat(1800), ObservationCorrelation(), null,
            emptyMap(), null, null, null, emptyList())
        File(normal, "$id--normal-00000000000000000001.jsonl").writeText(buildString {
            repeat(1200) { index -> append(ObservationCodec.encode(sample.copy(eventId = UUID.randomUUID().toString(), sequence = index + 1L))).append('\n') }
        })
        val observation = Observation(root, FakeClock())
        try {
            // A recovery report for this exact nonempty session is expected. Do not
            // silently continue after the deadline with an empty or invalid fixture.
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (observation.recoveryReport().none { it.sessionId == id } &&
                System.nanoTime() < deadline) Thread.sleep(5)
            val recovered = observation.recoveryReport().single { it.sessionId == id }
            assertEquals(ObservationExitState.NORMAL, recovered.state)
            assertEquals(1200, recovered.recoveredEvents)
            val done = CountDownLatch(1)
            val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            val handle = observation.export { result.set(it); done.countDown() }
            handle.close()
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(ObservationExportStatus.CANCELLED, result.get().status)
            assertNull(result.get().file)
            assertTrue(File(root, "export").listFiles().orEmpty().none {
                it.name.endsWith(".partial") || it.name.endsWith(".zip")
            })
        } finally {
            observation.close()
            assertTrue("observation writer did not terminate", observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun closeRequestsShutdownWithoutWaitingForBlockedWriter() {
        val root = Files.createTempDirectory("obs-async-close").toFile()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val clock = object : ObservationPipeline.Clock {
            private val calls = AtomicLong(0)
            override fun wallTimeMillis(): Long {
                if (calls.incrementAndGet() == 2L) {
                    entered.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }
                return 100L
            }
            override fun elapsedTimeNanos() = System.nanoTime()
        }
        val observation = Observation(root, clock)
        observation.submit(ObservationRecord(ObservationLevel.ERROR, "test", "failure", ObservationResult.FAILURE,
            exception = ObservationException.capture(IllegalStateException(), "execute"),
            faultClass = ObservationFailureClass.UNKNOWN))
        try {
            val caller = Thread { observation.close() }.apply { start() }
            caller.join(1_000)
            assertFalse("close waited for worker", caller.isAlive)
            assertTrue(entered.await(3, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun fatalEvidenceNeverSealsAsNormalAndRecoveryDistinguishesConfirmedCrash() {
        val root = Files.createTempDirectory("obs-fatal-recovery").toFile()
        val observation = Observation(root, FakeClock())
        val scope = ObservationCorrelation(runId = "run-1", generation = 1, taskId = "root-1",
            transactionId = "leaf-1", pageIdentity = "page-1", windowIdentity = "window-3")
        val bounds = com.freedom.observation.api.ObservationFaultBounds(0, 0, 10, 10)
        val node = com.freedom.observation.api.ObservationFaultNode("android.view.View", null, bounds,
            true, false, emptyList(), false, false, true, false, false, false, false,
            null, null, null, null, text = "historical node")
        val prior = observation.submit(record("before crash").copy(correlation = scope)) as ObservationSubmission.Accepted
        val page = observation.submit(ObservationRecord(ObservationLevel.INFO, "runtime.foundation", "PAGE_SNAPSHOT",
            ObservationResult.SUCCESS, correlation = scope,
            attributes = mapOf("captured_elapsed_ms" to "ms1", "window_revision" to "1",
                "connection_generation" to "1", "configuration_generation" to "1"),
            nonSensitiveContentConfirmed = true), nodes = { node }) as ObservationSubmission.Accepted
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (observation.recent().none { it.eventId == page.eventId &&
                it.attachments.any { a -> a.availability == AttachmentAvailability.AVAILABLE } } &&
            System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue(observation.recent().any { it.eventId == page.eventId &&
            it.attachments.any { a -> a.availability == AttachmentAvailability.AVAILABLE } })
        observation.recordUncaught(IllegalStateException("not persisted"))
        assertTrue(observation.awaitTermination())
        val session = File(root, "sessions").listFiles()!!.single()
        assertTrue(File(session, "session.open").isFile)
        assertFalse(File(session, "session.sealed").exists())
        val store = ObservationStore(root)
        val restored = store.openSession(UUID.randomUUID().toString())
        assertEquals(ObservationExitState.CRASH, restored.single().state)
        val events = retainedEvents(session)
        val fatal = events.single { it.exception?.failureClass == ObservationFailureClass.CRASH }
        assertTrue(fatal.incident!!.evidenceEventIds.containsAll(listOf(prior.eventId, page.eventId)))
        assertNull(fatal.correlation.taskId)
        assertNull(fatal.correlation.pageIdentity)
        assertEquals("PROCESS_HISTORY", fatal.attributes["prior_context"])
        val retainedPage = events.single { it.eventId == page.eventId }
        assertEquals(scope, retainedPage.correlation)
        assertNotNull(store.readAttachment(retainedPage, "node-tree"))
        assertTrue(partFiles(root, session.name).any { file -> file.parentFile.parentFile.name == "incidents" &&
            file.readLines().any { ObservationCodec.decode(it).eventId == page.eventId } })
        store.sealSession()
        root.deleteRecursively()
    }

    @Test fun processHostReusesObservationAcrossActivityOwners() {
        val root = Files.createTempDirectory("obs-process-owner").toFile()
        val original = Thread.getDefaultUncaughtExceptionHandler()
        try {
            val first = Observation.forProcess(root)!!
            val second = Observation.forProcess(root)!!
            assertSame(first, second)
            val a = first.submit(record("activity one"))
            val b = second.submit(record("activity two"))
            assertTrue(a.isAccepted() && b.isAccepted())
            assertEquals(1, first.recent().map { it.processSessionId }.distinct().size)
            first.close()
            assertTrue(first.awaitTermination())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(original)
            root.deleteRecursively()
        }
    }

    @Test fun incidentContinuationUsesStableScopeAndExplicitEndWithoutCrossLink() {
        val root = Files.createTempDirectory("obs-incident-follow").toFile()
        Observation(root, FakeClock(), startWorker = false).use { observation ->
            val correlation = ObservationCorrelation(requestId = "request-1", generation = 4, pageIdentity = "page-a")
            val first = observation.submit(record("before").copy(correlation = correlation)) as ObservationSubmission.Accepted
            val trigger = observation.submit(record("failure", ObservationLevel.ERROR).copy(
                correlation = correlation, result = ObservationResult.FAILURE,
                exception = ObservationException.capture(IllegalStateException(), "execute"),
                faultClass = ObservationFailureClass.UNKNOWN)) as ObservationSubmission.Accepted
            val incident = observation.recent().last().incident!!
            val after = observation.submit(record("after").copy(correlation = correlation.copy(pageIdentity = "page-b", parentEventId = trigger.eventId)))
                as ObservationSubmission.Accepted
            assertEquals(incident.incidentId, observation.recent().last().incident!!.incidentId)
            assertEquals(ObservationCaptureState.COMPLETE, observation.recent().last().incident!!.captureState)
            assertEquals(listOf(first.eventId, trigger.eventId, after.eventId), observation.recent().last().incident!!.evidenceEventIds)
            observation.submit(record("unrelated").copy(correlation = correlation.copy(generation = 5)))
            assertNull(observation.recent().last().incident)
            val wrongEnd = observation.submit(record("wrong end").copy(
                correlation = correlation.copy(generation = 5), incidentEndId = incident.incidentId, incidentEndReason = "DONE"))
                as ObservationSubmission.Accepted
            assertEquals(ObservationRejectReason.INVALID_INPUT, wrongEnd.association.join().rejection)
            assertTrue(observation.recent().none { it.eventId == wrongEnd.eventId })
            assertEquals(ObservationIncidentState.OPEN,
                observation.recent().last { it.incident?.incidentId == incident.incidentId }.incident!!.state)
            assertTrue(observation.submit(record("end").copy(correlation = correlation,
                incidentEndId = incident.incidentId, incidentEndReason = "COLLECTION_ENDED")).isAccepted())
            assertEquals(ObservationIncidentState.ENDED, observation.recent().last().incident!!.state)
            assertEquals("COLLECTION_ENDED", observation.recent().last().incident!!.finishReason)
            observation.submit(record("late").copy(correlation = correlation))
            assertNull(observation.recent().last().incident)
        }
        root.deleteRecursively()
    }

    @Test fun unconfirmedPayloadAndSensitiveFieldsAreRejectedBeforeQueueing() {
        val root = Files.createTempDirectory("obs-privacy-gate").toFile()
        Observation(root, FakeClock(), startWorker = false).use { observation ->
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT, (observation.submit(
                ObservationRecord(ObservationLevel.INFO, "test", "event", ObservationResult.SUCCESS,
                    message = "unconfirmed text")) as ObservationSubmission.Rejected).reason)
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT, (observation.submit(record("Call 415 555 0123"))
                as ObservationSubmission.Rejected).reason)
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT, (observation.submit(record().copy(
                attributes = mapOf("message_body" to "untrusted content"))) as ObservationSubmission.Rejected).reason)
            assertEquals(0L, observation.stats().accepted)
            assertTrue(observation.submit(record("safe diagnostic").copy(attributes = mapOf("mode" to "safe"))).isAccepted())
        }
        root.deleteRecursively()
    }

    @Test fun authorizedAttachmentBytesAreVerifiedStoredAndBadHashIsNotAvailable() {
        val root = Files.createTempDirectory("obs-attachment-bytes").toFile()
        val observation = Observation(root, FakeClock())
        val bytes = "diagnostic sample".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val item = ObservationAttachment("sample", "evidence.txt", "text/plain", bytes.size.toLong(),
            hash, AttachmentAvailability.AVAILABLE)
        assertEquals(ObservationRejectReason.INVALID_INPUT, (observation.submit(record().copy(attachments = listOf(item)))
            as ObservationSubmission.Rejected).reason)
        assertTrue(observation.submit(record().copy(attachments = listOf(item), attachmentContents = mapOf("sample" to bytes))).isAccepted())
        assertTrue(observation.submit(record().copy(attachments = listOf(item.copy(sha256 = "0".repeat(64))),
            attachmentContents = mapOf("sample" to bytes))).isAccepted())
        observation.close()
        assertTrue(observation.awaitTermination())
        val events = observation.recent()
        assertEquals(AttachmentAvailability.AVAILABLE, events[0].attachments.single().availability)
        assertEquals(AttachmentAvailability.CORRUPT, events[1].attachments.single().availability)
        assertArrayEquals(bytes, ObservationStore(root).readAttachment(events[0], "sample"))
        assertNull(ObservationStore(root).readAttachment(events[1], "sample"))
        assertEquals(1L, observation.stats().attachmentFailures)
        val loss = File(root, "sessions/${events[0].processSessionId}/losses.csv")
        assertTrue(loss.isFile)
        val lossColumns = loss.readText().trim().split(',')
        assertEquals("1", lossColumns[7]) // attachmentFailures retains its existing column.
        assertEquals("0", lossColumns[8]) // sceneProcessingDrops
        assertEquals("0", lossColumns[9]) // nodeProcessingDrops
        assertEquals(14, lossColumns.size)
        assertEquals(listOf("0", "0", "0", "0"), lossColumns.drop(10))
        root.deleteRecursively()
    }

    @Test fun onlyPersistedConfirmedNormalCycleReplacesPriorAcrossSessions() {
        val root = Files.createTempDirectory("obs-cycle-retention").toFile()
        fun cycle(id: String, end: ObservationCyclePhase, nonFaultSteps: Boolean = false): String {
            val observation = Observation(root, FakeClock())
            for (phase in listOf(ObservationCyclePhase.START, ObservationCyclePhase.STEP, end)) {
                val result = when (phase) {
                    ObservationCyclePhase.ABORT -> ObservationResult.CANCELLED
                    ObservationCyclePhase.STEP, ObservationCyclePhase.DEFERRED -> ObservationResult.UNKNOWN
                    else -> ObservationResult.SUCCESS
                }
                assertTrue(observation.submit(record().copy(result = result,
                    cycle = ObservationCycle("main_task", id, phase))).isAccepted())
                if (nonFaultSteps && phase == ObservationCyclePhase.STEP) {
                    for (nature in listOf(ObservationNature.UNKNOWN, ObservationNature.ANOMALY)) {
                        assertTrue(observation.submit(record().copy(eventType = "page.observation",
                            result = ObservationResult.UNKNOWN, nonFaultNature = nature,
                            cycle = ObservationCycle("main_task", id, ObservationCyclePhase.STEP))).isAccepted())
                    }
                }
            }
            observation.close()
            assertTrue(observation.awaitTermination())
            return observation.recent().first().processSessionId
        }
        val first = cycle("first", ObservationCyclePhase.COMPLETE)
        val firstDirectory = File(root, "sessions/$first")
        val firstFile = partFiles(root, first).single { it.name.substringAfter("--").startsWith("done-") }
        assertEquals(3, firstFile.readLines().size)
        val firstBytes = firstFile.readBytes()
        cycle("cancelled", ObservationCyclePhase.ABORT)
        assertArrayEquals(firstBytes, firstFile.readBytes())
        cycle("deferred", ObservationCyclePhase.DEFERRED, nonFaultSteps = true)
        assertArrayEquals(firstBytes, firstFile.readBytes())
        val next = cycle("next", ObservationCyclePhase.COMPLETE, nonFaultSteps = true)
        assertFalse(firstFile.exists())
        assertTrue(retainedEvents(firstDirectory).isEmpty())
        val retained = partFiles(root, next).single { it.name.substringAfter("--").startsWith("done-") }
            .readLines().map(ObservationCodec::decode)
        assertEquals(3, retained.size)
        assertEquals("VALID", retained.last().attributes["obs_cycle_commit"])
        assertEquals("next", retained.last().attributes["obs_cycle_id"])
        val separate = retainedEvents(File(root, "sessions/$next")).filter {
            it.nature in setOf(ObservationNature.UNKNOWN, ObservationNature.ANOMALY)
        }
        assertEquals(setOf(ObservationNature.UNKNOWN, ObservationNature.ANOMALY), separate.map { it.nature }.toSet())
        assertTrue(separate.all { it.incident == null })
        root.deleteRecursively()
    }

    @Test fun cycleAdmissionLossIsScopedAndRejectedEndRetiresOnlyItsOwnPrefix() {
        val root = Files.createTempDirectory("obs-cycle-admission-scope").toFile()
        val observation = Observation(root, FakeClock())
        fun fact(id: String?, phase: ObservationCyclePhase = ObservationCyclePhase.STEP) =
            record().copy(correlation = ObservationCorrelation(runId = "run-1", taskId = id, generation = 1),
                cycle = id?.let { ObservationCycle("private-messages", it, phase) })
        fun accepted(id: String, phase: ObservationCyclePhase) {
            assertTrue(observation.submit(fact(id, phase)).isAccepted())
        }
        fun rejected(id: String?, phase: ObservationCyclePhase = ObservationCyclePhase.STEP) {
            // An empty event type is rejected by the unchanged codec.
            assertEquals(ObservationRejectReason.INVALID_INPUT,
                (observation.submit(fact(id, phase).copy(eventType = "")) as ObservationSubmission.Rejected).reason)
        }
        try {
            accepted("baseline", ObservationCyclePhase.START)
            accepted("baseline", ObservationCyclePhase.COMPLETE)
            accepted("clean", ObservationCyclePhase.START)
            rejected(null)
            rejected("other-root")
            rejected("baseline") // late loss must not poison a different root of the same kind
            accepted("clean", ObservationCyclePhase.STEP)
            accepted("clean", ObservationCyclePhase.COMPLETE)

            accepted("damaged", ObservationCyclePhase.START)
            rejected("damaged")
            accepted("damaged", ObservationCyclePhase.COMPLETE)

            accepted("lost-end", ObservationCyclePhase.START)
            accepted("lost-end", ObservationCyclePhase.STEP)
            rejected("lost-end", ObservationCyclePhase.COMPLETE)
            accepted("after", ObservationCyclePhase.START)
            accepted("after", ObservationCyclePhase.ABORT)
            accepted("missing-start", ObservationCyclePhase.COMPLETE)

            observation.close()
            assertTrue(observation.awaitTermination())
            assertEquals(5L, observation.stats().invalidInputs)
            val files = partFiles(root)
            val sample = files.single { it.name.substringAfter("--").startsWith("done-") }
                .readLines().map(ObservationCodec::decode)
            assertEquals(listOf("clean", "clean", "clean"), sample.map { it.attributes["obs_cycle_id"] })
            assertTrue(sample.all { it.attributes["obs_cycle_admission"] == "CLEAN" })
            assertEquals("VALID", sample.last().attributes["obs_cycle_commit"])
            assertTrue(files.none { it.name.substringAfter("--").startsWith("cycle-") })
            val retained = files.flatMap { it.readLines().map(ObservationCodec::decode) }
            val damaged = retained.single { it.attributes["obs_cycle_id"] == "damaged" &&
                it.attributes["obs_cycle_phase"] == "COMPLETE" }
            assertEquals("LOSS", damaged.attributes["obs_cycle_admission"])
            assertEquals("INCOMPLETE", damaged.attributes["obs_cycle_commit"])
            val missing = retained.single { it.attributes["obs_cycle_id"] == "missing-start" }
            assertEquals("UNTRACKED", missing.attributes["obs_cycle_admission"])
            assertEquals("INCOMPLETE", missing.attributes["obs_cycle_commit"])
            assertEquals(listOf("START", "STEP"), retained.filter { it.attributes["obs_cycle_id"] == "lost-end" }
                .sortedBy { it.sequence }.map { it.attributes["obs_cycle_phase"] })
            assertTrue(retained.none { "obs_cycle_loss" in it.attributes })
        } finally {
            observation.close()
            observation.awaitTermination()
            root.deleteRecursively()
        }
    }

    @Test fun queuePressureMarksOnlyExplicitlyRejectedRootAndCannotCertifyMissingStart() {
        val root = Files.createTempDirectory("obs-cycle-queue-loss").toFile()
        try {
            ObservationPipeline(root, FakeClock(), 2, 4, false).use { pipeline ->
                fun fact(id: String?, phase: ObservationCyclePhase, level: ObservationLevel = ObservationLevel.INFO) =
                    record(level = level).copy(correlation = ObservationCorrelation(taskId = id),
                        cycle = id?.let { ObservationCycle("main_task", it, phase) })
                assertTrue(pipeline.submit(fact("a", ObservationCyclePhase.START)).isAccepted())
                assertTrue(pipeline.submit(fact("b", ObservationCyclePhase.START)).isAccepted())
                for (id in listOf("b", "unrelated", null)) {
                    assertEquals(ObservationRejectReason.QUEUE_FULL,
                        (pipeline.submit(fact(id, ObservationCyclePhase.STEP)) as ObservationSubmission.Rejected).reason)
                }
                assertEquals(ObservationRejectReason.QUEUE_FULL,
                    (pipeline.submit(fact("missing", ObservationCyclePhase.START)) as ObservationSubmission.Rejected).reason)
                for (id in listOf("a", "b", "missing"))
                    assertTrue(pipeline.submit(fact(id, ObservationCyclePhase.COMPLETE, ObservationLevel.ERROR)).isAccepted())
                assertEquals(4L, pipeline.stats().queueDrops)
                val ends = pipeline.recent(0, 256).filter { it.attributes["obs_cycle_phase"] == "COMPLETE" }
                    .associate { it.attributes["obs_cycle_id"] to it.attributes["obs_cycle_admission"] }
                assertEquals(mapOf("a" to "CLEAN", "b" to "LOSS", "missing" to "UNTRACKED"), ends)
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun persistedCycleLossCannotReplacePriorSampleEvenWithCleanAdmission() {
        val root = Files.createTempDirectory("obs-cycle-persistence-loss").toFile()
        val store = ObservationStore(root)
        val session = UUID.randomUUID().toString()
        store.openSession(session)
        var sequence = 0L
        fun write(id: String, phase: ObservationCyclePhase, fail: Boolean = false): ObservationEvent {
            sequence++
            val event = ObservationEvent(1, UUID.randomUUID().toString(), session, sequence, 100, sequence,
                ObservationLevel.INFO, "runtime.foundation", "step", ObservationResult.SUCCESS, null, "",
                ObservationCorrelation(taskId = id), null, mapOf("obs_cycle_kind" to "main_task",
                    "obs_cycle_id" to id, "obs_cycle_phase" to phase.name, "obs_cycle_admission" to "CLEAN"),
                null, null, null, emptyList())
            val prepared = store.prepareCycle(event)
            val result = if (fail) store.append(prepared, true, ByteArray(ObservationCodec.MAX_EVENT_BYTES + 2))
                else store.append(prepared, true)
            if (fail) assertEquals(ObservationStore.AppendResult.Failed, result)
            else assertTrue(result is ObservationStore.AppendResult.Written)
            store.noteCycle(prepared, !fail)
            return prepared
        }
        try {
            write("baseline", ObservationCyclePhase.START)
            assertEquals("VALID", write("baseline", ObservationCyclePhase.COMPLETE).attributes["obs_cycle_commit"])
            write("damaged", ObservationCyclePhase.START)
            write("damaged", ObservationCyclePhase.STEP, fail = true)
            assertEquals("INCOMPLETE", write("damaged", ObservationCyclePhase.COMPLETE).attributes["obs_cycle_commit"])
            val complete = partFiles(root).single { it.name.substringAfter("--").startsWith("done-") }
                .readLines().map(ObservationCodec::decode)
            assertTrue(complete.all { it.attributes["obs_cycle_id"] == "baseline" })
        } finally {
            store.sealSession()
            root.deleteRecursively()
        }
    }

    @Test fun failedRoundFreezesItsPriorAndSubsequentRecoveryFacts() {
        val root = Files.createTempDirectory("obs-frozen-round").toFile()
        val observation = Observation(root, FakeClock())
        fun fact(component: String, phase: ObservationCyclePhase, result: ObservationResult) =
            record().copy(component = component, result = result,
                correlation = ObservationCorrelation(runId = "run-1", taskId = "root", generation = 1,
                    transactionId = "child"),
                cycle = ObservationCycle("private-messages", "root", phase))
        assertTrue(observation.submit(fact("runtime.foundation", ObservationCyclePhase.START, ObservationResult.SUCCESS)).isAccepted())
        val fault = observation.submit(fact("ai.generation", ObservationCyclePhase.STEP, ObservationResult.FAILURE)
            .copy(faultClass = ObservationFailureClass.UNKNOWN)) as ObservationSubmission.Accepted
        assertNotNull(fault.association.join().incidentId)
        val recovery = observation.submit(fact("conversation.storage", ObservationCyclePhase.STEP,
            ObservationResult.SUCCESS)) as ObservationSubmission.Accepted
        assertEquals(fault.association.join().incidentId, recovery.association.join().incidentId)
        // An unrelated operation may produce normal facts before the explicit
        // closing boundary. The boundary must not move the whole normal tail.
        val unrelated = observation.submit(fact("ocr.host", ObservationCyclePhase.STEP, ObservationResult.SUCCESS)
            .copy(correlation = ObservationCorrelation(runId = "run-1", taskId = "root",
                generation = 1, transactionId = "other-child"))) as ObservationSubmission.Accepted
        assertNull(unrelated.association.join().incidentId)
        val boundary = observation.submit(fact("runtime.foundation", ObservationCyclePhase.STEP,
            ObservationResult.SUCCESS).copy(eventType = "CHILD_RESULT_CONSUMED",
            correlation = ObservationCorrelation(runId = "run-1", taskId = "root", generation = 1,
                transactionId = "child"), attributes = mapOf("fault_boundary" to "TRANSACTION_ENDED",
                "child_result_status" to "COMPLETED"))) as ObservationSubmission.Accepted
        assertNull(boundary.association.join().incidentId)
        val ordinary = (1..20).map { index ->
            observation.submit(fact("ocr.host", ObservationCyclePhase.STEP, ObservationResult.SUCCESS)
                .copy(message = "normal after fault $index")) as ObservationSubmission.Accepted
        }
        val bytes = "post fault attachment".toByteArray()
        val attachment = ObservationAttachment("sample", "sample.bin", "application/octet-stream", bytes.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
            AttachmentAvailability.AVAILABLE)
        val payload = observation.submit(fact("ocr.host", ObservationCyclePhase.STEP, ObservationResult.SUCCESS)
            .copy(attachments = listOf(attachment), attachmentContents = mapOf("sample" to bytes))) as ObservationSubmission.Accepted
        val late = observation.submit(fact("ai.generation", ObservationCyclePhase.STEP, ObservationResult.UNKNOWN)
            .copy(eventType = "PAGE_FAULT_SCENE",
                correlation = ObservationCorrelation(runId = "run-1", taskId = "root", generation = 1,
                    transactionId = "child", parentEventId = fault.eventId),
                attachments = listOf(ObservationAttachment("screenshot", "screenshot.jpg", "image/jpeg", 0,
                    availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "PLATFORM_ERROR")))) as ObservationSubmission.Accepted
        assertNull(late.association.join().incidentId)
        val complete = observation.submit(fact("runtime.foundation", ObservationCyclePhase.COMPLETE,
            ObservationResult.SUCCESS)) as ObservationSubmission.Accepted
        assertTrue((ordinary + payload + complete).all { it.association.join().incidentId == null })
        observation.close()
        assertTrue(observation.awaitTermination())
        val session = File(root, "sessions").listFiles()!!.single()
        val files = partFiles(root, session.name)
        assertTrue(files.any { it.name.substringAfter("--").startsWith("frozen-") })
        assertFalse(files.any { it.name.substringAfter("--").startsWith("done-") })
        val important = files.filter { it.name.substringAfter("--").startsWith("important-") }
            .flatMap { it.readLines().map(ObservationCodec::decode) }
        assertTrue(important.any { it.eventId == recovery.eventId })
        val ended = important.single { it.eventType == "incident.scope_ended" }
        assertEquals("TRANSACTION_COMPLETED", ended.incident?.finishReason)
        assertEquals(boundary.eventId, ended.correlation.parentEventId)
        val archiveEvents = files.filter { it.parentFile.parentFile.name == "incidents" }
            .flatMap { it.readLines().map(ObservationCodec::decode) }
        assertTrue(archiveEvents.any { it.eventId == boundary.eventId })
        val lateEvent = archiveEvents.single { it.eventId == late.eventId }
        assertEquals(fault.association.join().incidentId, lateEvent.incident?.incidentId)
        assertEquals(ObservationIncidentState.ENDED, lateEvent.incident?.state)
        assertEquals("TRANSACTION_COMPLETED", lateEvent.incident?.finishReason)
        val normalEvents = files.filter { it.parentFile.name == "normal" }
            .flatMap { it.readLines().map(ObservationCodec::decode) }
        val normalIds = (ordinary + unrelated + payload + complete).map { it.eventId }.toSet()
        assertTrue(normalEvents.map { it.eventId }.containsAll(normalIds))
        assertTrue(archiveEvents.none { it.eventId in normalIds })
        val storedPayload = normalEvents.single { it.eventId == payload.eventId }
        assertArrayEquals(bytes, ObservationStore(root).readAttachment(storedPayload, "sample"))
        assertEquals("INCOMPLETE", normalEvents.single { it.eventId == complete.eventId }.attributes["obs_cycle_commit"])
        root.deleteRecursively()
    }

    @Test fun scopedProducerFactsShareOneCompletedRoundWithoutAbsorbingUnscopedOrLateEvents() {
        val root = Files.createTempDirectory("obs-complete-evidence").toFile()
        val observation = Observation(root, FakeClock())
        val id = "root-round"
        fun submit(component: String, phase: ObservationCyclePhase, round: String = id) {
            assertTrue(observation.submit(record().copy(component = component,
                correlation = ObservationCorrelation(runId = "run-1", taskId = round, generation = 1),
                cycle = ObservationCycle("private-messages", round, phase))).isAccepted())
        }
        submit("runtime.foundation", ObservationCyclePhase.START)
        for (module in listOf("conversation.storage", "ocr.host", "ai.generation", "message.transaction"))
            submit(module, ObservationCyclePhase.STEP)
        assertTrue(observation.submit(record().copy(component = "ocr.management")).isAccepted())
        submit("runtime.foundation", ObservationCyclePhase.COMPLETE)
        submit("ocr.late", ObservationCyclePhase.STEP)
        observation.close()
        assertTrue(observation.awaitTermination())
        val session = File(root, "sessions").listFiles()!!.single()
        val sample = partFiles(root, session.name).single { it.name.substringAfter("--").startsWith("done-") }.readLines().map(ObservationCodec::decode)
        assertEquals(listOf("runtime.foundation", "conversation.storage", "ocr.host", "ai.generation", "message.transaction", "runtime.foundation"), sample.map { it.component })
        assertTrue(sample.all { it.attributes["obs_cycle_id"] == id })
        assertEquals("VALID", sample.last().attributes["obs_cycle_commit"])
        root.deleteRecursively()
    }

    @Test fun importantEvidenceRollsAndRetainsNewestAttachments() {
        val root = Files.createTempDirectory("obs-important-roll").toFile()
        val store = ObservationStore(root)
        val session = UUID.randomUUID().toString()
        store.openSession(session)
        val bytes = ByteArray(2 * 1024 * 1024) { 7 }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val attachment = ObservationAttachment("scene", "scene.bin", "application/octet-stream", bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
        val saved = (1L..9L).map { sequence ->
            val event = ObservationEvent(1, UUID.randomUUID().toString(), session, sequence, 100, sequence,
                ObservationLevel.ERROR, "runtime", "fault", ObservationResult.FAILURE, null, "", ObservationCorrelation(), null,
                emptyMap(), null, ObservationIncident(UUID.randomUUID().toString(), "a".repeat(64),
                    ObservationFailureClass.UNKNOWN, "fault", firstSequence = sequence, lastSequence = sequence,
                    firstWallTimeMillis = 100 + sequence), null, listOf(attachment))
            val persisted = store.persistAttachments(event, mapOf("scene" to bytes))
            assertEquals(AttachmentAvailability.AVAILABLE, persisted.attachments.single().availability)
            assertTrue(store.append(persisted, false) is ObservationStore.AppendResult.Written)
            persisted
        }
        assertNull(store.readAttachment(saved.first(), "scene"))
        assertArrayEquals(bytes, store.readAttachment(saved.last(), "scene"))
        assertTrue(store.retentionLosses().first > 0)
        val directory = File(root, "incidents")
        assertTrue(directory.walkTopDown().filter { it.isFile }.sumOf { it.length() } <= 16L * 1024 * 1024 + 4096)
        store.sealSession()
        root.deleteRecursively()
    }

    @Test fun faultCapacityPreservesFirstAndLatestSceneWithExplicitIntermediateRetirement() {
        val root = Files.createTempDirectory("obs-same-incident-capacity").toFile()
        try {
            val store = ObservationStore(root)
            val session = UUID.randomUUID().toString()
            store.openSession(session)
            val owner = ObservationIncident(UUID.randomUUID().toString(), "a".repeat(64),
                ObservationFailureClass.UNKNOWN, "PAGE_FAULT", firstSequence = 1,
                firstWallTimeMillis = 1_700_000_000_000L)
            val saved = (1L..5L).map { sequence ->
                val bytes = ByteArray(4 * 1024 * 1024) { sequence.toByte() }
                val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it) }
                val item = ObservationAttachment("screenshot", "screenshot.jpg", "image/jpeg",
                    bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
                val event = ObservationEvent(1, UUID.randomUUID().toString(), session, sequence,
                    1_700_000_000_000L + sequence, sequence, ObservationLevel.INFO, "runtime.foundation",
                    "PAGE_FAULT_SCENE", ObservationResult.SUCCESS, null, "", ObservationCorrelation(),
                    null, mapOf("scene_part" to "SCREENSHOT"), null,
                    owner.copy(lastSequence = sequence), null, listOf(item))
                val persisted = store.persistAttachments(event, mapOf("screenshot" to bytes))
                assertEquals(AttachmentAvailability.AVAILABLE, persisted.attachments.single().availability)
                assertTrue(store.append(persisted, false) is ObservationStore.AppendResult.Written)
                persisted
            }
            val retained = retainedEvents(File(root, "sessions/$session"))
            assertEquals(saved.map { it.eventId }, retained.map { it.eventId })
            assertNotNull(store.readAttachment(saved.first(), "screenshot"))
            assertNotNull(store.readAttachment(saved.last(), "screenshot"))
            assertEquals(2L, store.additionalRetentionCounts().second)
            assertEquals(0L, store.retentionLosses().first)
            val retired = retained.filter { it.attachments.single().missingReason == "SCENE_RETENTION_LIMIT" }
            assertEquals(2, retired.size)
            for (event in retired) {
                assertEquals(ObservationCaptureState.PARTIAL, event.incident?.captureState)
                assertEquals(ObservationResult.SUCCESS, event.result)
                assertEquals(saved.single { it.eventId == event.eventId }.attachments.single().sha256,
                    event.attachments.single().sha256)
                assertNull(store.readAttachment(event, "screenshot"))
            }
            assertTrue(File(root, "incidents").walkTopDown().filter { it.isFile }.sumOf { it.length() }
                <= 16L * 1024 * 1024 + 4096)
            store.sealSession()
        } finally { root.deleteRecursively() }
    }

    @Test fun faultCapacityPrefersClosedArchivesBeforeOlderOpenArchive() {
        val root = Files.createTempDirectory("obs-active-incident-capacity").toFile()
        try {
            val store = ObservationStore(root)
            val session = UUID.randomUUID().toString()
            store.openSession(session)
            val saved = (1L..4L).map { sequence ->
                val bytes = ByteArray(4 * 1024 * 1024) { sequence.toByte() }
                val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it) }
                val owner = ObservationIncident(UUID.randomUUID().toString(), "a".repeat(64),
                    ObservationFailureClass.UNKNOWN, "PAGE_FAULT",
                    state = if (sequence == 2L) ObservationIncidentState.ENDED else ObservationIncidentState.OPEN,
                    firstSequence = sequence, lastSequence = sequence,
                    finishReason = if (sequence == 2L) "SOURCE_RECOVERED" else null,
                    firstWallTimeMillis = 1_700_000_000_000L + sequence)
                val item = ObservationAttachment("sample", "sample.bin", "application/octet-stream",
                    bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
                val event = ObservationEvent(1, UUID.randomUUID().toString(), session, sequence,
                    1_700_000_000_000L + sequence, sequence, ObservationLevel.WARN, "runtime.foundation",
                    "fault", ObservationResult.FAILURE, null, "", ObservationCorrelation(), null,
                    emptyMap(), null, owner, null, listOf(item))
                val persisted = store.persistAttachments(event, mapOf("sample" to bytes))
                assertEquals(AttachmentAvailability.AVAILABLE, persisted.attachments.single().availability)
                assertTrue(store.append(persisted, false) is ObservationStore.AppendResult.Written)
                persisted
            }
            assertNotNull(store.readAttachment(saved[0], "sample"))
            assertNull(store.readAttachment(saved[1], "sample"))
            assertNotNull(store.readAttachment(saved[2], "sample"))
            assertNotNull(store.readAttachment(saved[3], "sample"))
            assertEquals(1L, store.retentionLosses().first)
            store.sealSession()
        } finally { root.deleteRecursively() }
    }

    @Test fun exportIncludesVerifiedAttachmentPayloadAndMarksDamagedReference() {
        val root = Files.createTempDirectory("obs-export-attachment").toFile()
        val source = Observation(root, FakeClock())
        val bytes = "verified diagnostic".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val item = ObservationAttachment("sample", "evidence.txt", "text/plain", bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
        repeat(2) {
            assertTrue(source.submit(record().copy(attachments = listOf(item),
                attachmentContents = mapOf("sample" to bytes))).isAccepted())
        }
        source.close()
        assertTrue(source.awaitTermination())
        val events = source.recent()
        val session = File(root, "sessions/${events.first().processSessionId}")
        val damagedKey = MessageDigest.getInstance("SHA-256")
            .digest("${events.last().eventId}:sample".toByteArray()).joinToString("") { "%02x".format(it) }
        assertTrue(File(root, "incidents").listFiles().orEmpty().isEmpty())
        val damaged = File(root, "normal").walkTopDown().single { it.isFile && it.name == "attachment-$damagedKey.bin" }
        damaged.writeBytes(ByteArray(bytes.size))
        val reader = Observation(root, FakeClock())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (reader.recoveryReport().isEmpty() && System.nanoTime() < deadline) Thread.sleep(5)
        val done = CountDownLatch(1)
        val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
        reader.export { result.set(it); done.countDown() }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(ObservationExportStatus.SUCCESS, result.get().status)
        val archive = result.get().file!!
        ZipFile(archive).use { zip ->
            val names = zip.entries().toList().map { it.name }
            val payload = names.single { it.startsWith("normal/") && it.contains("/attachments/") && it.endsWith(".bin") }
            assertArrayEquals(bytes, zip.getInputStream(zip.getEntry(payload)).readBytes())
            val exported = archiveLines(zip).map(ObservationCodec::decode)
            assertFalse(names.any { it.endsWith("attachments/index.jsonl") })
            assertEquals(payload, exported.first().attachments.single().path)
            assertNull(exported.last().attachments.single().path)
            assertEquals(AttachmentAvailability.AVAILABLE, exported.first().attachments.single().availability)
            assertEquals(AttachmentAvailability.CORRUPT, exported.last().attachments.single().availability)
            val manifest = zip.getInputStream(zip.getEntry("manifest.json")).bufferedReader().readText()
            assertTrue(manifest.contains(payload) && manifest.contains(hash) && manifest.contains("\"unavailableAttachments\":1"))
        }
        assertFalse(result.get().confirmSaved()) // the corrupt available attachment was not exported
        assertTrue(archive.delete())
        reader.close()
        assertTrue(reader.awaitTermination())
        assertTrue(retainedEvents(session).isNotEmpty())
        root.deleteRecursively()
    }

    @Test fun fullSizeSceneAttachmentsSurviveQueueStorageRestartAndExport() {
        val root = Files.createTempDirectory("obs-large-scene").toFile()
        val nodes = ByteArray(4 * 1024 * 1024) { 3 }
        val screenshot = ByteArray(2 * 1024 * 1024) { 7 }
        val contents = linkedMapOf("node-tree" to nodes, "screenshot" to screenshot)
        fun attachment(id: String, bytes: ByteArray) = ObservationAttachment(
            id, "$id.bin", "application/octet-stream", bytes.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
            AttachmentAvailability.AVAILABLE)
        val scene = record().copy(eventType = "PAGE_FAULT_SCENE",
            attachments = contents.map { (id, bytes) -> attachment(id, bytes) }, attachmentContents = contents)
        assertEquals(Observation.MAX_ATTACHMENT_BYTES, contents.values.sumOf { it.size.toLong() })
        val excess = byteArrayOf(1)
        assertEquals(ObservationRejectReason.INVALID_INPUT, ObservationCodec.validate(scene.copy(
            attachments = scene.attachments + attachment("excess", excess),
            attachmentContents = contents + ("excess" to excess)), submitting = true))
        assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
            ObservationCodec.validate(scene.copy(nonSensitiveContentConfirmed = false), submitting = true))
        val source = Observation(root, FakeClock())
        try {
            assertTrue(source.submit(scene).isAccepted())
        } finally {
            source.close()
            assertTrue(source.awaitTermination())
        }
        val saved = source.recent().single { it.eventType == "PAGE_FAULT_SCENE" }
        assertTrue(File(root, "incidents").listFiles().orEmpty().isEmpty())
        val store = ObservationStore(root)
        contents.forEach { (id, bytes) ->
            assertArrayEquals(bytes, store.readAttachment(saved, id))
        }
        val reader = Observation(root, FakeClock())
        try {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (reader.recoveryReport().isEmpty() && System.nanoTime() < deadline) Thread.sleep(5)
            val done = CountDownLatch(1)
            val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            reader.export { result.set(it); done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(ObservationExportStatus.SUCCESS, result.get().status)
            val archive = checkNotNull(result.get().file)
            ZipFile(archive).use { zip ->
                val exported = archiveLines(zip).map(ObservationCodec::decode).single { it.eventId == saved.eventId }
                exported.attachments.forEach { item ->
                    assertEquals(AttachmentAvailability.AVAILABLE, item.availability)
                    assertArrayEquals(contents.getValue(item.attachmentId),
                        zip.getInputStream(zip.getEntry(checkNotNull(item.path))).use { it.readBytes() })
                }
                assertEquals(2, exported.attachments.size)
            }
            assertTrue(archive.delete())
        } finally {
            reader.close()
            assertTrue(reader.awaitTermination())
            root.deleteRecursively()
        }
    }

    @Test fun snapshotLengthAndAttachmentRetentionSurviveConcurrentAppendsAndHistoryPressure() {
        val root = Files.createTempDirectory("obs-export-snapshot").toFile()
        val source = Observation(root, FakeClock())
        assertTrue(source.submit(record("initial")).isAccepted())
        source.close()
        assertTrue(source.awaitTermination())
        val first = source.recent().single()
        val store = ObservationStore(root)
        val nextId = UUID.randomUUID().toString()
        store.openSession(nextId)
        val current = first.copy(eventId = UUID.randomUUID().toString(), processSessionId = nextId, sequence = 1)
        assertTrue(store.append(current, normal = true) is ObservationStore.AppendResult.Written)
        val snapshots = store.snapshotSessions()
        try {
            val active = snapshots.single { it.sessionId == nextId }
            assertFalse(active.sealed)
            assertTrue(store.append(current.copy(eventId = UUID.randomUUID().toString(), sequence = 2), normal = true)
                is ObservationStore.AppendResult.Written)
            assertEquals(listOf(current), active.records().map { it.event }.toList())
            assertTrue(partFiles(root, nextId).sumOf { it.length() } > active.byteLimit)
            repeat(24) {
                val directory = File(root, "sessions/${UUID.randomUUID()}").apply { mkdirs() }
                File(directory, "session.sealed").writeText("sealed\n")
            }
            store.sealSession()
            assertTrue(retainedEvents(File(root, "sessions/${first.processSessionId}")).isNotEmpty())
        } finally {
            snapshots.forEach { it.close() }
            root.deleteRecursively()
        }
    }

    @Test fun independentFaultArchivesUseFirstOccurrenceTimeAndSurviveProcessRestart() {
        val root = Files.createTempDirectory("obs-fault-archive").toFile()
        val wall = 1_700_000_000_123L
        val scope = ObservationCorrelation(runId = "run-1", taskId = "task-1", transactionId = "transaction-1")
        val firstSession = UUID.randomUUID().toString()
        val secondSession = UUID.randomUUID().toString()
        fun write(id: String, incidentId: String, repeated: Boolean) {
            val store = ObservationStore(root)
            store.openSession(id)
            val trigger = ObservationEvent(1, UUID.randomUUID().toString(), id, 1, wall, 1, ObservationLevel.ERROR,
                "ai.generation", "MODEL_ATTEMPT", ObservationResult.FAILURE, "TRANSPORT", "", scope, "generate",
                emptyMap(), null, ObservationIncident(incidentId, "a".repeat(64), ObservationFailureClass.UNKNOWN, "generate",
                    firstSequence = 1, firstWallTimeMillis = wall), null, emptyList())
            assertTrue(store.append(store.prepareCycle(trigger), false) is ObservationStore.AppendResult.Written)
            if (repeated) {
                val followup = trigger.copy(eventId = UUID.randomUUID().toString(), sequence = 2,
                    wallTimeMillis = wall + 5000, incident = trigger.incident!!.copy(occurrenceCount = 2))
                assertTrue(store.append(store.prepareCycle(followup), false) is ObservationStore.AppendResult.Written)
            }
            store.sealSession()
        }
        write(firstSession, UUID.randomUUID().toString(), true)
        write(secondSession, UUID.randomUUID().toString(), false)
        val expected = "incident_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss_SSS", java.util.Locale.ROOT)
            .format(java.util.Date(wall))
        val archives = File(root, "incidents").listFiles()!!.sortedBy { it.name }
        assertEquals(listOf(expected, "${expected}_1"), archives.map { it.name })
        assertEquals(2, retainedEvents(File(root, "sessions/$firstSession")).size)
        assertEquals(1, retainedEvents(File(root, "sessions/$secondSession")).size)
        assertTrue(File(root, "normal").listFiles().orEmpty().isEmpty())
        val observation = Observation(root, FakeClock())
        assertTrue(observation.submit(record("cancelled", ObservationLevel.WARN).copy(
            result = ObservationResult.CANCELLED,
            exception = ObservationException.capture(java.util.concurrent.CancellationException(), "test",
                failureClass = ObservationFailureClass.CANCELLED))).isAccepted())
        observation.close()
        assertTrue(observation.awaitTermination())
        assertEquals(2, File(root, "incidents").listFiles()!!.size)
        assertEquals(1, File(root, "normal").listFiles()!!.count { it.name.endsWith(".jsonl") })
        assertEquals("freedom-observation_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT)
            .format(java.util.Date(wall)) + ".zip", Observation.exportFileName(wall))
        root.deleteRecursively()
    }

    @Test fun transientQueryFactsRemainInNormalPoolWithoutCreatingIncidents() {
        val root = Files.createTempDirectory("obs-transient-query").toFile()
        val observation = Observation(root, FakeClock())
        for (reason in listOf("BUSY", "STALE", "NOT_TARGET", "NO_WINDOW", "WINDOW_PACKAGE_UNKNOWN")) {
            assertTrue(observation.submit(record("query rejected", ObservationLevel.WARN).copy(
                component = "accessibility.foundation", eventType = "QUERY_REJECTED", reason = reason,
                result = ObservationResult.UNKNOWN)).isAccepted())
        }
        assertEquals(5, observation.recent().size)
        assertTrue(observation.recent().all { it.incident == null && it.result == ObservationResult.UNKNOWN })
        val ordinaryFailure = record("ordinary failed", ObservationLevel.ERROR).copy(
            result = ObservationResult.FAILURE,
            exception = ObservationException.capture(IllegalStateException("ignored"), "test"))
        val calls = AtomicLong(0)
        val request = ObservationFaultRequest(System.nanoTime()) {
            calls.incrementAndGet()
            ObservationFaultScene(nodeReason = "BUSY", screenshotReason = "BUSY")
        }
        val failed = observation.submit(ordinaryFailure, request) as ObservationSubmission.Accepted
        assertNull(failed.association.join().incidentId)
        assertFalse(failed.association.join().captureScene)
        val unknown = observation.submit(record("ordinary unknown", ObservationLevel.ERROR)
            .copy(result = ObservationResult.UNKNOWN)) as ObservationSubmission.Accepted
        assertNull(unknown.association.join().incidentId)
        assertEquals(0L, calls.get())
        observation.close()
        assertTrue(observation.awaitTermination())
        assertTrue(File(root, "incidents").listFiles().orEmpty().isEmpty())
        assertEquals(7, observation.recent().size)
        assertTrue(observation.recent().all { it.incident == null })
        assertTrue(observation.recent().any { it.result == ObservationResult.FAILURE && it.exception != null })
        root.deleteRecursively()
    }

    @Test fun obs07DeclaredFaultReasonsUseExistingIncidentSceneAndExportContract() {
        // These are detached source-contract fixtures, not synthetic production faults.
        // Producer tests exercise the corresponding runtime/transaction feedback.
        val cases = listOf(
            "PAGE_UNAVAILABLE" to "PLATFORM_ERROR",
            "PAGE_UNAVAILABLE" to "QUERY_SLOT_BLOCKED_AFTER_DEADLINE",
            "ACTION_GUARD_DENIED" to "FIRST_QUERY_SLOT_BLOCKED_AFTER_DEADLINE",
            "PAGE_FAULT" to "EDITOR_QUERY_SLOT_BLOCKED_AFTER_DEADLINE",
            "ACTION_RESULT" to "visualization_timeout",
            "ACTION_RESULT" to "visualization_failed",
            "CALLBACK_FAILED" to "ADMISSION_CALLBACK_FAILED",
            "CALLBACK_FAILED" to "ROUND_OUTCOME_CALLBACK_FAILED",
            "CALLBACK_FAILED" to "ACTION_CHANNEL_RELEASE_CONSUMER",
            "PAGE_FAULT" to "PROFILE_ENTRY_NO_PROGRESS",
            "PAGE_FAULT" to "RETURN_NO_PROGRESS",
            "PAGE_FAULT" to "SCROLL_NO_PROGRESS",
            "PAGE_FAULT" to "DYNAMIC_COMMENT_ENTRY_NO_PROGRESS"
        )
        for ((kind, reason) in cases) {
            val dir = Files.createTempDirectory("obs07-scene-contract").toFile()
            val observation = Observation(dir, FakeClock())
            try {
                val nodes = AtomicLong()
                val screenshots = AtomicLong()
                observation.installSceneSource(nodeReader = { _, _ ->
                    nodes.incrementAndGet()
                    ObservationFaultScene(nodeReason = "BUSY")
                }) { _, _ ->
                    error("The original fault supplies the screenshot reader")
                }
                val owner = ObservationCorrelation(runId = "run-1", generation = 1,
                    taskId = "task-1", transactionId = "leaf-1",
                    actionId = "action-1".takeIf { kind in setOf("ACTION_RESULT", "ACTION_GUARD_DENIED") })
                val ordinary = ObservationRecord(ObservationLevel.WARN, "runtime.foundation", "PAGE_UNAVAILABLE",
                    ObservationResult.UNKNOWN, reason = "BUSY", correlation = owner,
                    nonSensitiveContentConfirmed = true)
                val busy = observation.submit(ordinary) as ObservationSubmission.Accepted
                assertNull(busy.association.get(5, TimeUnit.SECONDS).incidentId)
                assertEquals(0L, nodes.get())
                assertEquals(0L, screenshots.get())
                val stage = when (reason) {
                    "PLATFORM_ERROR" -> "PLATFORM_CALL".takeIf { kind == "PAGE_UNAVAILABLE" }
                    "QUERY_SLOT_BLOCKED_AFTER_DEADLINE" -> "TIMED_OUT_SLOT_OCCUPIED"
                    else -> null
                }
                val readBoundary = "INITIAL_WINDOW".takeIf { stage != null }
                val actual = observation.submit(ordinary.copy(eventType = kind, reason = reason,
                    stage = stage, attributes = readBoundary?.let { mapOf("page_read_boundary" to it) }.orEmpty(),
                    result = ObservationResult.FAILURE, faultClass = ObservationFailureClass.UNKNOWN),
                    ObservationFaultRequest(System.nanoTime()) {
                        screenshots.incrementAndGet()
                        ObservationFaultScene(screenshotReason = "PLATFORM_ERROR")
                    }) as ObservationSubmission.Accepted
                val incident = requireNotNull(actual.association.get(5, TimeUnit.SECONDS).incidentId)
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                fun scenes() = observation.recent().filter {
                    it.eventType == "PAGE_FAULT_SCENE" && it.correlation.parentEventId == actual.eventId
                }
                while (scenes().size < 2 && System.nanoTime() < deadline) Thread.sleep(10)
                val parts = scenes()
                assertEquals(reason, 2, parts.size)
                assertEquals(1L, nodes.get())
                assertEquals(1L, screenshots.get())
                assertTrue(parts.all { it.incident?.incidentId == incident })
                assertEquals("BUSY", parts.single { it.attributes["scene_part"] == "NODES" }
                    .attachments.single { it.attachmentId == "node-tree" }.missingReason)
                assertEquals("PLATFORM_ERROR", parts.single { it.attributes["scene_part"] == "SCREENSHOT" }
                    .attachments.single { it.attachmentId == "screenshot" }.missingReason)
                // Drain the actual producer and reopen the existing store for verified export.
                observation.close()
                assertTrue(observation.awaitTermination())
                val reader = Observation(dir, FakeClock())
                try {
                    val done = CountDownLatch(1)
                    val exported = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
                    reader.export { exported.set(it); done.countDown() }
                    assertTrue(done.await(5, TimeUnit.SECONDS))
                    assertEquals(ObservationExportStatus.SUCCESS, exported.get().status)
                    ZipFile(requireNotNull(exported.get().file)).use { zip ->
                        val events = archiveLines(zip).map(ObservationCodec::decode)
                        val fault = events.single { it.eventId == actual.eventId }
                        assertEquals(reason, fault.reason)
                        assertEquals(stage, fault.stage)
                        assertEquals(readBoundary, fault.attributes["page_read_boundary"])
                        assertEquals(ObservationNature.FAULT, fault.nature)
                        assertEquals(incident, fault.incident?.incidentId)
                        assertEquals(2, events.count { it.eventType == "PAGE_FAULT_SCENE" &&
                            it.correlation.parentEventId == actual.eventId && it.incident?.incidentId == incident })
                        assertTrue(events.any { it.eventId == busy.eventId && it.incident == null })
                    }
                } finally {
                    reader.close()
                    assertTrue("Export reader did not terminate before directory cleanup", reader.awaitTermination())
                }
            } finally {
                observation.close()
                observation.awaitTermination()
                dir.deleteRecursively()
            }
        }
    }

    @Test fun guardCauseAndUndispatchedResultAggregateWithinExactFaultScope() {
        val root = Files.createTempDirectory("obs-guard-scope").toFile()
        Observation(root, FakeClock(), startWorker = false).use { observation ->
            val base = ObservationCorrelation(runId = "run-1", taskId = "task-1", transactionId = "transaction-1",
                actionId = "action-1", generation = 1, windowIdentity = "window-99", pageIdentity = "page-12",
                requestId = "guard-scope")
            val failure = record("guard", ObservationLevel.WARN).copy(component = "runtime.foundation",
                eventType = "ACTION_GUARD_DENIED", result = ObservationResult.FAILURE, reason = "NOT_TARGET",
                faultClass = ObservationFailureClass.UNKNOWN,
                correlation = base, attributes = mapOf("scene_state" to "REQUESTED", "window_revision" to "31",
                    "connection_generation" to "1", "configuration_generation" to "1",
                    "fault_series" to "SOURCE_CONFIRMED_CONTINUITY"),
                exception = ObservationException("runtime.page_fault", "NOT_TARGET", ObservationFailureClass.UNKNOWN,
                    "ACTION_GUARD_DENIED"))
            var incidentId: String? = null
            repeat(4) { index ->
                val correlation = base.copy(actionId = "action-${index + 1}", pageIdentity = "page-${index + 12}")
                val guard = observation.submit(failure.copy(correlation = correlation)) as ObservationSubmission.Accepted
                if (index == 0) incidentId = guard.association.join().incidentId
                assertNotNull(incidentId)
                assertEquals(incidentId, guard.association.join().incidentId)
                assertEquals(index < 2, guard.association.join().captureScene)
                val outcome = observation.submit(failure.copy(eventType = "ACTION_RESULT", reason = "NOT_DISPATCHED",
                    correlation = correlation.copy(requestId = "result-scope", parentEventId = guard.eventId),
                    faultClass = null,
                    exception = ObservationException("runtime.page_fault", "NOT_DISPATCHED",
                        ObservationFailureClass.UNKNOWN, "ACTION_RESULT"))) as ObservationSubmission.Accepted
                assertEquals(incidentId, outcome.association.join().incidentId)
                assertEquals(guard.eventId, observation.recent().last().correlation.parentEventId)
                assertFalse(outcome.association.join().captureScene)
                assertEquals(index + 1, observation.recent().last().incident!!.occurrenceCount)
            }
            val changed = observation.submit(failure.copy(correlation = base.copy(actionId = "action-new"),
                attributes = failure.attributes + ("window_revision" to "32"))) as ObservationSubmission.Accepted
            assertEquals(incidentId, changed.association.join().incidentId)
            val withoutContinuity = failure.copy(attributes = failure.attributes - "fault_series")
            val firstIndependent = observation.submit(withoutContinuity) as ObservationSubmission.Accepted
            val secondIndependent = observation.submit(withoutContinuity.copy(
                correlation = base.copy(actionId = "independent-action"))) as ObservationSubmission.Accepted
            assertNotEquals(firstIndependent.association.join().incidentId, secondIndependent.association.join().incidentId)
            val other = observation.submit(failure.copy(correlation = base.copy(actionId = "action-other",
                taskId = "task-2", transactionId = "transaction-2"))) as ObservationSubmission.Accepted
            assertNotEquals(incidentId, other.association.join().incidentId)
            val unpaired = observation.submit(failure.copy(eventType = "ACTION_RESULT", reason = "NOT_DISPATCHED",
                correlation = base.copy(actionId = "action-unpaired", requestId = "result-scope"), faultClass = null,
                exception = ObservationException("runtime.page_fault", "NOT_DISPATCHED",
                    ObservationFailureClass.UNKNOWN, "ACTION_RESULT"))) as ObservationSubmission.Accepted
            assertNull(unpaired.association.join().incidentId)
            assertNull(observation.recent().last().correlation.parentEventId)
            val sameActionWithoutExplicitLink = observation.submit(failure.copy(
                eventType = "ACTION_RESULT", reason = "NOT_DISPATCHED", faultClass = null,
                correlation = base.copy(requestId = "ordinary-result"))) as ObservationSubmission.Accepted
            assertNull(sameActionWithoutExplicitLink.association.join().incidentId)
            assertNull(observation.recent().last().correlation.parentEventId)
        }
        root.deleteRecursively()
    }

    @Test fun repeatedFactsRetainExactCountsAndMaterialChangesUnderQueuePressure() {
        val root = Files.createTempDirectory("obs-repetition").toFile()
        Observation(root, FakeClock(), queueCapacity = 8, reservedCapacity = 8, startWorker = false).use { observation ->
            val scoped = record("same fact").copy(correlation = ObservationCorrelation(requestId = "request-1"))
            repeat(1000) { assertTrue(observation.submit(scoped).isAccepted()) }
            val normal = observation.recent().single()
            assertEquals(1000, normal.repeat!!.count)
            assertEquals(1L, normal.repeat!!.firstSequence)
            assertEquals(1000L, normal.sequence)
            assertEquals(normal, ObservationCodec.decode(ObservationCodec.encode(normal)))
            val failure = scoped.copy(result = ObservationResult.FAILURE, reason = "ERROR",
                faultClass = ObservationFailureClass.UNKNOWN)
            repeat(1000) { assertTrue(observation.submit(failure).isAccepted()) }
            val last = observation.recent().last()
            assertEquals(1000, last.incident!!.occurrenceCount)
            assertEquals(999, last.repeat!!.count)
            assertTrue(observation.recent().any { it.incident?.occurrenceCount == 1 })
            val changed = observation.submit(failure.copy(reason = "OTHER_ERROR")) as ObservationSubmission.Accepted
            assertNotEquals(last.incident!!.incidentId, changed.association.join().incidentId)
            val unrelated = observation.submit(failure.copy(correlation = ObservationCorrelation(requestId = "request-2"))) as ObservationSubmission.Accepted
            assertNotEquals(last.incident!!.incidentId, unrelated.association.join().incidentId)
            assertEquals(2002L, observation.stats().accepted)
            assertEquals(0L, observation.stats().queueDrops)
        }
        root.deleteRecursively()
    }

    @Test fun unknownSceneNodeRolesShareBytesWithoutSharingArchiveOwnership() {
        val root = Files.createTempDirectory("obs-unknown-shared-nodes").toFile()
        val session = UUID.randomUUID().toString()
        var store = ObservationStore(root)
        val bytes = """{"text":"same tree"}""".toByteArray()
        val image = byteArrayOf(4, 5, 6)
        val scope = ObservationCorrelation(runId = "run-1", generation = 1,
            taskId = "task-1", transactionId = "leaf-1", actionId = "action-1")
        fun attachment(id: String, content: ByteArray): ObservationAttachment {
            val screenshot = id == "screenshot"
            val hash = MessageDigest.getInstance("SHA-256").digest(content)
                .joinToString("") { "%02x".format(it) }
            return ObservationAttachment(id, if (screenshot) "screenshot.jpg" else "$id.json",
                if (screenshot) "image/jpeg" else "application/json",
                content.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
        }
        fun fact(sequence: Long, type: String, nature: ObservationNature, correlation: ObservationCorrelation,
                 attributes: Map<String, String> = emptyMap(), items: List<ObservationAttachment> = emptyList()) =
            ObservationEvent(ObservationCodec.SCHEMA_VERSION, UUID.randomUUID().toString(), session, sequence,
                1_700_000_000_000L + sequence, sequence, ObservationLevel.WARN,
                "runtime.foundation", type, ObservationResult.UNKNOWN, null, "", correlation, null,
                attributes, null, null, null, items, nature = nature)
        fun publish(event: ObservationEvent, contents: Map<String, ByteArray> = emptyMap()): ObservationEvent {
            val saved = store.persistAttachments(event, contents)
            val (prepared, prior) = store.prepareArchive(saved)
            assertTrue(store.append(prepared, normal = true, archivePrior = prior) is ObservationStore.AppendResult.Written)
            return prepared
        }
        fun sharedFiles() = root.walkTopDown().filter { it.isFile && it.name.startsWith("attachment-node-") }.toList()
        try {
            store.openSession(session)
            val trigger = publish(fact(1, "UNKNOWN_EVENT", ObservationNature.UNKNOWN, scope,
                mapOf("event_origin" to "UNKNOWN", "scene_state" to "REQUESTED")))
            val parent = scope.copy(parentEventId = trigger.eventId)
            val fields = mapOf("scene_state" to "FINISHED", "capture_trigger" to "UNKNOWN_EVENT",
                "capture_nature" to "UNKNOWN", "trigger_seq" to "seq1")
            val screen = publish(fact(2, "PAGE_PREPRESERVED_SCENE", ObservationNature.NORMAL, parent,
                fields + ("scene_part" to "SCREENSHOT"), listOf(attachment("prior-node-tree", bytes),
                    attachment("screenshot", image))), mapOf("prior-node-tree" to bytes, "screenshot" to image))
            val nodes = publish(fact(3, "PAGE_PREPRESERVED_SCENE", ObservationNature.NORMAL, parent,
                fields + ("scene_part" to "NODES"), listOf(attachment("node-tree", bytes))),
                mapOf("node-tree" to bytes))
            assertEquals(1, sharedFiles().size)
            assertEquals("unknown", sharedFiles().single().parentFile.name)
            assertArrayEquals(bytes, store.readAttachment(screen, "prior-node-tree"))
            assertArrayEquals(bytes, store.readAttachment(nodes, "node-tree"))
            assertArrayEquals(image, store.readAttachment(screen, "screenshot"))

            val exporter = com.freedom.observation.export.ObservationExporter(root, store)
            val exported = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            val done = CountDownLatch(1)
            exporter.start(com.freedom.observation.api.ObservationStats(3, 3, 0, 0, 0, 0, 0, 0, 0, 0, 0),
                emptyList(), store::purgeExported) { result ->
                exported.set(result)
                done.countDown()
            }
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(ObservationExportStatus.SUCCESS, exported.get().status)
            ZipFile(checkNotNull(exported.get().file)).use { zip ->
                val scenes = archiveLines(zip).map(ObservationCodec::decode)
                val prior = scenes.single { it.eventId == screen.eventId }
                val current = scenes.single { it.eventId == nodes.eventId }
                assertEquals(parent, prior.correlation)
                assertEquals(parent, current.correlation)
                assertNotEquals(prior.sequence, current.sequence)
                val path = checkNotNull(prior.attachments.single { it.attachmentId == "prior-node-tree" }.path)
                assertEquals(path, current.attachments.single().path)
                assertTrue(path.startsWith("unknown/attachments/node-tree-"))
                assertArrayEquals(bytes, zip.getInputStream(zip.getEntry(path)).use { it.readBytes() })
                assertEquals(2, zip.entries().toList().count { it.name.contains("/attachments/") })
            }
            assertTrue(checkNotNull(exported.get().file).delete())

            // A later confirmed fault may freeze one part, not its unrelated
            // sibling. The original rolling owner must retain its bytes.
            val incident = ObservationIncident(UUID.randomUUID().toString(), "a".repeat(64),
                ObservationFailureClass.UNKNOWN, "PAGE_FAULT", firstSequence = 4,
                firstWallTimeMillis = 1_700_000_000_004L, evidenceEventIds = listOf(screen.eventId))
            val fault = store.prepareCycle(fact(4, "PAGE_FAULT", ObservationNature.FAULT, scope)
                .copy(incident = incident, result = ObservationResult.FAILURE))
            assertTrue(store.append(fault, normal = false) is ObservationStore.AppendResult.Written)
            assertEquals(2, sharedFiles().size)
            assertArrayEquals(bytes, store.readAttachment(screen, "prior-node-tree"))
            assertArrayEquals(bytes, store.readAttachment(nodes, "node-tree"))
            assertArrayEquals(image, store.readAttachment(screen, "screenshot"))

            store.sealSession()
            store = ObservationStore(root)
            store.openSession(UUID.randomUUID().toString())
            assertEquals(2, sharedFiles().size)
            assertArrayEquals(bytes, store.readAttachment(screen, "prior-node-tree"))
            assertArrayEquals(bytes, store.readAttachment(nodes, "node-tree"))
            assertTrue(store.purgeExported(mapOf(session to ObservationStore.ExportCutoff(logSequence = 2))))
            assertEquals(1, sharedFiles().size)
            assertEquals("unknown", sharedFiles().single().parentFile.name)
            assertNull(store.readAttachment(screen, "prior-node-tree"))
            assertArrayEquals(bytes, store.readAttachment(nodes, "node-tree"))
            assertTrue(store.purgeExported(mapOf(session to ObservationStore.ExportCutoff(logSequence = 4))))
            assertTrue(sharedFiles().isEmpty())
        } finally {
            store.sealSession()
            root.deleteRecursively()
        }
    }

    @Test fun identicalIncidentSceneBytesAreSharedAndExportCleanupPreservesNewReferences() {
        val root = Files.createTempDirectory("obs-shared-scene").toFile()
        val store = ObservationStore(root)
        val session = UUID.randomUUID().toString()
        store.openSession(session)
        val bytes = byteArrayOf(1, 2, 3)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val attachment = ObservationAttachment("node-tree", "node-tree.json", "application/json",
            bytes.size.toLong(), hash, AttachmentAvailability.AVAILABLE)
        val incident = ObservationIncident(UUID.randomUUID().toString(), "a".repeat(64), ObservationFailureClass.UNKNOWN,
            "PAGE_FAULT", firstSequence = 1, firstWallTimeMillis = 1_700_000_000_000L)
        fun scene(sequence: Long, owner: ObservationIncident = incident): ObservationEvent {
            val event = ObservationEvent(1, UUID.randomUUID().toString(), session, sequence,
                1_700_000_000_000L, sequence, ObservationLevel.WARN, "runtime.foundation",
                "PAGE_FAULT_SCENE", ObservationResult.UNKNOWN, null, "", ObservationCorrelation(), null,
                emptyMap(), null, owner, null, listOf(attachment))
            val persisted = store.persistAttachments(event, mapOf("node-tree" to bytes))
            assertEquals(AttachmentAvailability.AVAILABLE, persisted.attachments.single().availability)
            assertTrue(store.append(persisted, false) is ObservationStore.AppendResult.Written)
            return persisted
        }
        val first = scene(1)
        val second = scene(2)
        fun payloadCount() = File(root, "incidents").walkTopDown().count { it.isFile && it.name.startsWith("attachment-") }
        assertEquals(1, payloadCount())
        assertArrayEquals(bytes, store.readAttachment(first, "node-tree"))
        assertArrayEquals(bytes, store.readAttachment(second, "node-tree"))
        val exporter = com.freedom.observation.export.ObservationExporter(root, store)
        val exported = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
        val done = CountDownLatch(1)
        exporter.start(com.freedom.observation.api.ObservationStats(2, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0),
            emptyList(), store::purgeExported) { result ->
            exported.set(result)
            done.countDown()
        }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(ObservationExportStatus.SUCCESS, exported.get().status)
        ZipFile(checkNotNull(exported.get().file)).use { zip ->
            val scenes = archiveLines(zip).map(ObservationCodec::decode)
            assertEquals(2, scenes.size)
            val paths = scenes.map { it.attachments.single().path }.distinct()
            assertEquals(1, paths.size)
            val path = checkNotNull(paths.single())
            assertArrayEquals(bytes, zip.getInputStream(zip.getEntry(path)).use { it.readBytes() })
            assertEquals(1, zip.entries().toList().count { it.name.contains("/attachments/") })
        }
        assertTrue(checkNotNull(exported.get().file).delete())
        assertTrue(store.purgeExported(mapOf(session to ObservationStore.ExportCutoff(logSequence = 1L, nodeSequence = 1L))))
        assertEquals(1, payloadCount())
        assertArrayEquals(bytes, store.readAttachment(second, "node-tree"))
        val independent = scene(3, incident.copy(incidentId = UUID.randomUUID().toString(), firstSequence = 3))
        assertEquals(2, payloadCount())
        assertTrue(store.purgeExported(mapOf(session to ObservationStore.ExportCutoff(logSequence = 2L, nodeSequence = 2L))))
        assertEquals(1, payloadCount())
        assertArrayEquals(bytes, store.readAttachment(independent, "node-tree"))
        assertTrue(store.purgeExported(mapOf(session to ObservationStore.ExportCutoff(logSequence = 3L, nodeSequence = 3L))))
        assertEquals(0, payloadCount())
        assertTrue(File(root, "incidents").listFiles().orEmpty().isEmpty())
        store.sealSession()
        root.deleteRecursively()
    }

    @Test fun sourceRecoveryAndTransactionEndCloseOnlyTheirOwnIncidentsAndLateEvidenceDoesNotReopen() {
        val root = Files.createTempDirectory("obs-independent-lifecycle").toFile()
        Observation(root, FakeClock(), startWorker = false).use { observation ->
            val scope = ObservationCorrelation(runId = "run-1", generation = 1,
                taskId = "root-1", transactionId = "child-1", windowIdentity = "window-3")
            val platform = mapOf("connection_generation" to "1", "configuration_generation" to "1")
            val failure = record("query failure", ObservationLevel.WARN).copy(
                component = "runtime.foundation", eventType = "PAGE_UNAVAILABLE",
                result = ObservationResult.FAILURE, reason = "PLATFORM_ERROR",
                faultClass = ObservationFailureClass.UNKNOWN, correlation = scope,
                attributes = platform + mapOf("fault_series" to "PAGE_SUPPLY",
                    "scene_state" to "REQUESTED", "window_revision" to "10"))
            fun submit(fact: ObservationRecord) = observation.submit(fact) as ObservationSubmission.Accepted
            val first = submit(failure)
            val repeated = submit(failure.copy(correlation = scope.copy(pageIdentity = "page-11"),
                attributes = failure.attributes + ("window_revision" to "11")))
            assertEquals(first.association.join().incidentId, repeated.association.join().incidentId)
            assertEquals(2, observation.recent().last().incident!!.occurrenceCount)
            val other = submit(failure.copy(correlation = scope.copy(transactionId = "child-2")))
            val business = submit(failure.copy(eventType = "PAGE_FAULT", reason = "SEND_NOT_CONFIRMED",
                attributes = platform, correlation = scope))
            assertNotEquals(first.association.join().incidentId, other.association.join().incidentId)
            assertNotEquals(first.association.join().incidentId, business.association.join().incidentId)
            val ordinary = record("page refreshed").copy(component = "runtime.foundation",
                eventType = "PAGE_AVAILABLE", correlation = scope, attributes = platform)
            submit(ordinary)
            assertTrue(observation.recent().none { it.eventType == "incident.scope_ended" })
            val recovered = ordinary.copy(attributes = platform + mapOf(
                "fault_series" to "PAGE_SUPPLY", "fault_boundary" to "SERIES_RECOVERED"))
            submit(recovered.copy(attributes = recovered.attributes + ("connection_generation" to "2")))
            assertTrue(observation.recent().none { it.eventType == "incident.scope_ended" })
            val boundary = submit(recovered)
            val ended = observation.recent().single { it.eventType == "incident.scope_ended" }
            assertEquals(first.association.join().incidentId, ended.incident!!.incidentId)
            assertEquals(ObservationIncidentState.ENDED, ended.incident.state)
            assertEquals("SOURCE_RECOVERED", ended.incident.finishReason)
            assertEquals(boundary.eventId, ended.correlation.parentEventId)
            val next = submit(failure)
            assertNotEquals(first.association.join().incidentId, next.association.join().incidentId)
            val late = submit(record("late capture", ObservationLevel.WARN).copy(
                component = "runtime.foundation", eventType = "PAGE_FAULT_SCENE",
                result = ObservationResult.UNKNOWN, correlation = scope.copy(parentEventId = first.eventId)))
            assertNull(late.association.join().incidentId)
            val lateEvent = observation.recent().last()
            assertEquals(first.association.join().incidentId, lateEvent.incident!!.incidentId)
            assertEquals(ObservationIncidentState.ENDED, lateEvent.incident.state)
            assertEquals("SOURCE_RECOVERED", lateEvent.incident.finishReason)
            submit(record("child ended").copy(component = "runtime.foundation", eventType = "CHILD_RESULT_CONSUMED",
                correlation = scope, result = ObservationResult.FAILURE,
                attributes = mapOf("fault_boundary" to "TRANSACTION_ENDED", "child_result_status" to "FAILED")))
            val terminals = observation.recent().filter { it.eventType == "incident.scope_ended" }
            assertEquals(setOf(first.association.join().incidentId, next.association.join().incidentId, business.association.join().incidentId), terminals.map { it.incident!!.incidentId }.toSet())
            assertTrue(terminals.filter { it.incident!!.incidentId != first.association.join().incidentId }
                .all { it.incident!!.finishReason == "TRANSACTION_FAILED" })
            assertFalse(terminals.any { it.incident!!.incidentId == other.association.join().incidentId })
            val round = submit(record("round ended").copy(correlation = scope.copy(transactionId = "root-tx"),
                cycle = ObservationCycle("private-messages", "root-1", ObservationCyclePhase.DEFERRED)))
            val last = observation.recent().last()
            assertEquals(other.association.join().incidentId, last.incident!!.incidentId)
            assertEquals("ROUND_DEFERRED", last.incident.finishReason)
            assertEquals(round.eventId, last.correlation.parentEventId)
        }
        root.deleteRecursively()
    }

    @Test fun sceneFailureAllowsRecaptureAndRoundEndLinksWithoutClaimingRecovery() {
        val root = Files.createTempDirectory("obs-fault-scene-link").toFile()
        Observation(root, FakeClock(), startWorker = false).use { observation ->
            val base = ObservationCorrelation(runId = "run-1", taskId = "task-1", transactionId = "transaction-1", generation = 1)
            val prior = observation.submit(record("before").copy(correlation = base)) as ObservationSubmission.Accepted
            val correlation = base.copy(requestId = "fault-scope-1")
            val failure = record("fault", ObservationLevel.WARN).copy(correlation = correlation,
                result = ObservationResult.FAILURE, faultClass = ObservationFailureClass.UNKNOWN,
                attributes = mapOf("scene_state" to "REQUESTED"),
                exception = ObservationException("runtime.page_fault", "PAGE_MATCH_UNCONFIRMED",
                    ObservationFailureClass.UNKNOWN, "PAGE_FAULT"))
            val fault = observation.submit(failure) as ObservationSubmission.Accepted
            val incidentId = requireNotNull(fault.association.join().incidentId)
            assertTrue(fault.association.join().captureScene)
            val result = record("scene", ObservationLevel.WARN).copy(correlation = correlation.copy(parentEventId = fault.eventId),
                result = ObservationResult.UNKNOWN,
                attachments = listOf(ObservationAttachment("screenshot", "screenshot.jpg", "image/jpeg", 0,
                    availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "STALE")))
            val accepted = observation.submit(result) as ObservationSubmission.Accepted
            val event = observation.recent().last()
            assertEquals(fault.eventId, event.correlation.parentEventId)
            assertEquals(incidentId, event.incident!!.incidentId)
            assertEquals(ObservationIncidentState.OPEN, event.incident.state)
            assertNull(event.incident.finishReason)
            assertEquals(ObservationCaptureState.PARTIAL, event.incident.captureState)
            assertEquals(listOf(prior.eventId, fault.eventId, accepted.eventId), event.incident.evidenceEventIds)
            assertEquals(ObservationResult.UNKNOWN, event.result)
            assertEquals(AttachmentAvailability.NOT_AVAILABLE, event.attachments.single().availability)
            assertEquals("STALE", event.attachments.single().missingReason)
            assertEquals(incidentId, accepted.association.join().incidentId)
            val repeat = observation.submit(failure) as ObservationSubmission.Accepted
            assertEquals(incidentId, repeat.association.join().incidentId)
            assertTrue(repeat.association.join().captureScene)
            assertEquals(2, observation.recent().last().incident!!.occurrenceCount)
            val recovery = observation.submit(record("recheck").copy(correlation = base)) as ObservationSubmission.Accepted
            assertEquals(incidentId, recovery.association.join().incidentId)
            val next = observation.submit(failure.copy(correlation = base.copy(requestId = "fault-scope-2"))) as ObservationSubmission.Accepted
            assertNotNull(next.association.join().incidentId)
            assertNotEquals(incidentId, next.association.join().incidentId)
            val boundary = observation.submit(record("round deferred").copy(correlation = base,
                cycle = ObservationCycle("private-messages", "task-1", ObservationCyclePhase.DEFERRED))) as ObservationSubmission.Accepted
            val endings = observation.recent().filter { it.eventType == "incident.round_ended" }
            assertEquals(setOf(incidentId, next.association.join().incidentId), endings.map { it.incident!!.incidentId }.toSet())
            assertTrue(endings.all { it.correlation.parentEventId == boundary.eventId &&
                it.incident?.finishReason == "ROUND_DEFERRED" })
            val later = observation.submit(failure) as ObservationSubmission.Accepted
            assertNotEquals(incidentId, later.association.join().incidentId)
        }
        root.deleteRecursively()
    }

    private fun partFiles(root: File, sessionId: String? = null): List<File> =
        listOf("normal", "unknown", "anomaly", "incidents").map { File(root, it) }.flatMap { directory ->
            directory.walkTopDown().filter { it.isFile && it.name.endsWith(".jsonl") &&
                (sessionId == null || it.name.startsWith("$sessionId--")) }.toList()
        }

    private fun retainedEvents(session: File): List<ObservationEvent> =
        partFiles(session.parentFile!!.parentFile!!, session.name)
            .flatMap { file -> file.readLines().map(ObservationCodec::decode) }.sortedBy { it.sequence }

    private fun archiveLines(zip: ZipFile): List<String> =
        zip.entries().toList().filter { it.name.endsWith("/events.jsonl") }.flatMap { entry ->
            zip.getInputStream(entry).bufferedReader().use { it.readLines() }
        }.sortedWith(compareBy<String> { ObservationCodec.decode(it).processSessionId }
            .thenBy { ObservationCodec.decode(it).sequence })

    private fun ObservationSubmission.isAccepted() = this is ObservationSubmission.Accepted
}
