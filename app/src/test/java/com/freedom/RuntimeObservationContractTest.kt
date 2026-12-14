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

    private fun assertValidated(submission: ObservationSubmission) {
        val accepted = submission as ObservationSubmission.Accepted
        // The association completion is observer-internal, not a business API.
        val field = accepted.javaClass.getDeclaredField("association").apply { isAccessible = true }
        val completion = (field.get(accepted) as CompletableFuture<*>).get(5, TimeUnit.SECONDS)
        val rejection = checkNotNull(completion).javaClass.getDeclaredField("rejection").apply { isAccessible = true }
        assertNull(rejection.get(completion))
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
