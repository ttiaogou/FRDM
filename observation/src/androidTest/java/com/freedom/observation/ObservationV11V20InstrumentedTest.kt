package com.freedom.observation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationExportResult
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.api.ObservationFaultBounds
import com.freedom.observation.api.ObservationFaultImage
import com.freedom.observation.api.ObservationFaultRequest
import com.freedom.observation.api.ObservationFaultScene
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.event.AttachmentAvailability
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationFailureClass
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.logging.ObservationPipeline
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ObservationV11V20InstrumentedTest {
    private class RecordingClock(private val producer: Thread) : ObservationPipeline.Clock {
        val producerWallReads = AtomicInteger()

        override fun wallTimeMillis(): Long {
            if (Thread.currentThread() === producer) producerWallReads.incrementAndGet()
            return System.currentTimeMillis()
        }

        override fun elapsedTimeNanos(): Long = SystemClock.elapsedRealtimeNanos()
    }

    @Test
    fun v11_nodeReadFailureStillEncodesPersistsExportsAndVerifiesRealBitmap() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "observation-v11-${UUID.randomUUID()}").apply { check(mkdirs()) }
        val observation = Observation(root, RecordingClock(Thread.currentThread()))
        val bounds = ObservationFaultBounds(0, 0, 64, 48)
        val nodeReads = AtomicInteger()
        val screenshotReads = AtomicInteger()
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(20, 70, 130))
            drawRect(16f, 12f, 48f, 36f, Paint().apply { color = Color.rgb(210, 40, 30) })
        }
        observation.installSceneSource(
            nodeReader = { _, _ ->
                nodeReads.incrementAndGet()
                ObservationFaultScene(
                    windowId = 7,
                    windowBounds = bounds,
                    nodeReason = "NODE_READ_PLATFORM_FAILURE",
                    nodeStage = "PLATFORM_READ"
                )
            },
            reader = { _, _ ->
                screenshotReads.incrementAndGet()
                ObservationFaultScene(
                    windowId = 7,
                    windowBounds = bounds,
                    image = ObservationFaultImage(bitmap, bounds) {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    },
                    screenshotStage = "PLATFORM_CAPTURED",
                    screenshotWindowIsolated = true,
                    capturedRevision = 17,
                    finishedRevision = 17
                )
            }
        )

        try {
            val correlation = ObservationCorrelation(
                runId = "v11-run",
                generation = 1,
                taskId = "v11-task",
                transactionId = "v11-transaction",
                actionId = "v11-action"
            )
            val trigger = ObservationRecord(
                level = ObservationLevel.ERROR,
                component = "runtime.foundation",
                eventType = "PAGE_FAULT",
                result = ObservationResult.FAILURE,
                correlation = correlation,
                faultClass = ObservationFailureClass.UNKNOWN,
                nonSensitiveContentConfirmed = true
            )
            val accepted = observation.submit(
                trigger,
                ObservationFaultRequest(SystemClock.elapsedRealtimeNanos())
            ) as ObservationSubmission.Accepted

            val deadline = SystemClock.elapsedRealtime() + 20_000
            fun sceneFacts() = observation.recent().filter {
                it.eventType == "PAGE_FAULT_SCENE" && it.correlation.parentEventId == accepted.eventId
            }
            var facts = sceneFacts()
            while ((facts.size < 2 || facts.none {
                    it.attributes["scene_part"] == "SCREENSHOT" &&
                        it.attachments.singleOrNull { attachment -> attachment.attachmentId == "screenshot" }
                            ?.let { attachment ->
                                attachment.availability == AttachmentAvailability.AVAILABLE && attachment.path != null
                            } == true
                }) && SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(10)
                facts = sceneFacts()
            }
            assertEquals(setOf("NODES", "SCREENSHOT"), facts.map { it.attributes["scene_part"] }.toSet())
            assertEquals(1, nodeReads.get())
            assertEquals(1, screenshotReads.get())

            val nodes = facts.single { it.attributes["scene_part"] == "NODES" }
            val missingTree = nodes.attachments.single { it.attachmentId == "node-tree" }
            assertEquals(AttachmentAvailability.NOT_AVAILABLE, missingTree.availability)
            assertEquals("NODE_READ_PLATFORM_FAILURE", missingTree.missingReason)

            val screenshotFact = facts.single { it.attributes["scene_part"] == "SCREENSHOT" }
            val screenshotRef = screenshotFact.attachments.single { it.attachmentId == "screenshot" }
            assertEquals(AttachmentAvailability.AVAILABLE, screenshotRef.availability)
            assertEquals("ENCODED", screenshotFact.attributes["screenshot_stage"])
            assertNotNull(screenshotRef.sha256)
            assertTrue(screenshotRef.sizeBytes > 0L)

            val exportLatch = CountDownLatch(1)
            val exportResult = AtomicReference<ObservationExportResult>()
            observation.export {
                exportResult.set(it)
                exportLatch.countDown()
            }
            assertTrue("export did not finish", exportLatch.await(20, TimeUnit.SECONDS))
            val exported = requireNotNull(exportResult.get())
            assertEquals(ObservationExportStatus.SUCCESS, exported.status)
            val archive = requireNotNull(exported.file)
            assertTrue(archive.isFile && archive.length() > 0L)

            ZipFile(archive).use { zip ->
                val archiveEvents = zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(".jsonl") }
                    .flatMap { entry ->
                        zip.getInputStream(entry).bufferedReader().useLines { lines ->
                            lines.map(ObservationCodec::decode).toList().asSequence()
                        }
                    }
                    .toList()
                val exportedScreenshot = archiveEvents.single {
                    it.eventId == screenshotFact.eventId && it.attributes["scene_part"] == "SCREENSHOT"
                }
                val exportedRef = exportedScreenshot.attachments.single { it.attachmentId == "screenshot" }
                assertEquals(AttachmentAvailability.AVAILABLE, exportedRef.availability)
                val payloadPath = requireNotNull(exportedRef.path)
                val payloadEntry = requireNotNull(zip.getEntry(payloadPath))
                val jpeg = zip.getInputStream(payloadEntry).use { it.readBytes() }
                val digest = MessageDigest.getInstance("SHA-256").digest(jpeg)
                    .joinToString("") { "%02x".format(it) }
                assertEquals(exportedRef.sha256, digest)
                assertEquals(exportedRef.sizeBytes, jpeg.size.toLong())
                val decoded = requireNotNull(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size))
                try {
                    assertEquals(64, decoded.width)
                    assertEquals(48, decoded.height)
                    assertFalse(decoded.isRecycled)
                    assertTrue(Color.red(decoded.getPixel(32, 24)) > 150)
                } finally {
                    decoded.recycle()
                }
            }
            assertTrue("verified archive was not acknowledged", exported.confirmSaved())
            assertFalse("same archive was consumed twice", exported.confirmSaved())
            Log.i("FRDM-V11", "V11_BITMAP_EXPORT_PASS width=64 height=48 jpeg_bytes=${screenshotRef.sizeBytes} sha256=${screenshotRef.sha256}")
        } finally {
            observation.close()
            assertTrue(observation.awaitTermination())
            if (!bitmap.isRecycled) bitmap.recycle()
            root.deleteRecursively()
        }
    }

    @Test
    fun v20_busyCaptureLanesDoNotWaitOrSubmitCompensation() {
        val scenarios = listOf(
            BusyScenario(
                name = "SCREENSHOT_BUSY",
                blockScreenshot = true,
                blockNodes = false,
                expectedBusyState = "CAPTURE_BUSY_SCREENSHOT"
            ),
            BusyScenario(
                name = "NODES_BUSY",
                blockScreenshot = false,
                blockNodes = true,
                expectedBusyState = "CAPTURE_BUSY_NODES"
            ),
            BusyScenario(
                name = "BOTH_BUSY",
                blockScreenshot = true,
                blockNodes = true,
                expectedBusyState = "CAPTURE_BUSY_BOTH"
            )
        )
        scenarios.forEach(::assertBusyScenario)
    }

    @Test
    fun v20BlockedProcessingAndFullEvidenceQueueDoNotDelayBusinessAdmission() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "observation-v20-pressure-${UUID.randomUUID()}").apply { check(mkdirs()) }
        val producer = Thread.currentThread()
        val clock = RecordingClock(producer)
        val observation = Observation(root, clock)
        val processingEntered = CountDownLatch(1)
        val releaseProcessing = CountDownLatch(1)
        val nodeReads = AtomicInteger()
        val screenshotReads = AtomicInteger()
        val bounds = ObservationFaultBounds(0, 0, 32, 24)
        val node = com.freedom.observation.api.ObservationFaultNode(
            className = "android.view.View",
            viewId = null,
            bounds = bounds,
            visibleToUser = true,
            clickable = false,
            children = emptyList(),
            truncated = false,
            editable = false,
            enabled = true,
            password = false,
            longClickable = false,
            scrollable = false,
            selected = false,
            canScrollForward = null,
            canScrollBackward = null,
            focusable = null,
            hasClickAction = null,
            text = "safe"
        )
        observation.installSceneSource(
            nodeReader = { _, _ ->
                val index = nodeReads.incrementAndGet()
                ObservationFaultScene(
                    windowId = 9,
                    windowBounds = bounds,
                    nodeCapturedLive = true,
                    nodes = {
                        if (index == 1) {
                            processingEntered.countDown()
                            check(releaseProcessing.await(20, TimeUnit.SECONDS))
                        }
                        node
                    },
                    nodeReason = "NODE_TREE_READ",
                    nodeStage = "CAPTURED"
                )
            },
            reader = { _, _ ->
                screenshotReads.incrementAndGet()
                ObservationFaultScene(windowId = 9, screenshotReason = "SCREENSHOT_UNAVAILABLE")
            }
        )

        try {
            val first = submitFault(observation, "pressure-1")
            assertTrue("processing did not block", processingEntered.await(10, TimeUnit.SECONDS))
            val queue = evidenceQueue(observation)
            repeat(3) { index ->
                awaitCaptureLanesIdle(observation)
                val previousDepth = queue.size
                submitFault(observation, "pressure-${index + 2}")
                val queueDeadline = SystemClock.elapsedRealtime() + 10_000
                while (queue.size < previousDepth + 1 && SystemClock.elapsedRealtime() < queueDeadline) Thread.sleep(5)
                assertEquals("node capture did not reach evidence processing", previousDepth + 1, queue.size)
            }
            assertEquals("bounded evidence queue was not saturated", 3, queue.size)
            awaitCaptureLanesIdle(observation)

            val event = faultRecord("queue-pressure")
            val beforeClock = clock.producerWallReads.get()
            val startNanos = SystemClock.elapsedRealtimeNanos()
            val submitted = observation.submit(event, ObservationFaultRequest(startNanos))
            val elapsedNanos = SystemClock.elapsedRealtimeNanos() - startNanos
            val afterClock = clock.producerWallReads.get()

            assertTrue(submitted is ObservationSubmission.Accepted)
            val accepted = submitted as ObservationSubmission.Accepted
            assertEquals("queue pressure caused a synchronous second event admission", beforeClock + 1, afterClock)
            assertTrue("producer waited for blocked evidence processing", elapsedNanos < TimeUnit.SECONDS.toNanos(5))
            assertEquals(3, queue.size)
            assertEquals(1, observation.recent().count { it.eventId == accepted.eventId })
            awaitPrimaryEvent(observation, accepted.eventId)
            val primary = observation.recent().single { it.eventId == accepted.eventId }
            assertEquals("PAGE_FAULT", primary.eventType)
            assertEquals(ObservationResult.FAILURE, primary.result)
            assertEquals("queue-pressure", primary.correlation.actionId)
            assertEquals(1, observation.recent().count { it.eventId == accepted.eventId })
            val readersDeadline = SystemClock.elapsedRealtime() + 10_000
            while ((nodeReads.get() < 5 || screenshotReads.get() < 5) &&
                SystemClock.elapsedRealtime() < readersDeadline) Thread.sleep(5)
            assertEquals(5, nodeReads.get())
            assertEquals(5, screenshotReads.get())
            val dropDeadline = SystemClock.elapsedRealtime() + 10_000
            while (observation.stats().sceneProcessingDrops == 0L &&
                SystemClock.elapsedRealtime() < dropDeadline) Thread.sleep(5)
            assertTrue("queue rejection was not recorded", observation.stats().sceneProcessingDrops > 0L)
            Log.i("FRDM-V20", "V20_TIMING scenario=PROCESSING_BLOCK_QUEUE_FULL elapsed_ns=$elapsedNanos producer_clock_calls=${afterClock - beforeClock} evidence_queue_depth=${queue.size} business_result=${primary.result} first=${first.eventId}")
        } finally {
            releaseProcessing.countDown()
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
    }

    private data class BusyScenario(
        val name: String,
        val blockScreenshot: Boolean,
        val blockNodes: Boolean,
        val expectedBusyState: String
    )

    private fun assertBusyScenario(scenario: BusyScenario) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "observation-v20-${scenario.name}-${UUID.randomUUID()}").apply { check(mkdirs()) }
        val producer = Thread.currentThread()
        val clock = RecordingClock(producer)
        val observation = Observation(root, clock)
        val release = CountDownLatch(1)
        val screenshotEntered = CountDownLatch(1)
        val nodesEntered = CountDownLatch(1)
        val screenshotReads = AtomicInteger()
        val nodeReads = AtomicInteger()
        observation.installSceneSource(
            nodeReader = { _, _ ->
                if (nodeReads.incrementAndGet() == 1 && scenario.blockNodes) {
                    nodesEntered.countDown()
                    check(release.await(20, TimeUnit.SECONDS))
                }
                ObservationFaultScene(windowId = 11, nodeReason = "NODE_READ_UNAVAILABLE")
            },
            reader = { _, _ ->
                if (screenshotReads.incrementAndGet() == 1 && scenario.blockScreenshot) {
                    screenshotEntered.countDown()
                    check(release.await(20, TimeUnit.SECONDS))
                }
                ObservationFaultScene(windowId = 11, screenshotReason = "SCREENSHOT_READ_UNAVAILABLE")
            }
        )

        try {
            val first = submitFault(observation, "${scenario.name}-first")
            if (scenario.blockScreenshot) assertTrue(screenshotEntered.await(10, TimeUnit.SECONDS))
            if (scenario.blockNodes) assertTrue(nodesEntered.await(10, TimeUnit.SECONDS))
            if (scenario.blockScreenshot && !scenario.blockNodes) {
                awaitCounter(nodeReads, 1)
                awaitCaptureLaneIdle(observation, "faultNodeWorker")
            }
            if (scenario.blockNodes && !scenario.blockScreenshot) {
                awaitCounter(screenshotReads, 1)
                awaitCaptureLaneIdle(observation, "sceneWorker")
            }

            val record = faultRecord("${scenario.name}-busy")
            val beforeClock = clock.producerWallReads.get()
            val startNanos = SystemClock.elapsedRealtimeNanos()
            val submitted = observation.submit(record, ObservationFaultRequest(startNanos))
            val elapsedNanos = SystemClock.elapsedRealtimeNanos() - startNanos
            val afterClock = clock.producerWallReads.get()

            assertTrue(submitted is ObservationSubmission.Accepted)
            val accepted = submitted as ObservationSubmission.Accepted
            assertTrue("busy producer waited for a blocked reader", elapsedNanos < TimeUnit.SECONDS.toNanos(5))
            assertEquals("busy event was synchronously admitted more than once", beforeClock + 1, afterClock)
            awaitPrimaryEvent(observation, accepted.eventId)
            val primary = observation.recent().single { it.eventId == accepted.eventId }
            assertEquals(scenario.expectedBusyState, primary.attributes["scene_state"])
            assertEquals("PAGE_FAULT", primary.eventType)
            assertEquals(ObservationResult.FAILURE, primary.result)
            assertEquals(record.correlation.actionId, primary.correlation.actionId)
            assertEquals(1, observation.recent().count { it.eventId == accepted.eventId })
            awaitCounter(nodeReads, if (scenario.blockNodes) 1 else 2)
            awaitCounter(screenshotReads, if (scenario.blockScreenshot) 1 else 2)
            assertEquals(if (scenario.blockNodes) 1 else 2, nodeReads.get())
            assertEquals(if (scenario.blockScreenshot) 1 else 2, screenshotReads.get())
            Log.i("FRDM-V20", "V20_TIMING scenario=${scenario.name} elapsed_ns=$elapsedNanos producer_clock_calls=${afterClock - beforeClock} busy_state=${primary.attributes["scene_state"]} business_result=${primary.result} first=${first.eventId}")
        } finally {
            release.countDown()
            observation.close()
            assertTrue(observation.awaitTermination())
            root.deleteRecursively()
        }
        assertEquals(if (scenario.blockNodes) 1 else 2, nodeReads.get())
        assertEquals(if (scenario.blockScreenshot) 1 else 2, screenshotReads.get())
    }

    private fun submitFault(observation: Observation, actionId: String): ObservationSubmission.Accepted =
        observation.submit(faultRecord(actionId), ObservationFaultRequest(SystemClock.elapsedRealtimeNanos()))
            as ObservationSubmission.Accepted

    private fun faultRecord(actionId: String) = ObservationRecord(
        level = ObservationLevel.ERROR,
        component = "runtime.foundation",
        eventType = "PAGE_FAULT",
        result = ObservationResult.FAILURE,
        correlation = ObservationCorrelation(
            runId = "v20-run",
            generation = 1,
            taskId = "v20-task",
            transactionId = "v20-transaction",
            actionId = actionId
        ),
        faultClass = ObservationFailureClass.UNKNOWN,
        nonSensitiveContentConfirmed = true
    )

    private fun awaitPrimaryEvent(observation: Observation, eventId: String) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (observation.recent().none { it.eventId == eventId } && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(5)
        }
        assertTrue("primary trigger was not retained", observation.recent().any { it.eventId == eventId })
    }

    private fun awaitCounter(counter: AtomicInteger, expected: Int) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (counter.get() < expected && SystemClock.elapsedRealtime() < deadline) Thread.sleep(5)
        assertEquals(expected, counter.get())
    }

    private fun awaitCaptureLanesIdle(observation: Observation) {
        awaitCaptureLaneIdle(observation, "faultNodeWorker")
        awaitCaptureLaneIdle(observation, "sceneWorker")
    }

    private fun awaitCaptureLaneIdle(observation: Observation, fieldName: String) {
        val executor = executor(observation, fieldName)
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (executor.activeCount != 0 && SystemClock.elapsedRealtime() < deadline) Thread.sleep(5)
        assertEquals("capture lane remained busy: $fieldName", 0, executor.activeCount)
    }

    private fun evidenceQueue(observation: Observation): java.util.concurrent.BlockingQueue<Runnable> =
        executor(observation, "evidenceWorker").queue

    private fun executor(observation: Observation, fieldName: String): java.util.concurrent.ThreadPoolExecutor {
        val field = Observation::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        return field.get(observation) as java.util.concurrent.ThreadPoolExecutor
    }
}
