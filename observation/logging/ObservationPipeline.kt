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
import com.freedom.observation.event.ObservationNature
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationRepeat
import com.freedom.observation.event.ObservationCyclePhase
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationCycle
import com.freedom.observation.event.detached
import com.freedom.observation.event.requiresEvidenceRetention
import com.freedom.observation.storage.ObservationStore
import com.freedom.observation.export.ObservationExporter
import java.io.Closeable
import java.io.File
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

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

    private data class Pending(val event: ObservationEvent, val normal: Boolean,
        val contents: Map<String, ByteArray>, val repeatRecord: ObservationRecord?,
        val rejectedCycleEnds: List<Pair<String, String>>)

    private val normalCapacity: Int
    private val eventCapacity: Int
    // Publication of processed evidence is independent of source admission.
    private val lock = ReentrantLock()
    private val available = Semaphore(0)
    private val recent = ArrayDeque<Pair<ObservationEvent, Int>>()
    // Admission evidence only, not a second business lifecycle or storage owner.
    // Same root kind/id and capacity as the existing persisted cycle tracker.
    private enum class CycleAdmission { CLEAN, LOSS, REJECTED_END, UNTRACKED }
    /**
     * The bounded event queue, sequence and retention admissions have one atomic
     * publication point. Snapshots share immutable
     * records/payloads; only the bounded queue references/maps change. No producer
     * enters the processed-evidence monitor or waits for the writer to release it.
     */
    private data class AdmissionState(
        val accepting: Boolean = true,
        val queue: List<Pending> = emptyList(),
        val inFlight: Pending? = null,
        val cycles: Map<Pair<String, String>, CycleAdmission> = emptyMap(),
        val payloadBytes: Long = 0L,
        val normalQueued: Int = 0,
        val sequence: Long = 0L,
        val accepted: Long = 0L,
        val queueHighWater: Int = 0,
        val queueDrops: Long = 0L
    )

    private val admission = AtomicReference(AdmissionState())

    /** Publish state once, then wake workers/complete receipts outside the transition. */
    private inline fun <T> updateAdmission(change: (AdmissionState) -> Pair<AdmissionState, T>): T {
        while (true) {
            val before = admission.get()
            val (after, result) = change(before)
            if (admission.compareAndSet(before, after)) return result
        }
    }

    private var recentBytes = 0
    private var processed = 0L
    private var normalLogRetired = 0L
    private val sceneProcessingDrops = AtomicLong()
    private val invalidInputs = AtomicLong()
    private val internalFailures = AtomicLong()
    private var persistenceFailures = 0L
    private var storageDrops = 0L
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
        eventCapacity = normalCapacity + reservedCapacity
        worker = if (startWorker) Thread(::runWriter, "Freedom-Observation-Events").apply { isDaemon = true } else null
        worker?.start()
    }

    fun submit(
        record: ObservationRecord,
        authorizedFaultEvidence: Boolean = false,
        captureState: String? = null,
        occurredAtNanos: Long? = null,
        evidenceEventId: String? = null
    ): ObservationSubmission {
        require(evidenceEventId == null || authorizedFaultEvidence)
        return admit(record, authorizedFaultEvidence, captureState, occurredAtNanos, evidenceEventId)
    }

    private fun admit(
        record: ObservationRecord,
        authorizedFaultEvidence: Boolean,
        captureState: String?,
        occurredAtNanos: Long?,
        evidenceEventId: String?
    ): ObservationSubmission {
        return try {
            val invalid = ObservationCodec.validate(record, submitting = true,
                authorizedFaultEvidence = authorizedFaultEvidence)
            if (invalid != null) return rejectInvalid(record, invalid)
            // Wall time is source evidence, not event-order authority. Sample it before
            // attempting publication; a delayed clock read cannot hold other producers.
            val wallTime = clock.wallTimeMillis()
            // Detach source facts and payloads before publication.
            val captureRequested = captureState != null
            val detached = record.copy(attributes = record.attributes.toMap() +
                (captureState?.let { mapOf("scene_state" to it) } ?: emptyMap()) +
                (record.faultClass?.let { mapOf("obs_fault_class" to it.name) } ?: emptyMap()),
                exception = record.exception?.copy(frames = record.exception.frames.toList()),
                attachments = record.attachments.toList(),
                attachmentContents = record.attachmentContents.mapValues { it.value.copyOf() })
            val originalContentSize = detached.attachmentContents.values.sumOf { it.size.toLong() }
            val baseEvent = ObservationEvent(
                ObservationCodec.SCHEMA_VERSION, evidenceEventId ?: UUID.randomUUID().toString(), sessionId, 0,
                wallTime, 0, detached.level, detached.component, detached.eventType,
                detached.result, detached.reason, detached.message, detached.correlation,
                detached.stage, detached.attributes, detached.exception, detached.metric,
                detached.attachments.map { item ->
                    if (item.attachmentId in detached.attachmentContents)
                        item.copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "PENDING_PERSISTENCE")
                    else item
                }, nature = detached.nature
            )
            while (true) {
                val state = admission.get()
                if (!state.accepting) return ObservationSubmission.Rejected(ObservationRejectReason.CLOSED)
                // A captured part exceeding the remaining shared payload budget
                // must still report its actual loss if an event position exists.
                val record = if (authorizedFaultEvidence &&
                    state.payloadBytes + originalContentSize > Observation.MAX_ATTACHMENT_BYTES) {
                    detached.copy(level = ObservationLevel.WARN, result = ObservationResult.UNKNOWN,
                        attachments = detached.attachments.map { item ->
                            if (item.attachmentId in detached.attachmentContents)
                                item.copy(availability = AttachmentAvailability.NOT_AVAILABLE,
                                    missingReason = "EVIDENCE_QUEUE_PAYLOAD_LIMIT")
                            else item
                        }, attachmentContents = emptyMap())
                } else detached
                val contentSize = if (record === detached) originalContentSize else 0L
                val fatal = record.faultClass == com.freedom.observation.event.ObservationFailureClass.CRASH &&
                    record.component == "app.uncaught" && record.eventType == "thread.uncaught"
                val nature = record.nature
                val recoveryResult = record.eventType == "RECOVERY_RESULT"
                val highPriority = recoveryResult || record.level.ordinal >= ObservationLevel.ERROR.ordinal ||
                    record.result == com.freedom.observation.event.ObservationResult.FAILURE ||
                    record.exception != null ||
                    nature == ObservationNature.FAULT ||
                    record.attributes["scene_state"] == "REQUESTED" ||
                    record.attachments.any { it.requiresEvidenceRetention() } ||
                    record.eventType == "PAGE_FAULT_SCENE"
                val correlation = record.correlation
                // A rejected terminal cannot occupy an event slot. Transfer its exact
                // identity on the next admitted log entry, in original queue order.
                val rejectedEnds = state.cycles.filterValues {
                    it == CycleAdmission.REJECTED_END
                }.keys.toList()
                val cycleAdmission = record.cycle?.let { cycleAdmission(state, it, rejectedEnds.size) }
                val repeatRecord = record.takeIf {
                    it.nature == ObservationNature.NORMAL && !authorizedFaultEvidence && !recoveryResult &&
                        rejectedEnds.isEmpty() && !captureRequested && it.attachments.isEmpty() && it.attachmentContents.isEmpty() &&
                        correlation.parentEventId == null &&
                        it.attributes["scene_state"] == null &&
                        it.eventType !in setOf("PAGE_FAULT_SCENE", "UNKNOWN_EVENT") &&
                        (it.cycle == null || it.cycle.phase == ObservationCyclePhase.STEP) &&
                        (correlation.transactionId != null || correlation.actionId != null ||
                            correlation.requestId != null || correlation.traceId != null || correlation.generation != null)
                }
                val tail = state.queue.lastOrNull()
                // Only identical normal facts can share a bounded queue entry.
                val previous = tail?.takeIf {
                    repeatRecord != null &&
                        it.repeatRecord == repeatRecord && it.event.sequence == state.sequence &&
                        (it.event.repeat?.count ?: 1) < 1_000_000
                }
                val nextSequence = state.sequence + 1
                val eventId = previous?.event?.eventId ?: baseEvent.eventId
                if ((previous == null && (state.queue.size >= eventCapacity + (if (fatal) 1 else 0) ||
                    (!highPriority && state.normalQueued >= normalCapacity))) ||
                    state.payloadBytes + contentSize > Observation.MAX_ATTACHMENT_BYTES
                ) {
                    val rejected = state.rejectCycle(record.cycle).copy(queueDrops = state.queueDrops + 1)
                    if (!admission.compareAndSet(state, rejected)) continue
                    return ObservationSubmission.Rejected(ObservationRejectReason.QUEUE_FULL)
                }
                val now = occurredAtNanos ?: clock.elapsedTimeNanos()
                val event = baseEvent.copy(
                    eventId = eventId, sequence = nextSequence,
                    elapsedTimeNanos = (now - sessionStartNanos).coerceAtLeast(0),
                    level = record.level, result = record.result,
                    attributes = (
                        record.attributes + (
                            record.cycle?.let {
                                mapOf(
                                    "obs_cycle_kind" to it.kind, "obs_cycle_id" to it.id, "obs_cycle_phase" to it.phase.name,
                                    "obs_cycle_admission" to requireNotNull(cycleAdmission).name
                                )
                            } ?: emptyMap()
                        )
                    ).toSortedMap(),
                    attachments = if (record === detached) baseEvent.attachments else record.attachments,
                    repeat = previous?.event?.let { last ->
                        val repeat = last.repeat
                        ObservationRepeat((repeat?.count ?: 1) + 1, repeat?.firstSequence ?: last.sequence,
                            repeat?.firstWallTimeMillis ?: last.wallTimeMillis,
                            repeat?.firstElapsedNanos ?: last.elapsedTimeNanos)
                    }, nature = nature
                )
                if (ObservationCodec.encodedSizeBound(event) > ObservationCodec.MAX_EVENT_BYTES &&
                    ObservationCodec.encodeLine(event).size - 1 > ObservationCodec.MAX_EVENT_BYTES) {
                    if (!admission.compareAndSet(state, state.rejectCycle(record.cycle))) continue
                    invalidInputs.incrementAndGet()
                    return ObservationSubmission.Rejected(ObservationRejectReason.INVALID_INPUT)
                }
                val normal = !highPriority
                val pending = Pending(event, normal, record.attachmentContents, repeatRecord, rejectedEnds)
                // Replace the original tail only when the original repeat contract
                // permits it. This is a bounded snapshot of references, not a second queue.
                val queued = ArrayList(state.queue).apply {
                    if (previous != null) set(lastIndex, pending) else add(pending)
                }
                val cycles = if (rejectedEnds.isEmpty()) state.cycles else state.cycles - rejectedEnds.toSet()
                val next = state.copy(
                    queue = queued,
                    cycles = record.cycle?.let { acceptCycle(cycles, it, requireNotNull(cycleAdmission)) } ?: cycles,
                    payloadBytes = state.payloadBytes + contentSize,
                    sequence = nextSequence,
                    normalQueued = state.normalQueued + if (previous == null && normal) 1 else 0,
                    accepted = state.accepted + 1,
                    queueHighWater = maxOf(state.queueHighWater, queued.size)
                )
                if (!admission.compareAndSet(state, next)) continue
                if (authorizedFaultEvidence && originalContentSize > contentSize) sceneProcessingDrops.incrementAndGet()
                if (previous == null) available.release()
                return ObservationSubmission.Accepted(event.eventId, event.sequence)
            }
            @Suppress("UNREACHABLE_CODE")
            ObservationSubmission.Rejected(ObservationRejectReason.INTERNAL_FAILURE)
        } catch (_: Exception) {
            internalFailures.incrementAndGet()
            updateAdmission { state -> state.rejectCycle(record.cycle) to Unit }
            ObservationSubmission.Rejected(ObservationRejectReason.INTERNAL_FAILURE)
        }
    }

    fun rejectInvalid(record: ObservationRecord, reason: ObservationRejectReason = ObservationRejectReason.INVALID_INPUT): ObservationSubmission.Rejected {
        updateAdmission { state -> state.rejectCycle(record.cycle) to Unit }
        invalidInputs.incrementAndGet()
        return ObservationSubmission.Rejected(reason)
    }

    // Only the explicit producer cycle identifies ownership. Unscoped records,
    // unrelated failures and auxiliary rolling nodes never taint the current root.
    private fun AdmissionState.rejectCycle(cycle: ObservationCycle?): AdmissionState {
        if (cycle == null) return this
        val key = cycle.kind to cycle.id
        val current = cycles[key] ?: return this
        if (current == CycleAdmission.REJECTED_END) return this
        val value = when (cycle.phase) {
            ObservationCyclePhase.START, ObservationCyclePhase.STEP -> CycleAdmission.LOSS
            else -> CycleAdmission.REJECTED_END
        }
        return copy(cycles = cycles + (key to value))
    }

    private fun cycleAdmission(state: AdmissionState, cycle: ObservationCycle, retiring: Int): CycleAdmission {
        val existing = state.cycles[cycle.kind to cycle.id]
        if (cycle.phase == ObservationCyclePhase.START) {
            if (existing != null) return CycleAdmission.LOSS
            return if (state.cycles.size - retiring < ObservationStore.MAX_ACTIVE_CYCLES)
                CycleAdmission.CLEAN else CycleAdmission.UNTRACKED
        }
        return when (existing) {
            CycleAdmission.CLEAN -> CycleAdmission.CLEAN
            CycleAdmission.LOSS, CycleAdmission.REJECTED_END -> CycleAdmission.LOSS
            else -> CycleAdmission.UNTRACKED
        }
    }

    private fun acceptCycle(cycles: Map<Pair<String, String>, CycleAdmission>, cycle: ObservationCycle,
                            admission: CycleAdmission): Map<Pair<String, String>, CycleAdmission> {
        val key = cycle.kind to cycle.id
        return when (cycle.phase) {
            ObservationCyclePhase.START -> if (admission == CycleAdmission.CLEAN ||
                (admission == CycleAdmission.LOSS && key in cycles)) cycles + (key to admission) else cycles
            ObservationCyclePhase.STEP -> cycles
            else -> cycles - key
        }
    }

    /** Take one consistent snapshot of published event values; ordering and
     * consumer-side copying do not need to hold the admission monitor. */
    private fun timeline(): List<ObservationEvent> {
        val events = lock.withLock {
            val state = admission.get()
            recent.map { it.first } + state.queue.map { it.event } + listOfNotNull(state.inFlight?.event)
        }
        return events.distinctBy { it.sequence }.sortedBy { it.sequence }
    }

    fun recent(
        afterSequence: Long,
        limit: Int
    ): List<ObservationEvent> {
        if (afterSequence < 0 || limit <= 0) return emptyList()
        return timeline().filter { it.sequence > afterSequence }
            .takeLast(limit.coerceAtMost(256)).map { it.detached() }
    }

    // The capture worker can report pressure without acquiring the log/store lock.
    fun recordSceneProcessingDrop() { sceneProcessingDrops.incrementAndGet() }

    fun stats() =
        lock.withLock {
            val (evictions, retired, attachmentFailures) = store.retentionLosses()
            val normalHistoryRetired = store.normalHistoryRetiredCount()
            val state = admission.get()
            ObservationStats(
                state.accepted, processed, state.queue.size, state.queueHighWater, state.queueDrops, invalidInputs.get(), internalFailures.get(),
                persistenceFailures, storageDrops, recent.size, recentBytes, evictions, retired, attachmentFailures,
                sceneProcessingDrops.get(), normalLogRetired, normalHistoryRetired, sessionId,
                queuedAttachmentBytes = state.payloadBytes, eventQueueCapacity = eventCapacity + 1
            )
        }

    fun recoveryReport(): List<ObservationRecovery> = recovery

    fun export(callback: (ObservationExportResult) -> Unit): ObservationExportHandle {
        return try {
            val vm = java.lang.Runtime.getRuntime()
            val committed = vm.totalMemory()
            val snapshot = stats().copy(managedHeapUsedBytes = (committed - vm.freeMemory()).coerceAtLeast(0L),
                managedHeapCommittedBytes = committed, managedHeapMaxBytes = vm.maxMemory())
            val handle = exporter.start(snapshot, recovery, ::confirmExportSaved, callback)
            ObservationExportHandle(handle.cancel)
        } catch (_: Exception) {
            lock.withLock { internalFailures.incrementAndGet() }
            runCatching { callback(ObservationExportResult(ObservationExportStatus.FAILED, reason = "EXPORT_START_FAILED")) }
            ObservationExportHandle {}
        }
    }

    private fun confirmExportSaved(cutoffs: Map<String, ObservationStore.ExportCutoff>): Boolean = synchronized(store) {
        val purged = store.purgeExported(cutoffs)
        if (purged) {
            val cutoff = cutoffs[sessionId]
            // The store monitor already excludes ordinary log persistence while
            // export confirmation is in progress. Only snapshot the candidate
            // identities under the event monitor; filesystem checks stay outside it.
            val removedLogs = if (cutoff == null) emptySet() else {
                val candidates = lock.withLock {
                    recent.map { it.first }.filter {
                        it.sequence <= cutoff.logSequence
                    }.map { it.eventId }
                }
                candidates.filterNot(store::retainsLog).toSet()
            }
            lock.withLock {
                if (cutoff != null) {
                    recent.removeAll { it.first.sequence <= cutoff.logSequence &&
                        it.first.eventId in removedLogs }
                    recentBytes = recent.sumOf { it.second }
                }
                recovery = recovery.filterNot { it.sessionId in cutoffs }
            }
        }
        purged
    }

    private fun runWriter() {
        var drainedNormally = false
        try {
            try {
                recovery = store.openSession(sessionId)
            } catch (_: Exception) {
                lock.withLock { persistenceFailures++ }
            }
            while (true) {
                available.acquire()
                val pending = updateAdmission { state ->
                    val first = state.queue.firstOrNull()
                    if (first == null) state to null
                    else state.copy(queue = state.queue.drop(1), inFlight = first,
                        normalQueued = state.normalQueued - if (first.normal) 1 else 0) to first
                }
                if (pending == null) {
                    if (admission.get().let { it.accepting || it.queue.isNotEmpty() }) continue
                    val rejectedEnds = updateAdmission { state ->
                        state.copy(cycles = emptyMap()) to
                            state.cycles.filterValues { it == CycleAdmission.REJECTED_END }.keys.toList()
                    }
                    rejectedEnds.forEach(::retireRejectedCycle)
                    runCatching { store.checkpointLosses(stats()) }.onFailure { lock.withLock { persistenceFailures++ } }
                    // The shutdown wake-up was consumed. Do not wait for another permit.
                    drainedNormally = true
                    break
                }
                pending.rejectedCycleEnds.forEach(::retireRejectedCycle)
                persistEvent(pending.event, pending.normal, pending.contents)
                updateAdmission { state ->
                    state.copy(payloadBytes = state.payloadBytes - pending.contents.values.sumOf { it.size.toLong() },
                        inFlight = null) to Unit
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            lock.withLock {
                internalFailures.incrementAndGet();
                updateAdmission { state -> state.copy(accepting = false) to Unit }
            }
        } catch (_: Exception) {
            lock.withLock {
                internalFailures.incrementAndGet();
                updateAdmission { state -> state.copy(accepting = false) to Unit }
            }
        } finally {
            // A crash, interrupted writer or failed persistence must not be marked as a clean exit.
            if (lock.withLock { drainedNormally && !crashClosing && persistenceFailures == 0L }) {
                try {
                    store.sealSession()
                } catch (_: Exception) {
                    lock.withLock { persistenceFailures++ }
                }
            }
            lock.withLock {
                val unfinished = updateAdmission { state ->
                    state.copy(accepting = false,
                        queue = emptyList(), cycles = emptyMap(), payloadBytes = 0L, inFlight = null,
                        normalQueued = 0) to (state.queue + listOfNotNull(state.inFlight))
                }
                if (!drainedNormally) storageDrops += unfinished.sumOf {
                    it.event.repeat?.count?.toLong() ?: 1L
                }
            }
            exporter.cancel()
        }
    }

    private fun retireRejectedCycle(key: Pair<String, String>) {
        runCatching { store.retireIncompleteCycle(key) }
            .onFailure { lock.withLock { persistenceFailures++ } }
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
            if (event.eventType == "PAGE_FAULT_SCENE" &&
                event.result == ObservationResult.SUCCESS && event.attachments.any {
                    it.availability != AttachmentAvailability.AVAILABLE
                }) event = event.copy(level = ObservationLevel.WARN, result = ObservationResult.UNKNOWN)
            event = store.prepareCycle(event)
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
            accountAppend(result, event)
        } catch (_: Exception) {
            lock.withLock { persistenceFailures += event.repeat?.count?.toLong() ?: 1L }
            event = notPersisted(event, contents.isNotEmpty())
            runCatching { store.noteCycle(event, false) }
        }
        val bytes = (if (event == encodedEvent) encoded.size else ObservationCodec.encodeLine(event).size) - 1
        lock.withLock {
            rememberEventLocked(event, bytes)
            processed += event.repeat?.count?.toLong() ?: 1L
        }
        // Writer-only periodic checkpoint; ordinary callers never perform disk I/O.
        if (event.sequence % 32L == 0L || !normal) {
            runCatching { store.checkpointLosses(stats()) }.onFailure { lock.withLock { persistenceFailures++ } }
        }
    }

    private fun rememberEventLocked(event: ObservationEvent, bytes: Int) {
        recent.addLast(event to bytes)
        recentBytes += bytes
        while (recent.size > 256 || recentBytes > 2 * 1024 * 1024) recentBytes -= recent.removeFirst().second
    }

    private fun accountAppend(result: ObservationStore.AppendResult, event: ObservationEvent) = lock.withLock {
        when (result) {
            ObservationStore.AppendResult.Written -> Unit
            ObservationStore.AppendResult.BudgetReached -> storageDrops += event.repeat?.count?.toLong() ?: 1L
            ObservationStore.AppendResult.Failed -> persistenceFailures += event.repeat?.count?.toLong() ?: 1L
            is ObservationStore.AppendResult.Rolled -> normalLogRetired += result.droppedNormalEvents
            is ObservationStore.AppendResult.FailedAfterRoll -> {
                normalLogRetired += result.droppedNormalEvents
                persistenceFailures += event.repeat?.count?.toLong() ?: 1L
            }
        }
    }

    private fun notPersisted(
        event: ObservationEvent,
        hasContents: Boolean
    ): ObservationEvent {
        if (hasContents) runCatching { store.discardAttachments(event) }.onFailure { lock.withLock { persistenceFailures++ } }
        return event.copy(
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
        val wakeWorker = lock.withLock {
            if (crashed) crashClosing = true
            updateAdmission { state ->
                val next = state.copy(accepting = false)
                (if (worker == null) next.copy(queue = emptyList(), payloadBytes = 0L,
                    normalQueued = 0, cycles = emptyMap()) else next) to state.accepting
            }
        }
        exporter.cancel()
        if (wakeWorker) {
            available.release()
        }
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
