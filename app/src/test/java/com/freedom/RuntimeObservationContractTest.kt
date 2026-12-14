package com.freedom

import com.freedom.accessibility.api.*
import com.freedom.conversation.api.*
import com.freedom.ai.api.*
import com.freedom.input.api.TextInput
import com.freedom.ocr.OcrRecognition
import com.freedom.transactions.message.*
import com.freedom.input.api.InputResult
import com.freedom.input.api.InputStatus
import com.freedom.gesture.api.*
import com.freedom.core.accessibility.gesture.*
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.observation.api.ObservationFaultBounds
import com.freedom.observation.api.ObservationFaultNode
import com.freedom.observation.api.ObservationFaultScene
import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationExportResult
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.event.*
import com.freedom.runtime.api.*
import com.freedom.runtime.control.PublicRuntimeImpl
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipFile

/** The app is the existing composition boundary; neither library depends on the other. */
class RuntimeObservationContractTest {
    @Test fun ocrDeadlineEvidenceSurvivesGroupedObservationAdmission() {
        val root = Files.createTempDirectory("ocr-deadline-observation").toFile()
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        try {
            val fields = mapOf(
                "softDueElapsedMs" to "ms123461789", "hardDueElapsedMs" to "ms123463789",
                "signalStartedElapsedMs" to "ms123510000", "signalStartedUptimeMs" to "ms123400000",
                "signalExitedElapsedMs" to "ms123510005", "signalExitedUptimeMs" to "ms123400005",
                "signalDurationMs" to "ms5", "lateMs" to "ms48211",
                "armedElapsedMs" to "ms123456789", "armedUptimeMs" to "ms123346789",
                "accepted" to "true"
            )
            val records = ocrObservationRecords(com.freedom.ocr.OcrDiagnosticEvent(
                code = "OCR_INFERENCE_DEADLINE", requestId = "ocr-5", attempt = 1,
                phase = "TERMINATION_SIGNAL", result = "INFO", failureKind = null,
                elapsedMs = null, correlationId = "dynamic-1-24", level = "WARN",
                performanceFields = fields,
                diagnosticScope = "dynamic-browsing/1/${"a".repeat(64)}/${"b".repeat(64)}"
            ))
            assertTrue(records.size > 1)
            for (record in records) {
                assertEquals("ocr-5", record.correlation.requestId)
                assertEquals("TERMINATION_SIGNAL", record.stage)
                assertEquals("b".repeat(64), record.correlation.transactionId)
                assertValidated(observation.submit(record))
            }
            val projected = records.flatMap { it.attributes.entries }.associate { it.key to it.value }
            for ((key, value) in fields) assertEquals(value, projected[ObservationRecord.diagnosticKey(key)])
        } finally {
            observation.close()
            root.deleteRecursively()
        }
    }

    @Test fun hostActionResultAdmissionPreservesStatusDistinctCauseAndEndpoints() {
        val root = Files.createTempDirectory("host-action-result-admission").toFile()
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, _ ->
            error("Action receipt diagnostics must not query platform: " + method.name)
        } as AccessibilityClient
        try {
            val outcomes = listOf(
                Triple(GestureStatus.COMPLETED, "COMPLETED", RuntimeFactOutcome.SUCCESS),
                Triple(GestureStatus.NOT_DISPATCHED, "cancelled_before_dispatch", RuntimeFactOutcome.FAILURE),
                Triple(GestureStatus.CANCELLED, "CANCELLED", RuntimeFactOutcome.CANCELLED),
                Triple(GestureStatus.FAILED, "platform_dispatch_exception", RuntimeFactOutcome.FAILURE),
                Triple(GestureStatus.UNKNOWN, "platform_callback_timeout", RuntimeFactOutcome.UNKNOWN)
            )
            val receipts = outcomes.mapIndexed { index, (status, physicalReason, outcome) ->
                val fact = RuntimeFact(RuntimeFactKind.ACTION_RESULT, outcome, 7L, status.name,
                    "root-1", "child-1", "action-$index", 8L, 3, 1L, 1L, 42L,
                    businessId = "dynamic-browsing", gestureStatus = status, gestureReason = physicalReason,
                    generatedGestureStart = if (status == GestureStatus.NOT_DISPATCHED) null else 600f to 800f,
                    generatedGestureEnd = if (status == GestureStatus.NOT_DISPATCHED) null else 92f to 807f)
                val receipt = submitRuntimeObservation(observation, fact, platform) as ObservationSubmission.Accepted
                assertValidated(receipt)
                receipt.eventId to fact
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var lines: List<String>
            do {
                val done = CountDownLatch(1)
                val result = AtomicReference<ObservationExportResult>()
                val handle = observation.export { result.set(it); done.countDown() }
                if (!done.await(5, TimeUnit.SECONDS)) {
                    handle.close()
                    error("Missing export")
                }
                assertEquals(ObservationExportStatus.SUCCESS, result.get().status)
                val file = checkNotNull(result.get().file)
                try {
                    lines = ZipFile(file).use { zip ->
                        zip.entries().toList().filter { it.name.endsWith("/events.jsonl") }.flatMap { entry ->
                            zip.getInputStream(entry).bufferedReader().readLines()
                        }
                    }
                } finally {
                    assertTrue(file.delete())
                }
                if (receipts.all { (id, _) -> lines.any { it.contains("\"eventId\":\"$id\"") } }) break
                Thread.sleep(5)
            } while (System.nanoTime() < deadline)
            for ((id, fact) in receipts) {
                val line = lines.single { it.contains("\"eventId\":\"$id\"") }
                fun field(name: String, value: String) {
                    assertTrue("Missing $name=$value", line.contains("\"$name\":\"$value\""))
                }
                field("eventType", "ACTION_RESULT")
                field("actionId", checkNotNull(fact.actionId))
                field("transactionId", "child-1")
                field("result", fact.outcome.name)
                field("reason", checkNotNull(fact.reason))
                field("gesture_status", checkNotNull(fact.gestureStatus).name)
                field("wait_phase", "ENDED")
                field("wait_end_reason", checkNotNull(fact.reason))
                if (fact.gestureReason != fact.reason) field("gesture_reason", checkNotNull(fact.gestureReason))
                else assertFalse(line.contains("\"gesture_reason\""))
                if (fact.generatedGestureStart != null) {
                    field("generated_gesture_start_px", "600.0,800.0")
                    field("generated_gesture_end_px", "92.0,807.0")
                } else {
                    assertFalse(line.contains("\"generated_gesture_start_px\""))
                    assertFalse(line.contains("\"generated_gesture_end_px\""))
                }
                assertFalse(line.contains("\"generated_gesture_dx_px\""))
            }
        } finally {
            observation.close()
            for (name in listOf("worker", "nodeWorker")) {
                val worker = pipeline.javaClass.getDeclaredField(name).apply { isAccessible = true }
                    .get(pipeline) as? Thread
                worker?.join(5000)
                assertFalse(worker?.isAlive == true)
            }
            root.deleteRecursively()
        }
    }

    @Test fun hostPreservesPointerReleaseEvidenceWithoutSynthesizingActionBoundary() {
        val root = Files.createTempDirectory("host-pointer-release").toFile()
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, _ ->
            error("Release diagnostics must not query platform: " + method.name)
        } as AccessibilityClient
        val outcomes = listOf(
            Triple("POINTER_RELEASE_ACCEPTED", null, RuntimeFactOutcome.SUCCESS),
            Triple("POINTER_RELEASE_COMPLETED", GestureStatus.COMPLETED, RuntimeFactOutcome.SUCCESS),
            Triple("POINTER_RELEASE_CANCELLED", GestureStatus.CANCELLED, RuntimeFactOutcome.CANCELLED),
            Triple("POINTER_RELEASE_REFUSED", GestureStatus.NOT_DISPATCHED, RuntimeFactOutcome.FAILURE),
            Triple("POINTER_RELEASE_PATH_UNAVAILABLE", GestureStatus.NOT_DISPATCHED, RuntimeFactOutcome.FAILURE),
            Triple("POINTER_RELEASE_NOT_CONTINUABLE", GestureStatus.NOT_DISPATCHED, RuntimeFactOutcome.FAILURE),
            Triple("POINTER_RELEASE_PREPARATION_FAILED", GestureStatus.NOT_DISPATCHED, RuntimeFactOutcome.FAILURE),
            Triple("POINTER_RELEASE_DISPATCH_EXCEPTION", GestureStatus.UNKNOWN, RuntimeFactOutcome.UNKNOWN)
        )
        try {
            // This is a source-projection fixture, not proof of real Android
            // callback delivery. Runtime authorization is tested in its own module.
            val receipts = outcomes.mapIndexed { index, (reason, status, outcome) ->
                val segment = GestureSegmentFact(1, 210L + index, 1L, 520L, status,
                    pointerReleaseReason = reason)
                val fact = RuntimeFact(
                    kind = if (status == null) RuntimeFactKind.ACTION_POINTER_RELEASE_DISPATCHED
                        else RuntimeFactKind.ACTION_POINTER_RELEASE_RESULT,
                    outcome = outcome, generation = 7L, reason = reason,
                    taskId = "root-1", transactionId = "child-1", actionId = "action-$index",
                    pageVersion = 8L, windowId = 3, connectionGeneration = 1L,
                    configurationGeneration = 1L, windowRevision = 1L,
                    gestureSegment = segment)
                val receipt = submitRuntimeObservation(observation, fact, platform) as ObservationSubmission.Accepted
                assertValidated(receipt)
                receipt.eventId to fact
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var lines: List<String>
            do {
                val done = CountDownLatch(1)
                val result = AtomicReference<ObservationExportResult>()
                val handle = observation.export { result.set(it); done.countDown() }
                if (!done.await(5, TimeUnit.SECONDS)) {
                    handle.close()
                    error("Missing export")
                }
                assertEquals(ObservationExportStatus.SUCCESS, result.get().status)
                val file = checkNotNull(result.get().file)
                try {
                    lines = ZipFile(file).use { zip ->
                        zip.entries().toList().filter { it.name.endsWith("/events.jsonl") }.flatMap { entry ->
                            zip.getInputStream(entry).bufferedReader().readLines()
                        }
                    }
                } finally {
                    assertTrue(file.delete())
                }
                if (receipts.all { (id, _) -> lines.any { it.contains("\"eventId\":\"$id\"") } }) break
                Thread.sleep(5)
            } while (System.nanoTime() < deadline)
            for ((id, fact) in receipts) {
                val line = lines.single { it.contains("\"eventId\":\"$id\"") }
                fun field(name: String, value: String) {
                    assertTrue("Missing $name=$value", line.contains("\"$name\":\"$value\""))
                }
                field("eventType", fact.kind.name)
                field("reason", checkNotNull(fact.reason))
                field("actionId", checkNotNull(fact.actionId))
                field("transactionId", "child-1")
                field("nature", "NORMAL")
                field("result", fact.outcome.name)
                field("gesture_release_after_segment_index", "1")
                field("gesture_release_planned_duration_ms", "1")
                field("gesture_release_elapsed_ms", "ms" + fact.gestureSegment!!.elapsedMs)
                field("gesture_plan_duration_ms", "520")
                fact.gestureSegment!!.status?.let { field("gesture_release_status", it.name) }
                assertFalse(line.contains("\"gesture_segment_index\""))
                assertFalse(line.contains("\"fault_boundary\""))
                assertFalse(line.contains("\"incident\":{"))
                assertFalse(line.contains("\"generated_gesture_start_px\""))
            }
        } finally {
            observation.close()
            for (name in listOf("worker", "nodeWorker")) {
                val worker = pipeline.javaClass.getDeclaredField(name).apply { isAccessible = true }
                    .get(pipeline) as? Thread
                worker?.join(5000)
                assertFalse(worker?.isAlive == true)
            }
            root.deleteRecursively()
        }
    }

    @Test fun producerRoundScopeOwnsParsingAndRejectsConflictingFactIdentity() {
        val root = "a".repeat(64)
        val leaf = "b".repeat(64)
        val token = "private-messages/7/$root/$leaf"
        val origin = checkNotNull(parseRoundScope(token, expectedGeneration = 7, expectedTransaction = leaf))
        assertEquals("private-messages", origin.businessId)
        assertEquals(7L, origin.correlation.generation)
        assertEquals(root, origin.correlation.taskId)
        assertEquals(leaf, origin.correlation.transactionId)
        assertNull(parseRoundScope(token, expectedGeneration = 8))
        assertNull(parseRoundScope(token, expectedTransaction = "c".repeat(64)))
        assertNull(parseRoundScope("private-messages/7/$root/not-a-digest"))

        val source = ObservationRecord.fromAi("ATTEMPT", "OPENAI", 1, null,
            ObservationCorrelation(taskId = "source-task", actionId = "request"),
            nature = ObservationNature.NORMAL)
        val mapped = source.withRoundOrigin(origin)
        assertEquals(ObservationCorrelation(runId = "run-7", generation = 7, taskId = root,
            transactionId = leaf, actionId = "request", traceId = "source-task"), mapped.correlation)
        assertEquals(origin.cycle, mapped.cycle)
        val oldGeneration = source.copy(correlation = source.correlation.copy(generation = 8))
        val otherTransaction = source.copy(correlation = source.correlation.copy(transactionId = "c".repeat(64)))
        assertSame(oldGeneration, oldGeneration.withRoundOrigin(origin))
        assertSame(otherTransaction, otherTransaction.withRoundOrigin(origin))
    }

    @Test fun hostPreservesReadFailureAndLocalNodeEvidence() {
        val host = Class.forName("com.freedom.FreedomApplicationKt")
        val toNode = host.getDeclaredMethod("toObservationNode", NodeSnapshot::class.java)
            .apply { isAccessible = true }
        val bounds = ScreenBounds(0, 0, 100, 100)
        val field = NodeSnapshot.FieldRead.COMPLETE
        val source = NodeSnapshot("TextView", "root-id", null, null, bounds, true, false, emptyList(),
            true, originalChildCount = 3, indexInParent = -1,
            classNameRead = field, viewIdRead = field,
            textRead = NodeSnapshot.FieldRead.TRUNCATED, contentDescriptionRead = NodeSnapshot.FieldRead.SUPPRESSED,
            childGaps = listOf(NodeSnapshot.ChildGap(0, 1, ReadRejection.NODE_UNAVAILABLE),
                NodeSnapshot.ChildGap(1, 3, ReadRejection.BUDGET_NODES)))
        val node = toNode.invoke(null, source) as ObservationFaultNode
        assertEquals("COMPLETE", node.classNameRead)
        assertEquals("COMPLETE", node.viewIdRead)
        assertEquals("TRUNCATED", node.textRead)
        assertEquals("SUPPRESSED", node.contentDescriptionRead)
        assertEquals(listOf(ObservationFaultNode.ChildGap(0, 1, "NODE_UNAVAILABLE"),
            ObservationFaultNode.ChildGap(1, 3, "BUDGET_NODES")), node.childGaps)
        val toScene = host.getDeclaredMethod("toObservationScene", AccessibilityFaultNodes::class.java)
            .apply { isAccessible = true }
        val window = WindowSnapshot(3, "com.example.target", 1, bounds, true, true)
        val scene = toScene.invoke(null, AccessibilityFaultNodes(window,
            AccessibilityReadResult.Partial(source, ReadRejection.BUDGET_FIELD, "TREE_TRAVERSAL"),
            1, 1, 1)) as ObservationFaultScene
        assertEquals("BUDGET_FIELD", scene.nodeReason)
        assertEquals("TREE_TRAVERSAL", scene.nodeStage)
        assertTrue(scene.nodePartial)
        assertEquals(node, checkNotNull(scene.nodes).invoke())
        val rejected = toScene.invoke(null, AccessibilityFaultNodes(window,
            AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR, queryStage = "PLATFORM_CALL"),
            2, 1, 1)) as ObservationFaultScene
        assertEquals("PLATFORM_ERROR", rejected.nodeReason)
        assertEquals("PLATFORM_CALL", rejected.nodeStage)
        assertNull(rejected.nodes)
        assertFalse(rejected.nodePartial)
        // TextInput.enter supplies OperationAuthorization.diagnosticWaitScope:
        // business/generation/root SHA-256/leaf SHA-256, not a raw task label.
        val rootDigest = "a".repeat(64)
        val leafDigest = "b".repeat(64)
        val scope = "private-messages/1/$rootDigest/$leafDigest"
        val record = ObservationRecord.fromInput("request", 2, 0, 0, false,
            "READ_UNAVAILABLE", started = false, readReason = "BUDGET_TIME", queryStage = "EDITOR_REFRESH",
            nature = com.freedom.observation.event.ObservationNature.NORMAL)
            .withRoundOrigin(parseRoundScope(scope))
        assertEquals("run-1", record.correlation.runId)
        assertEquals(rootDigest, record.correlation.taskId)
        assertEquals(leafDigest, record.correlation.transactionId)
        assertEquals("request", record.correlation.requestId)
        assertEquals("READ_UNAVAILABLE", record.reason)
        assertEquals("BUDGET_TIME", record.attributes["read_reason"])
        assertEquals("EDITOR_REFRESH", record.attributes["query_stage"])
        assertEquals(ObservationResult.UNKNOWN, record.result)
        assertEquals(ObservationNature.NORMAL, record.nature)
        assertNull(record.faultClass)

        // Pass the actual host-created record through the installed persistence
        // and export path; no duplicate mapping of the source failure in the test.
        val directory = Files.createTempDirectory("host-read-reason-export").toFile()
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(directory)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        try {
            val submission = observation.submit(record)
            assertTrue("Host-generated input fact must be admitted: $submission", submission is ObservationSubmission.Accepted)
            val submitted = submission as ObservationSubmission.Accepted
            // Use the exact existing pipeline stats method, not a prefix search
            // over compiler-generated internal/synthetic host methods.
            val stats = pipeline.javaClass.getDeclaredMethod("stats").apply { isAccessible = true }
            fun processed(): Long {
                val actual = stats.invoke(pipeline)
                return actual.javaClass.getMethod("getProcessed").invoke(actual) as Long
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
            while (processed() < submitted.sequence && System.nanoTime() < deadline) Thread.sleep(10)
            assertTrue(processed() >= submitted.sequence)
            val done = CountDownLatch(1)
            val exported = AtomicReference<ObservationExportResult>()
            observation.export { exported.set(it); done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(ObservationExportStatus.SUCCESS, exported.get().status)
            ZipFile(checkNotNull(exported.get().file)).use { zip ->
                val lines = zip.entries().asSequence().filter { !it.isDirectory && it.name.endsWith("/events.jsonl") }
                    .flatMap { entry -> zip.getInputStream(entry).bufferedReader().use { it.readLines() }.asSequence() }
                val actual = lines.single { it.contains(submitted.eventId) }
                assertTrue(actual.contains("BUDGET_TIME"))
                assertTrue(actual.contains("EDITOR_REFRESH"))
                assertTrue(actual.contains("READ_UNAVAILABLE"))
            }
        } finally {
            observation.close()
            for (name in listOf("worker", "nodeWorker")) {
                val thread = pipeline.javaClass.getDeclaredField(name).apply { isAccessible = true }
                    .get(pipeline) as? Thread
                thread?.join(5_000L)
                assertFalse("Observation worker $name must terminate", thread?.isAlive == true)
            }
            directory.deleteRecursively()
        }
    }

    private fun assertValidated(submission: ObservationSubmission) {
        val accepted = submission as ObservationSubmission.Accepted
        // The association completion is observer-internal, not a business API.
        val field = accepted.javaClass.getDeclaredField("association").apply { isAccessible = true }
        val completion = (field.get(accepted) as CompletableFuture<*>).get(5, TimeUnit.SECONDS)
        val rejection = checkNotNull(completion).javaClass.getDeclaredField("rejection").apply { isAccessible = true }
        assertNull(rejection.get(completion))
    }

    @Test fun runtimeStopRestartAndNewExecutionDoNotAwaitIncidentAssociation() {
        val root = Files.createTempDirectory("runtime-observation-authority").toFile()
        // Isolated instance of the same production constructor used by forProcess;
        // do not change the process singleton or install a test-only production entry.
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        val incidents = pipeline.javaClass.getDeclaredField("incidents")
            .apply { isAccessible = true }.get(pipeline)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blockOnce = AtomicBoolean(true)
        // Pause the real stateful active-incident lookup, not a source map,
        // clock call, simulated sink, or disk writer. No production test hook.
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
        val bounds = ScreenBounds(0, 0, 100, 100)
        val window = WindowSnapshot(3, "com.example.target", 1, bounds, true, true)
        val node = NodeSnapshot("root", "root-id", null, null, bounds, true, false, emptyList(), false)
        val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget(window.packageName), 1, 1, true, 1)
        val firstWindow = AtomicBoolean(true)
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, _ ->
            when (method.name) {
                "status" -> status
                "subscribe" -> AccessibilityReadResult.Success(AutoCloseable {})
                "activeWindow" -> if (firstWindow.compareAndSet(true, false))
                    AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR, queryStage = "PLATFORM_CALL")
                else AccessibilityReadResult.Success(window)
                "nodeSnapshot" -> AccessibilityReadResult.Success(node)
                else -> error("Unexpected platform method: ${method.name}")
            }
        } as AccessibilityClient
        val runtime = PublicRuntimeImpl(platform)
        val executed = CountDownLatch(1)
        val executedGeneration = AtomicLong(-1)
        val restartGeneration = AtomicLong(-1)
        val restarted = CountDownLatch(1)
        val restartError = AtomicReference<Throwable?>()
        val receipts = ConcurrentLinkedQueue<Pair<RuntimeFact, ObservationSubmission>>()
        // Use the production record mapping for actual runtime declarations,
        // rather than reproducing the archive policy in the integration fixture.
        val mapped = ConcurrentLinkedQueue<ObservationRecord>()
        runtime.installRuntimeFactSink { fact ->
            if (fact.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.STOPPED,
                    RuntimeFactKind.PAGE_UNAVAILABLE, RuntimeFactKind.PAGE_AVAILABLE,
                    RuntimeFactKind.EXECUTION_STARTED)) {
                val record = ObservationRecord.fromRuntime(
                    fact.kind.name, fact.outcome.name, fact.reason,
                    ObservationCorrelation(runId = "run-${fact.generation}",
                        generation = fact.generation, taskId = fact.taskId, transactionId = fact.transactionId),
                    fact.pageReadBoundary?.let { mapOf("page_read_boundary" to it) }.orEmpty(),
                    ObservationNature.valueOf(fact.nature.name), fact.gestureStatus?.name, queryStage = fact.queryStage)
                mapped.add(record)
                receipts.add(fact to observation.submit(record, runtimeHandoff = true))
            }
        }
        runtime.register(object : RuntimeBusiness {
            override val id = "integration-test"
            override fun admissionRejection(page: PageSnapshot): String? = null
            override fun execute(lease: OperationLease): Long? {
                executedGeneration.set(lease.generation.value)
                executed.countDown()
                return 30_000L
            }
        })
        val restart = Thread {
            try {
                runtime.stop()
                check(!runtime.isRunning())
                restartGeneration.set(runtime.start().value)
            } catch (error: Throwable) {
                restartError.set(error)
            } finally {
                restarted.countDown()
            }
        }
        try {
            val firstGeneration = runtime.start().value
            assertTrue("Must reach actual confirmed-fault association", entered.await(5, TimeUnit.SECONDS))
            restart.start()
            assertTrue("User stop and restart must not wait for Incident association",
                restarted.await(2, TimeUnit.SECONDS))
            assertNull(restartError.get())
            assertNotEquals(firstGeneration, restartGeneration.get())
            assertTrue("New generation must execute while association is still stalled",
                executed.await(5, TimeUnit.SECONDS))
            assertEquals(restartGeneration.get(), executedGeneration.get())
            release.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (receipts.none { it.first.kind == RuntimeFactKind.PAGE_UNAVAILABLE && it.first.faultConfirmed } &&
                System.nanoTime() < deadline) Thread.sleep(5)
            val oldFault = receipts.single { it.first.kind == RuntimeFactKind.PAGE_UNAVAILABLE && it.first.faultConfirmed }
            val stop = receipts.single { it.first.kind == RuntimeFactKind.STOPPED }
            val next = receipts.single { it.first.kind == RuntimeFactKind.STARTED && it.first.generation == restartGeneration.get() }
            assertEquals(firstGeneration, oldFault.first.generation)
            assertEquals("PLATFORM_CALL", oldFault.first.queryStage)
            assertEquals("INITIAL_WINDOW", oldFault.first.pageReadBoundary)
            assertEquals(firstGeneration, stop.first.generation)
            assertTrue(listOf(oldFault, stop, next).all { it.second is ObservationSubmission.Accepted })
            listOf(oldFault, stop, next).forEach { assertValidated(it.second) }
            val failedRecord = mapped.single {
                it.eventType == "PAGE_UNAVAILABLE" && it.faultClass != null &&
                    it.correlation.generation == firstGeneration
            }
            assertEquals("PLATFORM_CALL", failedRecord.stage)
            assertEquals("INITIAL_WINDOW", failedRecord.attributes["page_read_boundary"])
            assertEquals("PAGE_SUPPLY", failedRecord.attributes["fault_series"])
            assertNull(failedRecord.attributes["fault_boundary"])
            val recovered = mapped.single {
                it.eventType == "PAGE_AVAILABLE" && it.correlation.generation == restartGeneration.get()
            }
            assertEquals("PAGE_SUPPLY", recovered.attributes["fault_series"])
            assertEquals("SERIES_RECOVERED", recovered.attributes["fault_boundary"])
            assertEquals(ObservationResult.SUCCESS, recovered.result)
            val ended = mapped.single {
                it.eventType == "STOPPED" && it.correlation.generation == firstGeneration
            }
            assertEquals("RUN_ENDED", ended.attributes["fault_boundary"])
            assertNull(ended.attributes["fault_series"])
            assertTrue(receipts.any {
                it.first.kind == RuntimeFactKind.PAGE_AVAILABLE &&
                    it.first.generation == restartGeneration.get() &&
                    it.second is ObservationSubmission.Accepted
            })
        } finally {
            release.countDown()
            restart.join(5000)
            runtime.close()
            observation.close()
            for (name in listOf("worker", "nodeWorker")) {
                val thread = pipeline.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(pipeline) as? Thread
                thread?.join(5000)
            }
            root.deleteRecursively()
        }
    }

    @Test fun runtimeHostStopRestartAndChildConsumptionRemainIndependentOfPublicationLock() {
        val root = Files.createTempDirectory("runtime-host-publication-contention").toFile()
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        val publication = pipeline.javaClass.getDeclaredField("lock").apply { isAccessible = true }
            .get(pipeline) as java.util.concurrent.locks.ReentrantLock
        val bounds = ScreenBounds(0, 0, 100, 100)
        val window = WindowSnapshot(3, "com.example.target", 1, bounds, true, true)
        val node = NodeSnapshot("root", "root-id", null, null, bounds, true, false, emptyList(), false)
        val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget(window.packageName), 1, 1, true, 1)
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, _ ->
            when (method.name) {
                "status" -> status
                "subscribe" -> AccessibilityReadResult.Success(AutoCloseable {})
                "activeWindow" -> AccessibilityReadResult.Success(window)
                "nodeSnapshot" -> AccessibilityReadResult.Success(node)
                else -> error("Unexpected platform method: " + method.name)
            }
        } as AccessibilityClient
        val runtime = PublicRuntimeImpl(platform)
        val first = AtomicReference<OperationLease>()
        val replacement = AtomicReference<OperationLease>()
        val firstExecuted = CountDownLatch(1)
        val nextExecuted = CountDownLatch(1)
        val consumed = AtomicReference<ChildAuthorization>()
        val records = ConcurrentLinkedQueue<Pair<RuntimeFact, ObservationSubmission>>()
        // The actual composition-root method used by the production callback.
        // The runtime never consumes its receipt or waits for association.
        runtime.installRuntimeFactSink { fact ->
            if (fact.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.STOPPED,
                    RuntimeFactKind.ADMISSION, RuntimeFactKind.OWNERSHIP_RELEASED,
                    RuntimeFactKind.CHILD_AUTHORIZED, RuntimeFactKind.CHILD_RESULT_CONSUMED,
                    RuntimeFactKind.WAIT_STARTED, RuntimeFactKind.WAIT_ENDED, RuntimeFactKind.EXECUTION_STARTED)) {
                records.add(fact to submitRuntimeObservation(observation, fact, platform))
            }
        }
        val child = object : RuntimeTransaction {
            override val id = "child"
        }
        assertTrue(runtime.register(object : RuntimeBusiness {
            override val id = "publication-contention-test"
            override fun admissionRejection(page: PageSnapshot): String? = null
            override fun execute(lease: OperationLease): Long? {
                if (first.compareAndSet(null, lease)) firstExecuted.countDown()
                else if (lease.generation != first.get().generation &&
                    replacement.compareAndSet(null, lease)) nextExecuted.countDown()
                return 30_000L
            }
        }))
        val driver = java.util.concurrent.FutureTask {
            val generation = runtime.start()
            check(firstExecuted.await(5, TimeUnit.SECONDS))
            val parent = checkNotNull(first.get())
            val authorization = checkNotNull(runtime.authorizeChild(parent,
                checkNotNull(pageOrNull(runtime.requestPage(parent, PageDemand.Existing))).version, child) { auth, _ ->
                consumed.set(auth)
            })
            val page = checkNotNull(pageOrNull(runtime.requestPage(authorization, PageDemand.Existing)))
            runtime.reportWaitFact(authorization, { "publication-wait" }, RuntimeFactKind.WAIT_STARTED,
                { "WAITING" to RuntimeFactOutcome.UNKNOWN }, waitObject = "AI_GENERATION")
            runtime.reportWaitFact(authorization, { "publication-wait" }, RuntimeFactKind.WAIT_ENDED,
                { "RESULT_RECEIVED" to RuntimeFactOutcome.SUCCESS })
            check(runtime.completeChild(authorization, page.version, ChildResult(ChildResult.Status.COMPLETED, true)))
            check(consumed.get() === authorization)
            check(runtime.isCurrent(parent))
            runtime.stop()
            check(!runtime.isRunning())
            check(!runtime.isCurrent(parent))
            val next = runtime.start()
            check(next != generation)
            check(nextExecuted.await(5, TimeUnit.SECONDS))
            check(runtime.isCurrent(checkNotNull(replacement.get())))
            generation.value to next.value
        }
        val producer = Thread(driver).apply { isDaemon = true }
        try {
            val generations = try {
                publication.lock()
                producer.start()
                // Keep the actual writer's publication lock held until both
                // generations execute and the child result has been consumed.
                driver.get(12, TimeUnit.SECONDS)
            } finally {
                publication.unlock()
            }
            val ordered = records.filter { it.first.kind in setOf(RuntimeFactKind.STARTED,
                RuntimeFactKind.STOPPED, RuntimeFactKind.CHILD_AUTHORIZED,
                RuntimeFactKind.CHILD_RESULT_CONSUMED, RuntimeFactKind.WAIT_STARTED, RuntimeFactKind.WAIT_ENDED,
                RuntimeFactKind.OWNERSHIP_RELEASED, RuntimeFactKind.EXECUTION_STARTED) }
            assertTrue(ordered.any { it.first.kind == RuntimeFactKind.CHILD_RESULT_CONSUMED })
            assertTrue(ordered.any { it.first.kind == RuntimeFactKind.STOPPED && it.first.generation == generations.first })
            assertTrue(ordered.any { it.first.kind == RuntimeFactKind.EXECUTION_STARTED && it.first.generation == generations.second })
            assertTrue(ordered.all { it.second is ObservationSubmission.Accepted })
            ordered.forEach { assertValidated(it.second) }
            val sequences = ordered.map { (it.second as ObservationSubmission.Accepted).sequence }
            assertTrue(sequences.zipWithNext().all { it.first < it.second })
        } finally {
            producer.join(5000)
            runtime.close()
            observation.close()
            for (name in listOf("worker", "nodeWorker")) {
                val worker = pipeline.javaClass.getDeclaredField(name).apply { isAccessible = true }
                    .get(pipeline) as? Thread
                worker?.join(5000)
                assertFalse(worker?.isAlive == true)
            }
            root.deleteRecursively()
        }
    }

    @Test fun runtimeStopRestartDoesNotAwaitUnrelatedAdmissionPreparation() {
        val root = Files.createTempDirectory("runtime-observation-admission").toFile()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val bytes = ByteArray(1024 * 1024) { 7 }
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        val contents = mapOf("sample" to bytes)
        val entryReads = AtomicLong(0)
        // The first traversal is the original source validation. The second is
        // the actual defensive payload copy, previously under the event monitor.
        // Keep the map's contents and all source identities unchanged.
        val controlledContents = object : Map<String, ByteArray> by contents {
            override val entries: Set<Map.Entry<String, ByteArray>>
                get() {
                    if (entryReads.incrementAndGet() == 2L) {
                        entered.countDown()
                        check(release.await(15, TimeUnit.SECONDS))
                    }
                    return contents.entries
                }
        }
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        val bounds = ScreenBounds(0, 0, 100, 100)
        val window = WindowSnapshot(3, "com.example.target", 1, bounds, true, true)
        val node = NodeSnapshot("root", "root-id", null, null, bounds, true, false, emptyList(), false)
        val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget(window.packageName), 1, 1, true, 1)
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, _ ->
            when (method.name) {
                "status" -> status
                "subscribe" -> AccessibilityReadResult.Success(AutoCloseable {})
                "activeWindow" -> AccessibilityReadResult.Success(window)
                "nodeSnapshot" -> AccessibilityReadResult.Success(node)
                else -> error("Unexpected platform method: " + method.name)
            }
        } as AccessibilityClient
        val runtime = PublicRuntimeImpl(platform)
        val receipts = ConcurrentLinkedQueue<Pair<RuntimeFact, ObservationSubmission>>()
        runtime.installRuntimeFactSink { fact ->
            if (fact.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.STOPPED,
                    RuntimeFactKind.ADMISSION, RuntimeFactKind.OWNERSHIP_RELEASED,
                    RuntimeFactKind.EXECUTION_STARTED)) {
                val result = when (fact.outcome) {
                    RuntimeFactOutcome.SUCCESS -> ObservationResult.SUCCESS
                    RuntimeFactOutcome.FAILURE -> ObservationResult.FAILURE
                    RuntimeFactOutcome.CANCELLED -> ObservationResult.CANCELLED
                    RuntimeFactOutcome.UNKNOWN -> ObservationResult.UNKNOWN
                }
                receipts.add(fact to observation.submit(ObservationRecord(
                    ObservationLevel.INFO, "runtime.foundation", fact.kind.name,
                    result, reason = fact.reason,
                    correlation = ObservationCorrelation(runId = "run-" + fact.generation,
                        generation = fact.generation, taskId = fact.taskId, transactionId = fact.transactionId),
                    nonSensitiveContentConfirmed = true), runtimeHandoff = true))
            }
        }
        val oldLease = AtomicReference<OperationLease>()
        val newLease = AtomicReference<OperationLease>()
        val oldExecuted = CountDownLatch(1)
        val newExecuted = CountDownLatch(1)
        assertTrue(runtime.register(object : RuntimeBusiness {
            override val id = "admission-isolation-test"
            override fun admissionRejection(page: PageSnapshot): String? = null
            override fun execute(lease: OperationLease): Long? {
                if (oldLease.compareAndSet(null, lease)) oldExecuted.countDown()
                else if (oldLease.get().generation != lease.generation &&
                    newLease.compareAndSet(null, lease)) newExecuted.countDown()
                return 30_000L
            }
        }))
        val firstReceipt = AtomicReference<ObservationSubmission>()
        val producer = Thread({
            firstReceipt.set(observation.submit(ObservationRecord(
                ObservationLevel.INFO, "app.lifecycle", "started", ObservationResult.SUCCESS,
                nonSensitiveContentConfirmed = true,
                attachments = listOf(ObservationAttachment("sample", "sample.bin",
                    "application/octet-stream", bytes.size.toLong(), hash,
                    AttachmentAvailability.AVAILABLE)),
                attachmentContents = controlledContents)))
        }, "observation-admission-test-producer")
        val restartEntered = CountDownLatch(1)
        val restarted = CountDownLatch(1)
        val restartGeneration = AtomicLong(-1)
        val restartError = AtomicReference<Throwable?>()
        val restart = Thread {
            restartEntered.countDown()
            try {
                runtime.stop()
                check(!runtime.isRunning())
                check(!runtime.isCurrent(checkNotNull(oldLease.get())))
                restartGeneration.set(runtime.start().value)
            } catch (error: Throwable) {
                restartError.set(error)
            } finally {
                restarted.countDown()
            }
        }
        try {
            val firstGeneration = runtime.start().value
            assertTrue("Original authorized business must execute", oldExecuted.await(5, TimeUnit.SECONDS))
            val original = checkNotNull(oldLease.get())
            assertEquals(firstGeneration, original.generation.value)
            assertTrue(runtime.isCurrent(original))
            producer.start()
            assertTrue("Ordinary event must reach actual attachment-copy preparation",
                entered.await(5, TimeUnit.SECONDS))
            restart.start()
            assertTrue("Stop/restart caller must begin", restartEntered.await(5, TimeUnit.SECONDS))
            val returnedBeforeRelease = restarted.await(2, TimeUnit.SECONDS)
            val executedBeforeRelease = returnedBeforeRelease && newExecuted.await(5, TimeUnit.SECONDS)
            // Release even on a red baseline, then verify both facts were real and
            // the failure was waiting, not a bad record or a broken test fixture.
            release.countDown()
            producer.join(5000)
            restart.join(5000)
            assertFalse(producer.isAlive)
            assertFalse(restart.isAlive)
            assertNull(restartError.get())
            assertTrue(firstReceipt.get() is ObservationSubmission.Accepted)
            val stop = receipts.single { it.first.kind == RuntimeFactKind.STOPPED }
            val next = receipts.single { it.first.kind == RuntimeFactKind.STARTED &&
                it.first.generation == restartGeneration.get() }
            assertEquals(firstGeneration, stop.first.generation)
            assertNotEquals(firstGeneration, restartGeneration.get())
            assertTrue(stop.second is ObservationSubmission.Accepted)
            assertTrue(next.second is ObservationSubmission.Accepted)
            assertTrue("User stop and restart must not wait for unrelated admission preparation",
                returnedBeforeRelease)
            assertTrue("New authorized business must execute while payload preparation remains paused",
                executedBeforeRelease)
            val replacement = checkNotNull(newLease.get())
            assertEquals(restartGeneration.get(), replacement.generation.value)
            assertNotEquals(original.rootTaskId, replacement.rootTaskId)
            assertFalse(runtime.isCurrent(original))
            assertTrue(runtime.isCurrent(replacement))
            val withdrawn = receipts.single { it.first.kind == RuntimeFactKind.OWNERSHIP_RELEASED &&
                it.first.taskId == original.rootTaskId }
            val admission = receipts.single { it.first.kind == RuntimeFactKind.ADMISSION &&
                it.first.taskId == replacement.rootTaskId && it.first.outcome == RuntimeFactOutcome.SUCCESS }
            val execution = receipts.first { it.first.kind == RuntimeFactKind.EXECUTION_STARTED &&
                it.first.taskId == replacement.rootTaskId }
            assertEquals(firstGeneration, withdrawn.first.generation)
            assertEquals(replacement.generation.value, admission.first.generation)
            assertEquals(admission.first.transactionId, execution.first.transactionId)
            assertTrue(listOf(withdrawn, admission, execution).all { it.second is ObservationSubmission.Accepted })
            listOf(stop, next, withdrawn, admission, execution).forEach { assertValidated(it.second) }
            assertTrue((withdrawn.second as ObservationSubmission.Accepted).sequence <
                (admission.second as ObservationSubmission.Accepted).sequence)
            assertTrue((admission.second as ObservationSubmission.Accepted).sequence <
                (execution.second as ObservationSubmission.Accepted).sequence)
        } finally {
            release.countDown()
            producer.join(5000)
            restart.join(5000)
            runtime.close()
            observation.close()
            for (name in listOf("worker", "nodeWorker")) {
                val thread = pipeline.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(pipeline) as? Thread
                thread?.join(5000)
            }
            root.deleteRecursively()
        }
    }

    @Test fun runtimeOwnFactPreparationMustNotHoldAuthorityThroughStopAndRestart() {
        val root = Files.createTempDirectory("runtime-own-fact-admission").toFile()
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blockOnce = AtomicBoolean(true)
        val bounds = ScreenBounds(0, 0, 100, 100)
        val window = WindowSnapshot(3, "com.example.target", 1, bounds, true, true)
        val node = NodeSnapshot("root", "root-id", null, null, bounds, true, false, emptyList(), false)
        val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget(window.packageName), 1, 1, true, 1)
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, _ ->
            when (method.name) {
                "status" -> status
                "subscribe" -> AccessibilityReadResult.Success(AutoCloseable {})
                "activeWindow" -> AccessibilityReadResult.Success(window)
                "nodeSnapshot" -> AccessibilityReadResult.Success(node)
                else -> error("Unexpected platform method: " + method.name)
            }
        } as AccessibilityClient
        val runtime = PublicRuntimeImpl(platform)
        val oldLease = AtomicReference<OperationLease>()
        val newLease = AtomicReference<OperationLease>()
        val oldExecuted = CountDownLatch(1)
        val newExecuted = CountDownLatch(1)
        val receipts = ConcurrentLinkedQueue<Pair<RuntimeFact, ObservationSubmission>>()
        runtime.installRuntimeFactSink { fact ->
            if (fact.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.STOPPED,
                    RuntimeFactKind.ADMISSION, RuntimeFactKind.OWNERSHIP_RELEASED,
                    RuntimeFactKind.EXECUTION_STARTED, RuntimeFactKind.PAGE_ISSUE)) {
                val attributes = buildMap {
                    fact.connectionGeneration?.let { put("connection_generation", it.toString()) }
                    fact.configurationGeneration?.let { put("configuration_generation", it.toString()) }
                    fact.windowRevision?.let { put("window_revision", it.toString()) }
                }
                val record = ObservationRecord.fromRuntime(
                    fact.kind.name, fact.outcome.name, fact.reason,
                    ObservationCorrelation(runId = "run-${fact.generation}", generation = fact.generation,
                        taskId = fact.taskId, transactionId = fact.transactionId, requestId = fact.waitRequestId,
                        pageIdentity = fact.pageVersion?.let { "page-$it" },
                        windowIdentity = fact.windowId?.let { "window-$it" }),
                    attributes, ObservationNature.valueOf(fact.nature.name), fact.gestureStatus?.name,
                    businessId = fact.businessId, roundOutcome = fact.roundOutcome?.name)
                val reported = if (fact.kind == RuntimeFactKind.PAGE_ISSUE &&
                    fact.reason == "BEFORE_INPUT_UNAVAILABLE") {
                    // Keep every actual mapped value. Pause only when the production
                    // admission validator traverses these values, not before submit,
                    // not a fake sink, and not an unrelated attachment producer.
                    val fields = record.attributes
                    record.copy(attributes = object : Map<String, String> by fields {
                        override val entries: Set<Map.Entry<String, String>>
                            get() {
                                if (Thread.currentThread().stackTrace.any {
                                        it.className.endsWith(".ObservationCodec") && it.methodName == "validate"
                                    } && blockOnce.compareAndSet(true, false)) {
                                    entered.countDown()
                                    check(release.await(15, TimeUnit.SECONDS))
                                }
                                return fields.entries
                            }
                    })
                } else record
                receipts.add(fact to observation.submit(reported, occurredAtNanos = System.nanoTime(),
                    runtimeHandoff = true))
            }
        }
        assertTrue(runtime.register(object : RuntimeBusiness {
            override val id = "own-fact-authority-test"
            override fun admissionRejection(page: PageSnapshot): String? = null
            override fun execute(lease: OperationLease): Long? {
                if (oldLease.compareAndSet(null, lease)) oldExecuted.countDown()
                else if (oldLease.get().generation != lease.generation &&
                    newLease.compareAndSet(null, lease)) newExecuted.countDown()
                return 30_000L
            }
        }))
        val reporter = Thread {
            runtime.reportPageFact(checkNotNull(oldLease.get()), "BEFORE_INPUT_UNAVAILABLE", RuntimeFactNature.NORMAL)
        }
        val restartEntered = CountDownLatch(1)
        val restarted = CountDownLatch(1)
        val restartGeneration = AtomicLong(-1)
        val restartError = AtomicReference<Throwable?>()
        val restart = Thread {
            restartEntered.countDown()
            try {
                runtime.stop()
                check(!runtime.isRunning())
                check(!runtime.isCurrent(checkNotNull(oldLease.get())))
                restartGeneration.set(runtime.start().value)
            } catch (error: Throwable) {
                restartError.set(error)
            } finally {
                restarted.countDown()
            }
        }
        try {
            val firstGeneration = runtime.start().value
            assertTrue("Original authorized business must execute", oldExecuted.await(5, TimeUnit.SECONDS))
            val original = checkNotNull(oldLease.get())
            assertTrue(runtime.isCurrent(original))
            reporter.start()
            assertTrue("Own source fact must reach actual codec validation", entered.await(5, TimeUnit.SECONDS))
            restart.start()
            assertTrue(restartEntered.await(5, TimeUnit.SECONDS))
            val returnedBeforeRelease = restarted.await(2, TimeUnit.SECONDS)
            val executedBeforeRelease = returnedBeforeRelease && newExecuted.await(5, TimeUnit.SECONDS)
            // On a red baseline finish the actual submissions before checking the
            // non-waiting contract, so an invalid record cannot masquerade as coupling.
            release.countDown()
            reporter.join(5000)
            restart.join(5000)
            assertFalse(reporter.isAlive)
            assertFalse(restart.isAlive)
            assertNull(restartError.get())
            assertTrue("Replacement business must eventually execute", newExecuted.await(5, TimeUnit.SECONDS))
            val replacement = checkNotNull(newLease.get())
            assertEquals(firstGeneration, original.generation.value)
            assertNotEquals(firstGeneration, replacement.generation.value)
            assertFalse(runtime.isCurrent(original))
            assertTrue(runtime.isCurrent(replacement))
            val report = receipts.single { it.first.kind == RuntimeFactKind.PAGE_ISSUE &&
                it.first.reason == "BEFORE_INPUT_UNAVAILABLE" }
            val stop = receipts.single { it.first.kind == RuntimeFactKind.STOPPED &&
                it.first.generation == firstGeneration }
            val withdrawn = receipts.single { it.first.kind == RuntimeFactKind.OWNERSHIP_RELEASED &&
                it.first.taskId == original.rootTaskId }
            val next = receipts.single { it.first.kind == RuntimeFactKind.STARTED &&
                it.first.generation == restartGeneration.get() }
            val admission = receipts.single { it.first.kind == RuntimeFactKind.ADMISSION &&
                it.first.taskId == replacement.rootTaskId && it.first.outcome == RuntimeFactOutcome.SUCCESS }
            val execution = receipts.first { it.first.kind == RuntimeFactKind.EXECUTION_STARTED &&
                it.first.taskId == replacement.rootTaskId }
            assertEquals(RuntimeFactNature.NORMAL, report.first.nature)
            assertEquals(firstGeneration, report.first.generation)
            assertEquals(original.rootTaskId, report.first.taskId)
            assertEquals(admission.first.transactionId, execution.first.transactionId)
            val ordered = listOf(report, stop, withdrawn, next, admission, execution)
            assertTrue(ordered.all { it.second is ObservationSubmission.Accepted })
            ordered.forEach { assertValidated(it.second) }
            val sequences = ordered.map { (it.second as ObservationSubmission.Accepted).sequence }
            assertTrue("Original source causality must remain ordered", sequences.zipWithNext().all { it.first < it.second })
            assertTrue("Stop/restart must not await the runtime's own observation validation",
                returnedBeforeRelease)
            assertTrue("New authorized execution must not await the old observation validation",
                executedBeforeRelease)
        } finally {
            release.countDown()
            reporter.join(5000)
            restart.join(5000)
            runtime.close()
            observation.close()
            for (name in listOf("worker", "nodeWorker")) {
                val thread = pipeline.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(pipeline) as? Thread
                thread?.join(5000)
            }
            root.deleteRecursively()
        }
    }

    @Test fun runtimeChildReturnAndPhysicalDrainDoNotAwaitObservationValidation() {
        val root = Files.createTempDirectory("runtime-child-drain-observation").toFile()
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blockOnce = AtomicBoolean(true)
        val bounds = ScreenBounds(0, 0, 100, 100)
        val window = WindowSnapshot(3, "com.example.target", 1, bounds, true, true)
        val node = NodeSnapshot("root", "root-id", null, null, bounds, true, false, emptyList(), false)
        val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget(window.packageName), 1, 1, true, 1)
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, _ ->
            when (method.name) {
                "status" -> status
                "subscribe" -> AccessibilityReadResult.Success(AutoCloseable {})
                "activeWindow" -> AccessibilityReadResult.Success(window)
                "nodeSnapshot" -> AccessibilityReadResult.Success(node)
                "validateActionWindow" -> AccessibilityReadResult.Success(node)
                else -> error("Unexpected platform method: " + method.name)
            }
        } as AccessibilityClient
        val runtime = PublicRuntimeImpl(platform)
        val records = ConcurrentLinkedQueue<Pair<RuntimeFact, ObservationSubmission>>()
        val lease = AtomicReference<OperationLease>()
        val executed = CountDownLatch(1)
        val sampledWhileUnknown = AtomicReference<PageSnapshot>()
        val results = ConcurrentLinkedQueue<ChildAuthorization>()
        val actionReceipt = AtomicReference<RuntimeActionReceipt>()
        val drained = ConcurrentLinkedQueue<String>()
        val listener = AtomicReference<GestureListener>()
        fun await(condition: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!condition() && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue("Expected actual runtime progress", condition())
        }
        runtime.installRuntimeFactSink(segmentSink = { fact ->
            records.add(fact to submitRuntimeObservation(observation, fact, platform))
        }) { fact ->
            if (fact.kind == RuntimeFactKind.PAGE_SNAPSHOT) {
                // Observe the actual detached sample, not a grant of current page authority.
                fact.pageSnapshot?.let(sampledWhileUnknown::set)
            } else if (fact.kind == RuntimeFactKind.PAGE_ISSUE && fact.reason == "TEST_ACTION_RESULT_UNCONFIRMED") {
                records.add(fact to submitRuntimeObservation(observation, fact, platform))
            } else if (fact.kind in setOf(RuntimeFactKind.ADMISSION, RuntimeFactKind.CHILD_AUTHORIZED,
                    RuntimeFactKind.CHILD_RESULT_CONSUMED, RuntimeFactKind.ACTION_REQUESTED,
                    RuntimeFactKind.ACTION_DISPATCHED, RuntimeFactKind.ACTION_RECEIPT_WAIT_STARTED,
                    RuntimeFactKind.ACTION_RESULT, RuntimeFactKind.ACTION_CHANNEL_RELEASED)) {
                val attributes = buildMap {
                    fact.connectionGeneration?.let { put("connection_generation", it.toString()) }
                    fact.configurationGeneration?.let { put("configuration_generation", it.toString()) }
                    fact.windowRevision?.let { put("window_revision", it.toString()) }
                    fact.parentTransactionId?.let { put("parent_transaction_id", it) }
                    fact.gestureSegment?.let { segment ->
                        put("gesture_segment_index", segment.index.toString())
                        put("gesture_segment_elapsed_ms", "ms${segment.elapsedMs}")
                        put("gesture_segment_duration_ms", segment.segmentDurationMs.toString())
                        put("gesture_plan_duration_ms", segment.plannedDurationMs.toString())
                        segment.status?.let { put("gesture_segment_status", it.name) }
                    }
                }
                val record = ObservationRecord.fromRuntime(fact.kind.name, fact.outcome.name,
                    fact.reason, ObservationCorrelation(runId = "run-${fact.generation}",
                        generation = fact.generation, taskId = fact.taskId,
                        transactionId = fact.transactionId, actionId = fact.actionId,
                        requestId = fact.waitRequestId, pageIdentity = fact.pageVersion?.let { "page-$it" },
                        windowIdentity = fact.windowId?.let { "window-$it" }),
                    attributes, ObservationNature.valueOf(fact.nature.name), fact.gestureStatus?.name,
                    businessId = fact.businessId, roundOutcome = fact.roundOutcome?.name,
                    childResultStatus = fact.childResultStatus?.name, waitObject = fact.waitObject,
                    waitLimitMs = fact.waitLimitMs, gestureKind = fact.gestureKind,
                    gestureDirection = fact.gestureDirection,
                    gestureBounds = fact.gestureBounds?.let {
                        ObservationFaultBounds(it.left, it.top, it.right, it.bottom)
                    }, gestureDurationMs = fact.gestureDurationMs, gestureReason = fact.gestureReason,
                    generatedGestureStart = fact.generatedGestureStart ?: fact.gestureSegment?.generatedStart,
                    generatedGestureEnd = fact.generatedGestureEnd ?: fact.gestureSegment?.generatedEnd)
                val reported = if (fact.kind == RuntimeFactKind.CHILD_AUTHORIZED) {
                    val fields = record.attributes
                    record.copy(attributes = object : Map<String, String> by fields {
                        override val entries: Set<Map.Entry<String, String>>
                            get() {
                                if (Thread.currentThread().stackTrace.any {
                                        it.className.endsWith(".ObservationCodec") && it.methodName == "validate"
                                    } && blockOnce.compareAndSet(true, false)) {
                                    entered.countDown()
                                    check(release.await(30, TimeUnit.SECONDS))
                                }
                                return fields.entries
                            }
                    })
                } else record
                records.add(fact to observation.submit(reported, runtimeHandoff = true))
            }
        }
        runtime.bindGestureHost(status.connectionGeneration, object : GestureApi {
            override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                listener.set(callback)
                return true
            }
            override fun cancel(id: String) = true
            override fun close() = Unit
        })
        val child = object : RuntimeTransaction {
            override val id = "child"
        }
        val nested = object : RuntimeTransaction {
            override val id = "nested"
            override fun onActionResult(receipt: RuntimeActionReceipt) { actionReceipt.set(receipt) }
            override fun onActionChannelReleased(actionId: String) { drained.add(actionId) }
        }
        assertTrue(runtime.register(object : RuntimeBusiness {
            override val id = "child-drain-test"
            override fun admissionRejection(page: PageSnapshot): String? = null
            override fun execute(issued: OperationLease): Long? {
                if (lease.compareAndSet(null, issued)) executed.countDown()
                return 30_000L
            }
        }))
        try {
            runtime.start()
            assertTrue(executed.await(5, TimeUnit.SECONDS))
            val parent = checkNotNull(lease.get())
            val rootPage = checkNotNull(pageOrNull(runtime.requestPage(parent, PageDemand.Existing)))
            val first = checkNotNull(runtime.authorizeChild(parent, rootPage.version, child) { auth, _ ->
                assertFalse(runtime.isCurrent(parent))
                results.add(auth)
            })
            assertTrue("Child grant must reach actual observation validation", entered.await(5, TimeUnit.SECONDS))
            val firstFact = records.single { it.first.kind == RuntimeFactKind.CHILD_AUTHORIZED }
            val firstSubmission = firstFact.second as ObservationSubmission.Accepted
            val childPage = checkNotNull(pageOrNull(runtime.requestPage(first, PageDemand.Existing)))
            val second = checkNotNull(runtime.authorizeChild(first, childPage.version, nested) { auth, _ ->
                assertFalse(runtime.isCurrent(first))
                results.add(auth)
            })
            val nestedPage = checkNotNull(pageOrNull(runtime.requestPage(second, PageDemand.Existing)))
            assertTrue(runtime.isCurrent(second))
            assertFalse(runtime.isCurrent(first))
            assertFalse(runtime.isCurrent(parent))
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("child-drain-action", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            val version = nestedPage.version
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(second, version, request, locateTarget = { page ->
                ScreenBounds(rect.left, rect.top, rect.right, rect.bottom).takeIf { page.nodes.viewId == node.viewId }
            }))
            val guard = runtime.gestureGuard(status.connectionGeneration)
            assertTrue(guard.dispatchIfAllowed(request, rect, 0) { markAttempted -> markAttempted(); true })
            val callback = checkNotNull(listener.get())
            checkNotNull(callback.onSegmentFact)(request.id, GestureSegmentFact(0, 5L, 100L, 100L, null,
                10f to 10f, 20f to 20f))
            callback.onReceiptWaitStarted(request.id, 3100L)
            callback.onResult(GestureResult(request.id, GestureStatus.UNKNOWN,
                "platform_callback_timeout", faultConfirmed = true))
            val unknown = checkNotNull(actionReceipt.get())
            assertSame(second, unknown.authorization)
            assertEquals(GestureStatus.UNKNOWN, unknown.result.status)
            assertEquals(version, unknown.pageVersion)
            val success = ChildResult(ChildResult.Status.COMPLETED, true)
            await { (sampledWhileUnknown.get()?.version ?: 0L) > version }
            val detached = checkNotNull(sampledWhileUnknown.get())
            assertFalse(runtime.isPageCurrent(second, detached))
            assertFalse(runtime.completeChild(second, detached.version, success))
            // Without a returned-page requirement, the unresolved physical slot must still block completion.
            assertTrue(runtime.isCurrent(second))
            assertFalse(runtime.completeChild(second, 0L,
                ChildResult(ChildResult.Status.UNKNOWN, false, "LOCAL_TERMINAL_UNRETURNED")))
            assertFalse(runtime.release(parent))
            assertFalse(guard.dispatchIfAllowed(request, rect, 0) { error("Unknown action dispatched twice") })
            callback.onDrained(request.id)
            assertEquals(listOf(request.id), drained.toList())
            assertTrue(runtime.isCurrent(second))
            runtime.reportPageFact(second, "TEST_ACTION_RESULT_UNCONFIRMED", RuntimeFactNature.ANOMALY,
                actionId = request.id)
            var fresh: PageSnapshot? = null
            await {
                fresh = pageOrNull(runtime.requestPage(second, PageDemand.Existing))
                fresh?.let { runtime.isPageCurrent(second, it) } == true
            }
            val returned = checkNotNull(fresh)
            val before = childPage.version
            assertTrue(runtime.completeChild(second, returned.version, success))
            assertEquals(listOf(second), results.toList())
            assertTrue(runtime.isCurrent(first))
            assertFalse(runtime.isCurrent(second))
            val parentPage = checkNotNull(pageOrNull(runtime.requestPage(first, PageDemand.Existing)))
            assertTrue(parentPage.version > before)
            assertTrue(runtime.completeChild(first, parentPage.version, success))
            assertEquals(listOf(second, first), results.toList())
            assertTrue(runtime.isCurrent(parent))
            callback.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
            callback.onDrained(request.id)
            assertSame(unknown, actionReceipt.get())
            assertEquals(listOf(request.id), drained.toList())
            assertTrue(runtime.isCurrent(parent))
            val grants = records.filter { it.first.kind == RuntimeFactKind.CHILD_AUTHORIZED }
            val handoffs = records.filter { it.first.kind == RuntimeFactKind.CHILD_RESULT_CONSUMED }
            val action = records.single { it.first.kind == RuntimeFactKind.ACTION_RESULT }
            val drain = records.single { it.first.kind == RuntimeFactKind.ACTION_CHANNEL_RELEASED }
            val dispatched = records.single { it.first.kind == RuntimeFactKind.ACTION_DISPATCHED }
            val segment = records.single { it.first.kind == RuntimeFactKind.ACTION_SEGMENT_DISPATCHED }
            val sourceIssue = records.single { it.first.reason == "TEST_ACTION_RESULT_UNCONFIRMED" }
            assertEquals(action.first.actionId, sourceIssue.first.actionId)
            assertEquals(action.first.transactionId, sourceIssue.first.transactionId)
            assertEquals(RuntimeFactNature.ANOMALY, sourceIssue.first.nature)
            assertEquals(2, grants.size)
            assertEquals(2, handoffs.size)
            assertEquals(grants[0].first.transactionId, grants[1].first.parentTransactionId)
            assertEquals(grants[1].first.transactionId, handoffs[0].first.transactionId)
            assertEquals(grants[0].first.transactionId, handoffs[1].first.transactionId)
            assertEquals(grants[1].first.transactionId, action.first.transactionId)
            assertEquals(dispatched.first.actionId, action.first.actionId)
            assertEquals(action.first.actionId, drain.first.actionId)
            assertEquals(RuntimeFactOutcome.UNKNOWN, action.first.outcome)
            assertEquals("platform_callback_timeout", action.first.reason)
            assertTrue(action.first.faultConfirmed)
            assertNotNull(action.first.faultContext)
            val ordered = listOf(grants[0], grants[1], dispatched, segment, action, drain, sourceIssue, handoffs[0], handoffs[1])
            assertTrue(ordered.all { it.first.taskId == parent.rootTaskId &&
                it.first.generation == parent.generation.value && it.second is ObservationSubmission.Accepted })
            val sequences = ordered.map { (it.second as ObservationSubmission.Accepted).sequence }
            assertTrue(sequences.zipWithNext().all { it.first < it.second })
            assertFalse("All authority transitions must finish before observation validation resumes",
                (firstSubmission.javaClass.getDeclaredField("association").apply { isAccessible = true }
                    .get(firstSubmission) as CompletableFuture<*>).isDone)
            release.countDown()
            ordered.forEach { assertValidated(it.second) }
            // Association completion is not a persistence barrier. Read the actual
            // archived facts through the public export contract, keyed by event ID.
            val expected = (listOf(action, drain, segment, sourceIssue) + handoffs).map {
                (it.second as ObservationSubmission.Accepted).eventId
            }
            fun matches(line: String, key: String, value: String): Boolean =
                line.contains("\"$key\":\"$value\"")
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var events: List<String>
            do {
                val done = CountDownLatch(1)
                val result = AtomicReference<ObservationExportResult>()
                val handle = observation.export { result.set(it); done.countDown() }
                if (!done.await(5, TimeUnit.SECONDS)) {
                    handle.close()
                    throw AssertionError("Observation export did not finish")
                }
                val exported = checkNotNull(result.get())
                assertEquals(ObservationExportStatus.SUCCESS, exported.status)
                val archive = checkNotNull(exported.file)
                events = try {
                    ZipFile(archive).use { zip ->
                        zip.entries().toList().filter { it.name.endsWith("/events.jsonl") }.flatMap { entry ->
                            zip.getInputStream(entry).bufferedReader().use { it.readLines() }
                        }
                    }
                } finally {
                    assertTrue(archive.delete())
                }
                if (expected.all { id -> events.any { matches(it, "eventId", id) } }) break
                Thread.sleep(5)
            } while (System.nanoTime() < deadline)
            fun persisted(submission: ObservationSubmission): String {
                val id = (submission as ObservationSubmission.Accepted).eventId
                return events.single { matches(it, "eventId", id) }
            }
            val event = persisted(action.second)
            val segmentEvent = persisted(segment.second)
            assertTrue(matches(segmentEvent, "eventType", RuntimeFactKind.ACTION_SEGMENT_DISPATCHED.name))
            assertTrue(matches(segmentEvent, "transactionId", checkNotNull(segment.first.transactionId)))
            assertTrue(matches(segmentEvent, "actionId", checkNotNull(segment.first.actionId)))
            assertTrue(matches(segmentEvent, "gesture_segment_index", "0"))
            assertTrue(matches(segmentEvent, "gesture_segment_elapsed_ms", "ms5"))
            assertTrue(matches(segmentEvent, "generated_gesture_start_px", "10.0,10.0"))
            assertTrue(matches(event, "nature", ObservationNature.FAULT.name))
            assertTrue(matches(event, "result", ObservationResult.UNKNOWN.name))
            assertTrue(matches(event, "reason", "platform_callback_timeout"))
            assertTrue(matches(event, "gesture_status", "UNKNOWN"))
            assertTrue(event.contains("\"incident\":{") && Regex("\"incidentId\":\"[^\"]+\"").containsMatchIn(event))
            assertTrue(matches(event, "transactionId", checkNotNull(action.first.transactionId)))
            assertTrue(matches(event, "actionId", checkNotNull(action.first.actionId)))
            val sourceIssueEvent = persisted(sourceIssue.second)
            assertTrue(matches(sourceIssueEvent, "actionId", checkNotNull(action.first.actionId)))
            assertTrue(matches(sourceIssueEvent, "transactionId", checkNotNull(action.first.transactionId)))
            assertTrue(matches(sourceIssueEvent, "nature", ObservationNature.ANOMALY.name))
            val drainEvent = persisted(drain.second)
            assertTrue(matches(drainEvent, "fault_boundary", "ACTION_ENDED"))
            handoffs.forEach { (fact, submission) ->
                val consumed = persisted(submission)
                assertTrue(matches(consumed, "fault_boundary", "TRANSACTION_ENDED"))
                assertTrue(matches(consumed, "parent_transaction_id", checkNotNull(fact.parentTransactionId)))
            }
        } finally {
            release.countDown()
            runtime.close()
            observation.close()
            for (workerName in listOf("worker", "nodeWorker")) {
                val thread = pipeline.javaClass.getDeclaredField(workerName)
                    .apply { isAccessible = true }.get(pipeline) as? Thread
                thread?.join(5000)
            }
            root.deleteRecursively()
        }
    }

    @Test fun storageCommitAndReceiptDoNotAwaitObservationValidation() {
        val root = Files.createTempDirectory("storage-observation-authority").toFile()
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blockOnce = AtomicBoolean(true)
        val failSave = AtomicBoolean(false)
        val saves = AtomicLong()
        val records = ConcurrentLinkedQueue<Pair<DataFact, ObservationSubmission>>()
        // Use the actual data owner and its existing storage boundary. The fixture
        // supplies only load/save, not a parallel task state machine or receipt policy.
        val storageType = Class.forName("com.freedom.conversation.storage.ConversationStorage")
        val stateType = Class.forName("com.freedom.conversation.storage.State")
        val saved = AtomicReference(stateType.getDeclaredConstructor()
            .apply { isAccessible = true }.newInstance())
        val storage = Proxy.newProxyInstance(storageType.classLoader, arrayOf(storageType)) { _, method, args ->
            when (method.name) {
                "load" -> saved.get()
                "save" -> {
                    check(!failSave.get())
                    saved.set(checkNotNull(args)[0])
                    saves.incrementAndGet()
                    null
                }
                else -> error("Unexpected storage method: " + method.name)
            }
        }
        val constructor = ConversationData::class.java.getDeclaredConstructor(
            storageType, Function0::class.java, Function1::class.java).apply { isAccessible = true }
        val clock: () -> Long = { 1000L }
        val sink: (DataFact) -> Unit = { fact ->
            val record = ObservationRecord.fromStorage(fact.kind.name,
                ObservationCorrelation(taskId = fact.taskDigest, actionId = fact.dispatchDigest),
                fact.faultConfirmed)
            val reported = if (fact.kind == DataFactKind.DRAFT_PREPARED) {
                // Pause only the actual full codec validation, including its
                // comparison of the original source and detached empty fields.
                val fields = record.attributes
                record.copy(attributes = object : Map<String, String> by fields {
                    override val size: Int
                        get() {
                            if (Thread.currentThread().stackTrace.any {
                                    it.className.endsWith(".ObservationCodec") && it.methodName == "validate"
                                } && blockOnce.compareAndSet(true, false)) {
                                entered.countDown()
                                check(release.await(30, TimeUnit.SECONDS))
                            }
                            return fields.size
                        }
                })
            } else record
            records.add(fact to observation.submit(reported, runtimeHandoff = true))
        }
        val data = constructor.newInstance(storage, clock, sink) as ConversationData
        val executor = Executors.newSingleThreadExecutor()
        val scope = ConversationScope("momo", "account", "contact", "conversation")
        try {
            data.enqueue(ReplyRequest(scope, "storage-test", emptyList()))
            val claim = data.claim(scope, "storage-test").task
            val claimId = checkNotNull(claim.claimId)
            val before = saves.get()
            val prepared = executor.submit<ReplyTask> {
                data.prepare(scope, "storage-test", claimId, listOf("synthetic-reply"))
            }
            assertTrue("Actual draft report must reach full validation", entered.await(5, TimeUnit.SECONDS))
            assertEquals(before + 1, saves.get())
            val draft = prepared.get(5, TimeUnit.SECONDS)
            assertEquals(TaskState.EXECUTING, draft.state)
            assertEquals(1, data.task(scope, "storage-test")?.segments?.size)
            val ticket = data.reserveDispatch(scope, "storage-test", claimId, 0,
                "synthetic-reply", "dispatch-test")
            assertEquals(TaskState.SEND_UNKNOWN, data.task(scope, "storage-test")?.state)
            val completed = data.confirm(ticket, SendReceipt("receipt-test", "observed-test",
                ticket.textHash, "synthetic-reply"))
            assertEquals(TaskState.COMPLETED, completed.state)
            val silent: (DataFact) -> Unit = {}
            val restored = constructor.newInstance(storage, clock, silent) as ConversationData
            assertEquals(TaskState.COMPLETED, restored.task(scope, "storage-test")?.state)
            assertEquals(before + 3, saves.get())
            val successful = records.filter { it.first.kind in setOf(DataFactKind.DRAFT_PREPARED,
                DataFactKind.DISPATCH_RESERVED, DataFactKind.SEND_CONFIRMED, DataFactKind.TASK_COMPLETED) }
            assertEquals(listOf(DataFactKind.DRAFT_PREPARED, DataFactKind.DISPATCH_RESERVED,
                DataFactKind.SEND_CONFIRMED, DataFactKind.TASK_COMPLETED), successful.map { it.first.kind })
            assertTrue(successful.all { it.first.taskDigest == successful.first().first.taskDigest &&
                it.second is ObservationSubmission.Accepted })
            assertEquals(successful[1].first.dispatchDigest, successful[2].first.dispatchDigest)
            assertNotNull(successful[1].first.dispatchDigest)
            val sequences = successful.map { (it.second as ObservationSubmission.Accepted).sequence }
            assertTrue(sequences.zipWithNext().all { it.first < it.second })

            data.enqueue(ReplyRequest(scope, "failed-storage", emptyList()))
            val failing = data.claim(scope, "failed-storage").task
            failSave.set(true)
            val beforeFailure = saves.get()
            try {
                data.prepare(scope, "failed-storage", checkNotNull(failing.claimId), listOf("not-saved"))
                fail("Failed save must not return a prepared draft")
            } catch (e: ConversationDataException) {
                assertEquals(DataError.STORAGE_FAILED, e.code)
            } finally {
                failSave.set(false)
            }
            assertEquals(beforeFailure, saves.get())
            assertEquals(1, records.count { it.first.kind == DataFactKind.DRAFT_PREPARED })
            val failed = records.single { it.first.kind == DataFactKind.STORAGE_FAILED }
            assertTrue(failed.first.faultConfirmed)
            assertNotEquals(successful.first().first.taskDigest, failed.first.taskDigest)
            val first = successful.first().second as ObservationSubmission.Accepted
            val association = first.javaClass.getDeclaredField("association").apply { isAccessible = true }
                .get(first) as CompletableFuture<*>
            assertFalse("Storage must complete while the observation writer remains blocked", association.isDone)
            release.countDown()
            successful.forEach { assertValidated(it.second) }
            assertValidated(failed.second)
        } finally {
            release.countDown()
            executor.shutdownNow()
            observation.close()
            for (workerName in listOf("worker", "nodeWorker")) {
                val thread = pipeline.javaClass.getDeclaredField(workerName)
                    .apply { isAccessible = true }.get(pipeline) as? Thread
                thread?.join(5000)
            }
            root.deleteRecursively()
        }
    }

    @Test fun actualInputExecutionAndDiagnosticReadReturnWhileWriterValidationIsBlocked() {
        val root = Files.createTempDirectory("input-accessibility-observation").toFile()
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blockOnce = AtomicBoolean(true)
        val executor = Executors.newSingleThreadExecutor()
        val inputReceipts = mutableListOf<ObservationSubmission>()
        val diagnosticReceipts = mutableListOf<ObservationSubmission>()
        val rootId = "a".repeat(64)
        val leaf = "b".repeat(64)
        val scope = "private-messages/7/$rootId/$leaf"
        val roundOrigin = parseRoundScope(scope)
        val requestId = "input-contract"
        val text = "测试文字"
        var editor = ""
        var reads = 0
        val writes = mutableListOf<String>()
        val pauses = mutableListOf<Long>()

        fun report(record: ObservationRecord, block: Boolean = false) {
            val projected = if (block) {
                val fields = record.attributes
                record.copy(attributes = object : Map<String, String> by fields {
                    override val entries: Set<Map.Entry<String, String>>
                        get() {
                            if (Thread.currentThread().stackTrace.any {
                                    it.className.endsWith(".ObservationCodec") && it.methodName == "validate"
                                } && blockOnce.compareAndSet(true, false)) {
                                entered.countDown()
                                check(release.await(30, TimeUnit.SECONDS))
                            }
                            return fields.entries
                        }
                })
            } else record
            inputReceipts += observation.submit(projected, runtimeHandoff = true)
        }

        // Use the production execution owner, including its actual busy flag,
        // segmented writes and readback. Only the editor and clock are fixtures.
        val inputType = Class.forName("com.freedom.input.execution.InputExecution")
        val access: (String, EditorOperation) -> EditorOutcome = { target, op ->
            check(target == "editor")
            when (op) {
                EditorOperation.Read -> { reads++; EditorOutcome.Text(editor) }
                is EditorOperation.Replace -> {
                    check(op.expected == editor)
                    editor = op.replacement
                    writes += editor
                    EditorOutcome.Accepted
                }
            }
        }
        val dwell: () -> Long = { 500L }
        val pause: (Long) -> Unit = { pauses += it }
        val choose: (List<Int>) -> Int = { it.first() }
        val input = inputType.getDeclaredConstructor(Function2::class.java, Function0::class.java,
            Function1::class.java, Function1::class.java).apply { isAccessible = true }
            .newInstance(access, dwell, pause, choose)
        // Select the actual instance entry by its JVM signature. Compiler-generated
        // static helpers for enter's local functions can share its prefix and arity.
        val enter = inputType.getDeclaredMethod(
            "enter", Any::class.java, String::class.java, String::class.java,
            Long::class.javaObjectType, Function0::class.java, Function2::class.java,
            Function0::class.java
        ).apply { isAccessible = true }
        val cancelled: () -> Boolean = { false }
        val started: () -> Unit = {
            report(ObservationRecord.fromInput(requestId, text.length, 0, 0, false,
                started = true).withRoundOrigin(roundOrigin), block = true)
        }
        val progress: (Int, Int) -> Unit = { confirmed, attempted ->
            report(ObservationRecord.fromInput(requestId, text.length, confirmed, attempted, false)
                .withRoundOrigin(roundOrigin))
        }
        val diagnosticType = Class.forName("com.freedom.accessibility.service.AccessibilityDiagnostics")
        val diagnostics = diagnosticType.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        val sink: (AccessibilityDiagnostic) -> Unit = { fact ->
            diagnosticReceipts += observation.submit(ObservationRecord.fromAccessibility(
                fact.kind.name, fact.reason?.name, ObservationCorrelation(generation = fact.connectionGeneration),
                buildMap {
                    put("configuration_generation", fact.configurationGeneration.toString())
                    put("count", fact.count.toString())
                    fact.capturePurpose?.let { put("capture_purpose", it.name) }
                    fact.captureStage?.let { put("screenshot_stage", it.name) }
                    fact.screenshotErrorCode?.let { put("screenshot_error_code", it.toString()) }
                    fact.requestedWindowId?.let { put("requested_window", "window-$it") }
                }, fact.faultConfirmed), runtimeHandoff = true)
        }
        // Exercise the current composition entry with an archive consumer only.
        diagnosticType.getDeclaredMethod("install", Function0::class.java, Function1::class.java)
            .apply { isAccessible = true }.invoke(diagnostics, null, sink)
        val captureRejected = diagnosticType.getDeclaredMethod(
            "captureRejected", AccessibilityStatus::class.java, CapturePurpose::class.java,
            Int::class.javaObjectType, AccessibilityReadResult.Rejected::class.java
        ).apply { isAccessible = true }
        try {
            assertValidated(observation.submit(ObservationRecord.fromRuntime("ADMISSION", "SUCCESS", null,
                ObservationCorrelation(runId = "run-7", generation = 7, taskId = rootId, transactionId = leaf),
                emptyMap(), ObservationNature.NORMAL, null, businessId = "private-messages"), runtimeHandoff = true))
            val completed = executor.submit<InputResult> {
                (enter.invoke(input, "editor", "", text, null, started, progress, cancelled) as InputResult)
                    .also { result ->
                        report(ObservationRecord.fromInput(requestId, text.length,
                            result.confirmedUtf16Length, result.attemptedSegments, result.lastWriteUnverified,
                            result.status.name, nature = ObservationNature.valueOf(result.nature))
                            .withRoundOrigin(roundOrigin))
                    }
            }
            assertTrue("Actual input-start full validation must be reached", entered.await(5, TimeUnit.SECONDS))
            val result = completed.get(5, TimeUnit.SECONDS)
            assertEquals(InputStatus.COMPLETE, result.status)
            assertEquals(text, editor)
            assertEquals(text.length, result.confirmedUtf16Length)
            assertTrue(writes.size > 1)
            assertEquals(writes.size, result.attemptedSegments)
            assertEquals(writes.size + 1, reads)
            assertEquals(writes.size, pauses.size)
            assertTrue(pauses.all { it == 500L })
            assertFalse(result.lastWriteUnverified)
            assertEquals(writes.size + 2, inputReceipts.size)

            // A second invocation must acquire the actual busy flag after the
            // first returned, even though its reports are not yet validated.
            val quietStart: () -> Unit = {}
            val quietProgress: (Int, Int) -> Unit = { _, _ -> }
            val next = executor.submit<InputResult> {
                enter.invoke(input, "editor", text, text, null, quietStart, quietProgress, cancelled) as InputResult
            }.get(5, TimeUnit.SECONDS)
            assertEquals(InputStatus.COMPLETE, next.status)
            assertEquals(text.length, next.confirmedUtf16Length)

            val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
                AccessibilityTarget("com.example.target"), 2L, 3L, true, 4L)
            val original = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
                captureStage = CaptureStage.PLATFORM_CALLBACK, screenshotErrorCode = 6)
            val returned = executor.submit<Any> {
                captureRejected.invoke(diagnostics, status, CapturePurpose.BUSINESS, 9, original)
            }.get(5, TimeUnit.SECONDS)
            assertSame(original, returned)
            assertEquals(1, diagnosticReceipts.size)
            val receipts = (inputReceipts + diagnosticReceipts).map { it as ObservationSubmission.Accepted }
            assertTrue(receipts.zipWithNext().all { it.first.sequence < it.second.sequence })
            val association = receipts.first().javaClass.getDeclaredField("association")
                .apply { isAccessible = true }.get(receipts.first()) as CompletableFuture<*>
            assertFalse("Actual execution and platform return must not await writer validation", association.isDone)
            release.countDown()
            receipts.forEach(::assertValidated)
        } finally {
            release.countDown()
            executor.shutdownNow()
            observation.close()
            for (workerName in listOf("worker", "nodeWorker")) {
                val thread = pipeline.javaClass.getDeclaredField(workerName)
                    .apply { isAccessible = true }.get(pipeline) as? Thread
                thread?.join(5000)
            }
            root.deleteRecursively()
        }
    }

    /** One test-local pause at actual full validation; never a production hook or a replacement writer. */
    private class WriterProbe : AutoCloseable {
        private val root = Files.createTempDirectory("actual-source-observation").toFile()
        val observation = Observation::class.java.getDeclaredConstructor(File::class.java)
            .apply { isAccessible = true }.newInstance(root)
        private val pipeline = Observation::class.java.getDeclaredField("pipeline")
            .apply { isAccessible = true }.get(observation)
        private val entered = CountDownLatch(1)
        private val release = CountDownLatch(1)
        private val once = AtomicBoolean(true)
        val executor = Executors.newSingleThreadExecutor()
        val receipts = ConcurrentLinkedQueue<ObservationSubmission>()

        fun submit(record: ObservationRecord, pause: Boolean = false): ObservationSubmission {
            val source = if (pause) {
                val fields = record.attributes
                record.copy(attributes = object : Map<String, String> by fields {
                    override val size: Int
                        get() {
                            if (Thread.currentThread().stackTrace.any {
                                    it.className.endsWith(".ObservationCodec") && it.methodName == "validate"
                                } && once.compareAndSet(true, false)) {
                                entered.countDown()
                                check(release.await(30, TimeUnit.SECONDS))
                            }
                            return fields.size
                        }
                })
            } else record
            return observation.submit(source, runtimeHandoff = true).also { receipts.add(it) }
        }

        fun awaitBlocked() = assertTrue("Actual writer validation must be reached", entered.await(5, TimeUnit.SECONDS))

        fun assertStillBlocked(first: ObservationSubmission = receipts.first()) {
            val accepted = first as ObservationSubmission.Accepted
            val association = accepted.javaClass.getDeclaredField("association").apply { isAccessible = true }
                .get(accepted) as CompletableFuture<*>
            assertFalse("Producer must finish before the paused validation", association.isDone)
        }

        fun resume() = release.countDown()

        override fun close() {
            release.countDown()
            executor.shutdownNow()
            observation.close()
            for (workerName in listOf("worker", "nodeWorker")) {
                val thread = pipeline.javaClass.getDeclaredField(workerName)
                    .apply { isAccessible = true }.get(pipeline) as? Thread
                thread?.join(5000)
            }
            root.deleteRecursively()
        }
    }

    @Test fun actualAiGenerationAndCancellationDoNotAwaitObservationValidation() {
        WriterProbe().use { probe ->
            val repositoryType = Class.forName("com.freedom.ai.config.AiSettingsRepository")
            val storedType = Class.forName("com.freedom.ai.config.StoredSettings")
            val stored = storedType.getDeclaredConstructor(ModelSettings::class.java, String::class.java,
                Personalization::class.java, Long::class.javaPrimitiveType!!)
                .apply { isAccessible = true }.newInstance(ModelSettings(), "unit-test-key", Personalization(), 1L)
            val repository = Proxy.newProxyInstance(repositoryType.classLoader, arrayOf(repositoryType)) { _, method, _ ->
                when (method.name) {
                    "load" -> stored
                    else -> error("Unexpected repository access: " + method.name)
                }
            }
            val active = AtomicBoolean(true)
            val cancelAtHeaders = AtomicBoolean(false)
            val disconnects = AtomicLong()
            val calls = AtomicLong()
            val facts = ConcurrentLinkedQueue<AiFact>()
            // Exercise the actual HTTP transport and model protocol. Only the
            // HTTPS connection is synthetic; no external request or real key.
            val draft = """{"action":"REPLY","reason":"NORMAL","draft":"挺开心的"}"""
            val response = org.json.JSONObject().put("choices", org.json.JSONArray().put(
                org.json.JSONObject().put("finish_reason", "stop")
                    .put("message", org.json.JSONObject().put("content", draft))))
                .put("usage", org.json.JSONObject().put("prompt_tokens", 4).put("completion_tokens", 3)).toString()
            val connect: (java.net.URL) -> javax.net.ssl.HttpsURLConnection = { url ->
                calls.incrementAndGet()
                object : javax.net.ssl.HttpsURLConnection(url) {
                    override fun connect() {}
                    override fun disconnect() { disconnects.incrementAndGet() }
                    override fun usingProxy() = false
                    override fun getCipherSuite() = "test"
                    override fun getLocalCertificates(): Array<java.security.cert.Certificate>? = null
                    override fun getServerCertificates(): Array<java.security.cert.Certificate>? = null
                    override fun getOutputStream() = java.io.ByteArrayOutputStream()
                    override fun getResponseCode(): Int {
                        if (cancelAtHeaders.get()) active.set(false)
                        return 200
                    }
                    override fun getHeaderField(name: String?) = if (name == "x-request-id") "request-123" else null
                    override fun getInputStream() = response.byteInputStream()
                }
            }
            val transportType = Class.forName("com.freedom.ai.generation.AiTransport")
            val http = Class.forName("com.freedom.ai.generation.AiHttp")
                .getDeclaredConstructor(Function1::class.java).apply { isAccessible = true }.newInstance(connect)
            val report: (AiFact) -> Unit = { fact ->
                facts.add(fact)
                val record = ObservationRecord.fromAi(fact.code, fact.provider?.name, fact.attempt,
                    fact.attributes["elapsedMs"], ObservationCorrelation(taskId = fact.taskDigest,
                        actionId = fact.requestDigest),
                    nature = when (fact.nature) {
                        "NORMAL" -> ObservationNature.NORMAL
                        "UNKNOWN" -> ObservationNature.UNKNOWN
                        "ANOMALY" -> ObservationNature.ANOMALY
                        "FAULT" -> ObservationNature.FAULT
                        else -> ObservationNature.UNKNOWN
                    }, transportStage = fact.transportStage)
                    .withRoundOrigin(parseRoundScope(fact.diagnosticScope))
                ObservationRecord.groupedObservationFields(record, fact.attributes.entries.map {
                    ObservationRecord.diagnosticKey(it.key) to it.value
                }).forEach { probe.submit(it, pause = fact.code == "ATTEMPT") }
            }
            val delay: (Long) -> Unit = { error("Successful and cancelled requests must not retry") }
            val clock: () -> Long = { 100L }
            val model = AiModelSystem::class.java.getDeclaredConstructor(repositoryType, transportType,
                Function1::class.java, Function0::class.java, Function1::class.java, Function1::class.java)
                .apply { isAccessible = true }.newInstance(repository, http, delay, clock, null, report) as AiModelSystem
            val rootId = "a".repeat(64)
            val leaf = "b".repeat(64)
            val scope = "private-messages/7/$rootId/$leaf"
            assertValidated(probe.observation.submit(ObservationRecord.fromRuntime("ADMISSION", "SUCCESS", null,
                ObservationCorrelation(runId = "run-7", generation = 7, taskId = rootId, transactionId = leaf),
                emptyMap(), ObservationNature.NORMAL, null, businessId = "private-messages"), runtimeHandoff = true))
            fun request(id: String) = AiRequest(id, "task-$id", listOf(AiMessage(AiRole.USER, "今天开心吗")), setOf(0),
                diagnosticScope = { scope }) { active.get() }
            val generated = probe.executor.submit<AiResult> { model.generate(request("success")) }
            probe.awaitBlocked()
            val result = generated.get(5, TimeUnit.SECONDS) as AiResult.Decision
            assertEquals("挺开心的", result.draft)
            assertEquals(1, result.attempts)
            assertFalse(result.localFallback)
            assertEquals("request-123", result.metadata.providerRequestId)
            assertEquals(AiUsage(4, 3), result.metadata.usage)
            assertEquals(1L, calls.get())
            assertEquals(1L, disconnects.get())
            assertEquals(listOf("ATTEMPT", "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED",
                "HTTP_OUTPUT_STREAM_READY", "HTTP_REQUEST_BODY_WRITTEN", "HTTP_RESPONSE_HEADERS_REQUESTED",
                "HTTP_RESPONSE_HEADERS_RECEIVED", "HTTP_RESPONSE_BODY_READING", "HTTP_RESPONSE_BODY_READ", "REPLY"),
                facts.map { it.code })

            cancelAtHeaders.set(true)
            val cancelled = probe.executor.submit<AiResult> { model.generate(request("cancel")) }
                .get(5, TimeUnit.SECONDS) as AiResult.Failure
            assertEquals(AiError.CANCELLED, cancelled.code)
            assertEquals(1, cancelled.attempts)
            assertEquals(2L, calls.get())
            assertEquals(2L, disconnects.get())
            val groups = facts.groupBy { it.requestDigest }
            assertEquals(2, groups.size)
            val cancelledFacts = groups.values.single { it.last().code == "CANCELLED" }
            assertEquals("CALLER_INVALID", cancelledFacts.last().attributes["cancellationSource"])
            assertTrue(cancelledFacts.any { it.code == "HTTP_RESPONSE_HEADERS_RECEIVED" })
            assertFalse(cancelledFacts.any { it.code == "REPLY" })
            assertTrue(groups.values.all { source -> source.map { it.taskDigest }.distinct().size == 1 })
            assertTrue(facts.all { fact -> fact.diagnosticScope == scope &&
                fact.attributes.values.none { it.contains("unit-test-key") || it.contains("挺开心的") } })
            assertTrue("Actual scoped response metadata must exercise grouped admission",
                probe.receipts.size > facts.size)
            probe.assertStillBlocked()
            val accepted = probe.receipts.map { it as ObservationSubmission.Accepted }
            assertTrue(accepted.zipWithNext().all { it.first.sequence < it.second.sequence })
            probe.resume()
            accepted.forEach(::assertValidated)
        }
    }

    @Test fun actualMessageFrameSendAndParentConsumptionDoNotAwaitObservationValidation() {
        WriterProbe().use { probe ->
            val bounds = ScreenBounds(0, 0, 1000, 1000)
            val window = WindowSnapshot(1, "com.immomo.momo", 1, bounds, true, true)
            fun node(id: String, box: ScreenBounds, type: String, children: List<NodeSnapshot> = emptyList(),
                     label: String? = null, clickable: Boolean = false, editable: Boolean = false) =
                NodeSnapshot(type, "com.immomo.momo:id/$id", label, null, box, true, clickable, children,
                    false, editable, true, false)
            fun row(y: Int, text: String, incoming: Boolean): NodeSnapshot {
                val box = ScreenBounds(0, y, 1000, y + 80)
                val body = node("message_tv_layouttextview", ScreenBounds(110, y + 10, 280, y + 60),
                    "android.widget.TextView", label = text)
                val payload = node("message_layout_messagecontainer", ScreenBounds(100, y + 5, 290, y + 70),
                    "android.widget.RelativeLayout", listOf(body))
                val content = node("message_content_layout", box, "android.widget.RelativeLayout", listOf(payload))
                val avatar = node(if (incoming) "message_iv_avatar_container" else "message_layout_avatarcontainer",
                    ScreenBounds(10, y + 5, 70, y + 65), "android.widget.RelativeLayout")
                return node("message_root", box, "android.widget.RelativeLayout", listOf(content, avatar))
            }
            fun chat(sent: Boolean, hasEditor: Boolean = true): NodeSnapshot {
                val rows = listOf(row(120, "来信", true)) + if (sent) listOf(row(220, "回", false)) else emptyList()
                val list = node("message_chat_recycler_view", ScreenBounds(0, 100, 1000, 900),
                    "androidx.recyclerview.widget.RecyclerView", rows)
                val toolbar = node("chat_toolbar_avatar", ScreenBounds(0, 0, 60, 80), "android.widget.ImageView")
                val editor = node("message_ed_msgeditor", ScreenBounds(10, 910, 800, 980),
                    "android.widget.EditText", editable = true)
                val send = node("message_btn_sendtext", ScreenBounds(820, 910, 990, 980),
                    "android.widget.Button", clickable = true)
                val composer = node("editor_layout", ScreenBounds(0, 900, 1000, 1000),
                    "android.widget.LinearLayout", listOf(editor, send))
                return node("root", bounds, "android.widget.FrameLayout",
                    listOf(toolbar, list) + if (hasEditor) listOf(composer) else emptyList())
            }
            val source = object : AccessibilityClient {
                @Volatile private var displayed = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
                    AccessibilityTarget(window.packageName), 1, 1, true, 1) to chat(false)
                override fun status() = displayed.first
                override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
                    AccessibilityReadResult.Success(AutoCloseable {})
                override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
                override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> = AccessibilityReadResult.Success(window)
                override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                          onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                    AccessibilityReadResult.Success(displayed.second)
                override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds,
                                                  includeText: Boolean?): AccessibilityReadResult<NodeSnapshot?> =
                    error("No physical dispatch in JVM fixture")
                fun display(nodes: NodeSnapshot) {
                    val current = displayed.first
                    // Publish the simulated content and its revision together.
                    displayed = current.copy(windowRevision = current.windowRevision + 1) to nodes
                }
            }
            val storageType = Class.forName("com.freedom.conversation.storage.ConversationStorage")
            val stateType = Class.forName("com.freedom.conversation.storage.State")
            val saved = AtomicReference(stateType.getDeclaredConstructor().apply { isAccessible = true }.newInstance())
            val storage = Proxy.newProxyInstance(storageType.classLoader, arrayOf(storageType)) { _, method, args ->
                when (method.name) {
                    "load" -> saved.get()
                    "save" -> { saved.set(checkNotNull(args)[0]); null }
                    else -> error("Unexpected storage method: " + method.name)
                }
            }
            val constructor = ConversationData::class.java.getDeclaredConstructor(
                storageType, Function0::class.java, Function1::class.java).apply { isAccessible = true }
            val clock: () -> Long = System::currentTimeMillis
            val dataFacts = ConcurrentLinkedQueue<DataFact>()
            val dataReport: (DataFact) -> Unit = { dataFacts.add(it) }
            val data = constructor.newInstance(storage, clock, dataReport) as ConversationData
            val scope = ConversationScope("momo", "peer")
            val proof = ConversationProof(scope, true, true)
            val target = object : MessageTarget {
                override val scope = proof.scope
                override fun matches(page: PageSnapshot) = page.window.windowId == window.windowId
                override fun prove(page: PageSnapshot) = proof.takeIf { matches(page) }
            }
            val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
                arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("Native rows must not invoke OCR") } as OcrRecognition
            PublicRuntimeImpl(source).use { runtime ->
                val lease = AtomicReference<OperationLease?>()
                val admitted = CountDownLatch(1)
                assertTrue(runtime.register(object : RuntimeBusiness {
                    override val id = "private-messages"
                    // Match the real private-message parent text requirement across child handoffs.
                    override val needsPageText = true
                    override fun admissionRejection(page: PageSnapshot): String? = null
                    override fun execute(auth: OperationLease): Long? {
                        lease.compareAndSet(null, auth)
                        admitted.countDown()
                        return null
                    }
                }))
                runtime.start()
                assertTrue(admitted.await(5, TimeUnit.SECONDS))
                val parent = checkNotNull(lease.get())
                assertValidated(probe.observation.submit(ObservationRecord.fromRuntime("ADMISSION", "SUCCESS", null,
                    ObservationCorrelation(runId = "run-"+parent.generation.value,
                        generation = parent.generation.value, taskId = parent.rootTaskId),
                    emptyMap(), ObservationNature.NORMAL, null, businessId = parent.businessId), runtimeHandoff = true))
                val messageFacts = ConcurrentLinkedQueue<MessageFact>()
                val consumed = ConcurrentLinkedQueue<Pair<ChildResult, MessageResult>>()
                val writes = mutableListOf<String>()
                var typed = ""
                var sends = 0
                lateinit var transaction: MessageTransaction
                val actions = object : PublicRuntime by runtime {
                    override fun gestureCoordinates(authorization: OperationAuthorization, evidence: PageSnapshot) =
                        GestureCoordinateContext(0, 1000, 1000, 1f, 0)
                    override fun submitAction(authorization: OperationAuthorization, pageVersion: Long,
                                              request: GestureIntentRequest,
                                              expectedDraft: Pair<EditorTarget, String>?,
                                              locateTarget: (PageSnapshot) -> ScreenBounds?): ActionResult {
                        check(runtime.isCurrent(authorization) && typed == "回")
                        val fresh = checkNotNull(pageOrNull(runtime.requestPage(authorization, PageDemand.Existing)))
                        assertNotNull(locateTarget(fresh))
                        assertEquals(typed, expectedDraft?.second)
                        sends++
                        typed = ""
                        source.display(chat(true))
                        transaction.onActionResult(RuntimeActionReceipt(authorization, pageVersion,
                            GestureResult(request.id, GestureStatus.COMPLETED)))
                        return ActionResult.Submitted(request.id)
                    }
                }
                val editorRuntime = object : EditorRuntime by runtime {
                    override fun operateEditor(authorization: OperationAuthorization, evidence: PageSnapshot,
                                               target: EditorTarget, operation: EditorOperation): EditorOutcome {
                        check(runtime.isPageCurrent(authorization, evidence))
                        return when (operation) {
                            EditorOperation.Read -> EditorOutcome.Text(typed)
                            is EditorOperation.Replace -> {
                                check(typed == operation.expected)
                                typed = operation.replacement
                                writes += typed
                                EditorOutcome.Accepted
                            }
                        }
                    }
                }
                fun invoke(taskId: String): Pair<ChildAuthorization, MessageResult> {
                    transaction = createMessageTransaction(actions, runtime, TextInput(editorRuntime),
                        AiReplyGenerator { error("Fixed draft must not generate") }, data, ocr, target) { fact ->
                        messageFacts.add(fact)
                        probe.submit(ObservationRecord.fromMessage(fact.outcome?.name, fact.reason,
                            ObservationCorrelation(runId = "run-"+fact.generation, generation = fact.generation,
                                taskId = fact.taskDigest, transactionId = fact.transactionId,
                                pageIdentity = fact.pageVersion?.let { "page-$it" },
                                windowIdentity = fact.windowId?.let { "window-$it" }),
                            fact.framePhase, fact.frameAttempt, fact.receiptSample, fact.rowIndex,
                            fact.normalProgressEvidence)
                            .withRoundOrigin(parseRoundScope(fact.diagnosticScope, fact.generation, fact.transactionId)),
                            pause = fact.reason == "FRAME_MESSAGES_ALIGNED")
                    }
                    val read = runtime.requestPage(parent, PageDemand.Independent())
                    check(read is AccessibilityReadResult.Success) {
                        when (read) {
                            is AccessibilityReadResult.Partial -> "Expected complete page: ${read.reason}, stage=${read.queryStage}, revision=${read.value.windowRevision}"
                            is AccessibilityReadResult.Rejected -> "Expected complete page: ${read.reason}, stage=${read.queryStage}"
                            else -> "Expected complete page"
                        }
                    }
                    val page = read.value
                    val auth = checkNotNull(runtime.authorizeChild(parent, page.version, transaction) { owner, result ->
                        consumed.add(result to checkNotNull(transaction.resultFor(owner)))
                    })
                    // The production worker is used as in the existing MessageTransactionTest;
                    // only the Android Looper check is outside this JVM fixture.
                    val worker = transaction.javaClass.getDeclaredMethod("executeWorker",
                        ChildAuthorization::class.java, MessageRequest::class.java).apply { isAccessible = true }
                    return auth to (worker.invoke(transaction, auth, MessageRequest(taskId, MessageMode.Fixed("回"))) as MessageResult)
                }
                val sent = probe.executor.submit<Pair<ChildAuthorization, MessageResult>> { invoke("message-send") }
                probe.awaitBlocked()
                val (auth, result) = sent.get(10, TimeUnit.SECONDS)
                assertEquals(MessageOutcome.SENT, result.outcome)
                assertEquals(1, result.confirmedSegments)
                assertTrue(result.returnedToParent)
                assertFalse(runtime.isCurrent(auth))
                assertTrue(runtime.isCurrent(parent))
                assertEquals(ChildResult.Status.COMPLETED, consumed.single().first.status)
                assertEquals(MessageOutcome.SENT, consumed.single().second.outcome)
                assertEquals(listOf("回"), writes)
                assertEquals(1, sends)
                assertEquals(TaskState.COMPLETED, data.task(scope, "message-send")!!.state)
                assertEquals(1, dataFacts.count { it.kind == DataFactKind.SEND_CONFIRMED })
                assertTrue(messageFacts.any { it.framePhase == "AFTER_SEND" && it.receiptSample == 2 && it.reason == "FRAME_READY" })

                source.display(chat(true, hasEditor = false))
                val (refusedAuth, refused) = probe.executor.submit<Pair<ChildAuthorization, MessageResult>> {
                    invoke("message-no-composer")
                }.get(10, TimeUnit.SECONDS)
                assertEquals(MessageOutcome.RETRYABLE, refused.outcome)
                assertEquals("COMPOSER_UNAVAILABLE", refused.reason)
                assertTrue(refused.returnedToParent)
                assertFalse(runtime.isCurrent(refusedAuth))
                assertEquals(ChildResult.Status.FAILED, consumed.last().first.status)
                assertEquals(1, sends)
                assertNull(data.task(scope, "message-no-composer"))
                probe.assertStillBlocked()
                val accepted = probe.receipts.map { it as ObservationSubmission.Accepted }
                assertTrue(accepted.zipWithNext().all { it.first.sequence < it.second.sequence })
                probe.resume()
                accepted.forEach(::assertValidated)
            }
        }
    }

    @Test fun actualActivityReportMethodsReturnWhileObservationWriterIsBlocked() {
        WriterProbe().use { probe ->
            // Only the existing pure reporting methods are executed here. Android's
            // Activity constructor and view lifecycle are not available in JVM tests.
            // Allocate an isolated host solely to set its observation reference;
            // do not invoke any Android lifecycle method on this fixture.
            val allocatorType = Class.forName("sun.misc.Unsafe")
            val allocator = allocatorType.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
            val activity = allocatorType.getMethod("allocateInstance", Class::class.java)
                .invoke(allocator, MainActivity::class.java) as MainActivity
            MainActivity::class.java.getDeclaredField("observation").apply { isAccessible = true }
                .set(activity, probe.observation)
            val uiEvent = MainActivity::class.java.getDeclaredMethod("uiEvent", String::class.java,
                Boolean::class.javaPrimitiveType!!, String::class.java, Boolean::class.javaPrimitiveType!!)
                .apply { isAccessible = true }
            val lifecycleEvent = MainActivity::class.java.getDeclaredMethod("lifecycleEvent", String::class.java)
                .apply { isAccessible = true }
            val initial = probe.executor.submit<ObservationSubmission> {
                probe.submit(ObservationRecord.fromUi("export.clicked", true, "Comprehensive export requested"),
                    pause = true)
            }
            probe.awaitBlocked()
            val first = initial.get(5, TimeUnit.SECONDS)
            probe.executor.submit {
                lifecycleEvent.invoke(activity, "paused")
                uiEvent.invoke(activity, "export.path", false, "No destination selected", true)
                uiEvent.invoke(activity, "target.launch.request", true, "LAUNCH_REQUEST_SUBMITTED", false)
                lifecycleEvent.invoke(activity, "resumed")
            }.get(5, TimeUnit.SECONDS)
            probe.assertStillBlocked(first)
            val sentinel = probe.submit(ObservationRecord.fromLifecycle("stopped"))
            probe.resume()
            assertValidated(first)
            assertValidated(sentinel)
            // Association completion precedes disk persistence. Use the existing
            // public export path to wait for all four host reports, not a sleep
            // that assumes that they have already been written.
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            val expected = listOf("paused", "export.path", "target.launch.request", "resumed", "stopped")
            var events: List<String>
            do {
                val done = CountDownLatch(1)
                val result = AtomicReference<ObservationExportResult>()
                val handle = probe.observation.export { result.set(it); done.countDown() }
                if (!done.await(5, TimeUnit.SECONDS)) {
                    handle.close()
                    throw AssertionError("Observation export did not finish")
                }
                val exported = checkNotNull(result.get())
                assertEquals(ObservationExportStatus.SUCCESS, exported.status)
                val archive = checkNotNull(exported.file)
                events = try {
                    ZipFile(archive).use { zip ->
                        zip.entries().toList().filter { it.name.endsWith("/events.jsonl") }.flatMap { entry ->
                            zip.getInputStream(entry).bufferedReader().use { it.readLines() }
                        }
                    }
                } finally { assertTrue(archive.delete()) }
                if (expected.all { name -> events.any { it.contains("\"eventType\":\"$name\"") } }) break
                Thread.sleep(5)
            } while (System.nanoTime() < deadline)
            val path = events.single { it.contains("\"eventType\":\"export.path\"") }
            val launch = events.single { it.contains("\"eventType\":\"target.launch.request\"") }
            assertTrue(path.contains("\"result\":\"CANCELLED\"") && path.contains("No destination selected"))
            assertTrue(launch.contains("\"result\":\"SUCCESS\"") && launch.contains("LAUNCH_REQUEST_SUBMITTED"))
            val paused = events.single { it.contains("\"eventType\":\"paused\"") }
            val resumed = events.single { it.contains("\"eventType\":\"resumed\"") }
            assertTrue(paused.contains("\"component\":\"app.lifecycle\""))
            assertTrue(resumed.contains("\"component\":\"app.lifecycle\""))
            assertTrue(events.any { it.contains("\"eventType\":\"stopped\"") })
        }
    }
}
