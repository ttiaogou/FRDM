package com.freedom

import com.freedom.accessibility.api.*
import com.freedom.observation.api.Observation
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** The app is the existing composition boundary; neither library depends on the other. */
class RuntimeObservationContractTest {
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
                    AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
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
        runtime.installObservationSink { fact ->
            if (fact.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.STOPPED,
                    RuntimeFactKind.PAGE_UNAVAILABLE, RuntimeFactKind.PAGE_AVAILABLE,
                    RuntimeFactKind.EXECUTION_STARTED)) {
                val record = ObservationRecord.fromRuntime(
                    fact.kind.name, fact.outcome.name, fact.reason,
                    ObservationCorrelation(runId = "run-${fact.generation}",
                        generation = fact.generation, taskId = fact.taskId, transactionId = fact.transactionId),
                    emptyMap(), fact.faultConfirmed, fact.gestureStatus?.name)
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
            assertEquals(firstGeneration, stop.first.generation)
            assertTrue(listOf(oldFault, stop, next).all { it.second is ObservationSubmission.Accepted })
            listOf(oldFault, stop, next).forEach { assertValidated(it.second) }
            val failedRecord = mapped.single {
                it.eventType == "PAGE_UNAVAILABLE" && it.faultClass != null &&
                    it.correlation.generation == firstGeneration
            }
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
        runtime.installObservationSink { fact ->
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
        runtime.installObservationSink { fact ->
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
                    attributes, fact.faultConfirmed, fact.gestureStatus?.name,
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
            runtime.reportPageFact(checkNotNull(oldLease.get()), "BEFORE_INPUT_UNAVAILABLE", false)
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
}
