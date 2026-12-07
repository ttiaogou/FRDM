package com.freedom.data

import com.freedom.adapters.social.momo.shared.read.MomoChatMessageOcrProcessor

import com.freedom.core.logging.RunLogBudgetPolicy
import com.freedom.core.logging.BusinessCycleBoundary
import com.freedom.core.logging.RunDiagnosticEvent
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.core.logging.RunLogSeveritySource
import com.freedom.core.logging.RunIncidentEvidencePolicy
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.ArrayDeque

/**
 * Writer-thread-owned event spool. Normal chunks rotate; warning, critical and lifecycle
 * lanes have independent hard budgets. The sealed compatibility file is produced once,
 * atomically, before the spool is removed. A process restart can seal the same spool.
 */
internal class RunEventRollingStore(
    private val directory: File,
    private val normalLimit: Long = RunLogBudgetPolicy.MAX_NORMAL_EVENT_BYTES.toLong(),
    private val warningLimit: Long = RunLogBudgetPolicy.MAX_WARNING_EVENT_BYTES.toLong(),
    private val criticalLimit: Long = RunLogBudgetPolicy.MAX_CRITICAL_EVENT_EXTRA_BYTES.toLong(),
    private val lifecycleLimit: Long = RunLogBudgetPolicy.MAX_LIFECYCLE_EVENT_BYTES.toLong(),
    private val segmentLimit: Long = RunLogBudgetPolicy.NORMAL_EVENT_SEGMENT_BYTES.toLong()
) {
    enum class Lane { NORMAL, WARNING, CRITICAL, LIFECYCLE }
    enum class Status { WRITTEN, BUDGET_REJECTED, WRITE_FAILED }
    enum class OrdinaryAdmission { NOT_ORDINARY, PROTECTED, UNPROVEN, CURRENT_CYCLE_CANDIDATE }
    data class AppendResult(
        val status: Status,
        val evictedRecords: Long = 0,
        val evictedBytes: Long = 0,
        val publishedMainTask: String? = null,
        val replacedCycleRecords: Long = 0,
        val replacedCycleBytes: Long = 0,
        val cyclePublishFailed: Boolean = false,
        val ordinaryAdmission: OrdinaryAdmission = OrdinaryAdmission.NOT_ORDINARY,
        val publishedOrdinaryRecords: Long = 0,
        val publishedOrdinaryBytes: Long = 0,
        val replacedOrdinaryRecords: Long = 0,
        val replacedOrdinaryBytes: Long = 0,
        val publishedStatistics: PublishedStatistics? = null,
        val nearbyPressureEvictedRecords: Long = 0L,
        val nearbyPressureEvictedBytes: Long = 0L
    )
    // Observed and durably admitted facts, never a business quota or receipt ledger.
    data class PublishedStatistics(
        val privateConfirmedSendObservations: Long = 0L,
        val greetingsConfirmedSendObservations: Long = 0L,
        val privateCompletedSendObservations: Long = 0L,
        val greetingsCompletedSendObservations: Long = 0L,
        val publishedHandoffCycles: Long = 0L,
        val publishedImageVerifiedCycles: Long = 0L,
        val publishedAiCycleElapsedMs: Long = 0L,
        val publishedBrowseCycleElapsedMs: Long = 0L
    )
    /** A bounded read of existing on-disk source rows, never a second evidence store. */
    data class CycleBeforeEvidence(
        val status: String,
        val rootEventId: String? = null,
        val availableRecords: Long = 0L,
        val rows: List<RunDiagnosticEvent> = emptyList()
    )
    data class PublishedCycleEvidence(val availableRecords: Long, val rows: List<RunDiagnosticEvent>)

    /**
     * Read only the just-published immutable slot, in writer order. Keep every
     * authoritative boundary ahead of representative process rows; the existing
     * incident latest-proof cap also bounds this temporary selection.
     */
    fun publishedCycle(terminal: RunDiagnosticEvent): PublishedCycleEvidence? {
        val stage = stageOf(terminal) ?: return null
        val source = latest[stage.main] ?: return null
        return runCatching {
            check(source.file.isFile && source.file.length() == source.bytes && source.bytes in 1L..cycleLimit)
            val boundaries = mutableListOf<RunDiagnosticEvent>()
            val process = ArrayDeque<Pair<RunDiagnosticEvent, Int>>()
            var boundaryBytes = 0
            var processBytes = 0
            var records = 0L
            var priorSequence = -1L
            source.file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { raw ->
                    val row = RunDiagnosticEventJsonCodec.decode(org.json.JSONObject(raw))
                    check(row.runId == terminal.runId && row.sequence > priorSequence)
                    priorSequence = row.sequence
                    records++
                    val size = raw.toByteArray(Charsets.UTF_8).size + 1
                    if (row.eventType == BusinessCycleBoundary.EVENT_TYPE) {
                        boundaryBytes += size
                        check(boundaryBytes <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
                        boundaries.add(row)
                    } else if (size <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES) {
                        while (process.isNotEmpty() &&
                            processBytes + size > RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
                            processBytes -= process.removeFirst().second
                        process.addLast(row to size)
                        processBytes += size
                    }
                }
            }
            check(records == source.records && source.file.length() == source.bytes &&
                boundaries.lastOrNull()?.eventId == terminal.eventId && priorSequence == terminal.sequence &&
                confirmedCycleRows(boundaries))
            PublishedCycleEvidence(records, (boundaries + process.map { it.first }).sortedBy { it.sequence })
        }.getOrNull()
    }

    private data class Segment(val file: File, var records: Long = 0, var bytes: Long = 0,
                               var ordinaryRecords: Long = 0, var ordinaryBytes: Long = 0)
    private val spool = File(directory, SPOOL)
    private val normal = ArrayDeque<Segment>()
    private var nextSegment = 0L
    private var normalBytes = 0L

    // Evidence slots, not business state. Boundary facts and proven ordinary
    // process rows share one candidate. Unproven rows keep their original lane.
    private data class StageKey(val runId: String, val generation: Long, val main: String, val id: String)
    private data class WrittenParent(val sequence: Long, val taskId: String,
                                     val parentId: String, val segment: Segment)
    private data class Candidate(val stage: StageKey, val trace: String, val lossEpoch: Long,
                                 val segment: Segment,
                                 val writtenFacts: MutableSet<BusinessCycleBoundary> = mutableSetOf(),
                                 var writtenStartEventId: String? = null,
                                 var writtenStartSequence: Long = -1L,
                                 val ordinaryParents: LinkedHashMap<String, WrittenParent> = linkedMapOf(),
                                 val openTransactions: MutableSet<RunIncidentEvidencePolicy.TransactionKey> = mutableSetOf(),
                                 var startedElapsedMs: Long? = null,
                                 var privateConfirmedSendObservations: Long = 0L,
                                 var greetingsConfirmedSendObservations: Long = 0L,
                                 var privateCompletedSendObservations: Long = 0L,
                                 var greetingsCompletedSendObservations: Long = 0L)
    private var readyStage: StageKey? = null
    private var candidate: Candidate? = null
    private val latest = mutableMapOf<String, Segment>()
    // Confirmed slots and the current candidate share the original three-quarter cap.
    // Only the added nearby slot can yield capacity to an original task.
    private val cycleLimit = normalLimit / 4

    /**
     * Called only for an admitted incident, before append can release the current
     * candidate or replace a latest slot. No matching by elapsed time, current
     * task alone, or another run. A late callback may use its own retained slot.
     */
    fun cycleBefore(trigger: RunDiagnosticEvent): CycleBeforeEvidence {
        val parentId = trigger.parentEventId?.takeIf { it.isNotBlank() }
            ?: return CycleBeforeEvidence("NO_EXPLICIT_PARENT")
        val main = when (trigger.taskId) {
            "AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS" -> "AI_REPLY"
            "ACCOUNT_BROWSE" -> "ACCOUNT_BROWSE"
            "NEARBY_BROWSE" -> "NEARBY_BROWSE"
            else -> return CycleBeforeEvidence("UNSUPPORTED_TASK")
        }
        val sources = listOfNotNull(candidate?.takeIf { it.stage.main == main }?.segment, latest[main])
        var readFailed = false
        for (segment in sources) {
            try {
                check(segment.bytes in 1L..cycleLimit && segment.file.isFile &&
                    segment.file.length() == segment.bytes)
                segment.file.bufferedReader(Charsets.UTF_8).use { reader ->
                    val first = reader.readLine() ?: error("missing opening")
                    val root = RunDiagnosticEventJsonCodec.decode(org.json.JSONObject(first))
                    val stage = stageOf(root)
                    if (stage == null || stage.main != main || stage.runId != trigger.runId ||
                        root.result !in setOf("PRIVATE_STARTED", "BROWSE_STARTED", "NEARBY_STARTED") ||
                        root.currentState != "IN_PROGRESS" || root.sequence >= trigger.sequence ||
                        root.eventId.isBlank() || !isCycleTrace(root, stage)) return@use
                    val tail = ArrayDeque<Pair<RunDiagnosticEvent, Long>>()
                    val parents = LinkedHashMap<String, Pair<Long, String?>>()
                    var retainedBytes = 0L
                    var total = 1L
                    var physicalRows = 1L
                    var previousSequence = root.sequence
                    while (true) {
                        val raw = reader.readLine() ?: break
                        physicalRows++
                        val row = RunDiagnosticEventJsonCodec.decode(org.json.JSONObject(raw))
                        check(row.runId == root.runId && row.sequence > previousSequence)
                        previousSequence = row.sequence
                        if (row.sequence >= trigger.sequence) continue
                        total++
                        if (row.taskId == trigger.taskId && row.eventId.isNotBlank()) {
                            parents[row.eventId] = row.sequence to row.parentEventId
                            if (parents.size > 512) parents.remove(parents.keys.first())
                        }
                        val size = raw.toByteArray(Charsets.UTF_8).size.toLong() + 1L
                        if (size > RunLogBudgetPolicy.MAX_INCIDENT_BEFORE_BYTES) continue
                        while (tail.isNotEmpty() && (tail.size >= 31 ||
                                retainedBytes + size > RunLogBudgetPolicy.MAX_INCIDENT_BEFORE_BYTES)) {
                            retainedBytes -= tail.removeFirst().second
                        }
                        tail.addLast(row to size)
                        retainedBytes += size
                    }
                    check(physicalRows == segment.records && segment.file.length() == segment.bytes)
                    var link: String? = parentId
                    var childSequence = trigger.sequence
                    var verified = false
                    for (depth in 0 until 32) {
                        if (link == root.eventId) {
                            verified = true
                            break
                        }
                        val proof = link?.let { parents[it] } ?: break
                        if (proof.first <= root.sequence || proof.first >= childSequence) break
                        childSequence = proof.first
                        link = proof.second
                    }
                    if (verified) return CycleBeforeEvidence("VERIFIED_SOURCE", root.eventId,
                        total, listOf(root) + tail.map { it.first })
                }
            } catch (_: Exception) {
                readFailed = true
            }
        }
        return CycleBeforeEvidence(if (readFailed) "SOURCE_READ_FAILED" else "SOURCE_NOT_RETAINED_OR_UNPROVEN")
    }

    fun currentCycleStartId(): String? = candidate?.writtenStartEventId

    /** Called only after the existing writer durably aggregated an exact fault. */
    fun discardCandidateForAggregatedFault() = releaseCandidate()

    private fun releaseCandidate() {
        candidate?.segment?.let { segment ->
            if (segment.records > 0L) normal.addLast(segment)
            else if (segment.file.exists()) segment.file.delete()
        }
        candidate = null
    }

    // Queue priority is deliberately unchanged. Only exact, successful
    // MODEL/SEND/OCR terminal facts without incident context may leave the
    // critical storage lane for their proven normal candidate.
    private fun cleanTerminal(event: RunDiagnosticEvent?): Boolean {
        if (event == null || event.level != RunLogLevel.INFO ||
            event.severitySource != RunLogSeveritySource.PRODUCER_DECLARED) return false
        val key = RunIncidentEvidencePolicy.transactionKey(event) ?: return false
        return key.family in setOf("MODEL", "SEND", "OCR") &&
            RunIncidentEvidencePolicy.outcome(event, key) == RunIncidentEvidencePolicy.Outcome.RESOLVED
    }

    private fun incompleteTerminal(event: RunDiagnosticEvent?): Boolean {
        if (event == null || event.severitySource != RunLogSeveritySource.PRODUCER_DECLARED) return false
        val key = RunIncidentEvidencePolicy.transactionKey(event)
        val outcome = key?.let { RunIncidentEvidencePolicy.outcome(event, it) }
        return outcome in setOf(RunIncidentEvidencePolicy.Outcome.UNRESOLVED,
            RunIncidentEvidencePolicy.Outcome.INTERRUPTED) ||
            (event.eventType == "CHAT_MESSAGE_OCR_RESULT" &&
                event.component == "MomoChatMessageOcrProcessor" &&
                event.result !in setOf("OCR_TEXT_RECOGNIZED", "OCR_EMPTY_RESULT"))
    }

    private fun readProcessFact(event: RunDiagnosticEvent): Boolean =
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            ((event.component == "MomoSocialAdapter" && event.eventType in setOf(
                "CHAT_MESSAGE_READ_REQUEST", "CHAT_MESSAGE_STRUCTURE_READ")) ||
                (event.component == "MomoChatMessageOcrProcessor" &&
                    event.eventType in setOf("CHAT_MESSAGE_OCR_REQUEST", "CHAT_MESSAGE_OCR_RESULT")))

    // Admission to a candidate is not proof of a completed normal cycle.
    // Direct or bounded indirect causal links must point to records actually
    // written and still present in this run. Unknown/expired chains remain fallback.
    private fun ordinaryAdmission(lane: Lane, event: RunDiagnosticEvent?,
                                  queueLossEpoch: Long, faultContext: Boolean): OrdinaryAdmission {
        if (event == null || event.eventType == BusinessCycleBoundary.EVENT_TYPE)
            return OrdinaryAdmission.NOT_ORDINARY
        if ((lane != Lane.NORMAL && !(lane == Lane.CRITICAL && cleanTerminal(event))) ||
            faultContext || incompleteTerminal(event) || event.level == RunLogLevel.WARN ||
            event.level == RunLogLevel.ERROR || event.level == RunLogLevel.FATAL ||
            event.category in setOf(RunLogCategory.LIFECYCLE, RunLogCategory.ARCHIVE,
                RunLogCategory.ERROR) ||
            (event.category == RunLogCategory.DATA_QUALITY && !readProcessFact(event)) ||
            event.incidentId != null || event.evidencePhase != null ||
            event.evidenceMissingReason != null || event.evidenceTruncated == true ||
            event.errorType != null || event.errorDetail != null ||
            event.inputOrigin == "HISTORICAL_REPLY_LEDGER" ||
            event.component in setOf("UnifiedRecovery", "ProcessRecovery") ||
            event.eventType in setOf("DIAGNOSTIC_SCREENSHOT_OBSERVED", "OCR_SOURCE_SCREENSHOT_EVIDENCE",
                "OCR_SOURCE_NODE_EVIDENCE"))
            return OrdinaryAdmission.PROTECTED
        val pending = candidate ?: return OrdinaryAdmission.UNPROVEN
        val main = when (event.taskId) {
            "AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS" -> "AI_REPLY"
            "ACCOUNT_BROWSE" -> "ACCOUNT_BROWSE"
            "NEARBY_BROWSE" -> "NEARBY_BROWSE"
            else -> null
        }
        val root = pending.writtenStartEventId ?: return OrdinaryAdmission.UNPROVEN
        if (pending.lossEpoch != queueLossEpoch || pending.stage.runId != event.runId ||
            pending.stage.main != main || event.sequence <= pending.writtenStartSequence ||
            event.eventId.isBlank() || event.eventId == root || event.eventId in pending.ordinaryParents ||
            pending.segment.records <= 0 || pending.segment.file.length() != pending.segment.bytes)
            return OrdinaryAdmission.UNPROVEN
        var parentId = event.parentEventId
        var childSequence = event.sequence
        // A direct start can legitimately connect the two AI subtasks. Indirect
        // links must stay in their original subtask, and every sequence decreases.
        repeat(32) {
            if (parentId == root)
                return OrdinaryAdmission.CURRENT_CYCLE_CANDIDATE
            val parent = parentId?.let { pending.ordinaryParents[it] } ?: return OrdinaryAdmission.UNPROVEN
            if (parent.taskId != event.taskId || parent.sequence >= childSequence ||
                parent.sequence <= pending.writtenStartSequence ||
                !parent.segment.file.isFile || parent.segment.file.length() != parent.segment.bytes)
                return OrdinaryAdmission.UNPROVEN
            childSequence = parent.sequence
            parentId = parent.parentId
        }
        return OrdinaryAdmission.UNPROVEN
    }

    private fun rememberOrdinaryParent(event: RunDiagnosticEvent, segment: Segment) {
        val pending = candidate ?: return
        val parentId = event.parentEventId ?: return
        // The map only remembers identities, not payloads; an expired proof is
        // not reconstructed from timing or a later cycle.
        if (event.eventId in pending.ordinaryParents) {
            pending.ordinaryParents.clear()
            return
        }
        pending.ordinaryParents[event.eventId] = WrittenParent(event.sequence, event.taskId, parentId, segment)
        if (pending.ordinaryParents.size > 512)
            pending.ordinaryParents.remove(pending.ordinaryParents.keys.first())
    }

    /** Track only declared, admitted transaction facts, not inferred business state. */
    private fun noteOrdinaryTransaction(pending: Candidate, event: RunDiagnosticEvent) {
        val key = RunIncidentEvidencePolicy.transactionKey(event) ?: return
        if (key.family !in setOf("MODEL", "SEND")) return
        when {
            cleanTerminal(event) -> pending.openTransactions.remove(key)
            event.eventType in setOf("MODEL_ATTEMPT_STARTED", "MODEL_RETRY_SCHEDULED",
                "MODEL_RETRY_EXECUTING", "MESSAGE_SEND_SUBMITTED") -> pending.openTransactions.add(key)
        }
    }


    init {
        require(normalLimit > 0 && warningLimit > 0 && criticalLimit > 0 && lifecycleLimit > 0)
        require(segmentLimit > 0 && segmentLimit <= normalLimit)
    }

    fun append(lane: Lane, line: String, event: RunDiagnosticEvent? = null,
               queueLossEpoch: Long = 0L, faultContext: Boolean = false): AppendResult {
        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
        var evictedRecords = 0L
        var evictedBytes = 0L
        var published: String? = null
        var replacedRecords = 0L
        var replacedBytes = 0L
        var publishFailed = false
        var publishedOrdinaryRecords = 0L
        var publishedOrdinaryBytes = 0L
        var replacedOrdinaryRecords = 0L
        var replacedOrdinaryBytes = 0L
        var admission = OrdinaryAdmission.NOT_ORDINARY
        var publishedStatistics: PublishedStatistics? = null
        var nearbyPressureEvictedRecords = 0L
        var nearbyPressureEvictedBytes = 0L
        fun makeCycleRoom(pending: Candidate): Boolean {
            val threshold = normalLimit - cycleLimit
            val projected = latest.values.sumOf { it.bytes } + pending.segment.bytes + bytes.size
            if (projected <= threshold) return true
            if (pending.stage.main == "NEARBY_BROWSE") return false
            val nearby = latest["NEARBY_BROWSE"] ?: return false
            if (projected - nearby.bytes > threshold || !nearby.file.delete()) return false
            latest.remove("NEARBY_BROWSE")
            normalBytes -= nearby.bytes
            evictedBytes += nearby.bytes
            evictedRecords += nearby.records
            nearbyPressureEvictedBytes += nearby.bytes
            nearbyPressureEvictedRecords += nearby.records
            return true
        }
        fun result(status: Status): AppendResult {
            if (status != Status.WRITTEN) releaseCandidate()
            return AppendResult(status, evictedRecords, evictedBytes, published,
                replacedRecords, replacedBytes, publishFailed,
                if (status == Status.WRITTEN) admission else OrdinaryAdmission.UNPROVEN,
                publishedOrdinaryRecords, publishedOrdinaryBytes, replacedOrdinaryRecords, replacedOrdinaryBytes,
                publishedStatistics, nearbyPressureEvictedRecords, nearbyPressureEvictedBytes)
        }
        fun makeRoom(): Boolean {
            while (normalBytes + bytes.size > normalLimit) {
                val oldest = normal.peekFirst() ?: return false
                check(oldest.file.delete()) { "cannot evict oldest normal segment" }
                normal.removeFirst()
                normalBytes -= oldest.bytes
                evictedBytes += oldest.bytes
                evictedRecords += oldest.records
            }
            return true
        }
        return try {
            admission = ordinaryAdmission(lane, event, queueLossEpoch, faultContext)
            check(!File(directory, SEALED).exists()) { "sealed event store is immutable" }
            check(spool.isDirectory || spool.mkdirs()) { "cannot create diagnostic spool" }
            if (faultContext || incompleteTerminal(event) || lane == Lane.WARNING ||
                (lane == Lane.CRITICAL && !cleanTerminal(event)) ||
                candidate?.let { it.lossEpoch != queueLossEpoch } == true) releaseCandidate()
            val stage = stageOf(event)
            val fact = if (stage != null) runCatching {
                BusinessCycleBoundary.valueOf(event?.result.orEmpty())
            }.getOrNull() else null
            if (event?.eventType == BusinessCycleBoundary.EVENT_TYPE &&
                (stage == null || fact == null || event.currentState in setOf(
                    "UNBOUND", "PARTIAL", "DEFERRED", "RECOVERY_PENDING", "RECOVERY_BOUNDARY",
                    "SWITCHED", "STOPPED", "INTERRUPTED"))) releaseCandidate()
            if (fact in setOf(BusinessCycleBoundary.MAIN_READY, BusinessCycleBoundary.MAIN_SWITCHED,
                    BusinessCycleBoundary.MAIN_STOPPED, BusinessCycleBoundary.MAIN_INTERRUPTED,
                    BusinessCycleBoundary.MAIN_UNCONFIRMED)) {
                releaseCandidate()
                readyStage = null
            }
            // Store each admitted process row exactly once, inside the same
            // bounded candidate file as its opening and authoritative terminal.
            if (admission == OrdinaryAdmission.CURRENT_CYCLE_CANDIDATE && event != null) {
                val pending = candidate
                if (pending != null && bytes.size <= segmentLimit &&
                    pending.segment.bytes + bytes.size <= cycleLimit &&
                    pending.openTransactions.size < 512 && makeCycleRoom(pending) && makeRoom()) {
                    appendRecord(pending.segment.file, bytes)
                    pending.segment.bytes += bytes.size
                    pending.segment.records++
                    pending.segment.ordinaryRecords++
                    pending.segment.ordinaryBytes += bytes.size
                    normalBytes += bytes.size
                    rememberOrdinaryParent(event, pending.segment)
                    noteOrdinaryTransaction(pending, event)
                    if (event.component == "AiSend" && event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
                        event.result == "CONFIRMED" && event.inputOrigin != "HISTORICAL_REPLY_LEDGER" &&
                        RunIncidentEvidencePolicy.transactionKey(event)?.family == "SEND") {
                        when (event.taskId) {
                            "AI_REPLY_PRIVATE_MESSAGES" -> when (event.eventType) {
                                "MESSAGE_SEND_CONFIRMED" -> pending.privateConfirmedSendObservations++
                                "MESSAGE_SEND_COMPLETED" -> pending.privateCompletedSendObservations++
                                else -> Unit
                            }
                            "AI_REPLY_RECEIVED_GREETINGS" -> when (event.eventType) {
                                "MESSAGE_SEND_CONFIRMED" -> pending.greetingsConfirmedSendObservations++
                                "MESSAGE_SEND_COMPLETED" -> pending.greetingsCompletedSendObservations++
                                else -> Unit
                            }
                            else -> Unit
                        }
                    }
                    return result(Status.WRITTEN)
                }
                // Capacity/metadata pressure cannot publish a truncated normal
                // cycle. Keep written rows in fallback and retain the old slot.
                releaseCandidate()
                admission = OrdinaryAdmission.UNPROVEN
            }
            if (lane != Lane.NORMAL) {
                val (name, limit) = when (lane) {
                    Lane.WARNING -> "warning.jsonl" to warningLimit
                    Lane.CRITICAL -> "critical.jsonl" to criticalLimit
                    Lane.LIFECYCLE -> "lifecycle.jsonl" to lifecycleLimit
                    Lane.NORMAL -> error("unreachable")
                }
                val file = File(spool, name)
                if (file.length() + bytes.size > limit) return result(Status.BUDGET_REJECTED)
                appendRecord(file, bytes)
                return result(Status.WRITTEN)
            }
            if (bytes.size > normalLimit || bytes.size > segmentLimit) return result(Status.BUDGET_REJECTED)
            if (event != null && stage != null && fact != null && !faultContext &&
                readyStage == stage && isCycleTrace(event, stage)) {
                val start = fact == BusinessCycleBoundary.PRIVATE_STARTED || fact == BusinessCycleBoundary.BROWSE_STARTED ||
                    fact == BusinessCycleBoundary.NEARBY_STARTED
                if (start) {
                    val duplicateStart = candidate?.trace == event.traceId
                    releaseCandidate()
                    if (!duplicateStart && event.currentState == "IN_PROGRESS" && bytes.size <= cycleLimit)
                        candidate = Candidate(stage, event.traceId, queueLossEpoch,
                            Segment(File(spool, "normal-${nextSegment++}.jsonl")))
                }
                val pending = candidate
                if (pending != null && pending.stage == stage && pending.trace == event.traceId &&
                    pending.lossEpoch == queueLossEpoch &&
                    event.currentState in setOf("IN_PROGRESS", "BOUNDARY_CONFIRMED") &&
                    pending.segment.bytes + bytes.size <= cycleLimit) {
                    if (!makeCycleRoom(pending) || !makeRoom()) return result(Status.BUDGET_REJECTED)
                    appendRecord(pending.segment.file, bytes)
                    pending.segment.bytes += bytes.size
                    pending.segment.records++
                    pending.writtenFacts.add(fact)
                    if (start && pending.writtenStartEventId == null) {
                        pending.writtenStartEventId = event.eventId.takeIf { it.isNotBlank() }
                        pending.writtenStartSequence = event.sequence
                        pending.startedElapsedMs = event.elapsedRealtimeMs
                    }
                    normalBytes += bytes.size
                    if (event.currentState == "BOUNDARY_CONFIRMED") {
                        if (hasWrittenBoundaryProof(pending.writtenFacts, fact) && pending.openTransactions.isEmpty()) {
                            val destination = File(spool, "normal-latest-${stage.main}.jsonl")
                            val old = latest[stage.main]
                            // Publish only after every admitted boundary/process row was written.
                            // A failed sync or rename must not replace the last good slot.
                            try {
                                check(pending.segment.file.length() == pending.segment.bytes)
                                RandomAccessFile(pending.segment.file, "rw").use { it.fd.sync() }
                                Files.move(pending.segment.file.toPath(), destination.toPath(),
                                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                            } catch (_: Exception) {
                                publishFailed = true
                                releaseCandidate()
                                return result(Status.WRITTEN)
                            }
                            latest[stage.main] = pending.segment.copy(file = destination)
                            publishedOrdinaryRecords = pending.segment.ordinaryRecords
                            publishedOrdinaryBytes = pending.segment.ordinaryBytes
                            candidate = null
                            published = stage.main
                            val elapsed = pending.startedElapsedMs?.let {
                                (event.elapsedRealtimeMs - it).coerceAtLeast(0L)
                            } ?: 0L
                            publishedStatistics = PublishedStatistics(
                                pending.privateConfirmedSendObservations, pending.greetingsConfirmedSendObservations,
                                pending.privateCompletedSendObservations, pending.greetingsCompletedSendObservations,
                                if (BusinessCycleBoundary.PRIVATE_HANDOFF in pending.writtenFacts) 1L else 0L,
                                if (BusinessCycleBoundary.BROWSE_IMAGE_VERIFIED in pending.writtenFacts) 1L else 0L,
                                if (stage.main == "AI_REPLY") elapsed else 0L,
                                if (stage.main == "ACCOUNT_BROWSE") elapsed else 0L)
                            if (old != null) {
                                normalBytes -= old.bytes
                                evictedBytes += old.bytes
                                evictedRecords += old.records
                                replacedBytes = old.bytes
                                replacedRecords = old.records
                                replacedOrdinaryRecords = old.ordinaryRecords
                                replacedOrdinaryBytes = old.ordinaryBytes
                            }
                        } else releaseCandidate()
                    }
                    return result(Status.WRITTEN)
                }
                // A different trace or an oversized/partial candidate is not
                // eligible for replacement. Its already written rows remain in
                // the original byte-bounded fallback lane.
                releaseCandidate()
            } else if (event?.eventType == BusinessCycleBoundary.EVENT_TYPE && candidate != null) {
                releaseCandidate()
            }
            if (!makeRoom()) return result(Status.BUDGET_REJECTED)
            val current = normal.peekLast()
            if (current == null || current.bytes + bytes.size > segmentLimit) {
                val next = Segment(File(spool, "normal-${nextSegment++}.jsonl"))
                appendRecord(next.file, bytes)
                next.bytes = bytes.size.toLong()
                next.records = 1
                normal.addLast(next)
            } else {
                appendRecord(current.file, bytes)
                current.bytes += bytes.size
                current.records++
            }
            normalBytes += bytes.size
            if (fact == BusinessCycleBoundary.MAIN_READY && event != null &&
                event.currentState == "STAGE_READY" && stage != null &&
                event.traceId == stage.id) readyStage = stage
            result(Status.WRITTEN)
        } catch (_: Exception) {
            result(Status.WRITE_FAILED)
        }
    }

    private fun appendRecord(file: File, bytes: ByteArray) {
        RandomAccessFile(file, "rw").use { output ->
            val before = output.length()
            try {
                output.seek(before)
                output.write(bytes)
            } catch (error: Exception) {
                runCatching { output.setLength(before) }
                throw error
            }
        }
    }

    companion object {
        private fun stageOf(event: RunDiagnosticEvent?): StageKey? {
            if (event == null || event.eventType != BusinessCycleBoundary.EVENT_TYPE ||
                event.inputOrigin != BusinessCycleBoundary.ORIGIN ||
                event.severitySource != RunLogSeveritySource.PRODUCER_DECLARED ||
                event.level != RunLogLevel.INFO || event.category != RunLogCategory.TASK) return null
            val generation = event.requestGeneration?.takeIf { it >= 0 } ?: return null
            val main = when (event.taskId) {
                "AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS" -> "AI_REPLY"
                "ACCOUNT_BROWSE" -> "ACCOUNT_BROWSE"
                "NEARBY_BROWSE" -> "NEARBY_BROWSE"
                else -> return null
            }
            if (main == "NEARBY_BROWSE") {
                val fact = event.result.orEmpty()
                if (fact.startsWith("MAIN_")) {
                    if (event.component != "RunSessionCoordinator") return null
                } else if (!fact.startsWith("NEARBY_") || event.component != "NearbyBrowseRuntime") return null
            } else if (event.result.orEmpty().startsWith("NEARBY_")) return null
            if (event.inputOriginEvidence != main || event.requestId != "business-stage:$generation:$main") return null
            return StageKey(event.runId, generation, main, requireNotNull(event.requestId))
        }

        private fun isCycleTrace(event: RunDiagnosticEvent, stage: StageKey): Boolean {
            val serial = event.traceId.substringAfterLast(':').toLongOrNull() ?: return false
            return serial > 0L && event.traceId == "business-cycle:${stage.generation}:$serial"
        }

        /** Presence of persisted evidence, not a second business completion decision. */
        private fun hasWrittenBoundaryProof(facts: Set<BusinessCycleBoundary>, terminal: BusinessCycleBoundary): Boolean {
            return when (terminal) {
                BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED ->
                    BusinessCycleBoundary.PRIVATE_STARTED in facts && BusinessCycleBoundary.PRIVATE_HANDOFF in facts
                BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED ->
                    BusinessCycleBoundary.BROWSE_STARTED in facts &&
                        (BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED in facts ||
                            BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED in facts) &&
                        BusinessCycleBoundary.BROWSE_BACK_ADMITTED in facts &&
                        (BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED !in facts ||
                            BusinessCycleBoundary.BROWSE_IMAGE_VERIFIED in facts)
                BusinessCycleBoundary.NEARBY_RETURN_CONFIRMED -> {
                    val finish = facts.elementAtOrNull(2)
                    finish in setOf(BusinessCycleBoundary.NEARBY_DYNAMIC_SKIPPED, BusinessCycleBoundary.NEARBY_DYNAMIC_BOTTOM,
                         BusinessCycleBoundary.NEARBY_DYNAMIC_SAMPLE_COMPLETED, BusinessCycleBoundary.NEARBY_DYNAMIC_SCROLL_END) &&
                        facts.toList() == listOf(BusinessCycleBoundary.NEARBY_STARTED,
                            BusinessCycleBoundary.NEARBY_USER_CLICK_COMPLETED, finish,
                            BusinessCycleBoundary.NEARBY_BACK_ADMITTED, BusinessCycleBoundary.NEARBY_RETURN_CONFIRMED)
                }
                else -> false
            }
        }


        /** Shared persisted-boundary proof, also used when exporting incident evidence. */
        fun confirmedCycleRows(rows: List<RunDiagnosticEvent>): Boolean {
            val first = rows.firstOrNull() ?: return false
            val last = rows.last()
            val stage = stageOf(first) ?: return false
            val (opening, terminal, owner) = when (stage.main) {
                "AI_REPLY" -> Triple(BusinessCycleBoundary.PRIVATE_STARTED,
                    BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED, "AiReplyObservationRuntime")
                "ACCOUNT_BROWSE" -> Triple(BusinessCycleBoundary.BROWSE_STARTED,
                    BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED, "AccountBrowseRuntime")
                "NEARBY_BROWSE" -> Triple(BusinessCycleBoundary.NEARBY_STARTED,
                    BusinessCycleBoundary.NEARBY_RETURN_CONFIRMED, "NearbyBrowseRuntime")
                else -> return false
            }
            if (first.result != opening.name || first.currentState != "IN_PROGRESS" ||
                stageOf(last) != stage || last.result != terminal.name || last.currentState != "BOUNDARY_CONFIRMED" ||
                !isCycleTrace(first, stage) || rows.any {
                    it.runId != first.runId || it.eventId.isBlank() ||
                        (if (stage.main == "AI_REPLY") it.taskId !in setOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")
                        else it.taskId != stage.main)
                } ||
                rows.zipWithNext().any { (a, b) -> a.sequence >= b.sequence } ||
                rows.map { it.eventId }.toSet().size != rows.size) return false
            val boundaryRows = rows.filter { it.eventType == BusinessCycleBoundary.EVENT_TYPE }
            if (boundaryRows.any {
                    stageOf(it) != stage || it.traceId != first.traceId ||
                        it.currentState !in setOf("IN_PROGRESS", "BOUNDARY_CONFIRMED") ||
                        (it.currentState == "BOUNDARY_CONFIRMED" && it.eventId != last.eventId) ||
                        it.component != owner
                }) return false
            val facts = boundaryRows.map {
                runCatching { BusinessCycleBoundary.valueOf(it.result.orEmpty()) }.getOrNull()
                    ?: return false
            }.toSet()
            return (stage.main != "NEARBY_BROWSE" || boundaryRows.size == facts.size) &&
                hasWrittenBoundaryProof(facts, terminal)
        }

        private const val SPOOL = "event_segments"
        private const val SEALED = "events.jsonl"
        private const val TEMP = "events.jsonl.sealing"

        /** Reserve slots for WARN, then ERROR/FATAL and finally the seal barrier. */
        fun canEnqueue(lane: Lane, remainingCapacity: Int): Boolean =
            remainingCapacity > when (lane) {
                Lane.NORMAL -> 128
                Lane.WARNING -> 64
                else -> 1
            }

        /** Only owned JSONL segments participate. Legacy sealed runs remain readable. */
        fun sources(directory: File): List<File> {
            val sealed = File(directory, SEALED)
            if (sealed.isFile) return listOf(sealed)
            return File(directory, SPOOL).listFiles().orEmpty().filter {
                it.isFile && (it.name.matches(Regex("normal-[0-9]+\\.jsonl")) ||
                    it.name in setOf("warning.jsonl", "critical.jsonl", "lifecycle.jsonl",
                        "normal-latest-AI_REPLY.jsonl", "normal-latest-ACCOUNT_BROWSE.jsonl", "normal-latest-NEARBY_BROWSE.jsonl"))
            }
        }

        /**
         * A crash before rename leaves all source segments; after rename the canonical file
         * wins, so interrupted cleanup cannot duplicate evidence. Sort by event sequence
         * because the separate lanes and dedup summaries can be written out of sequence.
         */
        data class SealUsage(val sourceBytes: Long, val temporaryBytes: Long, val newlySealed: Boolean)

        fun seal(directory: File, availableBytes: () -> Long = { directory.usableSpace },
                 sequenceOf: (String) -> Long): SealUsage {
            val sealed = File(directory, SEALED)
            val spool = File(directory, SPOOL)
            if (sealed.isFile) {
                spool.deleteRecursively()
                File(directory, TEMP).delete()
                return SealUsage(sealed.length(), 0L, false)
            }
            val files = sources(directory)
            val sourceBytes = files.sumOf(File::length)
            val temporary = File(directory, TEMP)
            // Only an uncommitted derived copy is disposable while the segments survive.
            if (temporary.exists()) check(temporary.delete()) { "EVENT_SEAL_TEMP_CLEANUP_FAILED" }
            check(sourceBytes <= availableBytes()) { "EVENT_SEAL_SPACE_UNAVAILABLE" }
            val lines = files.flatMap { it.readLines(Charsets.UTF_8) }
                .filter(String::isNotBlank)
                .map { line -> sequenceOf(line) to line }
                .sortedBy { it.first }
            val temporaryBytes: Long
            try {
                temporary.bufferedWriter(Charsets.UTF_8).use { output ->
                    lines.forEach { (_, line) -> output.write(line); output.newLine() }
                }
                temporaryBytes = temporary.length()
                Files.move(temporary.toPath(), sealed.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally {
                temporary.delete()
            }
            spool.deleteRecursively()
            return SealUsage(sourceBytes, temporaryBytes, true)
        }
    }
}
