package com.freedom.observation

import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationRejectReason
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.logging.ObservationPipeline
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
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

    private fun ObservationSubmission.isAccepted() = this is ObservationSubmission.Accepted
}
