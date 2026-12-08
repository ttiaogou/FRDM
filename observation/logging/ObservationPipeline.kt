package com.freedom.observation.logging

import com.freedom.observation.api.ObservationRejectReason
import com.freedom.observation.api.ObservationStats
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.api.ObservationSubscription
import com.freedom.observation.api.ObservationRecovery
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.api.ObservationExportHandle
import com.freedom.observation.api.ObservationExportResult
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.detached
import com.freedom.observation.storage.ObservationStore
import com.freedom.observation.incident.ObservationIncidents
import com.freedom.observation.export.ObservationExporter
import java.io.Closeable
import java.io.File
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Semaphore

internal class ObservationPipeline(
    private val rootDirectory: File,
    private val clock: Clock,
    normalCapacity: Int,
    reservedCapacity: Int,
    startWorker: Boolean
) : Closeable {
    internal interface Clock {
        fun wallTimeMillis(): Long
        fun elapsedTimeNanos(): Long
    }

    internal object SystemClock : Clock {
        override fun wallTimeMillis() = System.currentTimeMillis()
        override fun elapsedTimeNanos() = System.nanoTime()
    }

    private data class Pending(val event: ObservationEvent, val normal: Boolean)
    private val normalCapacity: Int
    private val lock = Any()
    private val queue: ArrayBlockingQueue<Pending>
    private val available = Semaphore(0)
    private var inFlight: Pending? = null
    private val recent = ArrayDeque<Pair<ObservationEvent, Int>>()
    private val subscriptions = LinkedHashSet<ObservationSubscription>()
    private val incidents = ObservationIncidents()
    private var normalQueued = 0
    private var sequence = 0L
    private var accepting = true
    private var recentBytes = 0
    private var accepted = 0L
    private var processed = 0L
    private var queueDrops = 0L
    private var invalidInputs = 0L
    private var internalFailures = 0L
    private var persistenceFailures = 0L
    private var storageDrops = 0L
    private var queueHighWater = 0
    private var crashClosing = false
    private val sessionId = UUID.randomUUID().toString()
    private val sessionStartNanos = clock.elapsedTimeNanos()
    private val store = ObservationStore(rootDirectory)
    private val exporter = ObservationExporter(rootDirectory, store)
    @Volatile private var recovered = emptyList<ObservationEvent>()
    @Volatile private var recovery = emptyList<ObservationRecovery>()
    private val worker: Thread?

    init {
        require(normalCapacity in 1..512 && reservedCapacity in 1..128)
        require(rootDirectory.path.isNotBlank())
        this.normalCapacity = normalCapacity
        queue = ArrayBlockingQueue(normalCapacity + reservedCapacity)
        worker = if (startWorker) Thread(::runWriter, "Freedom-Observation-Events").apply { isDaemon = true } else null
        worker?.start()
    }

    fun submit(record: ObservationRecord): ObservationSubmission {
        return try {
            val invalid = ObservationCodec.validate(record)
            if (invalid != null) {
                synchronized(lock) { invalidInputs++ }
                return ObservationSubmission.Rejected(invalid)
            }
            synchronized(lock) {
                if (!accepting) return ObservationSubmission.Rejected(ObservationRejectReason.CLOSED)
                val highPriority = record.level.ordinal >= ObservationLevel.WARN.ordinal || record.exception != null || record.incident != null
                if (queue.remainingCapacity() == 0 || (!highPriority && normalQueued >= normalCapacity)) {
                    queueDrops++
                    return ObservationSubmission.Rejected(ObservationRejectReason.QUEUE_FULL)
                }
                val nextSequence = sequence + 1
                val eventId = UUID.randomUUID().toString()
                val prior = (recent.map { it.first } + queue.toList().map { it.event } + listOfNotNull(inFlight?.event))
                val preparedIncident = incidents.prepare(record, eventId, nextSequence, prior)
                val now = clock.elapsedTimeNanos()
                val event = ObservationEvent(
                    ObservationCodec.SCHEMA_VERSION, eventId, sessionId, nextSequence,
                    clock.wallTimeMillis(), (now - sessionStartNanos).coerceAtLeast(0), record.level, record.component,
                    record.eventType, record.result, record.reason, record.message, record.correlation, record.stage,
                    record.attributes.toSortedMap(), record.exception?.copy(frames = record.exception.frames.toList()),
                    preparedIncident.snapshot ?: record.incident, record.metric, record.attachments.toList()
                )
                if (ObservationCodec.encode(event).toByteArray(Charsets.UTF_8).size > ObservationCodec.MAX_EVENT_BYTES) {
                    invalidInputs++
                    return ObservationSubmission.Rejected(ObservationRejectReason.INVALID_INPUT)
                }
                val pending = Pending(event, normal = !highPriority)
                if (!queue.offer(pending)) {
                    queueDrops++
                    return ObservationSubmission.Rejected(ObservationRejectReason.QUEUE_FULL)
                }
                available.release()
                sequence = nextSequence
                preparedIncident.commit()
                if (pending.normal) normalQueued++
                accepted++
                queueHighWater = maxOf(queueHighWater, queue.size)
                ObservationSubmission.Accepted(event.eventId, event.sequence)
            }
        } catch (_: Exception) {
            synchronized(lock) { internalFailures++ }
            ObservationSubmission.Rejected(ObservationRejectReason.INTERNAL_FAILURE)
        }
    }

    fun recent(afterSequence: Long, limit: Int): List<ObservationEvent> {
        if (afterSequence < 0 || limit <= 0) return emptyList()
        synchronized(lock) {
            val combined = (recent.map { it.first } + queue.toList().map { it.event } + listOfNotNull(inFlight?.event))
                .asSequence().filter { it.sequence > afterSequence }.distinctBy { it.sequence }
                .sortedBy { it.sequence }.toList()
            return combined.takeLast(limit.coerceAtMost(256)).map { it.detached() }
        }
    }

    fun subscribe(afterSequence: Long, requestedCapacity: Int): ObservationSubscription {
        val size = requestedCapacity.coerceIn(1, 256)
        synchronized(lock) {
            if (!accepting) return ObservationSubscription(ArrayBlockingQueue(size), afterSequence, {}, emptyList(), false,
                ObservationRejectReason.CLOSED)
            if (subscriptions.size >= 8) return ObservationSubscription(ArrayBlockingQueue(size), afterSequence, {}, emptyList(), false,
                ObservationRejectReason.SUBSCRIBER_LIMIT)
            val cutoff = sequence
            val history = (recent.map { it.first } + queue.toList().map { it.event } + listOfNotNull(inFlight?.event))
                .asSequence().filter { it.sequence > afterSequence && it.sequence <= cutoff }.distinctBy { it.sequence }
                .sortedBy { it.sequence }.toList().takeLast(size)
            val sub = ObservationSubscription(ArrayBlockingQueue(size), cutoff, ::unsubscribe, history, true)
            subscriptions.add(sub)
            return sub
        }
    }

    fun stats() = synchronized(lock) {
        ObservationStats(accepted, processed, queue.size, queueHighWater, queueDrops, invalidInputs, internalFailures,
            persistenceFailures, storageDrops, recent.size, recentBytes, subscriptions.size)
    }

    fun recoveredEvents(): List<ObservationEvent> = recovered.map { it.detached() }

    fun recoveryReport(): List<ObservationRecovery> = recovery

    fun export(callback: (ObservationExportResult) -> Unit): ObservationExportHandle {
        return try {
            val handle = exporter.start(stats(), callback)
            ObservationExportHandle(handle.cancel)
        } catch (_: Exception) {
            synchronized(lock) { internalFailures++ }
            runCatching { callback(ObservationExportResult(ObservationExportStatus.FAILED, reason = "EXPORT_START_FAILED")) }
            ObservationExportHandle {}
        }
    }

    private fun unsubscribe(subscription: ObservationSubscription) {
        synchronized(lock) { subscriptions.remove(subscription) }
    }

    private fun runWriter() {
        var drainedNormally = false
        try {
            try {
                val restored = store.openSession(sessionId)
                recovered = restored.events
                recovery = restored.recovery
            } catch (_: Exception) {
                synchronized(lock) { persistenceFailures++ }
            }
            while (true) {
                available.acquire()
                val pending = synchronized(lock) {
                    queue.poll()?.also {
                        inFlight = it
                        if (it.normal) normalQueued--
                    }
                }
                if (pending == null) {
                    val stopping = synchronized(lock) { !accepting && queue.isEmpty() }
                    if (!stopping) continue
                    val terminalEvents = synchronized(lock) {
                        incidents.interruptOpen(sessionId, sequence + 1, clock.wallTimeMillis(),
                            (clock.elapsedTimeNanos() - sessionStartNanos).coerceAtLeast(0)).also { sequence += it.size }
                    }
                    terminalEvents.forEach { persistEvent(it, normal = false) }
                    // The shutdown wake-up was consumed. Do not wait for another permit.
                    drainedNormally = true
                    break
                }
                persistEvent(pending.event, pending.normal)
                synchronized(lock) { inFlight = null }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            synchronized(lock) { internalFailures++; accepting = false }
        } catch (_: Exception) {
            synchronized(lock) { internalFailures++; accepting = false }
        } finally {
            // A crash, interrupted writer or failed persistence must not be marked as a clean exit.
            if (synchronized(lock) { drainedNormally && !crashClosing && persistenceFailures == 0L }) {
                try {
                    store.sealSession()
                } catch (_: Exception) {
                    synchronized(lock) { persistenceFailures++ }
                }
            }
            synchronized(lock) {
                accepting = false
                if (!drainedNormally) storageDrops += queue.size + if (inFlight != null) 1 else 0
                queue.clear()
                inFlight = null
                normalQueued = 0
                subscriptions.forEach { it.finish() }
                subscriptions.clear()
            }
            exporter.cancel()
        }
    }

    private fun persistEvent(event: ObservationEvent, normal: Boolean) {
        synchronized(lock) {
            val bytes = ObservationCodec.encode(event).toByteArray(Charsets.UTF_8).size
            recent.addLast(event to bytes)
            recentBytes += bytes
            while (recent.size > 256 || recentBytes > 2 * 1024 * 1024) recentBytes -= recent.removeFirst().second
            processed++
            subscriptions.forEach { it.offer(event) }
        }
        try {
            val result = store.append(event, normal)
            when (result) {
                ObservationStore.AppendResult.Written -> Unit
                ObservationStore.AppendResult.BudgetReached -> synchronized(lock) { storageDrops++ }
                ObservationStore.AppendResult.Failed -> synchronized(lock) { persistenceFailures++ }
                is ObservationStore.AppendResult.Rolled -> synchronized(lock) { storageDrops += result.droppedNormalEvents }
                is ObservationStore.AppendResult.FailedAfterRoll -> synchronized(lock) {
                    storageDrops += result.droppedNormalEvents
                    persistenceFailures++
                }
            }
        } catch (_: Exception) {
            synchronized(lock) { persistenceFailures++ }
        }
    }

    override fun close() = requestClose(crashed = false)

    internal fun closeAfterCrash() = requestClose(crashed = true)

    private fun requestClose(crashed: Boolean) {
        val wakeWorker = synchronized(lock) {
            if (crashed) crashClosing = true
            val wasAccepting = accepting
            accepting = false
            if (worker == null) {
                queue.clear()
                normalQueued = 0
                subscriptions.forEach { it.finish() }
                subscriptions.clear()
            }
            wasAccepting
        }
        exporter.cancel()
        if (wakeWorker) available.release()
    }

    /** Only tests and the bounded fatal-path handler wait; ordinary callers never join the writer. */
    internal fun awaitTermination(timeoutMillis: Long): Boolean {
        val thread = worker ?: return true
        if (thread === Thread.currentThread()) return false
        return try {
            thread.join(timeoutMillis.coerceIn(1L, 5_000L))
            !thread.isAlive
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }
}
