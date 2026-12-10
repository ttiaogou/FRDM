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
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal class ObservationPipeline(
    private val rootDirectory: File,
    private val clock: Clock,
    normalCapacity: Int,
    reservedCapacity: Int,
    startWorker: Boolean,
    private val onWaitThreshold: ((ObservationRecord, Long) -> Unit)? = null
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
        val repeatRecord: ObservationRecord? = null,
        val terminalEvents: List<ObservationEvent> = emptyList(),
        val rejectedCycleEnds: List<Pair<String, String>> = emptyList()
    )

    private class PendingNode(val event: ObservationEvent, val encode: () -> ByteArray) {
        // Original accepted first fault, if any; accessed under the existing lock.
        var fault: ObservationEvent? = null
    }

    // Observation-only timing of the one authorized leaf. No live authorization,
    // page object, business state or recovery decision is retained here.
    private data class WaitWatch(
        val correlation: ObservationCorrelation,
        val objectCode: String,
        val startedAt: Long,
        var limitMs: Long? = null,
        var dueAt: Long = startedAt + TimeUnit.SECONDS.toNanos(10),
        val operationStartedAt: Long = startedAt
    )
    private class WaitGroup {
        val members = linkedMapOf<String, WaitWatch>()
        var observed = false
    }
    // Deadline observation never waits for the event admission/encoding monitor.
    // Never acquire the event lock while holding this monitor.
    private val waitLock = Any()
    private var leaf: ObservationCorrelation? = null
    private var leafCycle: ObservationCycle? = null
    private var fallback: WaitWatch? = null
    private var fallbackObserved = false
    private val waits = linkedMapOf<String, WaitGroup>()
    private val waitTimer = if (startWorker) ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, "Freedom-Observation-Wait").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true } else null
    private var waitWake: ScheduledFuture<*>? = null

    private var payloadBytes = 0L
    private val normalCapacity: Int
    private val eventCapacity: Int
    private val lock = Any()
    private val queue: ArrayBlockingQueue<Pending>
    private val available = Semaphore(0)
    private var inFlight: Pending? = null
    private val nodeAvailable = Semaphore(0)
    private var nodePending: PendingNode? = null
    private var nodeInFlight: PendingNode? = null
    private var nodeProcessingDrops = 0L
    private var normalNodeSuperseded = 0L
    private var normalLogRetired = 0L
    private var lossCheckpointRequested = false
    private val recent = ArrayDeque<Pair<ObservationEvent, Int>>()
    private val incidents = ObservationIncidents()
    // Admission evidence only, not a second business lifecycle or storage owner.
    // Same root kind/id and capacity as the existing persisted cycle tracker.
    private enum class CycleAdmission { CLEAN, LOSS, REJECTED_END, UNTRACKED }
    private val cycleAdmissions = LinkedHashMap<Pair<String, String>, CycleAdmission>()
    private var normalQueued = 0
    private var sequence = 0L
    @Volatile private var accepting = true
    private var recentBytes = 0
    private var accepted = 0L
    private var processed = 0L
    private var queueDrops = 0L
    private val sceneProcessingDrops = AtomicLong()
    private var invalidInputs = 0L
    private val internalFailures = AtomicLong()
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
    private val nodeWorker: Thread?

    init {
        require(normalCapacity in 1..512 && reservedCapacity in 1..128)
        require(rootDirectory.path.isNotBlank())
        this.normalCapacity = normalCapacity
        eventCapacity = normalCapacity + reservedCapacity
        // The fatal process fact has one reserved position even when all ordinary
        // and important positions are occupied. No ordinary producer may use it.
        queue = ArrayBlockingQueue(eventCapacity + 1)
        nodeWorker = if (startWorker) Thread(::runNodeWriter, "Freedom-Observation-Nodes").apply { isDaemon = true } else null
        worker = if (startWorker) Thread(::runWriter, "Freedom-Observation-Events").apply { isDaemon = true } else null
        worker?.start()
    }

    fun submit(
        record: ObservationRecord,
        authorizedFaultEvidence: Boolean = false,
        nodeEvidence: (() -> ByteArray)? = null,
        captureRequested: Boolean = false
    ): ObservationSubmission {
        return try {
            val invalid = ObservationCodec.validate(record, submitting = true,
                authorizedFaultEvidence = authorizedFaultEvidence)
            if (invalid != null) {
                return rejectInvalid(record, invalid)
            }
            // Consume valid source lifecycle facts independently of log admission.
            // Same wait state, same single timer, no disk or business calls under waitLock.
            val waitMetric = synchronized(waitLock) {
                if (!accepting) return ObservationSubmission.Rejected(ObservationRejectReason.CLOSED)
                observeWaitFactLocked(record)
            }
            // Wall time is source evidence, not event-order authority. Sample it before
            // taking the event monitor; a delayed clock read cannot hold other producers.
            val wallTime = clock.wallTimeMillis()
            synchronized(lock) {
                if (!accepting) return ObservationSubmission.Rejected(ObservationRejectReason.CLOSED)
                val originalContentSize = record.attachmentContents.values.sumOf { it.size.toLong() }
                // A captured part exceeding the remaining shared payload budget
                // must still report its actual loss if an event position exists.
                val record = if (authorizedFaultEvidence &&
                    payloadBytes + originalContentSize > Observation.MAX_ATTACHMENT_BYTES) {
                    record.copy(level = ObservationLevel.WARN, result = ObservationResult.UNKNOWN,
                        attachments = record.attachments.map { item ->
                            if (item.attachmentId in record.attachmentContents)
                                item.copy(availability = AttachmentAvailability.NOT_AVAILABLE,
                                    missingReason = "EVIDENCE_QUEUE_PAYLOAD_LIMIT")
                            else item
                        }, attachmentContents = emptyMap())
                } else record
                val contentSize = record.attachmentContents.values.sumOf { it.size.toLong() }
                val fatal = record.faultClass == com.freedom.observation.event.ObservationFailureClass.CRASH &&
                    record.component == "app.uncaught" && record.eventType == "thread.uncaught"
                val nature = record.nature
                val highPriority = record.level.ordinal >= ObservationLevel.ERROR.ordinal ||
                    record.result == com.freedom.observation.event.ObservationResult.FAILURE ||
                    record.exception != null ||
                    nature == ObservationNature.FAULT ||
                    record.attributes["scene_state"] == "REQUESTED" ||
                    record.eventType in setOf("WAIT_OBSERVATION_THRESHOLD", "UNKNOWN_EVENT", "PAGE_PREPRESERVED_SCENE") ||
                    record.incidentEndId != null || record.attributes["fault_boundary"] != null ||
                    record.attachments.any { it.requiresEvidenceRetention() } ||
                    record.eventType == "PAGE_FAULT_SCENE"
                val correlation = record.correlation
                // A rejected terminal cannot occupy an event slot. Transfer its exact
                // identity on the next admitted log entry, in original queue order.
                val rejectedEnds = if (nodeEvidence == null) cycleAdmissions.filterValues {
                    it == CycleAdmission.REJECTED_END
                }.keys.toList() else emptyList()
                val cycleAdmission = record.cycle?.let { cycleAdmissionLocked(it, rejectedEnds.size) }
                val repeatRecord = record.takeIf {
                    rejectedEnds.isEmpty() && waitMetric == null && !captureRequested && it.attachments.isEmpty() && it.attachmentContents.isEmpty() && it.incidentEndId == null &&
                        correlation.parentEventId == null && record.attributes["fault_boundary"] == null &&
                        it.eventType !in setOf("PAGE_FAULT_SCENE", "PAGE_SNAPSHOT", "UNKNOWN_EVENT", "PAGE_PREPRESERVED_SCENE") &&
                        (it.cycle == null || it.cycle.phase == ObservationCyclePhase.STEP) &&
                        (correlation.transactionId != null || correlation.actionId != null ||
                            correlation.requestId != null || correlation.traceId != null || correlation.generation != null)
                }
                var previous = queue.lastOrNull()?.takeIf {
                    repeatRecord != null && it.repeatRecord == repeatRecord && it.event.sequence == sequence &&
                        (it.event.repeat?.count ?: 1) < 1_000_000
                }
                val nextSequence = sequence + 1
                var eventId = previous?.event?.eventId ?: UUID.randomUUID().toString()
                val prior = if (nature == ObservationNature.FAULT || correlation.parentEventId != null)
                    timelineLocked() else emptyList()
                var preparedIncident = incidents.prepare(record, eventId, nextSequence, wallTime, prior)
                if (previous != null && (preparedIncident.captureScene ||
                    preparedIncident.snapshot?.incidentId != previous.event.incident?.incidentId)) {
                    previous = null
                    eventId = UUID.randomUUID().toString()
                    preparedIncident = incidents.prepare(record, eventId, nextSequence, wallTime, prior)
                }
                if (nodeEvidence == null && ((previous == null && (queue.size >= eventCapacity + (if (fatal) 1 else 0) ||
                    (!highPriority && normalQueued >= normalCapacity))) ||
                    payloadBytes + contentSize > Observation.MAX_ATTACHMENT_BYTES)
                ) {
                    queueDrops++
                    rejectCycleLocked(record.cycle)
                    return ObservationSubmission.Rejected(ObservationRejectReason.QUEUE_FULL)
                }
                if (record.incidentEndId != null && preparedIncident.snapshot == null) {
                    return rejectInvalid(record, ObservationRejectReason.INVALID_INPUT)
                }
                val now = clock.elapsedTimeNanos()
                val unknownContext = if (record.eventType == "UNKNOWN_EVENT" && record.attributes.size <= 9)
                    synchronized(waitLock) {
                        if (correlation.leafIdentity() != leaf) emptyMap()
                        else {
                            val group = correlation.actionId?.let(waits::get) ?: waits.values.singleOrNull()
                            val watch = group?.members?.values?.minByOrNull { it.startedAt }
                                ?: fallback?.takeIf { waits.isEmpty() }
                            if (watch != null) mapOf(
                                "observed_object" to watch.objectCode,
                                "observed_elapsed_ms" to TimeUnit.NANOSECONDS.toMillis(
                                    (now - watch.startedAt).coerceAtLeast(0L)).toString()
                            ) else if (waits.isNotEmpty()) mapOf("observed_object" to "MULTIPLE_ACTIVE_WAITS")
                            else emptyMap()
                        }
                    } else emptyMap()
                val event = ObservationEvent(
                    ObservationCodec.SCHEMA_VERSION, eventId, sessionId, nextSequence,
                    wallTime, (now - sessionStartNanos).coerceAtLeast(0), record.level, record.component,
                    record.eventType, record.result, record.reason, record.message,
                    record.correlation, record.stage,
                    (
                        (if (!captureRequested && record.attributes["scene_state"] in setOf("REQUESTED", "CAPTURE_BUSY",
                "CAPTURE_BUSY_SCREENSHOT", "CAPTURE_BUSY_NODES", "CAPTURE_BUSY_BOTH") &&
                            !preparedIncident.captureScene) record.attributes + ("scene_state" to "NOT_REQUESTED")
                        else record.attributes) + (
                            record.cycle?.let {
                                mapOf(
                                    "obs_cycle_kind" to it.kind, "obs_cycle_id" to it.id, "obs_cycle_phase" to it.phase.name,
                                    "obs_cycle_admission" to requireNotNull(cycleAdmission).name
                                )
                            } ?: emptyMap()
                        ) + unknownContext
                    ).toSortedMap(),
                    record.exception?.copy(frames = record.exception.frames.toList()),
                    preparedIncident.snapshot, record.metric ?: waitMetric,
                    record.attachments.map { a ->
                        if (a.attachmentId in
                            record.attachmentContents
                        ) a
                            .copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "PENDING_PERSISTENCE") else a
                    } + if (nodeEvidence != null) listOf(ObservationAttachment(
                        "node-tree", "node-tree.json", "application/json", 0,
                        availability = AttachmentAvailability.NOT_AVAILABLE,
                        missingReason = "PENDING_NODE_ENCODING"
                    )) else emptyList(),
                    previous?.event?.let { last ->
                        val repeat = last.repeat
                        ObservationRepeat((repeat?.count ?: 1) + 1, repeat?.firstSequence ?: last.sequence,
                            repeat?.firstWallTimeMillis ?: last.wallTimeMillis,
                            repeat?.firstElapsedNanos ?: last.elapsedTimeNanos)
                    }, nature = nature
                )
                val encoded = ObservationCodec.encodeLine(event)
                if (encoded.size - 1 > ObservationCodec.MAX_EVENT_BYTES) {
                    return rejectInvalid(record, ObservationRejectReason.INVALID_INPUT)
                }
                if (nodeEvidence != null) {
                    // One conversion in flight, one latest pending snapshot.
                    // Ordinary log capacity cannot reject this evidence.
                    if (nodePending?.fault != null || nodeWorker?.state == Thread.State.TERMINATED) {
                        nodeProcessingDrops++
                        rejectCycleLocked(record.cycle)
                        return ObservationSubmission.Rejected(ObservationRejectReason.QUEUE_FULL)
                    }
                    if (nodePending != null) normalNodeSuperseded++ else nodeAvailable.release()
                    nodePending = PendingNode(event, nodeEvidence)
                    sequence = nextSequence
                    accepted++
                    return ObservationSubmission.Accepted(eventId, nextSequence)
                }
                if (authorizedFaultEvidence && originalContentSize > contentSize) sceneProcessingDrops.incrementAndGet()
                val pending = Pending(
                    event, normal = !highPriority && event.incident == null,
                    contents = record.attachmentContents.mapValues { it.value.copyOf() }, encoded = encoded,
                    repeatRecord = repeatRecord?.takeIf { !preparedIncident.captureScene &&
                        (event.incident == null || event.incident.occurrenceCount > 1) }
                        ?.copy(attributes = record.attributes.toMap(),
                            exception = record.exception?.copy(frames = record.exception.frames.toList())),
                    rejectedCycleEnds = rejectedEnds
                )
                if (previous != null) check(queue.remove(previous))
                // Boundary and generated terminal evidence occupy one queue entry.
                // Each boundary can close at most MAX_ACTIVE incidents. No extra
                // queue offer can fail after the boundary has been accepted.
                preparedIncident.commit()
                val terminals = incidents.finishBoundary(event)
                check(queue.offer(pending.copy(terminalEvents = terminals)))
                rejectedEnds.forEach { cycleAdmissions.remove(it) }
                record.cycle?.let { acceptCycleLocked(it, requireNotNull(cycleAdmission)) }
                if (nature == ObservationNature.FAULT && event.incident?.firstSequence == event.sequence) {
                    for (node in listOfNotNull(nodeInFlight, nodePending)) {
                        if (node.fault == null && store.priorNodeBelongsToFault(node.event, event))
                            node.fault = event
                    }
                }
                payloadBytes += contentSize
                if (previous == null) available.release()
                sequence = terminals.lastOrNull()?.sequence ?: nextSequence
                accepted += terminals.size
                if (previous == null && pending.normal) normalQueued++
                accepted++
                queueHighWater = maxOf(queueHighWater, queue.size)
                ObservationSubmission.Accepted(
                    event.eventId, event.sequence,
                    event.incident?.takeIf { it.state == com.freedom.observation.event.ObservationIncidentState.OPEN }?.incidentId,
                    preparedIncident.captureScene || (captureRequested && nature == ObservationNature.FAULT)
                )
            }
        } catch (_: Exception) {
            synchronized(lock) {
                internalFailures.incrementAndGet()
                rejectCycleLocked(record.cycle)
            }
            ObservationSubmission.Rejected(ObservationRejectReason.INTERNAL_FAILURE)
        }
    }

    fun rejectInvalid(record: ObservationRecord, reason: ObservationRejectReason = ObservationRejectReason.INVALID_INPUT):
        ObservationSubmission.Rejected = synchronized(lock) {
        invalidInputs++
        rejectCycleLocked(record.cycle)
        ObservationSubmission.Rejected(reason)
    }

    // Only the explicit producer cycle identifies ownership. Unscoped records,
    // unrelated failures and auxiliary rolling nodes never taint the current root.
    private fun rejectCycleLocked(cycle: ObservationCycle?) {
        if (cycle == null) return
        val key = cycle.kind to cycle.id
        val current = cycleAdmissions[key] ?: return
        if (current == CycleAdmission.REJECTED_END) return
        cycleAdmissions[key] = when (cycle.phase) {
            ObservationCyclePhase.START, ObservationCyclePhase.STEP -> CycleAdmission.LOSS
            else -> CycleAdmission.REJECTED_END
        }
    }

    private fun cycleAdmissionLocked(cycle: ObservationCycle, retiring: Int): CycleAdmission {
        val existing = cycleAdmissions[cycle.kind to cycle.id]
        if (cycle.phase == ObservationCyclePhase.START) {
            if (existing != null) return CycleAdmission.LOSS
            return if (cycleAdmissions.size - retiring < ObservationStore.MAX_ACTIVE_CYCLES)
                CycleAdmission.CLEAN else CycleAdmission.UNTRACKED
        }
        return when (existing) {
            CycleAdmission.CLEAN -> CycleAdmission.CLEAN
            CycleAdmission.LOSS, CycleAdmission.REJECTED_END -> CycleAdmission.LOSS
            else -> CycleAdmission.UNTRACKED
        }
    }

    private fun acceptCycleLocked(cycle: ObservationCycle, admission: CycleAdmission) {
        val key = cycle.kind to cycle.id
        when (cycle.phase) {
            ObservationCyclePhase.START -> {
                if (admission == CycleAdmission.CLEAN ||
                    (admission == CycleAdmission.LOSS && key in cycleAdmissions)) cycleAdmissions[key] = admission
            }
            ObservationCyclePhase.STEP -> Unit
            else -> cycleAdmissions.remove(key)
        }
    }

    private fun ObservationCorrelation.leafIdentity() = copy(
        actionId = null, requestId = null, pageIdentity = null, windowIdentity = null,
        traceId = null, parentEventId = null
    )

    private fun sameRoot(a: ObservationCorrelation, b: ObservationCorrelation) =
        a.runId == b.runId && a.generation == b.generation && a.taskId == b.taskId

    private fun setLeafLocked(value: ObservationCorrelation?, cycle: ObservationCycle?, now: Long) {
        leaf = value?.leafIdentity()
        leafCycle = cycle?.copy(phase = ObservationCyclePhase.STEP)
        waits.clear()
        fallbackObserved = false
        fallback = leaf?.let { WaitWatch(it, "LEAF_PROGRESS_UNCONFIRMED", now) }
    }

    /** The only inputs are already reported lifecycle and explicit wait facts.
     * A driver return, a page read and a scheduler poll are not semantic progress. */
    private fun observeWaitFactLocked(record: ObservationRecord): ObservationMetric? {
        val c = record.correlation
        val active = leaf
        val runtime = record.component == "runtime.foundation"
        // Ordinary logging does not even read the timing clock or re-arm a timer.
        if (record.attributes["wait_phase"] == null && (!runtime || record.eventType !in setOf(
                "STARTED", "STOPPED", "ADMISSION", "OWNERSHIP_RELEASED",
                "CHILD_AUTHORIZED", "CHILD_RESULT_CONSUMED"))) return null
        val now = clock.elapsedTimeNanos()
        if (runtime) {
            when (record.eventType) {
                "STARTED", "STOPPED" -> {
                    if (active != null && c.generation != null &&
                        (c.generation == active.generation ||
                            (record.eventType == "STARTED" && c.generation > (active.generation ?: -1L)))) {
                        setLeafLocked(null, null, now)
                        armWaitLocked()
                    }
                    return null
                }
                "ADMISSION" -> {
                    if (record.result == ObservationResult.SUCCESS && c.taskId != null &&
                        c.transactionId != null && c.generation != null && c.runId != null &&
                        (active == null || (c.generation >= (active.generation ?: -1L) &&
                            c.leafIdentity() != active))) {
                        setLeafLocked(c, record.cycle, now)
                        armWaitLocked()
                    }
                    return null
                }
                "OWNERSHIP_RELEASED" -> {
                    if (active != null && sameRoot(active, c)) {
                        setLeafLocked(null, null, now)
                        armWaitLocked()
                    }
                    return null
                }
                "CHILD_AUTHORIZED" -> {
                    if (active != null && sameRoot(active, c) && c.transactionId != null &&
                        record.attributes["parent_transaction_id"] == active.transactionId) {
                        setLeafLocked(c, record.cycle ?: leafCycle, now)
                        armWaitLocked()
                    }
                    return null
                }
                "CHILD_RESULT_CONSUMED" -> {
                    val parent = record.attributes["parent_transaction_id"]
                    if (active != null && c.leafIdentity() == active && parent != null) {
                        setLeafLocked(c.copy(transactionId = parent), record.cycle ?: leafCycle, now)
                        armWaitLocked()
                    }
                    return null
                }
            }
        }
        if (active == null || c.leafIdentity() != active) return null
        val phase = record.attributes["wait_phase"] ?: return null
        val member = c.requestId ?: c.actionId ?: return null
        // Navigation and the physical receipt refer to one real action; independent
        // OCR/AI requests retain their own identity. Never arm a timer for a parent.
        val groupId = c.actionId ?: member
        val limit = record.attributes["wait_limit_ms"]?.toLongOrNull()
        var metric: ObservationMetric? = null
        when (phase) {
            "STARTED" -> {
                val group = waits[groupId] ?: run {
                    if (waits.size >= 8) { internalFailures.incrementAndGet(); return null }
                    WaitGroup().also { waits[groupId] = it }
                }
                if (group.members.containsKey(member)) return null
                if (group.members.size >= 2) { internalFailures.incrementAndGet(); return null }
                val watch = WaitWatch(c.copy(pageIdentity = null, windowIdentity = null,
                    parentEventId = null), requireNotNull(record.attributes["wait_object"]), now, limit)
                if (limit != null) watch.dueAt = now + TimeUnit.MILLISECONDS.toNanos(minOf(10_000L, limit))
                group.members[member] = watch
                fallback = null
            }
            "CHANGED" -> {
                val watch = waits[groupId]?.members?.get(member) ?: return null
                if (limit == null || limit == watch.limitMs) return null
                watch.limitMs = limit
                // A declared budget starts at its source change, not the earlier
                // request reservation. It never extends the ten-second observation.
                watch.dueAt = minOf(watch.startedAt + TimeUnit.SECONDS.toNanos(10),
                    now + TimeUnit.MILLISECONDS.toNanos(minOf(10_000L, limit)))
            }
            "PROGRESSED" -> {
                val group = waits[groupId] ?: return null
                val watch = group.members[member] ?: return null
                // Only an explicit progress fact from the same outstanding operation
                // starts a new no-progress interval; polls and driver returns do not.
                group.members[member] = watch.copy(startedAt = now,
                    dueAt = now + TimeUnit.MILLISECONDS.toNanos(minOf(10_000L, watch.limitMs ?: 10_000L)))
                if (group.members.size == 1) group.observed = false
            }
            "ENDED" -> {
                val group = waits[groupId] ?: return null
                val completed = group.members.remove(member) ?: return null
                // Progress renews the stall deadline, not the original request start.
                metric = ObservationMetric("observed_operation_duration",
                    (now - completed.operationStartedAt).coerceAtLeast(0L) / 1_000_000.0, "ms")
                if (group.members.isEmpty()) waits.remove(groupId)
                if (waits.isEmpty()) {
                    fallback = WaitWatch(active, "LEAF_PROGRESS_UNCONFIRMED", now)
                    fallbackObserved = false
                }
            }
            else -> return null
        }
        armWaitLocked()
        return metric
    }

    private fun armWaitLocked() {
        waitWake?.cancel(false)
        waitWake = null
        if (!accepting || waitTimer == null) return
        val due = waits.values.filterNot { it.observed }
            .flatMap { it.members.values }.minOfOrNull { it.dueAt }
            ?: fallback?.takeIf { !fallbackObserved }?.dueAt ?: return
        waitWake = waitTimer.schedule({ observeElapsedWaits() },
            (due - clock.elapsedTimeNanos()).coerceAtLeast(0L), TimeUnit.NANOSECONDS)
    }

    /** Also driven by an injected clock in tests; no periodic polling or business callback. */
    internal fun observeElapsedWaits() {
        // Separate delay before the callback entered from delay acquiring the wait monitor.
        // Neither value establishes why the scheduler or the process was delayed.
        val enteredAt = clock.elapsedTimeNanos()
        val triggers = synchronized(waitLock) {
            if (!accepting) return
            val now = clock.elapsedTimeNanos()
            val pendingTriggers = ArrayList<Pair<ObservationRecord, Long>>()
            fun emit(watch: WaitWatch) {
                val threshold = TimeUnit.NANOSECONDS.toMillis(watch.dueAt - watch.startedAt)
                val elapsed = TimeUnit.NANOSECONDS.toMillis((now - watch.startedAt).coerceAtLeast(0L))
                val record = ObservationRecord(
                    ObservationLevel.WARN, "observation.wait", "WAIT_OBSERVATION_THRESHOLD",
                    ObservationResult.UNKNOWN, reason = "EVIDENCE_PRESERVATION_THRESHOLD",
                    correlation = watch.correlation, nonSensitiveContentConfirmed = true,
                    attributes = buildMap {
                        put("observed_object", watch.objectCode)
                        put("observed_elapsed_ms", elapsed.toString())
                        put("observation_threshold_ms", threshold.toString())
                        put("trigger_delay_ms", TimeUnit.NANOSECONDS.toMillis((now - watch.dueAt).coerceAtLeast(0L)).toString())
                        put("timer_entry_delay_ms", TimeUnit.NANOSECONDS.toMillis(
                            (enteredAt - watch.dueAt).coerceIn(0L, (now - watch.dueAt).coerceAtLeast(0L))).toString())
                        watch.limitMs?.let { put("declared_limit_ms", it.toString()) }
                    }, cycle = leafCycle,
                    metric = ObservationMetric("wait_threshold_delay",
                        (now - watch.dueAt).coerceAtLeast(0L) / 1_000_000.0, "ms")
                )
                pendingTriggers += record to now
            }
            for (group in waits.values) {
                val watch = group.members.values.minByOrNull { it.dueAt } ?: continue
                if (!group.observed && now >= watch.dueAt) {
                    group.observed = true
                    emit(watch)
                }
            }
            fallback?.let {
                if (!fallbackObserved && now >= it.dueAt) {
                    fallbackObserved = true
                    emit(it)
                }
            }
            armWaitLocked()
            pendingTriggers
        }
        // Emit the actual threshold outside the observation lock, before event
        // admission. The installed source owns the same capture-first path as other triggers.
        for ((record, at) in triggers) {
            runCatching {
                if (onWaitThreshold != null) onWaitThreshold.invoke(record, at) else submit(record)
            }
                .onFailure { synchronized(lock) { internalFailures.incrementAndGet() } }
        }
    }

    private fun stopWaitObservationLocked() = synchronized(waitLock) {
        waitWake?.cancel(false)
        waitWake = null
        waitTimer?.shutdownNow()
        setLeafLocked(null, null, clock.elapsedTimeNanos())
    }

    /** Same ordered timeline for internal evidence reads and incident context. Caller holds lock. */
    private fun timelineLocked(): List<ObservationEvent> =
        (recent.map { it.first } + queue.flatMap { listOf(it.event) + it.terminalEvents } +
            inFlight?.let { listOf(it.event) + it.terminalEvents }.orEmpty() +
            listOfNotNull(nodeInFlight?.event, nodePending?.event))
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

    // The capture worker can report pressure without acquiring the log/store lock.
    fun recordSceneProcessingDrop() { sceneProcessingDrops.incrementAndGet() }

    fun stats() =
        synchronized(lock) {
            val (evictions, retired, attachmentFailures) = store.retentionLosses()
            val (normalHistoryRetired, incidentSceneRetired) = store.additionalRetentionCounts()
            ObservationStats(
                accepted, processed, queue.size, queueHighWater, queueDrops, invalidInputs, internalFailures.get(),
                persistenceFailures, storageDrops, recent.size, recentBytes, evictions, retired, attachmentFailures,
                sceneProcessingDrops.get(), nodeProcessingDrops, normalLogRetired,
                normalHistoryRetired, normalNodeSuperseded, incidentSceneRetired, sessionId,
                queuedAttachmentBytes = payloadBytes, eventQueueCapacity = eventCapacity + 1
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
            synchronized(lock) { internalFailures.incrementAndGet() }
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
                val candidates = synchronized(lock) {
                    recent.map { it.first }.filter {
                        it.eventType != "PAGE_SNAPSHOT" && it.sequence <= cutoff.forEvent(it)
                    }.map { it.eventId }
                }
                candidates.filterNot(store::retainsLog).toSet()
            }
            synchronized(lock) {
                if (cutoff != null) {
                    recent.removeAll { it.first.sequence <= cutoff.forEvent(it.first) &&
                        (it.first.eventType == "PAGE_SNAPSHOT" || it.first.eventId in removedLogs) }
                    recentBytes = recent.sumOf { it.second }
                    incidents.afterExport(cutoff.logSequence)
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
                synchronized(lock) { persistenceFailures++ }
            }
            nodeWorker?.start()
            while (true) {
                available.acquire()
                val pending = synchronized(lock) {
                    queue.poll()?.also {
                        inFlight = it
                        if (it.normal) normalQueued--
                    }
                }
                if (pending == null) {
                    val (stopping, checkpoint) = synchronized(lock) {
                        val requested = lossCheckpointRequested
                        lossCheckpointRequested = false
                        (!accepting && queue.isEmpty()) to requested
                    }
                    if (!stopping) {
                        if (checkpoint) runCatching { store.checkpointLosses(stats()) }
                            .onFailure { synchronized(lock) { persistenceFailures++ } }
                        continue
                    }
                    val rejectedEnds = synchronized(lock) {
                        cycleAdmissions.filterValues { it == CycleAdmission.REJECTED_END }.keys.toList()
                            .also { cycleAdmissions.clear() }
                    }
                    rejectedEnds.forEach(::retireRejectedCycle)
                    // Only final session sealing waits for node shutdown, never live logs.
                    nodeWorker?.join(5_000L)
                    if (nodeWorker?.isAlive == true) {
                        synchronized(lock) { persistenceFailures++ }
                        break
                    }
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
                pending.rejectedCycleEnds.forEach(::retireRejectedCycle)
                persistEvent(pending.event, pending.normal, pending.contents, pending.encoded,
                    incidentBoundary = pending.terminalEvents.isNotEmpty())
                pending.terminalEvents.forEach { persistEvent(it, normal = false) }
                synchronized(lock) {
                    payloadBytes -= pending.contents.values.sumOf { it.size.toLong() };
                    inFlight = null
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            synchronized(lock) {
                internalFailures.incrementAndGet();
                accepting = false
            }
        } catch (_: Exception) {
            synchronized(lock) {
                internalFailures.incrementAndGet();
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
                stopWaitObservationLocked()
                nodeAvailable.release()
                if (!drainedNormally) storageDrops += queue.sumOf { (it.event.repeat?.count?.toLong() ?: 1L) + it.terminalEvents.size } +
                    (inFlight?.let { (it.event.repeat?.count?.toLong() ?: 1L) + it.terminalEvents.size } ?: 0L)
                queue.clear()
                cycleAdmissions.clear()
                payloadBytes = 0
                inFlight = null
                normalQueued = 0

            }
            exporter.cancel()
        }
    }

    private fun retireRejectedCycle(key: Pair<String, String>) {
        runCatching { store.retireIncompleteCycle(key) }
            .onFailure { synchronized(lock) { persistenceFailures++ } }
    }

    private fun runNodeWriter() {
        try {
            while (true) {
                nodeAvailable.acquire()
                val node = synchronized(lock) {
                    nodePending?.also {
                        nodePending = null
                        nodeInFlight = it
                    }
                }
                if (node == null) {
                    if (synchronized(lock) { !accepting }) return
                    continue
                }
                // Conversion is outside both the ordinary log lock and the store lock.
                val started = clock.elapsedTimeNanos()
                val bytes = runCatching { node.encode() }.getOrNull()
                val encodeDuration = (clock.elapsedTimeNanos() - started).coerceAtLeast(0L) / 1_000_000.0
                val attachment = if (bytes != null && bytes.isNotEmpty() && bytes.size <= 4 * 1024 * 1024) {
                    val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                        .joinToString("") { "%02x".format(it) }
                    ObservationAttachment("node-tree", "node-tree.json", "application/json", bytes.size.toLong(),
                        hash, AttachmentAvailability.NOT_AVAILABLE, "PENDING_PERSISTENCE")
                } else ObservationAttachment("node-tree", "node-tree.json", "application/json", 0,
                    availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "NODE_ENCODING_FAILED")
                val event = node.event.copy(attachments = listOf(attachment),
                    metric = ObservationMetric("node_encode_duration", encodeDuration, "ms"))
                persistNodeEvent(node, event,
                    if (attachment.sha256 != null && bytes != null) mapOf("node-tree" to bytes) else emptyMap())
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            synchronized(lock) { internalFailures.incrementAndGet() }
        } finally {
            synchronized(lock) {
                if (nodeInFlight != null) nodeProcessingDrops++
                if (nodePending != null) nodeProcessingDrops++
                nodeInFlight = null
                nodePending = null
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
            val sceneComplete = event.eventType == "PAGE_FAULT_SCENE" && synchronized(lock) {
                incidents.completeScene(event, recent.map { it.first })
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
            if (written) synchronized(lock) { incidents.scenePersisted(event, sceneComplete) }
            accountAppend(result, event)
        } catch (_: Exception) {
            synchronized(lock) { persistenceFailures += event.repeat?.count?.toLong() ?: 1L }
            event = notPersisted(event, contents.isNotEmpty())
            runCatching { store.noteCycle(event, false) }
        }
        val bytes = (if (event == encodedEvent) encoded.size else ObservationCodec.encodeLine(event).size) - 1
        synchronized(lock) {
            rememberEventLocked(event, bytes)
            processed += event.repeat?.count?.toLong() ?: 1L
        }
        // Writer-only periodic checkpoint; ordinary callers never perform disk I/O.
        if (event.sequence % 32L == 0L || !normal) {
            runCatching { store.checkpointLosses(stats()) }.onFailure { synchronized(lock) { persistenceFailures++ } }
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
                synchronized(lock) { persistenceFailures++ }
                event = notPersisted(event, contents.isNotEmpty())
            }
            // Publish the persisted fact and clear the pending identity atomically
            // before export can consume the node prefix.
            val size = ObservationCodec.encodeLine(event).size - 1
            synchronized(lock) {
                rememberEventLocked(event, size)
                fault = node.fault
                nodeInFlight = null
            }
        }
        // The exceptional cross-lane transfer is performed only after releasing
        // the node lock, so the archive monitor is never acquired in reverse order.
        if (written) fault?.let { original ->
            runCatching { store.freezeLateNode(event, original) }
                .onFailure { synchronized(lock) { persistenceFailures++ } }
        }
        synchronized(lock) {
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

    private fun accountAppend(result: ObservationStore.AppendResult, event: ObservationEvent) = synchronized(lock) {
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
            stopWaitObservationLocked()
            if (worker == null) {
                queue.clear()
                payloadBytes = 0
                normalQueued = 0
                nodePending = null
                cycleAdmissions.clear()
            }
            wasAccepting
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
