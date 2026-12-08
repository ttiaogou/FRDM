package com.freedom.observation.api

import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationException
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.detached
import com.freedom.observation.logging.ObservationPipeline
import java.io.Closeable
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

enum class ObservationRejectReason {
    CLOSED,
    INVALID_INPUT,
    SENSITIVE_INPUT,
    QUEUE_FULL,
    SUBSCRIBER_LIMIT,
    INTERNAL_FAILURE
}

sealed class ObservationSubmission {
    data class Accepted(
        val eventId: String,
        val sequence: Long,
        val incidentId: String? = null
    ) : ObservationSubmission()

    data class Rejected(
        val reason: ObservationRejectReason
    ) : ObservationSubmission()
}

data class ObservationStats(
    val accepted: Long,
    val processed: Long,
    val queueDepth: Int,
    val queueHighWater: Int,
    val queueDrops: Long,
    val invalidInputs: Long,
    val internalFailures: Long,
    val persistenceFailures: Long,
    val storageDrops: Long,
    val recentEvents: Int,
    val recentBytes: Int,
    val subscribers: Int,
    val historyEvictions: Long = 0,
    val normalCycleRetired: Long = 0,
    val attachmentFailures: Long = 0
)

enum class ObservationExitState { NORMAL, CRASH, UNKNOWN_EXIT, CORRUPT_TAIL, EMPTY, EVENT_FILE_MISSING, UNREADABLE }

data class ObservationRecovery(
    val sessionId: String,
    val state: ObservationExitState,
    val recoveredEvents: Int,
    val corruptLines: Int,
    val missingReason: String? = null
)

enum class ObservationExportStatus { SUCCESS, CANCELLED, FAILED, BUSY }

data class ObservationExportResult(
    val status: ObservationExportStatus,
    val file: File? = null,
    val reason: String? = null
)

class ObservationExportHandle internal constructor(
    private val cancelAction: () -> Unit
) : Closeable {
    override fun close() = cancelAction()
}

class ObservationSubscription internal constructor(
    private val queue: ArrayBlockingQueue<ObservationEvent>,
    private val streamAfterSequence: Long,
    private val cancelAction: (ObservationSubscription) -> Unit,
    initialEvents: List<ObservationEvent>,
    initiallyActive: Boolean,
    val inactiveReason: ObservationRejectReason? = null
) : Closeable {
    @Volatile private var cancelled = !initiallyActive
    val isActive: Boolean get() = !cancelled

    @Volatile var droppedEvents: Long = 0
        private set

    init {
        initialEvents.forEach(::offerHistory)
    }

    fun poll(): ObservationEvent? = if (cancelled) null else queue.poll()?.detached()

    fun poll(
        timeout: Long,
        unit: TimeUnit
    ): ObservationEvent? =
        if (cancelled) null else queue
            .poll(unit.toMillis(timeout).coerceIn(0, 5_000), TimeUnit.MILLISECONDS)
            ?.takeUnless { cancelled }
            ?.detached()

    fun drain(): List<ObservationEvent> {
        if (cancelled) return emptyList()
        val result = ArrayList<ObservationEvent>(queue.size)
        queue.drainTo(result)
        return result.map { it.detached() }
    }

    internal fun offer(event: ObservationEvent) {
        if (cancelled || event.sequence <= streamAfterSequence) return
        enqueue(event)
    }

    private fun offerHistory(event: ObservationEvent) {
        if (cancelled) return
        enqueue(event)
    }

    @Synchronized private fun enqueue(event: ObservationEvent) {
        if (cancelled) return
        if (!queue.offer(event)) {
            queue.poll()
            droppedEvents++
            queue.offer(event)
        }
    }

    @Synchronized internal fun finish() {
        cancelled = true;
        queue.clear()
    }

    override fun close() {
        val wasActive = synchronized(this) {
            if (cancelled) false else {
                finish();
                true
            }
        }
        if (wasActive) cancelAction(this)
    }
}

/** The only public event-write API. Submission never waits for persistence or a consumer. */
class Observation internal constructor(
    rootDirectory: File,
    clock: ObservationPipeline.Clock,
    queueCapacity: Int = 512,
    reservedCapacity: Int = 128,
    startWorker: Boolean = true
) : Closeable {
    constructor(rootDirectory: File) : this(rootDirectory, ObservationPipeline.SystemClock, 512, 128, true)

    private val pipeline = ObservationPipeline(rootDirectory, clock, queueCapacity, reservedCapacity, startWorker)

    fun submit(record: ObservationRecord): ObservationSubmission = pipeline.submit(record)

    fun recent(
        afterSequence: Long = 0L,
        limit: Int = 256
    ): List<ObservationEvent> = pipeline.recent(afterSequence, limit)

    fun subscribe(
        afterSequence: Long = 0L,
        capacity: Int = 256
    ): ObservationSubscription = pipeline.subscribe(afterSequence, capacity)

    fun stats(): ObservationStats = pipeline.stats()

    fun recoveredEvents(): List<ObservationEvent> = pipeline.recoveredEvents()

    fun recoveryReport(): List<ObservationRecovery> = pipeline.recoveryReport()

    /** Creates one verified archive asynchronously in app-private storage for a user-directed SAF save. */
    fun export(callback: (ObservationExportResult) -> Unit): ObservationExportHandle = pipeline.export(callback)

    /** Requests shutdown; the writer drains and releases its own resources off the caller thread. */
    override fun close() = pipeline.close()

    internal fun awaitTermination(timeoutMillis: Long = 5_000): Boolean = pipeline.awaitTermination(timeoutMillis)

    internal fun recordUncaught(error: Throwable) {
        try {
            submit(
                ObservationRecord(
                    ObservationLevel.FATAL, "app.uncaught", "thread.uncaught",
                    ObservationResult.FAILURE, reason = "UNCAUGHT_EXCEPTION", message = "Uncaught exception captured",
                    exception = ObservationException.capture(error, "uncaught", uncaught = true), nonSensitiveContentConfirmed = true
                )
            )
        } finally {
            pipeline.closeAfterCrash()
        }
    }

    companion object {
        const val SCHEMA_VERSION = ObservationCodec.SCHEMA_VERSION
        private var processObservation: Observation? = null

        /** One observation session per Android process, never owned by an Activity. */
        @Synchronized fun forProcess(rootDirectory: File): Observation? {
            processObservation?.let { return it }
            val observation = try {
                Observation(rootDirectory)
            } catch (_: Exception) {
                return null
            }
            processObservation = observation
            try {
                val previous = Thread.getDefaultUncaughtExceptionHandler()
                if (previous != null) Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                    try {
                        observation.recordUncaught(error)
                        // Best effort only on the fatal path, never on ordinary lifecycle callbacks.
                        observation.awaitTermination(200)
                    } catch (_: Throwable) {
                        // The original crash handler must still receive the original error.
                    } finally {
                        previous.uncaughtException(thread, error)
                    }
                }
            } catch (_: Exception) {
                /* Handler installation is optional; ordinary events remain usable. */
            }
            return observation
        }
    }
}
