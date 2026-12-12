package com.freedom.ui.ocr

import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.api.ObservationRejectReason
import com.freedom.observation.event.ObservationNature
import com.freedom.observation.event.ObservationResult
import com.freedom.ocr.OcrDiagnosticEvent
import com.freedom.ocr.OcrConnectionStatus
import com.freedom.ocr.OcrPluginFailureKind
import com.freedom.ocr.OcrLineResult
import com.freedom.ocr.OcrLifecycleState
import com.freedom.ocr.api.OcrPluginContract
import com.freedom.ocrObservationRecords
import com.freedom.ocr.api.OcrPerformanceDiagnostics
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.io.Closeable
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrPreviewScreensContractTest {
    @Test
    fun observationKeepsFailureCancellationAndIncompleteDiagnosticsDistinct() {
        assertEquals(ObservationResult.FAILURE, ocrObservationRecord(event("FAILED", "OCR_CLIENT_REQUEST_FINISHED")).result)
        assertEquals(ObservationResult.CANCELLED, ocrObservationRecord(event("INVALIDATED", "OCR_CLIENT_REQUEST_FINISHED")).result)
        assertEquals(ObservationResult.UNKNOWN, ocrObservationRecord(event("INFO", "OCR_CLIENT_REQUEST_STARTED")).result)
        val end = event("PLUGIN_END", "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END")
        assertEquals(ObservationResult.UNKNOWN, ocrObservationRecord(end.copy(droppedRecords = 1)).result)
        assertEquals(ObservationResult.SUCCESS, ocrObservationRecord(end.copy(droppedRecords = 0)).result)
        assertEquals(ObservationNature.NORMAL, ocrObservationRecord(event("INVALIDATED", "OCR_CLIENT_REQUEST_FINISHED")).nature)
        assertEquals(ObservationNature.NORMAL, ocrObservationRecord(event("INFO", "OCR_CLIENT_REQUEST_STARTED")).nature)
        assertEquals(ObservationNature.ANOMALY, ocrObservationRecord(end.copy(droppedRecords = 1, nature = "ANOMALY")).nature)
        assertEquals(ObservationNature.NORMAL, ocrObservationRecord(end.copy(droppedRecords = 0, nature = "NORMAL")).nature)
        val failed = event("FAILED", "OCR_CLIENT_REQUEST_FINISHED").copy(
            failureKind = OcrPluginFailureKind.BIND_REJECTED, nature = "ANOMALY")
        assertEquals(ObservationNature.ANOMALY, ocrObservationRecord(failed).nature)
        assertEquals(ObservationNature.FAULT, ocrObservationRecord(failed.copy(nature = "FAULT")).nature)
        val groups = ocrObservationRecords(failed.copy(performanceFields = (1..24).associate { "metric_$it" to "1" }))
        assertTrue(groups.size > 1)
        assertEquals(1, groups.count { it.nature == ObservationNature.ANOMALY })
    }

    @Test
    fun messageOcrEvidenceCorrelatesExactOriginatingPageWithoutAttributingManagementCalls() {
        val origin = ocrObservationRecord(event("SUCCESS", "OCR_CLIENT_REQUEST_FINISHED").copy(correlationId = "message-7-24-2"))
        assertEquals("run-7", origin.correlation.runId)
        assertEquals(7L, origin.correlation.generation)
        assertEquals("page-24", origin.correlation.pageIdentity)
        assertEquals("message-7-24-2", origin.correlation.traceId)
        assertEquals(null, origin.correlation.taskId)
        val root = "a".repeat(64)
        val scoped = event("SUCCESS", "OCR_CLIENT_REQUEST_FINISHED").copy(
            correlationId = "message-7-24-2", diagnosticScope = "private-messages/7/$root",
            performanceFields = mapOf("decodeMs" to "7", "recognitionMs" to "19"),
            hostFacts = (1..8).associate { "fact_$it" to it.toString() })
        val groups = ocrObservationRecords(scoped)
        assertTrue(groups.all { it.cycle?.id == root && it.correlation.taskId == root && it.attributes.size <= 11 })
        assertEquals("19", groups.flatMap { it.attributes.entries }.associate { it.key to it.value }["recognition_ms"])
        assertEquals("8", groups.flatMap { it.attributes.entries }.associate { it.key to it.value }["fact_8"])
        val mismatchedScope = event("SUCCESS", "OCR_CLIENT_REQUEST_FINISHED").copy(
            correlationId = "message-7-24-2", diagnosticScope = "private-messages/8/$root")
        val unscoped = ocrObservationRecord(mismatchedScope)
        assertEquals("run-7", unscoped.correlation.runId)
        assertEquals("page-24", unscoped.correlation.pageIdentity)
        assertNull(unscoped.correlation.taskId)
        assertNull(unscoped.cycle)
        val management = ocrObservationRecord(event("SUCCESS", "OCR_CLIENT_REQUEST_FINISHED"))
        assertEquals(null, management.correlation.runId)
        assertEquals(null, management.correlation.pageIdentity)
    }

    @Test
    fun completePerformanceFactsFitExistingObservationAndPreserveRequestIdentity() {
        val fields = OcrPerformanceDiagnostics.numericFields.associate { it.first to "7" } +
            mapOf("decodeMs" to "0", "detInputShape" to "[640,640]",
                "recInputShapes" to List(16) { "[48,320,3]" }.joinToString(",", "[", "]"),
                "perLineRecMs" to "UNAVAILABLE", "metricsCarrier" to "RESULT_EXTRAS")
        val source = event("INFO", "OCR_CLIENT_PLUGIN_TIMINGS").copy(
            performanceFields = fields, pluginRequestOffsetMs = 9020L
        )
        val records = ocrObservationRecords(source)
        assertTrue(records.size > 1)
        assertEquals(1, records.count { it.metric != null })
        assertEquals("ocr_reported_duration", records.first().metric?.name)
        assertEquals(57.0, requireNotNull(records.first().metric).value, 0.0)
        assertEquals("ms", records.first().metric?.unit)
        val attributes = records.flatMap { it.attributes.entries }.associate { it.key to it.value }
        assertEquals("0", attributes["decode_ms"])
        assertEquals("7", attributes["recognition_ms"])
        assertEquals("UNAVAILABLE", attributes["per_line_rec_ms"])
        assertEquals(fields["recInputShapes"], attributes.filterKeys { it.startsWith("rec_input_shapes_part_") }
            .entries.sortedBy { it.key.substringAfterLast('_').toInt() }.joinToString("") { it.value })
        val root = Files.createTempDirectory("ocr-performance-observation").toFile()
        val observation = isolatedObservation(root)
        try {
            records.forEach { record ->
                assertTrue(record.attributes.size <= 16)
                assertEquals(source.requestId, record.correlation.requestId)
                assertEquals(source.correlationId, record.correlation.traceId)
                assertEquals("9020", record.attributes["plugin_request_offset_ms"])
                assertEquals("57", record.attributes["elapsed_ms"])
                assertTrue(observation.submit(record) is com.freedom.observation.api.ObservationSubmission.Accepted)
            }
        } finally {
            observation.close()
            root.deleteRecursively()
        }
    }

    @Test
    fun imageSamplingKeepsDimensionsAndBitmapBudgetBounded() {
        val width = Int.MAX_VALUE
        val height = Int.MAX_VALUE
        val sample = ocrPreviewSampleSize(width, height)
        assertTrue(width.toDouble() / sample <= OcrPluginContract.MAX_IMAGE_DIMENSION)
        assertTrue(height.toDouble() / sample <= OcrPluginContract.MAX_IMAGE_DIMENSION)
        assertTrue(width.toDouble() / sample * (height.toDouble() / sample) * 4 <= MAX_PREVIEW_IMAGE_BYTES)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidImageBoundsAreRejectedBeforeDecode() {
        ocrPreviewSampleSize(0, 80)
    }

    @Test
    fun lateImageOrRecognitionResultCannotCrossUiGeneration() {
        assertTrue(isOcrUiGenerationCurrent(4, 4, true))
        assertFalse(isOcrUiGenerationCurrent(4, 5, true))
        assertFalse(isOcrUiGenerationCurrent(4, 4, false))
    }

    @Test
    fun successfulEmptyOcrResultRemainsDistinctFromFailure() {
        assertEquals("识别已完成：未检测到文字（空结果）。", formatOcrLines(emptyList()))
        val empty = ocrObservationRecord(event(result = "EMPTY", code = "OCR_CLIENT_REQUEST_EMPTY"))
        val failure = ocrObservationRecord(event(result = "FAILURE", code = "OCR_CLIENT_REQUEST_FAILED"))
        assertEquals(ObservationResult.SUCCESS, empty.result)
        assertEquals(ObservationResult.FAILURE, failure.result)
        assertEquals("EMPTY", empty.attributes["ocr_result"])
    }

    @Test
    fun selectedImageRecognitionDisplaysRealElapsedTimeForSuccessAndEmptyResult() {
        assertEquals("识别已完成：未检测到文字（空结果）。\n\n识别耗时：23 ms",
            formatOcrRecognitionResult(emptyList(), 23L))
        assertTrue(formatOcrRecognitionResult(listOf(OcrLineResult("text", .9f, emptyList())), 4L)
            .endsWith("识别耗时：4 ms"))
        assertTrue(formatOcrRecognitionResult(emptyList(), -1L).endsWith("识别耗时：0 ms"))
    }

    @Test
    fun renderedResultsIncludeTextConfidenceAndCoordinates() {
        val display = formatOcrLines(listOf(OcrLineResult("sample text", .875f, listOf(0f to .25f, .75f to 1f))))
        assertTrue(display.contains("sample text"))
        assertTrue(display.contains("置信度：0.875"))
        assertTrue(display.contains("坐标：(0.000, 0.250)"))
    }

    @Test
    fun observationReceivesOnlyStructuredOcrFactsAndNoBusinessContext() {
        val record = ocrObservationRecord(event(
            result = "FAILURE",
            code = "OCR_CLIENT_BINDER_CALL_FAILED",
            failureKind = OcrPluginFailureKind.BINDER_DIED,
        ))
        assertEquals("ocr.host", record.component)
        assertEquals("OCR_CLIENT_BINDER_CALL_FAILED", record.eventType)
        assertEquals("OCR_CLIENT_BINDER_CALL_FAILED", record.message)
        assertEquals("BINDER_DIED", record.reason)
        assertEquals("ocr-request-7", record.correlation.requestId)
        assertEquals("ocr-ui-run-7", record.correlation.traceId)
        assertEquals(null, record.correlation.runId)
        assertEquals(null, record.correlation.taskId)
        assertEquals(null, record.correlation.pageIdentity)
        assertEquals("2", record.attributes["attempt"])
        assertEquals("BIND", record.stage)
        assertEquals("57", record.attributes["elapsed_ms"])
        assertTrue(record.nonSensitiveContentConfirmed)
    }

    @Test
    fun structuredOcrDiagnosticIsVisibleThroughExistingObservationExport() {
        val root = Files.createTempDirectory("ocr-observation-export").toFile()
        val producer = isolatedObservation(root)
        val record = ocrObservationRecord(event(
            result = "FAILURE",
            code = "OCR_CLIENT_BINDER_CALL_FAILED",
            failureKind = OcrPluginFailureKind.BINDER_DIED,
        ))
        assertTrue(producer.submit(record) is com.freedom.observation.api.ObservationSubmission.Accepted)
        try {
            val (events, _) = exportPersistedEvents(producer, 1)
            assertEquals(1, events.size)
            assertEquals(1, events.count { it.contains("\"eventType\":\"OCR_CLIENT_BINDER_CALL_FAILED\"") })
            val exported = events.joinToString("\n")
            assertTrue(exported.contains("\"eventType\":\"OCR_CLIENT_BINDER_CALL_FAILED\""))
            assertTrue(exported.contains("\"component\":\"ocr.host\""))
            assertTrue(exported.contains("\"requestId\":\"ocr-request-7\""))
            assertTrue(exported.contains("\"reason\":\"BINDER_DIED\""))
            assertFalse(exported.contains("\"runId\":\""))
            assertFalse(exported.contains("\"taskId\":\""))
            assertFalse(exported.contains("private"))
            assertFalse(exported.contains("sample text"))
        } finally {
            producer.close()
            root.deleteRecursively()
        }
    }

    @Test
    fun managementDisplaysOnlyTheExistingOwnersConnectionSnapshot() {
        assertEquals("OCR 尚未连接", ocrConnectionStatusText(OcrConnectionStatus.NOT_CONNECTED))
        assertEquals("OCR 正在连接", ocrConnectionStatusText(OcrConnectionStatus.CONNECTING))
        assertEquals("OCR 连接已就绪", ocrConnectionStatusText(OcrConnectionStatus.CONNECTED))
        assertEquals("OCR 正在恢复连接", ocrConnectionStatusText(OcrConnectionStatus.RECOVERING))
        assertEquals("OCR 当前不可用", ocrConnectionStatusText(OcrConnectionStatus.UNAVAILABLE))
    }

    @Test
    fun connectionBindFactsAreAcceptedByExistingObservation() {
        val root = Files.createTempDirectory("ocr-management-facts").toFile()
        val observation = isolatedObservation(root)
        try {
            val source = event("FAILURE", "OCR_BIND_RESULT", OcrPluginFailureKind.BIND_REJECTED)
                .copy(requestId = "connection-1", hostFacts = mapOf("bind_accepted" to "false"))
            val record = ocrObservationRecord(source)
            assertEquals("false", record.attributes["bind_accepted"])
            assertEquals("connection-1", record.correlation.requestId)
            assertEquals(ObservationResult.FAILURE, record.result)
            assertTrue(observation.submit(record) is com.freedom.observation.api.ObservationSubmission.Accepted)
        } finally {
            observation.close()
            root.deleteRecursively()
        }
    }

    @Test
    fun restoredBindingFactsSurviveExistingScopedObservationAndExport() {
        val root = Files.createTempDirectory("ocr-binding-facts").toFile()
        val observation = isolatedObservation(root)
        try {
            val facts = mapOf(
                "service_exported" to "true", "service_enabled" to "true",
                "package_enabled" to "true", "package_stopped" to "false",
                "service_component" to "com.freedom.ocr.plugin/.OcrPluginService",
                "registration_generation" to "g29", "apk_version_code" to "v987654321",
                "apk_last_update_utc" to "2009-02-13T23:31:30.123Z",
                "service_uid" to "uid10451", "service_process" to "com.freedom.ocr.plugin",
                "service_permission" to OcrPluginContract.HOST_PERMISSION
            )
            val source = event("INFO", "OCR_BIND_ATTEMPT").copy(
                requestId = "ocr-29", correlationId = "message-7-24-2",
                diagnosticScope = "private-messages/7/" + "a".repeat(64),
                hostFacts = facts
            )
            val records = ocrObservationRecords(source)
            assertTrue(records.size > 1)
            for (record in records) {
                assertTrue(record.attributes.size <= 11)
                assertEquals(source.requestId, record.correlation.requestId)
                assertEquals("2", record.attributes["attempt"])
                assertTrue(observation.submit(record) is com.freedom.observation.api.ObservationSubmission.Accepted)
            }
            val (persisted, manifest) = exportPersistedEvents(observation, records.size)
            assertEquals("0", invalidInputs(manifest))
            for ((key, value) in facts) {
                assertTrue("$key missing in persisted evidence", persisted.any {
                    it.contains("\"$key\":\"$value\"")
                })
            }
        } finally {
            observation.close()
            root.deleteRecursively()
        }
    }

    @Test
    fun ocrRelativeTimingAndStateSequencePassWithoutRelaxingPrivacy() {
        val root = Files.createTempDirectory("ocr-relative-timing").toFile()
        val observation = isolatedObservation(root)
        try {
            val plugin = ocrObservationRecord(
                event("INFO", "OCR_ENGINE_STAGE").copy(elapsedMs = 4L, pluginRequestOffsetMs = 7L)
            )
            assertEquals("4", plugin.attributes["elapsed_ms"])
            assertEquals("7", plugin.attributes["plugin_request_offset_ms"])
            val state = ocrObservationRecord(
                event("SUCCESS", "OCR_STATE_TRANSITION").copy(
                    phase = "OCR_SUCCESS", elapsedMs = null, previousState = com.freedom.ocr.OcrLifecycleState.OCR_RUNNING,
                    stateSequence = 12L,
                )
            )
            assertEquals("12", state.attributes["state_sequence"])
            assertEquals("OCR_RUNNING", state.attributes["previous_state"])
            assertFalse(state.attributes.containsKey("state_elapsed_realtime_ms"))
            for (record in listOf(plugin, state)) {
                assertTrue(observation.submit(record) is com.freedom.observation.api.ObservationSubmission.Accepted)
            }
            val (before, beforeManifest) = exportPersistedEvents(observation, 2)
            assertEquals(2, before.size)
            assertEquals("0", invalidInputs(beforeManifest))
            val rejected = observation.submit(plugin.copy(attributes = plugin.attributes +
                ("elapsed_ms" to "123456789"))) as com.freedom.observation.api.ObservationSubmission.Rejected
            assertEquals(com.freedom.observation.api.ObservationRejectReason.SENSITIVE_INPUT, rejected.reason)
            val (after, afterManifest) = exportPersistedEvents(observation, 2)
            assertEquals(before, after)
            assertEquals("1", invalidInputs(afterManifest))

            val leaf = "b".repeat(64)
            val scope = "private-messages/7/" + "a".repeat(64) + "/" + leaf
            val received = event("INFO", "OCR_CLIENT_REQUEST_STARTED").copy(
                requestId = "ocr-31", diagnosticScope = scope, attempt = null, phase = null)
            val budget = received.copy(code = "OCR_CLIENT_REQUEST_BUDGET", waitLimitMs = 1200L)
            val finished = received.copy(code = "OCR_CLIENT_REQUEST_FINISHED", result = "SUCCESS")
            val waits = listOf(received, budget, finished).map(::ocrObservationRecord)
            assertEquals(listOf("STARTED", "CHANGED", "ENDED"), waits.map { it.attributes["wait_phase"] })
            assertTrue(waits.all { it.correlation.transactionId == leaf && it.correlation.requestId == "ocr-31" })
            assertEquals(null, waits[0].attributes["wait_limit_ms"])
            assertEquals("1200", waits[1].attributes["wait_limit_ms"])
            assertEquals(ObservationResult.SUCCESS, waits[2].result)
            assertEquals("SUCCESS", waits[2].attributes["wait_end_reason"])
            for (record in waits) assertTrue(observation.submit(record) is com.freedom.observation.api.ObservationSubmission.Accepted)
            val expired = ocrObservationRecord(budget.copy(waitLimitMs = 0L))
            assertEquals("0", expired.attributes["wait_limit_ms"])
            assertTrue(observation.submit(expired) is com.freedom.observation.api.ObservationSubmission.Accepted)
            val unscoped = ocrObservationRecord(budget.copy(diagnosticScope = null))
            assertEquals(null, unscoped.correlation.transactionId)
            assertEquals(null, unscoped.attributes["wait_phase"])
            assertEquals("1200", unscoped.attributes["host_request_budget_ms"])
            assertTrue(observation.submit(unscoped) is com.freedom.observation.api.ObservationSubmission.Accepted)
            val (_, waitManifest) = exportPersistedEvents(observation, 7)
            assertEquals("1", invalidInputs(waitManifest))
        } finally {
            observation.close()
            root.deleteRecursively()
        }
    }


    @Test
    fun ocrLifecycleAndBindingReleaseDoNotAwaitObservationValidation() {
        val root = Files.createTempDirectory("ocr-lifecycle-observation").toFile()
        val observation = isolatedObservation(root)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = AtomicBoolean(true)
        val unbinds = AtomicInteger()
        val executor = Executors.newSingleThreadExecutor()
        val accepted = mutableListOf<ObservationSubmission.Accepted>()
        val states = mutableListOf<OcrLifecycleState>()
        val outerLock = Any()

        // Actual pure-Kotlin OCR state machine and binding registration, with
        // a synthetic caller monitor standing in for the Android manager's
        // outer request lock. No production test hook or fake state transition.
        val machineType = Class.forName("com.freedom.ocr.OcrLifecycleStateMachine")
        val clock: () -> Long = { 1000L }
        val report: (Any) -> Unit = { transition ->
            val type = transition.javaClass
            fun value(name: String): Any? = type.getMethod(name).invoke(transition)
            val current = value("getCurrent") as OcrLifecycleState
            val previous = value("getPrevious") as OcrLifecycleState
            val sequence = value("getSequence") as Long
            val event = event(if (current == OcrLifecycleState.OCR_TIMEOUT) "TIMEOUT" else "INFO",
                "OCR_STATE_TRANSITION").copy(
                requestId = value("getRequestId") as String,
                phase = current.name, elapsedMs = null,
                previousState = previous, stateSequence = sequence)
            val record = ocrObservationRecords(event).single()
            val probe = if (sequence == 1L) {
                val fields = record.attributes
                record.copy(attributes = object : Map<String, String> by fields {
                    override val size: Int
                        get() {
                            if (Thread.currentThread().stackTrace.any {
                                    it.className.endsWith(".ObservationCodec") && it.methodName == "validate"
                                } && first.compareAndSet(true, false)) {
                                entered.countDown()
                                check(release.await(30, TimeUnit.SECONDS))
                            }
                            return fields.size
                        }
                })
            } else record
            accepted += observation.submit(probe, occurredAtNanos = System.nanoTime(),
                runtimeHandoff = true) as ObservationSubmission.Accepted
            states += current
        }
        val machine = machineType.getDeclaredConstructor(Function0::class.java, Function1::class.java)
            .apply { isAccessible = true }.newInstance(clock, report)
        val transition = machineType.declaredMethods.single {
            it.name.startsWith("transition") && it.parameterCount == 6
        }.apply { isAccessible = true }
        fun change(state: OcrLifecycleState, request: String = "ocr-test"): Boolean =
            transition.invoke(machine, state, request, 1, null, "TEST_TRANSITION", report) as Boolean
        val registrationType = Class.forName("com.freedom.ocr.OcrBindingRegistration")
        val unbind: () -> Unit = { unbinds.incrementAndGet() }
        val registration = registrationType.getDeclaredConstructor(Function0::class.java)
            .apply { isAccessible = true }.newInstance(unbind) as Closeable
        val initialize = registrationType.declaredMethods.single {
            it.name.startsWith("initialize") && it.parameterCount == 2
        }.apply { isAccessible = true }
        val closeRegistration: () -> Unit = { registration.close() }
        val bind: () -> Unit = {}
        fun association(submission: ObservationSubmission.Accepted): CompletableFuture<*> =
            submission.javaClass.getDeclaredField("association").apply { isAccessible = true }
                .get(submission) as CompletableFuture<*>
        fun rejection(submission: ObservationSubmission.Accepted): Any? {
            val result = checkNotNull(association(submission).get(5, TimeUnit.SECONDS))
            return result.javaClass.getDeclaredField("rejection").apply { isAccessible = true }.get(result)
        }
        try {
            initialize.invoke(registration, closeRegistration, bind)
            val completed = executor.submit {
                synchronized(outerLock) {
                    assertTrue(change(OcrLifecycleState.DISCOVERING))
                    assertTrue(change(OcrLifecycleState.BINDING))
                    assertTrue(change(OcrLifecycleState.SERVICE_READY))
                    assertTrue(change(OcrLifecycleState.OCR_RUNNING))
                    assertTrue(change(OcrLifecycleState.OCR_TIMEOUT))
                    // The retired request cannot be promoted back to READY.
                    assertFalse(change(OcrLifecycleState.SERVICE_READY))
                    assertTrue(change(OcrLifecycleState.IDLE))
                    registration.close()
                    registration.close()
                    assertTrue(change(OcrLifecycleState.DISCOVERING, "ocr-next"))
                }
            }
            assertTrue("Actual full validation did not enter", entered.await(5, TimeUnit.SECONDS))
            completed.get(5, TimeUnit.SECONDS)
            assertEquals(1, unbinds.get())
            assertEquals(listOf(OcrLifecycleState.DISCOVERING, OcrLifecycleState.BINDING,
                OcrLifecycleState.SERVICE_READY, OcrLifecycleState.OCR_RUNNING,
                OcrLifecycleState.OCR_TIMEOUT, OcrLifecycleState.IDLE,
                OcrLifecycleState.DISCOVERING), states)
            assertFalse("State transitions and release must not wait for the observation writer",
                association(accepted.first()).isDone)
            assertTrue(accepted.zipWithNext().all { it.first.sequence < it.second.sequence })

            // Exercise the host's actual accepted performance-field ceiling while
            // the existing writer is stalled. This synthetic input is a host
            // protocol boundary, not a claim about native OCR's typical output.
            val maxSeries = "[" + "1,".repeat(1022) + "10]"
            assertEquals(2048, maxSeries.length)
            val performance = OcrPerformanceDiagnostics.fields({ 7L }, { maxSeries }) +
                ("metricsCarrier" to "RESULT_EXTRAS")
            assertEquals(24, performance.size)
            val scope = "private-messages/7/" + "a".repeat(64) + "/" + "b".repeat(64)
            val maximumGroups = executor.submit<List<Pair<com.freedom.observation.event.ObservationRecord, ObservationSubmission.Accepted>>> {
                listOf(null, scope).flatMapIndexed { index, diagnosticScope ->
                    val source = event("INFO", "OCR_CLIENT_PLUGIN_TIMINGS").copy(
                        requestId = "ocr-max-$index", phase = "REQUEST_PERFORMANCE",
                        elapsedMs = null, diagnosticScope = diagnosticScope, performanceFields = performance
                    )
                    val groups = ocrObservationRecords(source)
                    val limit = if (diagnosticScope == null) 16 else 11
                    assertTrue(groups.all { it.attributes.size <= limit })
                    assertTrue(groups.all { it.correlation.requestId == source.requestId })
                    assertTrue(groups.all { it.correlation == groups.first().correlation && it.cycle == groups.first().cycle })
                    val fields = groups.flatMap { it.attributes.entries }.associate { it.key to it.value }
                    for ((label, _) in OcrPerformanceDiagnostics.numericFields) {
                        assertEquals("7", fields[com.freedom.observation.event.ObservationRecord.diagnosticKey(label)])
                    }
                    for ((label, _) in OcrPerformanceDiagnostics.seriesFields) {
                        val key = com.freedom.observation.event.ObservationRecord.diagnosticKey(label)
                        val parts = fields.filterKeys { it.startsWith(key + "_part_") }
                        assertEquals(19, parts.size)
                        assertEquals(maxSeries, parts.entries.sortedBy { it.key.substringAfterLast('_').toInt() }
                            .joinToString("") { it.value })
                    }
                    assertEquals("RESULT_EXTRAS", fields["metrics_carrier"])
                    groups.map { record ->
                        record to (observation.submit(record, runtimeHandoff = true) as ObservationSubmission.Accepted)
                    }
                }
            }.get(5, TimeUnit.SECONDS)
            assertTrue(maximumGroups.isNotEmpty())
            assertTrue(maximumGroups.all { !association(it.second).isDone })
            assertTrue((accepted + maximumGroups.map { it.second }).zipWithNext().all {
                it.first.sequence < it.second.sequence
            })

            release.countDown()
            accepted.forEach { assertEquals(null, rejection(it)) }
            maximumGroups.forEach { assertEquals(null, rejection(it.second)) }

            // Preserve the existing metric and grouped payload contract.
            val timed = ocrObservationRecords(event("INFO", "OCR_CLIENT_PLUGIN_TIMINGS")
                .copy(performanceFields = (1..24).associate { "metric_$it" to "1" }))
            val timings = timed.map {
                observation.submit(it, runtimeHandoff = true) as ObservationSubmission.Accepted
            }
            timings.forEach { assertEquals(null, rejection(it)) }
            val sensitive = timed.first().copy(attributes = timed.first().attributes +
                ("elapsed_ms" to "123456789"))
            val rejected = observation.submit(sensitive, runtimeHandoff = true) as ObservationSubmission.Accepted
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT, rejection(rejected))

            val (events, manifest) = exportPersistedEvents(observation, accepted.size + timings.size + maximumGroups.size)
            maximumGroups.forEach { (record, submission) ->
                val line = events.single { it.contains("\"eventId\":\"${submission.eventId}\"") }
                for ((key, value) in record.attributes) {
                    assertTrue("Missing maximum OCR field $key", line.contains("\"$key\":\"$value\""))
                }
            }
            accepted.forEachIndexed { index, submission ->
                val line = events.single { it.contains("\"eventId\":\"${submission.eventId}\"") }
                assertTrue(line.contains("\"state_sequence\":\"${index + 1}\""))
                assertTrue(line.contains("\"phase\":\"${states[index].name}\""))
            }
            assertTrue(events.any { it.contains("\"name\":\"ocr_reported_duration\"") })
            assertTrue(events.any { it.contains("\"metric_24\":\"1\"") })
            assertFalse(events.any { it.contains("\"eventId\":\"${rejected.eventId}\"") })
            assertEquals("1", invalidInputs(manifest))
        } finally {
            release.countDown()
            executor.shutdownNow()
            registration.close()
            observation.close()
            for (workerName in listOf("worker", "nodeWorker")) {
                val thread = pipeline.javaClass.getDeclaredField(workerName)
                    .apply { isAccessible = true }.get(pipeline) as? Thread
                thread?.join(5000)
            }
            root.deleteRecursively()
        }
    }

    private fun ocrObservationRecord(event: OcrDiagnosticEvent) =
        ocrObservationRecords(event).first()

    /** Test-only isolation: execute the real observation implementation without creating
     * or closing the production process singleton. No new production construction API. */
    private fun isolatedObservation(root: java.io.File): Observation =
        Observation::class.java.getDeclaredConstructor(java.io.File::class.java).let {
            it.isAccessible = true
            it.newInstance(root)
        }

    /** Observe persisted evidence only through the public AI archive contract. */
    private fun exportPersistedEvents(observation: Observation, expectedCount: Int): Pair<List<String>, String> {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        do {
            val done = CountDownLatch(1)
            val result = AtomicReference<com.freedom.observation.api.ObservationExportResult>()
            val handle = observation.export { result.set(it); done.countDown() }
            if (!done.await(5, TimeUnit.SECONDS)) {
                handle.close()
                throw AssertionError("Observation export did not finish")
            }
            val exported = result.get()
            assertEquals(ObservationExportStatus.SUCCESS, exported.status)
            val archive = checkNotNull(exported.file)
            val snapshot = try {
                ZipFile(archive).use { zip ->
                    val events = zip.entries().toList().filter { it.name.endsWith("/events.jsonl") }.flatMap { entry ->
                        zip.getInputStream(entry).bufferedReader().use { it.readLines() }
                    }
                    val manifest = zip.getInputStream(zip.getEntry("manifest.json")).bufferedReader().use { it.readText() }
                    events to manifest
                }
            } finally {
                assertTrue(archive.delete())
            }
            if (snapshot.first.size >= expectedCount) return snapshot
            Thread.sleep(5)
        } while (System.nanoTime() < deadline)
        throw AssertionError("Expected $expectedCount persisted events in the exported archive")
    }

    private fun invalidInputs(manifest: String): String? =
        Regex("\"invalidInputs\":([0-9]+)").find(manifest)?.groupValues?.get(1)

    private fun event(
        result: String,
        code: String,
        failureKind: OcrPluginFailureKind? = null,
        nature: String = "NORMAL",
    ) = OcrDiagnosticEvent(
        code = code,
        requestId = "ocr-request-7",
        attempt = 2,
        phase = "BIND",
        result = result,
        failureKind = failureKind,
        nature = nature,
        elapsedMs = 57,
        correlationId = "ocr-ui-run-7",
        level = if (failureKind == null) "INFO" else "ERROR",
    )
}
