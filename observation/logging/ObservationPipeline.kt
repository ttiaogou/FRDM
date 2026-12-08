package com.freedom.observation.logging

import com.freedom.observation.api.ObservationRejectReason
import com.freedom.observation.api.ObservationStats
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.api.ObservationSubscription
import com.freedom.observation.api.ObservationRecovery
import com.freedom.observation.api.ObservationExitState
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.storage.ObservationStore
import java.io.Closeable
import java.io.File
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue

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
    private var inFlight: Pending? = null
    private val recent = ArrayDeque<Pair<ObservationEvent, Int>>()
    private val subscriptions = LinkedHashSet<ObservationSubscription>()
    private var normalQueued = 0
    private var sequence = 0L
    private var accepting = true
    private var workerFinished = !startWorker
    private var recentBytes = 0
    private var accepted = 0L
    private var processed = 0L
    private var queueDrops = 0L
    private var invalidInputs = 0L
    private var internalFailures = 0L
    private var persistenceFailures = 0L
    private var storageDrops = 0L
    private var queueHighWater = 0
    private val sessionId = UUID.randomUUID().toString()
    private val sessionStartNanos = clock.elapsedTimeNanos()
    private val store = ObservationStore(rootDirectory)
    @Volatile private var recovered = emptyList<ObservationEvent>()
    @Volatile private var recovery = emptyList<ObservationRecovery>()
    private var worker: Thread? = null

    init {
        require(normalCapacity in 1..512 && reservedCapacity in 1..128)
        require(rootDirectory.path.isNotBlank())
        this.normalCapacity = normalCapacity
        queue = ArrayBlockingQueue(normalCapacity + reservedCapacity)
        if (startWorker) worker = Thread(::runWriter, "Freedom-Observation-Events").apply {
            isDaemon = true
            start()
        }
    }

    fun submit(record: ObservationRecord): ObservationSubmission {
        val invalid = ObservationCodec.validate(record)
        if (invalid != null) {
            synchronized(lock) { invalidInputs++ }
            return ObservationSubmission.Rejected(invalid)
        }
        return try {
            synchronized(lock) {
                if (!accepting) return ObservationSubmission.Rejected(ObservationRejectReason.CLOSED)
                val highPriority = record.level.ordinal >= ObservationLevel.WARN.ordinal || record.exception != null || record.incident != null
                if (queue.remainingCapacity() == 0 || (!highPriority && normalQueued >= normalCapacity)) {
                    queueDrops++
                    return ObservationSubmission.Rejected(ObservationRejectReason.QUEUE_FULL)
                }
                val nextSequence = sequence + 1
                val now = clock.elapsedTimeNanos()
                val event = ObservationEvent(
                    ObservationCodec.SCHEMA_VERSION, UUID.randomUUID().toString(), sessionId, nextSequence,
                    clock.wallTimeMillis(), (now - sessionStartNanos).coerceAtLeast(0), record.level, record.component,
                    record.eventType, record.result, record.reason, record.message, record.correlation, record.stage,
                    record.attributes.toSortedMap(), record.exception?.copy(frames = record.exception.frames.toList()),
                    record.incident, record.metric, record.attachments.toList()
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
                sequence = nextSequence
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
            return combined.takeLast(limit.coerceAtMost(256))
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

    fun recoveredEvents(): List<ObservationEvent> = recovered

    fun recoveryReport(): List<ObservationRecovery> = recovery

    private fun unsubscribe(subscription: ObservationSubscription) {
        synchronized(lock) { subscriptions.remove(subscription) }
    }

    private fun runWriter() {
        try {
            try {
                val restored = store.openSession(sessionId)
                recovered = restored.events
                recovery = restored.recovery
            } catch (_: Exception) {
                synchronized(lock) { persistenceFailures++ }
            }
            while (true) {
                val pending = synchronized(lock) {
                    queue.poll()?.also {
                        inFlight = it
                        if (it.normal) normalQueued--
                    }
                }
                if (pending == null) {
                    if (!synchronized(lock) { accepting || queue.isNotEmpty() }) break
                    Thread.sleep(10)
                    continue
                }
                synchronized(lock) {
                    val bytes = ObservationCodec.encode(pending.event).toByteArray(Charsets.UTF_8).size
                    recent.addLast(pending.event to bytes)
                    recentBytes += bytes
                    while (recent.size > 256 || recentBytes > 2 * 1024 * 1024) {
                        recentBytes -= recent.removeFirst().second
                    }
                    processed++
                    subscriptions.forEach { it.offer(pending.event) }
                    inFlight = null
                }
                try {
                    when (store.append(pending.event, pending.normal)) {
                        ObservationStore.AppendResult.WRITTEN -> Unit
                        ObservationStore.AppendResult.BUDGET_REACHED -> synchronized(lock) { storageDrops++ }
                        ObservationStore.AppendResult.FAILED -> synchronized(lock) { persistenceFailures++ }
                    }
                } catch (_: Exception) {
                    synchronized(lock) { persistenceFailures++ }
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            synchronized(lock) { internalFailures++ }
        } catch (_: Exception) {
            synchronized(lock) { internalFailures++ }
        } finally {
            try {
                store.sealSession()
            } catch (_: Exception) {
                synchronized(lock) { persistenceFailures++ }
            }
            synchronized(lock) {
                workerFinished = true
                subscriptions.forEach { it.finish() }
                subscriptions.clear()
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            accepting = false
            if (worker == null) {
                workerFinished = true
                subscriptions.forEach { it.finish() }
                subscriptions.clear()
            }
        }
        if (worker !== Thread.currentThread()) {
            try {
                worker?.join(5_000)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    @Suppress("unused")
    private fun writerHasFinished() = workerFinished
}
