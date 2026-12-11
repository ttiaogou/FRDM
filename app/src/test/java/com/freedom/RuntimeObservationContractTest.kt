package com.freedom

import com.freedom.accessibility.api.*
import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.api.ObservationFaultNode
import com.freedom.observation.api.ObservationFaultScene
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.api.ObservationExportResult
import java.util.zip.ZipFile
import com.freedom.input.api.InputStatus
import com.freedom.observation.event.*
import com.freedom.runtime.api.*
import com.freedom.runtime.control.PublicRuntimeImpl
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** The app is the existing composition boundary; neither library depends on the other. */
class RuntimeObservationContractTest {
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
        val inputRecord = host.getDeclaredMethod("inputObservationRecord",
            String::class.java, String::class.java, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
            InputStatus::class.java, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
            String::class.java, String::class.java).apply { isAccessible = true }
        // TextInput.enter supplies OperationAuthorization.diagnosticWaitScope:
        // business/generation/root SHA-256/leaf SHA-256, not a raw task label.
        val rootDigest = "a".repeat(64)
        val leafDigest = "b".repeat(64)
        val scope = "private-messages/1/$rootDigest/$leafDigest"
        val record = inputRecord.invoke(null, scope, "request", 2, 0, 0, false,
            InputStatus.READ_UNAVAILABLE, false, false, "BUDGET_TIME", "EDITOR_REFRESH") as ObservationRecord
        assertEquals("run-1", record.correlation.runId)
        assertEquals(rootDigest, record.correlation.taskId)
        assertEquals(leafDigest, record.correlation.transactionId)
        assertEquals("request", record.correlation.requestId)
        assertEquals("READ_UNAVAILABLE", record.reason)
        assertEquals("BUDGET_TIME", record.attributes["read_reason"])
        assertEquals("EDITOR_REFRESH", record.attributes["query_stage"])
        assertEquals(ObservationResult.UNKNOWN, record.result)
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
        // Map only the actual source facts required by this integration contract.
        // The production host uses the same unique submit entry.
        runtime.installObservationSink { fact ->
            if (fact.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.STOPPED,
                    RuntimeFactKind.PAGE_UNAVAILABLE, RuntimeFactKind.EXECUTION_STARTED)) {
                val attrs = buildMap<String, String> {
                    fact.faultSeries?.let { put("fault_series", it) }
                    fact.faultBoundary?.let { put("fault_boundary", it) }
                    fact.pageReadBoundary?.let { put("page_read_boundary", it) }
                }
                val result = when (fact.outcome) {
                    RuntimeFactOutcome.SUCCESS -> ObservationResult.SUCCESS
                    RuntimeFactOutcome.FAILURE -> ObservationResult.FAILURE
                    RuntimeFactOutcome.CANCELLED -> ObservationResult.CANCELLED
                    RuntimeFactOutcome.UNKNOWN -> ObservationResult.UNKNOWN
                }
                receipts.add(fact to observation.submit(ObservationRecord(
                    if (fact.faultConfirmed) ObservationLevel.WARN else ObservationLevel.INFO,
                    "runtime.foundation", fact.kind.name, result, reason = fact.reason,
                    stage = fact.queryStage,
                    correlation = ObservationCorrelation(runId = "run-${fact.generation}",
                        generation = fact.generation, taskId = fact.taskId, transactionId = fact.transactionId),
                    attributes = attrs, faultClass = ObservationFailureClass.UNKNOWN.takeIf { fact.faultConfirmed },
                    nonSensitiveContentConfirmed = true)))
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
}
