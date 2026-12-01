package com.freedom.data

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

/** Independent resource boundaries; this does not represent an Android ANR or heap measurement. */
class RunDiagnosticsStabilityTest {
    @get:Rule val temporary = TemporaryFolder()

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
        RunEventRollingStore.seal(directory) { it.substringBefore(':').toLong() }
        val lines = RunEventRollingStore.sources(directory).single().readLines()
        assertTrue(lines.containsAll(listOf("0:started", "1:warning", "2:fault", "5003:finished")))
        assertTrue(lines.any { it.startsWith("5002:") })
        assertFalse(lines.any { it.startsWith("3:") })
        assertEquals(lines.map { it.substringBefore(':').toLong() }.sorted(),
            lines.map { it.substringBefore(':').toLong() })
    }
}
