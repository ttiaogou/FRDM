package com.freedom.observation.incident

import com.freedom.observation.event.ObservationCaptureState
import com.freedom.observation.event.AttachmentAvailability
import com.freedom.observation.event.ObservationCyclePhase
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationException
import com.freedom.observation.event.ObservationFailureClass
import com.freedom.observation.event.ObservationIncident
import com.freedom.observation.event.ObservationIncidentState
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import java.util.ArrayDeque
import java.util.LinkedHashMap
import java.util.UUID

/** Incident aggregation is evidence bookkeeping only; it never represents business recovery. */
internal class ObservationIncidents {
    data class Prepared(
        val snapshot: ObservationIncident?,
        val captureScene: Boolean = false,
        private val commitAction: () -> Unit
    ) {
        fun commit() = commitAction()
    }

    private data class Active(
        val key: String,
        val incidentId: String,
        val signature: String,
        val failureClass: ObservationFailureClass,
        val stage: String,
        val correlation: ObservationCorrelation,
        val firstSequence: Long,
        val firstWallTimeMillis: Long,
        val triggerId: String,
        val hasPrior: Boolean,
        val sceneExpected: Boolean,
        var sceneCaptured: Boolean,
        var captureBaseline: Int,
        var hasFollowup: Boolean,
        var lastSequence: Long,
        var count: Int,
        val evidence: ArrayDeque<String>
    )

    private val active = LinkedHashMap<String, Active>()

    fun prepare(
        record: ObservationRecord,
        eventId: String,
        sequence: Long,
        wallTimeMillis: Long,
        prior: List<ObservationEvent>
    ): Prepared {
        if (record.cycle?.phase in setOf(ObservationCyclePhase.COMPLETE, ObservationCyclePhase.DEFERRED, ObservationCyclePhase.ABORT))
            return Prepared(null) {}
        // Producer-confirmed failures need an incident even when no Throwable was thrown.
        // This descriptor is only used for signature/classification, not emitted as a fictitious exception.
        val failure = record.exception?.takeUnless { it.failureClass == ObservationFailureClass.CANCELLED }
            ?: if (record.exception == null && record.result != ObservationResult.CANCELLED &&
                (record.result == ObservationResult.FAILURE ||
                    record.result == ObservationResult.UNKNOWN && record.level.ordinal >= ObservationLevel.ERROR.ordinal))
                ObservationException(record.component, record.reason ?: record.eventType,
                    ObservationFailureClass.UNKNOWN, record.stage ?: record.eventType)
            else null
        val correlation = correlationKey(record.correlation)
        val causeEvent = if (record.component == "runtime.foundation" &&
            record.eventType == "ACTION_RESULT" && record.reason == "NOT_DISPATCHED" &&
            record.correlation.actionId != null
        ) prior.lastOrNull { event ->
            event.component == record.component && event.eventType == "ACTION_GUARD_DENIED" &&
                event.correlation.copy(requestId = null, pageIdentity = null, parentEventId = null) ==
                record.correlation.copy(requestId = null, pageIdentity = null, parentEventId = null)
        } else null
        val cause = causeEvent?.incident?.incidentId
        if (failure == null || cause != null) {
            val candidates = active.values.filter {
                if (cause != null) it.incidentId == cause
                else if (record.eventType == "PAGE_FAULT_SCENE" &&
                    record.attributes["scene_incident_id"] == it.incidentId &&
                    record.correlation.parentEventId in it.evidence
                ) true
                else if (record.incidentEndId != null) it.incidentId == record.incidentEndId &&
                    (correlation == null || correlationKey(it.correlation) == correlation)
                else correlation != null &&
                    (correlationKey(it.correlation) == correlation ||
                        (it.sceneExpected && record.correlation.requestId == null &&
                            correlationKey(it.correlation.copy(requestId = null)) == correlation)) &&
                    (record.correlation.parentEventId == null || record.correlation.parentEventId in it.evidence)
            }
            val item = candidates.singleOrNull()
            if (item == null && cause != null) {
                // The cause has left the active index; retain its identity without reopening it.
                val previous = requireNotNull(causeEvent?.incident)
                val evidence = ArrayDeque(previous.evidenceEventIds)
                appendEvidence(evidence, eventId, causeEvent?.eventId)
                return Prepared(previous.copy(
                    lastSequence = sequence, evidenceEventIds = evidence.toList()
                )) {}
            }
            if (item == null) return Prepared(null) {}
            val evidence = ArrayDeque(item.evidence)
            appendEvidence(evidence, eventId, item.triggerId)
            val ending = record.incidentEndId != null
            return Prepared(
                snapshot(
                    item, evidence, lastSequence = sequence, hasFollowup = true,
                    state = if (ending) ObservationIncidentState.ENDED else ObservationIncidentState.OPEN,
                    finishReason = record.incidentEndReason
                )
            ) {
                item.evidence.clear();
                item.evidence.addAll(evidence);
                item.lastSequence = sequence;
                item.hasFollowup = true
                if (ending) active.remove(item.key)
            }
        }
        val signature = ObservationException.stableSignature(failure)
        // The host request digest includes the original window, revision, connection,
        // configuration, generation, transaction, stage and reason. Different action IDs
        // are retry facts within that proven scope, not new incidents.
        val guardScope = record.component == "runtime.foundation" &&
            record.eventType == "ACTION_GUARD_DENIED" && record.reason == "NOT_TARGET" &&
            record.correlation.runId != null && record.correlation.taskId != null &&
            record.correlation.transactionId != null && record.correlation.actionId != null &&
            record.correlation.generation != null && record.correlation.windowIdentity != null &&
            record.correlation.requestId != null && record.attributes["window_revision"] != null &&
            record.attributes["connection_generation"] != null && record.attributes["configuration_generation"] != null
        val scope = if (guardScope) listOf(
            correlationKey(record.correlation.copy(actionId = null)),
            record.correlation.windowIdentity, record.attributes["window_revision"],
            record.attributes["connection_generation"], record.attributes["configuration_generation"]
        ).joinToString("|") else correlation
        val key = scope?.let { "$it|${record.component}|${record.eventType}|$signature|${failure.stage}|${failure.failureClass.name}" }
            ?: "unique:$eventId"
        val existing = active[key]
        val evidence = ArrayDeque(existing?.evidence.orEmpty())
        if (existing == null && correlation != null) {
            val base = correlationKey(record.correlation.copy(requestId = null))
            prior
                .asSequence()
                .filter { previous ->
                    correlationKey(previous.correlation) == correlation ||
                        (record.cycle != null && record.correlation.taskId != null &&
                            previous.correlation.taskId == record.correlation.taskId &&
                            previous.correlation.runId == record.correlation.runId &&
                            previous.correlation.generation == record.correlation.generation) ||
                        (
                            record.correlation.requestId != null &&
                                previous.correlation.requestId == null &&
                                base != null &&
                                correlationKey(previous.correlation) == base
                        )
                }.distinctBy { it.eventId }
                .sortedBy { it.sequence }
                .toList()
                .takeLast(MAX_EVIDENCE - 1)
                .forEach { appendEvidence(evidence, it.eventId) }
        }
        val hasPrior = evidence.isNotEmpty()
        appendEvidence(evidence, eventId, existing?.triggerId)
        val item = existing ?: Active(
            key, UUID.randomUUID().toString(), signature, failure.failureClass,
            failure.stage, record.correlation, sequence, wallTimeMillis, eventId, hasPrior,
            record.attributes["scene_state"] in setOf("REQUESTED", "CAPTURE_BUSY"), false, 0, false, sequence, 0, ArrayDeque()
        )
        val count = (item.count + 1).coerceAtMost(1_000_000)
        val result = if (existing == null && active.size >= MAX_ACTIVE)
            snapshot(item, evidence, count, sequence, ObservationIncidentState.INTERRUPTED, "INCIDENT_CAPACITY_LIMIT")
        else snapshot(item, evidence, count, sequence)
        // Permit two initial attempts when evidence is incomplete, then bounded representative
        // recapture; a new scope or confirmed export starts a fresh capture opportunity.
        val capture = item.sceneExpected && ((!item.sceneCaptured && count - item.captureBaseline <= 2) || count % 16 == 0)
        return Prepared(result, capture) {
            item.count = count
            item.lastSequence = sequence
            item.evidence.clear();
            item.evidence.addAll(evidence)
            if (existing == null && active.size < MAX_ACTIVE) active[key] = item
        }
    }

    /** Active incident identity is kept for in-flight followup, but exported scenes no
     * longer suppress a later representative capture in a new diagnostic export. */
    fun afterExport(cutoff: Long) {
        active.values.filter { it.firstSequence <= cutoff }.forEach {
            it.sceneCaptured = false
            it.captureBaseline = it.count
        }
    }

    fun scenePersisted(event: ObservationEvent) {
        if (!completeScene(event)) return
        active.values.singleOrNull { it.incidentId == event.incident?.incidentId }?.sceneCaptured = true
    }

    fun completeScene(event: ObservationEvent): Boolean = event.eventType == "PAGE_FAULT_SCENE" &&
        event.attributes["node_read"] == null &&
        setOf("node-tree", "screenshot").all { id ->
            event.attachments.any { it.attachmentId == id && it.availability == AttachmentAvailability.AVAILABLE }
        }

    /** Link each affected incident to the actual authority boundary, without inferring recovery. */
    fun finishRound(boundary: ObservationEvent): List<ObservationEvent> {
        val phase = boundary.attributes["obs_cycle_phase"] ?: return emptyList()
        if (phase !in setOf("COMPLETE", "DEFERRED", "ABORT")) return emptyList()
        val task = boundary.correlation.taskId ?: return emptyList()
        val run = boundary.correlation.runId ?: return emptyList()
        val generation = boundary.correlation.generation ?: return emptyList()
        val items = active.values.filter {
            it.correlation.taskId == task && it.correlation.runId == run && it.correlation.generation == generation
        }
        return items.mapIndexed { index, item ->
            val id = UUID.randomUUID().toString()
            val seq = boundary.sequence + index + 1
            val evidence = ArrayDeque(item.evidence)
            appendEvidence(evidence, boundary.eventId, item.triggerId)
            appendEvidence(evidence, id, item.triggerId)
            val result = boundary.copy(
                eventId = id, sequence = seq, component = "observation.incident", eventType = "incident.round_ended",
                level = ObservationLevel.INFO, reason = "ROUND_$phase", message = "",
                correlation = item.correlation.copy(parentEventId = boundary.eventId), stage = item.stage,
                attributes = mapOf("round_phase" to phase), exception = null, metric = null, attachments = emptyList(),
                incident = snapshot(item, evidence, lastSequence = seq, hasFollowup = true,
                    state = if (phase == "ABORT") ObservationIncidentState.INTERRUPTED else ObservationIncidentState.ENDED,
                    finishReason = "ROUND_$phase")
            )
            active.remove(item.key)
            result
        }
    }

    fun interruptOpen(
        sessionId: String,
        firstSequence: Long,
        wallTimeMillis: Long,
        elapsedNanos: Long
    ): List<ObservationEvent> {
        val result = active.values.filter { it.count > 0 }.take(MAX_ACTIVE).mapIndexed { index, item ->
            val sequence = firstSequence + index
            val incident = snapshot(
                item, item.evidence, state = ObservationIncidentState.INTERRUPTED,
                finishReason = "OBSERVATION_SESSION_CLOSED"
            )
            ObservationEvent(
                1, UUID.randomUUID().toString(), sessionId, sequence, wallTimeMillis, elapsedNanos,
                ObservationLevel.WARN, "observation.incident", "incident.interrupted", ObservationResult.UNKNOWN,
                "OBSERVATION_SESSION_CLOSED", "Incident evidence collection ended; business outcome remains unknown.",
                item.correlation, item.stage, emptyMap(), null, incident, null, emptyList()
            )
        }
        active.clear()
        return result
    }

    private fun snapshot(
        item: Active,
        evidence: ArrayDeque<String>,
        count: Int = item.count.coerceAtLeast(1),
        lastSequence: Long = item.lastSequence,
        state: ObservationIncidentState = ObservationIncidentState.OPEN,
        finishReason: String? = null,
        hasFollowup: Boolean = item.hasFollowup
    ) = ObservationIncident(
        item.incidentId, item.signature, item.failureClass, item.stage, state, count,
        item.firstSequence, lastSequence, evidence.toList(),
        when {
            item.hasPrior && hasFollowup && (!item.sceneExpected || item.sceneCaptured) -> ObservationCaptureState.COMPLETE
            evidence.size > 1 -> ObservationCaptureState.PARTIAL
            else -> ObservationCaptureState.NOT_AVAILABLE
        },
        finishReason,
        when {
            !item.hasPrior -> "NO_PRIOR_EVENTS"
            !hasFollowup -> if (state == ObservationIncidentState.OPEN) "POST_EVIDENCE_PENDING" else "NO_POST_EVENTS"
            item.sceneExpected && !item.sceneCaptured -> "SCENE_EVIDENCE_PENDING_OR_MISSING"
            else -> null
        }, item.firstWallTimeMillis
    )

    private fun appendEvidence(
        evidence: ArrayDeque<String>,
        eventId: String,
        triggerId: String? = null
    ) {
        if (evidence.lastOrNull() == eventId) return
        evidence.addLast(eventId)
        // Preserve first evidence and the most recent observations, with a hard bound.
        while (evidence.size > MAX_EVIDENCE) {
            val removable = evidence.firstOrNull { it != evidence.first && it != triggerId } ?: break
            evidence.remove(removable)
        }
    }

    private fun correlationKey(c: ObservationCorrelation): String? {
        // A page/window alone is not an operation identity. Navigation and parent links may change.
        if (c.transactionId == null &&
            c.actionId == null &&
            c.traceId == null &&
            c.requestId == null &&
            (c.runId == null || c.taskId == null)
        ) return null
        val values = listOf(c.runId, c.taskId, c.transactionId, c.actionId, c.traceId, c.requestId, c.generation?.toString())
        return values.joinToString("|") { it ?: "?" }
    }

    companion object {
        private const val MAX_EVIDENCE = 32
        private const val MAX_ACTIVE = 64
    }
}
