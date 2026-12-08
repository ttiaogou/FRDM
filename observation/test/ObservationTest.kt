package com.freedom.observation

import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationExitState
import com.freedom.observation.api.ObservationRejectReason
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationFailureClass
import com.freedom.observation.event.ObservationIncident
import com.freedom.observation.storage.ObservationStore
import java.io.File
import com.freedom.observation.logging.ObservationPipeline
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ObservationTest {
    private class FakeClock : ObservationPipeline.Clock {
        private val elapsed = AtomicLong(10)
        override fun wallTimeMillis() = 1_700_000_000_000L + elapsed.get()
        override fun elapsedTimeNanos() = elapsed.addAndGet(10)
    }

    private fun record(message: String = "safe summary", level: ObservationLevel = ObservationLevel.INFO) =
        ObservationRecord(level, "app.lifecycle", "started", ObservationResult.SUCCESS, message = message)

    @Test fun structuredEventRoundTripsAndRejectsSensitiveText() {
        val dir = Files.createTempDirectory("obs-codec").toFile()
        Observation(dir, FakeClock(), startWorker = false).use { observation ->
            assertTrue(observation.submit(record()).isAccepted())
            val event = observation.recent().single()
            val encoded = ObservationCodec.encode(event)
            assertEquals(event, ObservationCodec.decode(encoded))
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                (observation.submit(record("token=do-not-store")) as ObservationSubmission.Rejected).reason)
            assertEquals(ObservationRejectReason.SENSITIVE_INPUT,
                (observation.submit(record("private@example.test")) as ObservationSubmission.Rejected).reason)
        }
        dir.deleteRecursively()
    }

    @Test fun queueReservesCapacityForImportantEventsAndBoundsTimeline() {
        val dir = Files.createTempDirectory("obs-queue").toFile()
        Observation(dir, FakeClock(), queueCapacity = 2, reservedCapacity = 1, startWorker = false).use { observation ->
            assertTrue(observation.submit(record("one")).isAccepted())
            assertTrue(observation.submit(record("two")).isAccepted())
            assertEquals(ObservationRejectReason.QUEUE_FULL,
                (observation.submit(record("three")) as ObservationSubmission.Rejected).reason)
            assertTrue(observation.submit(record("urgent", ObservationLevel.ERROR)).isAccepted())
            assertEquals(3, observation.recent().size)
            assertEquals(1, observation.stats().queueDrops)
        }
        dir.deleteRecursively()
    }

    @Test fun subscriptionReplaysHistoryThenReceivesOrderedLiveEventsAndCanCancel() {
        val dir = Files.createTempDirectory("obs-subscription").toFile()
        val observation = Observation(dir, FakeClock())
        assertTrue(observation.submit(record("before")).isAccepted())
        val subscription = observation.subscribe(capacity = 4)
        val replay = subscription.poll(2, TimeUnit.SECONDS)
        assertNotNull(replay)
        assertEquals("before", replay!!.message)
        assertTrue(observation.submit(record("after")).isAccepted())
        val live = subscription.poll(2, TimeUnit.SECONDS)
        assertNotNull(live)
        assertEquals("after", live!!.message)
        assertTrue(live.sequence > replay.sequence)
        subscription.close()
        assertNull(subscription.poll())
        observation.close()
        dir.deleteRecursively()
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
        File(sessionDir, "events.jsonl").writeText(
            ObservationCodec.encode(event) + "\n{broken-tail\n" + ObservationCodec.encode(afterCorruption) + "\n"
        )
        source.close()

        val store = ObservationStore(dir)
        val restored = store.openSession(UUID.randomUUID().toString())
        assertEquals(listOf(event), restored.events)
        assertEquals(ObservationExitState.CORRUPT_TAIL, restored.recovery.single().state)
        assertEquals(1, restored.recovery.single().corruptLines)
        store.sealSession()
        dir.deleteRecursively()
    }

    @Test fun normalCloseSealsPersistedSessionAndRestartIsIdempotent() {
        val dir = Files.createTempDirectory("obs-seal").toFile()
        val first = Observation(dir, FakeClock())
        assertTrue(first.submit(record()).isAccepted())
        first.close()
        val firstSession = File(dir, "sessions").listFiles()!!.single()
        assertTrue(File(firstSession, "session.sealed").isFile)
        assertFalse(File(firstSession, "session.open").exists())
        assertEquals(1, File(firstSession, "events.jsonl").readLines().size)

        val second = Observation(dir, FakeClock())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (second.recoveryReport().isEmpty() && System.nanoTime() < deadline) Thread.sleep(5)
        assertEquals(ObservationExitState.NORMAL, second.recoveryReport().single().state)
        assertEquals(1, second.recoveredEvents().size)
        second.close()
        assertEquals(2, File(dir, "sessions").listFiles()!!.size)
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
        parent.deleteRecursively()
    }

    @Test fun interruptedClosedMarkerIsNotMisreportedAsCrash() {
        val root = Files.createTempDirectory("obs-unknown-exit").toFile()
        val id = UUID.randomUUID().toString()
        val directory = File(root, "sessions/$id").apply { mkdirs() }
        File(directory, "session.open").writeText("open\n")
        File(directory, "events.jsonl").writeText(ObservationCodec.encode(
            ObservationEvent(1, UUID.randomUUID().toString(), id, 1, 100, 1, ObservationLevel.ERROR,
                "worker", "failure", ObservationResult.FAILURE, null, "safe", ObservationCorrelation(), null,
                emptyMap(), null, ObservationIncident(UUID.randomUUID().toString(), "io.failure", ObservationFailureClass.UNKNOWN, "worker"),
                null, emptyList())
        ) + "\n")
        val restored = ObservationStore(root).openSession(UUID.randomUUID().toString())
        assertEquals(ObservationExitState.UNKNOWN_EXIT, restored.recovery.single().state)
        assertEquals(1, restored.events.size)
        assertNull(restored.recovery.single().missingReason)
        root.deleteRecursively()
    }

    @Test fun historyRetentionCapsSessionCountAndKeepsNewSession() {
        val root = Files.createTempDirectory("obs-retention").toFile()
        repeat(22) { index ->
            val id = UUID.randomUUID().toString()
            File(root, "sessions/$id").apply { mkdirs() }
            File(root, "sessions/$id/session.sealed").writeText("sealed\n")
            Thread.sleep(1)
        }
        val store = ObservationStore(root)
        store.openSession(UUID.randomUUID().toString())
        store.sealSession()
        assertEquals(20, File(root, "sessions").listFiles()!!.count { it.isDirectory })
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

    private fun ObservationSubmission.isAccepted() = this is ObservationSubmission.Accepted
}
