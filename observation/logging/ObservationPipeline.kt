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
import com.freedom.observation.event.ObservationAttachment
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationNature
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationMetric
import com.freedom.observation.event.ObservationRepeat
import com.freedom.observation.event.ObservationCyclePhase
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationCycle
import com.freedom.observation.event.detached
import com.freedom.observation.event.requiresEvidenceRetention
import com.freedom.observation.storage.ObservationStore
import com.freedom.observation.incident.ObservationIncidents
import com.freedom.observation.export.ObservationExporter
import java.io.Closeable
import java.io.File
import java.util.ArrayDeque
import java.util.UUID
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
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

    private class Pending(
        @Volatile var event: ObservationEvent,
        val normal: Boolean,
        val contents: Map<String, ByteArray>,
        var encoded: ByteArray?,
        val repeatRecord: ObservationRecord?,
        val record: ObservationRecord,
        val captureRequested: Boolean,
        val association: CompletableFuture<ObservationSubmission.Association>,
        val rejectedCycleEnds: List<Pair<String, String>>,
        val unresolvedCount: Int,
        val validationSource: ObservationRecord? = null,
        var terminalEvents: List<ObservationEvent> = emptyList()
    ) {
        // null: awaiting association; true: resolved; false: finally rejected.
        @Volatile var resolved: Boolean? = null

        fun timelineEvents(): List<ObservationEvent> {
            if (resolved == false) return emptyList()
            // A queued scene is not yet an attributed evidence record, even
            // when its attachment already has a definitive missing reason.
            if (resolved == null && (validationSource != null ||
                event.eventType in setOf("PAGE_FAULT_SCENE", "PAGE_PREPRESERVED_SCENE")))
                return emptyList()
            return listOf(event) + terminalEvents
        }
    }

    private class PendingNode(
        val event: ObservationEvent,
        val encode: () -> ByteArray,
        val validationSource: ObservationRecord? = null,
        val record: ObservationRecord? = null,
        val association: CompletableFuture<ObservationSubmission.Association> =
            CompletableFuture.completedFuture(ObservationSubmission.Association())
    ) {
        // First-fault association is published by the original event writer.
        @Volatile var fault: ObservationEvent? = null
        var validated = validationSource == null
    }

    // Source-reported wait timing only: no deadline or autonomous event generation.
    // Preserve the original operation start and the latest actual progress for unknown-event context.
    private data class WaitTiming(
        val objectCode: String,
        val startedAt: Long,
        val operationStartedAt: Long = startedAt
    )
    private val normalCapacity: Int
    private val eventCapacity: Int
    // Publication of processed evidence is independent of source admission.
    private val lock = ReentrantLock()
    private val available = Semaphore(0)
    private val nodeAvailable = Semaphore(0)
    private var lossCheckpointRequested = false
    private val recent = ArrayDeque<Pair<ObservationEvent, Int>>()
    private val incidents = ObservationIncidents()
    // Association state belongs to the event writer; export confirmation is its
    // only external mutator. Never take this monitor on production admission.
    private val incidentLock = Any()
    // Existing no-writer unit-test mode resolves with the very same processor,
    // while deliberately retaining queued records to exercise capacity.
    private val manualProcessing = if (startWorker) null else Any()
    // Admission evidence only, not a second business lifecycle or storage owner.
    // Same root kind/id and capacity as the existing persisted cycle tracker.
    private enum class CycleAdmission { CLEAN, LOSS, REJECTED_END, UNTRACKED }
    /**
     * The original bounded event queue, node slots, sequence, cycle admissions and
     * source wait state have one atomic publication point. Snapshots share immutable
     * records/payloads; only the bounded queue references/maps change. No producer
     * enters the processed-evidence monitor or waits for the writer to release it.
     */
    private data class AdmissionState(
        val accepting: Boolean = true,
        val nodeAccepting: Boolean = true,
        val queue: List<Pending> = emptyList(),
        val inFlight: Pending? = null,
        val nodePending: PendingNode? = null,
        val nodeInFlight: PendingNode? = null,
        val cycles: Map<Pair<String, String>, CycleAdmission> = emptyMap(),
        val leaf: ObservationCorrelation? = null,
        val waits: Map<String, Map<String, WaitTiming>> = emptyMap(),
        val payloadBytes: Long = 0L,
        val normalQueued: Int = 0,
        val sequence: Long = 0L,
        val accepted: Long = 0L,
        val queueHighWater: Int = 0,
        val queueDrops: Long = 0L,
        val nodeProcessingDrops: Long = 0L,
        val normalNodeSuperseded: Long = 0L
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
    private val store = ObservationStore(rootDirectory, protectPendingNode = { event ->
        pendingFaultForNode(admission.get(), event)
    })
    private val exporter = ObservationExporter(rootDirectory, store)

    @Volatile private var recovery = emptyList<ObservationRecovery>()
    private val worker: Thread?
    private val nodeWorker: Thread?

    init {
        require(normalCapacity in 1..512 && reservedCapacity in 1..128)
        require(rootDirectory.path.isNotBlank())
        this.normalCapacity = normalCapacity
        eventCapacity = normalCapacity + reservedCapacity
        nodeWorker = if (startWorker) Thread(::runNodeWriter, "Freedom-Observation-Nodes").apply { isDaemon = true } else null
        worker = if (startWorker) Thread(::runWriter, "Freedom-Observation-Events").apply { isDaemon = true } else null
        worker?.start()
    }

    fun submit(
        record: ObservationRecord,
        authorizedFaultEvidence: Boolean = false,
        nodeEvidence: (() -> ByteArray)? = null,
        captureRequested: Boolean = false,
        runtimeHandoff: Boolean = false
    ): ObservationSubmission {
        val manual = manualProcessing
        return if (manual == null) admit(record, authorizedFaultEvidence, nodeEvidence, captureRequested, runtimeHandoff)
        else synchronized(manual) { admit(record, authorizedFaultEvidence, nodeEvidence, captureRequested, false) }
    }

    private fun admit(
        record: ObservationRecord,
        authorizedFaultEvidence: Boolean,
        nodeEvidence: (() -> ByteArray)?,
        captureRequested: Boolean,
        runtimeHandoff: Boolean
    ): ObservationSubmission {
        return try {
            val invalid = if (runtimeHandoff) ObservationCodec.validateRuntimeHandoff(record)
            else ObservationCodec.validate(record, submitting = true,
                authorizedFaultEvidence = authorizedFaultEvidence)
            if (invalid != null) return rejectInvalid(record, invalid)
            // Consume valid lifecycle facts independently of actual log capacity.
            // Preserve source-time wait context before later log preparation.
            val (waitMetric, unknownContext) = observeWaitState(record)
            // Wall time is source evidence, not event-order authority. Sample it before
            // attempting publication; a delayed clock read cannot hold other producers.
            val wallTime = clock.wallTimeMillis()
            // Detach the bounded source fields before publication. The original
            // event writer, not this producer, owns Incident identity calculation.
            val detached = record.copy(attributes = record.attributes.toMap(),
                exception = record.exception?.copy(frames = record.exception.frames.toList()),
                attachments = record.attachments.toList(),
                attachmentContents = record.attachmentContents.mapValues { it.value.copyOf() })
            val originalContentSize = detached.attachmentContents.values.sumOf { it.size.toLong() }
            val nodePlaceholder = if (nodeEvidence != null) listOf(ObservationAttachment(
                "node-tree", "node-tree.json", "application/json", 0,
                availability = AttachmentAvailability.NOT_AVAILABLE,
                missingReason = "PENDING_NODE_ENCODING"
            )) else emptyList()
            val baseEvent = ObservationEvent(
                ObservationCodec.SCHEMA_VERSION, UUID.randomUUID().toString(), sessionId, 0,
                wallTime, 0, detached.level, detached.component, detached.eventType,
                detached.result, detached.reason, detached.message, detached.correlation,
                detached.stage, detached.attributes, detached.exception, null, detached.metric ?: waitMetric,
                detached.attachments.map { item ->
                    if (item.attachmentId in detached.attachmentContents)
                        item.copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "PENDING_PERSISTENCE")
                    else item
                } + nodePlaceholder, nature = detached.nature
            )
            val textSizes = if (runtimeHandoff) null else ObservationCodec.prepareAdmissionTextSizes(baseEvent)
            val validationSource = record.takeIf { runtimeHandoff }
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
                val highPriority = record.level.ordinal >= ObservationLevel.ERROR.ordinal ||
                    record.result == com.freedom.observation.event.ObservationResult.FAILURE ||
                    record.exception != null ||
                    nature == ObservationNature.FAULT ||
                    record.attributes["scene_state"] == "REQUESTED" ||
                    record.eventType in setOf("UNKNOWN_EVENT", "PAGE_PREPRESERVED_SCENE") ||
                    record.incidentEndId != null || record.attributes["fault_boundary"] != null ||
                    record.attachments.any { it.requiresEvidenceRetention() } ||
                    record.eventType == "PAGE_FAULT_SCENE"
                val correlation = record.correlation
                // A rejected terminal cannot occupy an event slot. Transfer its exact
                // identity on the next admitted log entry, in original queue order.
                val rejectedEnds = if (nodeEvidence == null) state.cycles.filterValues {
                    it == CycleAdmission.REJECTED_END
                }.keys.toList() else emptyList()
                val cycleAdmission = record.cycle?.let { cycleAdmission(state, it, rejectedEnds.size) }
                val repeatRecord = record.takeIf {
                    rejectedEnds.isEmpty() && waitMetric == null && !captureRequested && it.attachments.isEmpty() && it.attachmentContents.isEmpty() && it.incidentEndId == null &&
                        correlation.parentEventId == null && record.attributes["fault_boundary"] == null &&
                        it.attributes["scene_state"] == null &&
                        it.eventType !in setOf("PAGE_FAULT_SCENE", "PAGE_SNAPSHOT", "UNKNOWN_EVENT", "PAGE_PREPRESERVED_SCENE") &&
                        (it.cycle == null || it.cycle.phase == ObservationCyclePhase.STEP) &&
                        (correlation.transactionId != null || correlation.actionId != null ||
                            correlation.requestId != null || correlation.traceId != null || correlation.generation != null)
                }
                val tail = state.queue.lastOrNull()
                // Preserve the first confirmed fault as its own representative;
                // only subsequent identical, non-capture facts can share an entry.
                val previous = tail?.takeIf {
                    repeatRecord != null && (it.validationSource != null) == runtimeHandoff &&
                        it.repeatRecord == repeatRecord && it.event.sequence == state.sequence &&
                        (it.event.repeat?.count ?: 1) < 1_000_000
                }
                val nextSequence = state.sequence + 1
                val eventId = previous?.event?.eventId ?: baseEvent.eventId
                if (nodeEvidence == null && ((previous == null && (state.queue.size >= eventCapacity + (if (fatal) 1 else 0) ||
                    (!highPriority && state.normalQueued >= normalCapacity))) ||
                    state.payloadBytes + contentSize > Observation.MAX_ATTACHMENT_BYTES)
                ) {
                    val rejected = state.rejectCycle(record.cycle).copy(queueDrops = state.queueDrops + 1)
                    if (!admission.compareAndSet(state, rejected)) continue
                    return ObservationSubmission.Rejected(ObservationRejectReason.QUEUE_FULL)
                }
                val now = clock.elapsedTimeNanos()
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
                        ) + unknownContext
                    ).toSortedMap(),
                    attachments = if (record === detached) baseEvent.attachments else record.attachments + nodePlaceholder,
                    repeat = previous?.event?.let { last ->
                        val repeat = last.repeat
                        ObservationRepeat((repeat?.count ?: 1) + 1, repeat?.firstSequence ?: last.sequence,
                            repeat?.firstWallTimeMillis ?: last.wallTimeMillis,
                            repeat?.firstElapsedNanos ?: last.elapsedTimeNanos)
                    }, nature = nature
                )
                // General submissions retain immediate exact rejection. The approved
                // runtime handoff reserves this same slot/sequence and validates
                // exact bytes on its existing writer before publishing anything.
                if (textSizes != null &&
                    ObservationCodec.exactEncodedSize(event, textSizes) > ObservationCodec.MAX_EVENT_BYTES) {
                    if (!admission.compareAndSet(state, state.rejectCycle(record.cycle))) continue
                    invalidInputs.incrementAndGet()
                    return ObservationSubmission.Rejected(ObservationRejectReason.INVALID_INPUT)
                }
                if (nodeEvidence != null) {
                    // One conversion in flight, one latest pending snapshot.
                    // Ordinary log capacity cannot reject this evidence.
                    if (state.nodePending?.let { it.fault != null || pendingFaultForNode(state, it.event) } == true ||
                        !state.nodeAccepting) {
                        val next = state.rejectCycle(record.cycle).copy(nodeProcessingDrops = state.nodeProcessingDrops + 1)
                        if (!admission.compareAndSet(state, next)) continue
                        return ObservationSubmission.Rejected(ObservationRejectReason.QUEUE_FULL)
                    }
                    val displaced = state.nodePending
                    val association = if (runtimeHandoff) CompletableFuture<ObservationSubmission.Association>()
                        else CompletableFuture.completedFuture(ObservationSubmission.Association())
                    val next = state.copy(
                        nodePending = PendingNode(event, nodeEvidence,
                            record = detached.takeIf { runtimeHandoff },
                            validationSource = validationSource, association = association),
                        sequence = nextSequence,
                        accepted = state.accepted + 1,
                        normalNodeSuperseded = state.normalNodeSuperseded + if (displaced == null) 0 else 1
                    )
                    if (!admission.compareAndSet(state, next)) continue
                    if (displaced != null) {
                        displaced.association.complete(ObservationSubmission.Association(
                            rejection = ObservationRejectReason.SUPERSEDED))
                    } else nodeAvailable.release()
                    return ObservationSubmission.Accepted(eventId, nextSequence, association)
                }
                val normal = !highPriority
                val association = if (previous != null && previous.resolved == null) previous.association
                    else CompletableFuture<ObservationSubmission.Association>()
                val pending = Pending(
                    event, normal, record.attachmentContents, null,
                    repeatRecord?.takeIf {
                        record.faultClass == null || (tail != null && tail.record == record &&
                            tail.event.sequence == state.sequence)
                    },
                    record.copy(attachmentContents = emptyMap()), captureRequested, association, rejectedEnds,
                    if (previous != null && previous.resolved == null) previous.unresolvedCount + 1 else 1,
                    validationSource = validationSource
                )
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
                    // Reserve the same terminal positions after their source boundary.
                    sequence = nextSequence + if (ObservationIncidents.isBoundary(event))
                        ObservationIncidents.MAX_ACTIVE else 0,
                    normalQueued = state.normalQueued + if (previous == null && normal) 1 else 0,
                    accepted = state.accepted + 1,
                    queueHighWater = maxOf(state.queueHighWater, queued.size)
                )
                if (!admission.compareAndSet(state, next)) continue
                if (authorizedFaultEvidence && originalContentSize > contentSize) sceneProcessingDrops.incrementAndGet()
                if (previous == null) available.release()
                // Only the existing no-writer test mode processes synchronously.
                if (manualProcessing != null) resolvePending(pending)
                return ObservationSubmission.Accepted(event.eventId, event.sequence, association)
            }
            @Suppress("UNREACHABLE_CODE")
            ObservationSubmission.Rejected(ObservationRejectReason.INTERNAL_FAILURE)
        } catch (_: Exception) {
            internalFailures.incrementAndGet()
            updateAdmission { state -> state.rejectCycle(record.cycle) to Unit }
            ObservationSubmission.Rejected(ObservationRejectReason.INTERNAL_FAILURE)
        }
    }

    /** Snapshot only actual earlier facts; later accepted source facts must
     * never be mistaken for the cause or context of the current event. */
    private fun resolvePending(pending: Pending): Boolean {
        pending.resolved?.let { return it }
        val source = pending.record
        val original = pending.event
        pending.validationSource?.let {
            validateDeferred(it, source, original)?.let { reason -> return rejectPending(pending, reason) }
        }
        val firstSequence = original.sequence - pending.unresolvedCount + 1
        val prior = if (source.nature == ObservationNature.FAULT || source.correlation.parentEventId != null)
            timeline().filter { it.sequence < firstSequence } else emptyList()
        val identity = incidents.prepare(source)
        val result = synchronized(incidentLock) {
            val prepared = incidents.prepare(source, original.eventId, original.sequence,
                original.wallTimeMillis, prior, identity, pending.unresolvedCount, firstSequence,
                original.repeat?.firstWallTimeMillis ?: original.wallTimeMillis)
            if (source.incidentEndId != null && prepared.snapshot == null) return@synchronized null
            val attrs = if (!pending.captureRequested && source.attributes["scene_state"] in setOf(
                    "REQUESTED", "CAPTURE_BUSY", "CAPTURE_BUSY_SCREENSHOT", "CAPTURE_BUSY_NODES", "CAPTURE_BUSY_BOTH") &&
                !prepared.captureScene) original.attributes + ("scene_state" to "NOT_REQUESTED") else original.attributes
            val event = original.copy(incident = prepared.snapshot, attributes = attrs.toSortedMap())
            val encoded = if (ObservationCodec.encodedSizeBound(event) > ObservationCodec.MAX_EVENT_BYTES)
                ObservationCodec.encodeLine(event) else null
            if (encoded != null && encoded.size - 1 > ObservationCodec.MAX_EVENT_BYTES) return@synchronized null
            prepared.commit()
            val terminals = incidents.finishBoundary(event)
            val association = ObservationSubmission.Association(
                event.incident?.takeIf { it.state == com.freedom.observation.event.ObservationIncidentState.OPEN }?.incidentId,
                prepared.captureScene || (pending.captureRequested && source.nature == ObservationNature.FAULT))
            Triple(event, encoded, terminals) to association
        }
        if (result == null) return rejectPending(pending, ObservationRejectReason.INVALID_INPUT)
        val (resolved, association) = result
        val (event, encoded, terminals) = resolved
        lock.withLock {
            pending.event = event
            pending.encoded = encoded
            pending.terminalEvents = terminals
            pending.resolved = true
            if (terminals.isNotEmpty()) updateAdmission { state ->
                state.copy(accepted = state.accepted + terminals.size) to Unit
            }
            if (source.nature == ObservationNature.FAULT && event.incident?.firstSequence == firstSequence) {
                val state = admission.get()
                for (node in listOfNotNull(state.nodeInFlight, state.nodePending)) {
                    if (node.fault == null && store.priorNodeBelongsToFault(node.event, event))
                        node.fault = event
                }
            }
        }
        pending.association.complete(association)
        return true
    }

    /** Only the original event/node writer calls this. The input is the host's
     * immutable source record; the admitted event contains a detached copy.
     * A changed source is never allowed to validate a different queued snapshot. */
    private fun validateDeferred(source: ObservationRecord, snapshot: ObservationRecord,
                                 event: ObservationEvent): ObservationRejectReason? = try {
        ObservationCodec.validate(source, submitting = true, frozenAttributes = snapshot.attributes) ?: when {
            ObservationCodec.encodedSizeBound(event) > ObservationCodec.MAX_EVENT_BYTES &&
                ObservationCodec.encodeLine(event).size - 1 > ObservationCodec.MAX_EVENT_BYTES ->
                ObservationRejectReason.INVALID_INPUT
            else -> null
        }
    } catch (_: Exception) {
        ObservationRejectReason.INTERNAL_FAILURE
    }

    private fun rejectPending(pending: Pending, reason: ObservationRejectReason): Boolean {
        lock.withLock {
            if (reason == ObservationRejectReason.INTERNAL_FAILURE)
                internalFailures.addAndGet(pending.unresolvedCount.toLong())
            else invalidInputs.addAndGet(pending.unresolvedCount.toLong())
            updateAdmission { state ->
                val rejected = state.rejectCycle(pending.record.cycle)
                val next = if (manualProcessing != null) {
                    val removed = pending in state.queue
                    rejected.copy(
                        queue = if (removed) state.queue - pending else state.queue,
                        normalQueued = state.normalQueued - if (removed && pending.normal) 1 else 0,
                        payloadBytes = state.payloadBytes - pending.contents.values.sumOf { it.size.toLong() }
                    )
                } else rejected
                next to Unit
            }
            pending.resolved = false
        }
        pending.association.complete(ObservationSubmission.Association(rejection = reason))
        return false
    }

    private fun pendingFaultForNode(state: AdmissionState, node: ObservationEvent): Boolean =
        (state.queue.asSequence() + listOfNotNull(state.inFlight).asSequence()).any { pending ->
            val resolved = pending.resolved
            val event = pending.event
            pending.record.faultClass != null &&
                resolved != false &&
                (resolved == null || event.incident?.firstSequence ==
                    (event.repeat?.firstSequence ?: event.sequence)) &&
                store.priorNodeBelongsToFault(node, event,
                    crash = pending.record.faultClass == com.freedom.observation.event.ObservationFailureClass.CRASH)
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

    private fun ObservationCorrelation.leafIdentity() = copy(
        actionId = null, requestId = null, pageIdentity = null, windowIdentity = null,
        traceId = null, parentEventId = null
    )

    private fun sameRoot(a: ObservationCorrelation, b: ObservationCorrelation) =
        a.runId == b.runId && a.generation == b.generation && a.taskId == b.taskId

    private fun AdmissionState.withLeaf(value: ObservationCorrelation?) =
        copy(leaf = value?.leafIdentity(), waits = emptyMap())

    /** Source-time context must precede potentially delayed log preparation. */
    private fun observeWaitState(record: ObservationRecord): Pair<ObservationMetric?, Map<String, String>> {
        val runtime = record.component == "runtime.foundation"
        val lifecycle = runtime && record.eventType in setOf(
            "STARTED", "STOPPED", "ADMISSION", "OWNERSHIP_RELEASED", "CHILD_AUTHORIZED", "CHILD_RESULT_CONSUMED")
        val phase = record.attributes["wait_phase"]
        val unknown = record.eventType == "UNKNOWN_EVENT" && record.attributes.size <= 9
        if (!lifecycle && phase == null && !unknown) return null to emptyMap()
        val (metric, context, overflow) = updateAdmission { state ->
            if (!state.accepting) return@updateAdmission state to Triple(null, emptyMap<String, String>(), false)
            val c = record.correlation
            val active = state.leaf
            val now = clock.elapsedTimeNanos()
            var next = state
            var result: ObservationMetric? = null
            var exceeded = false
            if (lifecycle) {
                next = when (record.eventType) {
                    "STARTED", "STOPPED" -> if (active != null && c.generation != null &&
                        (c.generation == active.generation ||
                            (record.eventType == "STARTED" && c.generation > (active.generation ?: -1L))))
                        state.withLeaf(null) else state
                    "ADMISSION" -> if (record.result == ObservationResult.SUCCESS && c.taskId != null &&
                        c.transactionId != null && c.generation != null && c.runId != null &&
                        (active == null || (c.generation >= (active.generation ?: -1L) && c.leafIdentity() != active)))
                        state.withLeaf(c) else state
                    "OWNERSHIP_RELEASED" -> if (active != null && sameRoot(active, c)) state.withLeaf(null) else state
                    "CHILD_AUTHORIZED" -> if (active != null && sameRoot(active, c) && c.transactionId != null &&
                        record.attributes["parent_transaction_id"] == active.transactionId)
                        state.withLeaf(c) else state
                    "CHILD_RESULT_CONSUMED" -> {
                        val parent = record.attributes["parent_transaction_id"]
                        if (active != null && c.leafIdentity() == active && parent != null)
                            state.withLeaf(c.copy(transactionId = parent)) else state
                    }
                    else -> state
                }
            } else if (active != null && c.leafIdentity() == active && phase != null) {
                val member = c.requestId ?: c.actionId
                if (member != null) {
                    val groupId = c.actionId ?: member
                    val group = state.waits[groupId]
                    val timing = group?.get(member)
                    when (phase) {
                        "STARTED" -> if (timing == null) {
                            if ((group == null && state.waits.size >= 8) || (group != null && group.size >= 2)) {
                                exceeded = true
                            } else {
                                val added = group.orEmpty() + (member to WaitTiming(
                                    requireNotNull(record.attributes["wait_object"]), now))
                                next = state.copy(waits = state.waits + (groupId to added))
                            }
                        }
                        "PROGRESSED" -> if (group != null && timing != null) {
                            next = state.copy(waits = state.waits + (groupId to
                                (group + (member to timing.copy(startedAt = now)))))
                        }
                        "ENDED" -> if (group != null && timing != null) {
                            val remaining = group - member
                            next = state.copy(waits = if (remaining.isEmpty()) state.waits - groupId
                                else state.waits + (groupId to remaining))
                            result = ObservationMetric("observed_operation_duration",
                                (now - timing.operationStartedAt).coerceAtLeast(0L) / 1_000_000.0, "ms")
                        }
                    }
                }
            }
            val observed = if (unknown && c.leafIdentity() == next.leaf) {
                val group = c.actionId?.let(next.waits::get) ?: next.waits.values.singleOrNull()
                val watch = group?.values?.minByOrNull { it.startedAt }
                if (watch != null) mapOf(
                    "observed_object" to watch.objectCode,
                    "observed_elapsed_ms" to TimeUnit.NANOSECONDS.toMillis(
                        (now - watch.startedAt).coerceAtLeast(0L)).toString()
                ) else if (next.waits.isNotEmpty()) mapOf("observed_object" to "MULTIPLE_ACTIVE_WAITS")
                else emptyMap()
            } else emptyMap()
            next to Triple(result, observed, exceeded)
        }
        if (overflow) internalFailures.incrementAndGet()
        return metric to context
    }

    /** Take one consistent snapshot of published event values; ordering and
     * consumer-side copying do not need to hold the admission monitor. */
    private fun timeline(): List<ObservationEvent> {
        val events = lock.withLock {
            val state = admission.get()
            recent.map { it.first } + state.queue.flatMap { it.timelineEvents() } +
                state.inFlight?.timelineEvents().orEmpty() +
                listOfNotNull(state.nodeInFlight?.takeIf { it.validated }?.event,
                    state.nodePending?.takeIf { it.validated }?.event)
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
            val (normalHistoryRetired, incidentSceneRetired) = store.additionalRetentionCounts()
            val state = admission.get()
            ObservationStats(
                state.accepted, processed, state.queue.size, state.queueHighWater, state.queueDrops, invalidInputs.get(), internalFailures.get(),
                persistenceFailures, storageDrops, recent.size, recentBytes, evictions, retired, attachmentFailures,
                sceneProcessingDrops.get(), state.nodeProcessingDrops, normalLogRetired,
                normalHistoryRetired, state.normalNodeSuperseded, incidentSceneRetired, sessionId,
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
                        it.eventType != "PAGE_SNAPSHOT" && it.sequence <= cutoff.forEvent(it)
                    }.map { it.eventId }
                }
                candidates.filterNot(store::retainsLog).toSet()
            }
            lock.withLock {
                if (cutoff != null) {
                    recent.removeAll { it.first.sequence <= cutoff.forEvent(it.first) &&
                        (if (it.first.eventType == "PAGE_SNAPSHOT") !pendingFaultForNode(admission.get(), it.first)
                        else it.first.eventId in removedLogs) }
                    recentBytes = recent.sumOf { it.second }
                }
                recovery = recovery.filterNot { it.sessionId in cutoffs }
            }
            if (cutoff != null) synchronized(incidentLock) { incidents.afterExport(cutoff.logSequence) }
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
            nodeWorker?.start()
            while (true) {
                available.acquire()
                val pending = updateAdmission { state ->
                    val first = state.queue.firstOrNull()
                    if (first == null) state to null
                    else state.copy(queue = state.queue.drop(1), inFlight = first,
                        normalQueued = state.normalQueued - if (first.normal) 1 else 0) to first
                }
                if (pending == null) {
                    val (stopping, checkpoint) = lock.withLock {
                        val requested = lossCheckpointRequested
                        lossCheckpointRequested = false
                        admission.get().let { !it.accepting && it.queue.isEmpty() } to requested
                    }
                    if (!stopping) {
                        if (checkpoint) runCatching { store.checkpointLosses(stats()) }
                            .onFailure { lock.withLock { persistenceFailures++ } }
                        continue
                    }
                    val rejectedEnds = updateAdmission { state ->
                        state.copy(cycles = emptyMap()) to
                            state.cycles.filterValues { it == CycleAdmission.REJECTED_END }.keys.toList()
                    }
                    rejectedEnds.forEach(::retireRejectedCycle)
                    // Only final session sealing waits for node shutdown, never live logs.
                    nodeWorker?.join(5_000L)
                    if (nodeWorker?.isAlive == true) {
                        lock.withLock { persistenceFailures++ }
                        break
                    }
                    val terminalEvents = synchronized(incidentLock) {
                        incidents.interruptOpen(
                            sessionId, admission.get().sequence + 1, clock.wallTimeMillis(),
                            (clock.elapsedTimeNanos() - sessionStartNanos).coerceAtLeast(0)
                        )
                    }
                    updateAdmission { state -> state.copy(sequence = state.sequence + terminalEvents.size) to Unit }
                    terminalEvents.forEach { persistEvent(it, normal = false) }
                    runCatching { store.checkpointLosses(stats()) }.onFailure { lock.withLock { persistenceFailures++ } }
                    // The shutdown wake-up was consumed. Do not wait for another permit.
                    drainedNormally = true
                    break
                }
                pending.rejectedCycleEnds.forEach(::retireRejectedCycle)
                if (resolvePending(pending)) {
                    persistEvent(pending.event, pending.normal && pending.event.incident == null, pending.contents,
                        pending.encoded ?: ObservationCodec.encodeLine(pending.event),
                        incidentBoundary = pending.terminalEvents.isNotEmpty())
                    pending.terminalEvents.forEach { persistEvent(it, normal = false) }
                } else {
                    // A final association rejection cannot certify an otherwise
                    // complete sample. Retire only the actual affected prefix.
                    pending.record.cycle?.let { retireRejectedCycle(it.kind to it.id) }
                    runCatching { store.checkpointLosses(stats()) }
                        .onFailure { lock.withLock { persistenceFailures++ } }
                }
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
            val abandoned = lock.withLock {
                val unfinished = updateAdmission { state ->
                    state.copy(accepting = false, leaf = null, waits = emptyMap(),
                        queue = emptyList(), cycles = emptyMap(), payloadBytes = 0L, inFlight = null,
                        normalQueued = 0) to (state.queue + listOfNotNull(state.inFlight))
                }
                if (!drainedNormally) storageDrops += unfinished.sumOf {
                    (it.event.repeat?.count?.toLong() ?: 1L) + it.terminalEvents.size
                }
                unfinished
            }
            nodeAvailable.release()
            abandoned.forEach {
                it.association.complete(ObservationSubmission.Association(rejection = ObservationRejectReason.INTERNAL_FAILURE))
            }
            exporter.cancel()
        }
    }

    private fun retireRejectedCycle(key: Pair<String, String>) {
        runCatching { store.retireIncompleteCycle(key) }
            .onFailure { lock.withLock { persistenceFailures++ } }
    }

    private fun runNodeWriter() {
        try {
            while (true) {
                nodeAvailable.acquire()
                val node = updateAdmission { state ->
                    val pending = state.nodePending
                    if (pending == null) state to null
                    else state.copy(nodePending = null, nodeInFlight = pending) to pending
                }
                if (node == null) {
                    if (!admission.get().accepting) return
                    continue
                }
                val validation = node.validationSource
                if (validation != null) {
                    val reason = validateDeferred(validation, checkNotNull(node.record), node.event)
                    if (reason != null) {
                        lock.withLock {
                            if (reason == ObservationRejectReason.INTERNAL_FAILURE) internalFailures.incrementAndGet()
                            else invalidInputs.incrementAndGet()
                            updateAdmission { state -> state.copy(nodeInFlight = null) to Unit }
                        }
                        node.association.complete(ObservationSubmission.Association(rejection = reason))
                        continue
                    }
                    lock.withLock { node.validated = true }
                    node.association.complete(ObservationSubmission.Association())
                }
                // Conversion is outside both the ordinary log lock and the store lock.
                val started = clock.elapsedTimeNanos()
                val encoded = runCatching { node.encode() }
                val bytes = encoded.getOrNull()
                val encodeDuration = (clock.elapsedTimeNanos() - started).coerceAtLeast(0L) / 1_000_000.0
                val attachment = if (bytes != null && bytes.isNotEmpty() && bytes.size <= Observation.MAX_NODE_ATTACHMENT_BYTES) {
                    val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                        .joinToString("") { "%02x".format(it) }
                    ObservationAttachment("node-tree", "node-tree.json", "application/json", bytes.size.toLong(),
                        hash, AttachmentAvailability.NOT_AVAILABLE, "PENDING_PERSISTENCE")
                } else ObservationAttachment("node-tree", "node-tree.json", "application/json", 0,
                    availability = AttachmentAvailability.NOT_AVAILABLE,
                    missingReason = if (encoded.exceptionOrNull() is ObservationCodec.NodeAttachmentBudgetExceeded ||
                        bytes != null && bytes.size > Observation.MAX_NODE_ATTACHMENT_BYTES
                    ) "ATTACHMENT_BUDGET" else "NODE_ENCODING_FAILED")
                val event = node.event.copy(attachments = listOf(attachment),
                    metric = ObservationMetric("node_encode_duration", encodeDuration, "ms"))
                persistNodeEvent(node, event,
                    if (attachment.sha256 != null && bytes != null) mapOf("node-tree" to bytes) else emptyMap())
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            lock.withLock { internalFailures.incrementAndGet() }
        } finally {
            val abandoned = updateAdmission { state ->
                val unfinished = listOfNotNull(state.nodeInFlight, state.nodePending)
                state.copy(nodeAccepting = false, nodeInFlight = null, nodePending = null,
                    nodeProcessingDrops = state.nodeProcessingDrops + unfinished.size) to unfinished
            }
            abandoned.forEach {
                it.association.complete(ObservationSubmission.Association(
                    rejection = ObservationRejectReason.INTERNAL_FAILURE))
            }
        }
    }

    private fun persistEvent(
        pendingEvent: ObservationEvent,
        normal: Boolean,
        contents: Map<String, ByteArray> = emptyMap(),
        initialBytes: ByteArray = ObservationCodec.encodeLine(pendingEvent),
        incidentBoundary: Boolean = false
    ): Unit = synchronized(store) {
        var event = pendingEvent
        var encodedEvent = pendingEvent
        var encoded = initialBytes
        try {
            if (contents.isNotEmpty()) event = store.persistAttachments(event, contents)
            if (event.eventType in setOf("PAGE_FAULT_SCENE", "PAGE_PREPRESERVED_SCENE") &&
                event.result == ObservationResult.SUCCESS && event.attachments.any {
                    it.availability != AttachmentAvailability.AVAILABLE
                }) event = event.copy(level = ObservationLevel.WARN, result = ObservationResult.UNKNOWN)
            val sceneComplete = event.eventType == "PAGE_FAULT_SCENE" && synchronized(incidentLock) {
                incidents.completeScene(event, lock.withLock { recent.map { it.first } })
            }
            if (sceneComplete && event.incident?.missingReason == "SCENE_EVIDENCE_PENDING_OR_MISSING") {
                event = event.copy(incident = event.incident!!.copy(
                    captureState = com.freedom.observation.event.ObservationCaptureState.COMPLETE, missingReason = null))
            }
            val (prepared, archivePrior) = store.prepareArchive(store.prepareCycle(event))
            event = prepared
            if (event != encodedEvent) {
                encoded = ObservationCodec.encodeLine(event)
                encodedEvent = event
            }
            val result = store.append(event, normal, encoded, incidentBoundary, archivePrior)
            val written = result is ObservationStore.AppendResult.Written || result is ObservationStore.AppendResult.Rolled
            if (!written) {
                event = notPersisted(event, contents.isNotEmpty())
            }
            store.noteCycle(event, written)
            if (written) synchronized(incidentLock) { incidents.scenePersisted(event, sceneComplete) }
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

    private fun persistNodeEvent(node: PendingNode, pendingEvent: ObservationEvent, contents: Map<String, ByteArray>) {
        var event = pendingEvent
        var written = false
        var fault: ObservationEvent? = null
        store.withNodeStorage {
            try {
                if (contents.isNotEmpty()) event = store.persistAttachments(event, contents)
                val result = store.append(event, normal = true)
                written = result is ObservationStore.AppendResult.Written || result is ObservationStore.AppendResult.Rolled
                if (!written) event = notPersisted(event, contents.isNotEmpty())
                accountAppend(result, event)
            } catch (_: Exception) {
                lock.withLock { persistenceFailures++ }
                event = notPersisted(event, contents.isNotEmpty())
            }
            // Publish the persisted fact and clear the pending identity atomically
            // before export can consume the node prefix.
            val size = ObservationCodec.encodeLine(event).size - 1
            lock.withLock {
                rememberEventLocked(event, size)
                fault = node.fault
                updateAdmission { state -> state.copy(nodeInFlight = null) to Unit }
            }
        }
        // The exceptional cross-lane transfer is performed only after releasing
        // the node lock, so the archive monitor is never acquired in reverse order.
        if (written) fault?.let { original ->
            runCatching { store.freezeLateNode(event, original) }
                .onFailure { lock.withLock { persistenceFailures++ } }
        }
        lock.withLock {
            processed++
            // Reuse the existing log worker for periodic loss metadata; the node
            // writer never waits for ordinary log storage to checkpoint it.
            if (event.sequence % 32L == 0L && !lossCheckpointRequested) {
                lossCheckpointRequested = true
                available.release()
            }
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
        val wakeWorker = lock.withLock {
            if (crashed) crashClosing = true
            updateAdmission { state ->
                val next = state.copy(accepting = false, leaf = null, waits = emptyMap())
                (if (worker == null) next.copy(queue = emptyList(), payloadBytes = 0L,
                    normalQueued = 0, nodePending = null, cycles = emptyMap()) else next) to state.accepting
            }
        }
        exporter.cancel()
        if (wakeWorker) {
            nodeAvailable.release()
            available.release()
        }
    }

    /** Only tests and the bounded fatal-path handler wait; ordinary callers never join the writer. */
    internal fun awaitTermination(timeoutMillis: Long): Boolean {
        val thread = worker ?: return true
        if (thread === Thread.currentThread()) return false
        return try {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis.coerceIn(1L, 5_000L))
            thread.join(timeoutMillis.coerceIn(1L, 5_000L))
            val remaining = TimeUnit.NANOSECONDS.toMillis((deadline - System.nanoTime()).coerceAtLeast(0L))
            if (remaining > 0L) nodeWorker?.join(remaining)
            !thread.isAlive && nodeWorker?.isAlive != true
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }
}
