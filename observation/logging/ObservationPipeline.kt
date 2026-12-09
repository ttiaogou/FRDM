package com.freedom.observation.logging

import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationRejectReason
import com.freedom.observation.api.ObservationStats
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.api.ObservationRecovery
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.api.ObservationExportHandle
import com.freedom.observation.api.ObservationExportResult
import com.freedom.observation.event.AttachmentAvailability
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationRepeat
import com.freedom.observation.event.ObservationCyclePhase
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.detached
import com.freedom.observation.event.requiresEvidenceRetention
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

    private data class Pending(
        val event: ObservationEvent,
        val normal: Boolean,
        val contents: Map<String, ByteArray>,
        val encoded: ByteArray,
        val repeatRecord: ObservationRecord? = null
    )

    private var payloadBytes = 0L
    private val normalCapacity: Int
    private val lock = Any()
    private val queue: ArrayBlockingQueue<Pending>
    private val available = Semaphore(0)
    private var inFlight: Pending? = null
    private val recent = ArrayDeque<Pair<ObservationEvent, Int>>()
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
            val invalid = ObservationCodec.validate(record, submitting = true)
            if (invalid != null) {
                synchronized(lock) { invalidInputs++ }
                return ObservationSubmission.Rejected(invalid)
            }
            synchronized(lock) {
                if (!accepting) return ObservationSubmission.Rejected(ObservationRejectReason.CLOSED)
                val contentSize = record.attachmentContents.values.sumOf { it.size.toLong() }
                val highPriority = record.level.ordinal >= ObservationLevel.ERROR.ordinal ||
                    record.result == com.freedom.observation.event.ObservationResult.FAILURE ||
                    record.exception != null ||
                    record.incidentEndId != null ||
                    record.attachments.any { it.requiresEvidenceRetention() } ||
                    record.eventType == "PAGE_FAULT_SCENE"
                val correlation = record.correlation
                val repeatRecord = record.takeIf {
                    it.attachments.isEmpty() && it.attachmentContents.isEmpty() && it.incidentEndId == null &&
                        !it.followsFailure && it.measurement == null && correlation.parentEventId == null &&
                        it.eventType != "PAGE_FAULT_SCENE" &&
                        (it.cycle == null || it.cycle.phase == ObservationCyclePhase.STEP) &&
                        (correlation.transactionId != null || correlation.actionId != null ||
                            correlation.requestId != null || correlation.traceId != null || correlation.generation != null)
                }
                // The queue is the bounded pending evidence index. A sparse repetition may
                // pass unrelated facts, but never a material change in its own scope, an
                // authority boundary, or a fact that already refers to the earlier event.
                var previous: Pending? = null
                if (repeatRecord != null) {
                    val intervening = ArrayList<Pending>()
                    for (candidate in queue.toList().asReversed()) {
                        val earlier = candidate.event
                        if (candidate.repeatRecord == repeatRecord &&
                            (earlier.repeat?.count ?: 1) < 1_000_000) {
                            if (intervening.none {
                                    it.event.correlation.parentEventId == earlier.eventId ||
                                        earlier.eventId in it.event.incident?.evidenceEventIds.orEmpty()
                                }) previous = candidate
                            break
                        }
                        val phase = earlier.attributes["obs_cycle_phase"]
                        if (phase != null && phase != "STEP") break
                        val prior = earlier.correlation
                        val independent = when {
                            correlation.requestId != null && prior.requestId != null -> correlation.requestId != prior.requestId
                            correlation.actionId != null && prior.actionId != null -> correlation.actionId != prior.actionId
                            correlation.transactionId != null && prior.transactionId != null -> correlation.transactionId != prior.transactionId
                            correlation.taskId != null && prior.taskId != null -> correlation.taskId != prior.taskId
                            correlation.generation != null && prior.generation != null -> correlation.generation != prior.generation
                            else -> false
                        }
                        if (!independent) break
                        intervening += candidate
                    }
                }
                val nextSequence = sequence + 1
                var eventId = previous?.event?.eventId ?: UUID.randomUUID().toString()
                val wallTime = clock.wallTimeMillis()
                val prior = if (record.followsFailure || record.exception != null || record.result == ObservationResult.FAILURE ||
                    record.result == ObservationResult.UNKNOWN && record.level.ordinal >= ObservationLevel.ERROR.ordinal)
                    timelineLocked() else emptyList()
                var preparedIncident = incidents.prepare(record, eventId, nextSequence, wallTime, prior)
                if (previous != null && (preparedIncident.captureScene ||
                    preparedIncident.snapshot?.incidentId != previous.event.incident?.incidentId)) {
                    previous = null
                    eventId = UUID.randomUUID().toString()
                    preparedIncident = incidents.prepare(record, eventId, nextSequence, wallTime, prior)
                }
                if ((previous == null && (queue.remainingCapacity() == 0 ||
                    (!highPriority && normalQueued >= normalCapacity))) ||
                    payloadBytes + contentSize > Observation.MAX_ATTACHMENT_BYTES
                ) {
                    queueDrops++
                    return ObservationSubmission.Rejected(ObservationRejectReason.QUEUE_FULL)
                }
                if (record.incidentEndId != null && preparedIncident.snapshot == null) {
                    invalidInputs++
                    return ObservationSubmission.Rejected(ObservationRejectReason.INVALID_INPUT)
                }
                val now = clock.elapsedTimeNanos()
                val event = ObservationEvent(
                    ObservationCodec.SCHEMA_VERSION, eventId, sessionId, nextSequence,
                    wallTime, (now - sessionStartNanos).coerceAtLeast(0), record.level, record.component,
                    record.eventType, record.result, record.reason, record.message,
                    record.correlation.copy(parentEventId = preparedIncident.causeEventId ?: record.correlation.parentEventId), record.stage,
                    (
                        (if (record.attributes["scene_state"] in setOf("REQUESTED", "CAPTURE_BUSY") &&
                            !preparedIncident.captureScene) record.attributes + ("scene_state" to "NOT_REQUESTED")
                        else record.attributes) + (
                            record.cycle?.let {
                                mapOf(
                                    "obs_cycle_kind" to it.kind, "obs_cycle_id" to it.id, "obs_cycle_phase" to it.phase.name,
                                    "obs_cycle_loss" to (queueDrops + invalidInputs + internalFailures + persistenceFailures).toString()
                                )
                            } ?: emptyMap()
                        )
                    ).toSortedMap(),
                    record.exception?.copy(frames = record.exception.frames.toList()),
                    preparedIncident.snapshot, record.metric,
                    record.attachments.map { a ->
                        if (a.attachmentId in
                            record.attachmentContents
                        ) a
                            .copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "PENDING_PERSISTENCE") else a
                    },
                    previous?.event?.let { last ->
                        val repeat = last.repeat
                        ObservationRepeat((repeat?.count ?: 1) + 1, repeat?.firstSequence ?: last.sequence,
                            repeat?.firstWallTimeMillis ?: last.wallTimeMillis,
                            repeat?.firstElapsedNanos ?: last.elapsedTimeNanos)
                    },
                    record.measurement?.copy(fields = record.measurement.fields.toSet(), references = emptyMap())
                )
                val encoded = ObservationCodec.encodeLine(event)
                if (encoded.size - 1 > ObservationCodec.MAX_EVENT_BYTES) {
                    invalidInputs++
                    return ObservationSubmission.Rejected(ObservationRejectReason.INVALID_INPUT)
                }
                val pending = Pending(
                    event, normal = !highPriority && event.incident == null,
                    contents = record.attachmentContents.mapValues { it.value.copyOf() }, encoded = encoded,
                    repeatRecord = repeatRecord?.takeIf { !preparedIncident.captureScene &&
                        (event.incident == null || event.incident.occurrenceCount > 1) }
                        ?.copy(attributes = record.attributes.toMap(),
                            exception = record.exception?.copy(frames = record.exception.frames.toList()))
                )
                if (previous != null) check(queue.remove(previous))
                if (!queue.offer(pending)) {
                    queueDrops++
                    return ObservationSubmission.Rejected(ObservationRejectReason.QUEUE_FULL)
                }
                payloadBytes += contentSize
                if (previous == null) available.release()
                sequence = nextSequence
                preparedIncident.commit()
                // The authority boundary is already accepted. Generated evidence uses the same bounded queue.
                for (terminal in incidents.finishRound(event)) {
                    sequence = terminal.sequence
                    val bytes = ObservationCodec.encodeLine(terminal)
                    if (queue.offer(Pending(terminal, false, emptyMap(), bytes))) {
                        accepted++
                        available.release()
                    } else queueDrops++
                }
                if (previous == null && pending.normal) normalQueued++
                accepted++
                queueHighWater = maxOf(queueHighWater, queue.size)
                ObservationSubmission.Accepted(
                    event.eventId, event.sequence,
                    event.incident?.takeIf { it.state == com.freedom.observation.event.ObservationIncidentState.OPEN }?.incidentId,
                    preparedIncident.captureScene
                )
            }
        } catch (_: Exception) {
            synchronized(lock) { internalFailures++ }
            ObservationSubmission.Rejected(ObservationRejectReason.INTERNAL_FAILURE)
        }
    }

    /** Same ordered timeline for internal evidence reads and incident context. Caller holds lock. */
    private fun timelineLocked(): List<ObservationEvent> =
        (recent.map { it.first } + queue.map { it.event } + listOfNotNull(inFlight?.event))
            .distinctBy { it.sequence }
            .sortedBy { it.sequence }

    fun recent(
        afterSequence: Long,
        limit: Int
    ): List<ObservationEvent> {
        if (afterSequence < 0 || limit <= 0) return emptyList()
        synchronized(lock) {
            return timelineLocked().filter { it.sequence > afterSequence }.takeLast(limit.coerceAtMost(256)).map { it.detached() }
        }
    }

    fun stats() =
        synchronized(lock) {
            val (evictions, retired, attachmentFailures) = store.retentionLosses()
            ObservationStats(
                accepted, processed, queue.size, queueHighWater, queueDrops, invalidInputs, internalFailures,
                persistenceFailures, storageDrops, recent.size, recentBytes, evictions, retired, attachmentFailures
            )
        }

    fun recoveryReport(): List<ObservationRecovery> = recovery

    fun export(callback: (ObservationExportResult) -> Unit): ObservationExportHandle {
        return try {
            val handle = exporter.start(stats(), recovery, ::confirmExportSaved, callback)
            ObservationExportHandle(handle.cancel)
        } catch (_: Exception) {
            synchronized(lock) { internalFailures++ }
            runCatching { callback(ObservationExportResult(ObservationExportStatus.FAILED, reason = "EXPORT_START_FAILED")) }
            ObservationExportHandle {}
        }
    }

    private fun confirmExportSaved(cutoffs: Map<String, Long>): Boolean = synchronized(store) {
        val purged = store.purgeExported(cutoffs)
        if (purged) synchronized(lock) {
            val cutoff = cutoffs[sessionId]
            if (cutoff != null) {
                recent.removeAll { it.first.sequence <= cutoff }
                recentBytes = recent.sumOf { it.second }
                incidents.afterExport(cutoff)
            }
            recovery = recovery.filterNot { it.sessionId in cutoffs }
        }
        purged
    }

    private fun runWriter() {
        var drainedNormally = false
        try {
            try {
                recovery = store.openSession(sessionId)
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
                        incidents
                            .interruptOpen(
                                sessionId, sequence + 1, clock.wallTimeMillis(),
                                (clock.elapsedTimeNanos() - sessionStartNanos).coerceAtLeast(0)
                            ).also { sequence += it.size }
                    }
                    terminalEvents.forEach { persistEvent(it, normal = false) }
                    runCatching { store.checkpointLosses(stats()) }.onFailure { synchronized(lock) { persistenceFailures++ } }
                    // The shutdown wake-up was consumed. Do not wait for another permit.
                    drainedNormally = true
                    break
                }
                persistEvent(pending.event, pending.normal, pending.contents, pending.encoded)
                synchronized(lock) {
                    payloadBytes -= pending.contents.values.sumOf { it.size.toLong() };
                    inFlight = null
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            synchronized(lock) {
                internalFailures++;
                accepting = false
            }
        } catch (_: Exception) {
            synchronized(lock) {
                internalFailures++;
                accepting = false
            }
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
                if (!drainedNormally) storageDrops += queue.sumOf { it.event.repeat?.count?.toLong() ?: 1L } +
                    (inFlight?.event?.let { it.repeat?.count?.toLong() ?: 1L } ?: 0L)
                queue.clear()
                payloadBytes = 0
                inFlight = null
                normalQueued = 0

            }
            exporter.cancel()
        }
    }

    private fun persistEvent(
        pendingEvent: ObservationEvent,
        normal: Boolean,
        contents: Map<String, ByteArray> = emptyMap(),
        initialBytes: ByteArray = ObservationCodec.encodeLine(pendingEvent)
    ): Unit = synchronized(store) {
        var event = pendingEvent
        var encodedEvent = pendingEvent
        var encoded = initialBytes
        try {
            if (contents.isNotEmpty()) event = store.persistAttachments(event, contents)
            if (incidents.completeScene(event) && event.incident?.missingReason == "SCENE_EVIDENCE_PENDING_OR_MISSING") {
                event = event.copy(incident = event.incident!!.copy(
                    captureState = com.freedom.observation.event.ObservationCaptureState.COMPLETE, missingReason = null))
            }
            event = store.prepareCycle(event, normal)
            event = deduplicateMeasurement(event, normal)
            if (event != encodedEvent) {
                encoded = ObservationCodec.encodeLine(event)
                encodedEvent = event
            }
            val result = store.append(event, normal, encoded)
            val written = result is ObservationStore.AppendResult.Written || result is ObservationStore.AppendResult.Rolled
            if (!written) {
                event = notPersisted(event, contents.isNotEmpty())
            }
            store.noteCycle(event, written)
            if (written) synchronized(lock) { incidents.scenePersisted(event) }
            when (result) {
                ObservationStore.AppendResult.Written -> Unit
                ObservationStore.AppendResult.BudgetReached -> synchronized(lock) { storageDrops += event.repeat?.count?.toLong() ?: 1L }
                ObservationStore.AppendResult.Failed -> synchronized(lock) { persistenceFailures += event.repeat?.count?.toLong() ?: 1L }
                is ObservationStore.AppendResult.Rolled -> synchronized(lock) { storageDrops += result.droppedNormalEvents }
                is ObservationStore.AppendResult.FailedAfterRoll -> synchronized(lock) {
                    storageDrops += result.droppedNormalEvents
                    persistenceFailures += event.repeat?.count?.toLong() ?: 1L
                }
            }
        } catch (_: Exception) {
            synchronized(lock) { persistenceFailures += event.repeat?.count?.toLong() ?: 1L }
            event = notPersisted(event, contents.isNotEmpty())
            runCatching { store.noteCycle(event, false) }
        }
        val bytes = (if (event == encodedEvent) encoded.size else ObservationCodec.encodeLine(event).size) - 1
        synchronized(lock) {
            recent.addLast(event to bytes)
            recentBytes += bytes
            while (recent.size > 256 || recentBytes > 2 * 1024 * 1024) recentBytes -= recent.removeFirst().second
            processed += event.repeat?.count?.toLong() ?: 1L

        }
        // Writer-only periodic checkpoint; ordinary callers never perform disk I/O.
        if (event.sequence % 32L == 0L || !normal) {
            runCatching { store.checkpointLosses(stats()) }.onFailure { synchronized(lock) { persistenceFailures++ } }
        }
    }

    /** The writer may reference only a directly retained, matching measurement field.
     * Conflicting values, unavailable sources, and unrelated scopes retain their own facts. */
    private fun deduplicateMeasurement(event: ObservationEvent, normal: Boolean): ObservationEvent {
        val measurement = event.measurement ?: return event
        val prior = synchronized(lock) {
            recent.map { it.first }.filter {
                it.component == event.component && it.correlation == event.correlation &&
                    it.stage == event.stage && it.measurement?.id == measurement.id
            }
        }.filter { store.canReferenceMeasurement(it.eventId, event, normal) }
        val references = linkedMapOf<String, String>()
        for (field in measurement.fields) {
            val value = event.attributes[field] ?: continue
            val candidates = prior.filter { field in it.measurement!!.fields && field in it.attributes }
            if (candidates.isNotEmpty() && candidates.all { it.attributes[field] == value }) {
                // A reference source is a complete original carrier, never another reference chain.
                candidates.lastOrNull { it.measurement!!.references.isEmpty() }?.let {
                    references[field] = it.eventId
                }
            }
        }
        if (references.isEmpty()) return event
        return event.copy(attributes = event.attributes - references.keys,
            measurement = measurement.copy(references = references))
    }

    private fun notPersisted(
        event: ObservationEvent,
        hasContents: Boolean
    ): ObservationEvent {
        if (hasContents) runCatching { store.discardAttachments(event) }.onFailure { synchronized(lock) { persistenceFailures++ } }
        return event.copy(
            incident = if (hasContents && event.eventType == "PAGE_FAULT_SCENE") event.incident?.copy(
                captureState = com.freedom.observation.event.ObservationCaptureState.PARTIAL,
                missingReason = "EVENT_NOT_PERSISTED") else event.incident,
            attachments = if (!hasContents) event.attachments else event.attachments.map { a ->
                if (a.availability == AttachmentAvailability.AVAILABLE)
                    a.copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "EVENT_NOT_PERSISTED") else a
            },
            attributes = if (event.attributes["obs_cycle_commit"] == "VALID")
                event.attributes + ("obs_cycle_commit" to "NOT_PERSISTED") else event.attributes
        )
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
                payloadBytes = 0
                normalQueued = 0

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
