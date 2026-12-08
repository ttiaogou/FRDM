package com.freedom.observation.incident

import com.freedom.observation.event.ObservationCaptureState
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
    data class Prepared(val snapshot: ObservationIncident?, private val commitAction: () -> Unit) {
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
        var lastSequence: Long,
        var count: Int,
        val evidence: ArrayDeque<String>
    )

    private val active = LinkedHashMap<String, Active>()

    fun prepare(record: ObservationRecord, eventId: String, sequence: Long, prior: List<ObservationEvent>): Prepared {
        if (record.incident != null) return Prepared(record.incident) {}
        val failure = record.exception
        val correlation = correlationKey(record.correlation)
        if (failure == null) {
            val item = correlation?.let(active::get) ?: return Prepared(null) {}
            val evidence = ArrayDeque(item.evidence)
            appendEvidence(evidence, eventId)
            return Prepared(snapshot(item, evidence)) {
                item.evidence.clear(); item.evidence.addAll(evidence); item.lastSequence = sequence
            }
        }
        if (failure.failureClass == ObservationFailureClass.CANCELLED) return Prepared(null) {}
        val signature = ObservationException.stableSignature(failure)
        val key = correlation?.let { "$it|$signature|${failure.stage}|${failure.failureClass.name}" } ?: "unique:$eventId"
        val existing = active[key]
        val evidence = ArrayDeque(existing?.evidence.orEmpty())
        if (existing == null && correlation != null) {
            prior.asSequence().filter { correlationKey(it.correlation) == correlation }
                .toList().takeLast(MAX_EVIDENCE - 1).forEach { appendEvidence(evidence, it.eventId) }
        }
        appendEvidence(evidence, eventId)
        val item = existing ?: Active(key, UUID.randomUUID().toString(), signature, failure.failureClass,
            failure.stage, record.correlation, sequence, sequence, 0, ArrayDeque())
        val count = (item.count + 1).coerceAtMost(1_000_000)
        val result = snapshot(item, evidence, count, sequence)
        return Prepared(result) {
            item.count = count
            item.lastSequence = sequence
            item.evidence.clear(); item.evidence.addAll(evidence)
            if (existing == null) {
                active[key] = item
                while (active.size > MAX_ACTIVE) active.remove(active.keys.first())
            }
        }
    }

    fun interruptOpen(sessionId: String, firstSequence: Long, wallTimeMillis: Long, elapsedNanos: Long): List<ObservationEvent> {
        val result = active.values.filter { it.count > 0 }.take(MAX_ACTIVE).mapIndexed { index, item ->
            val sequence = firstSequence + index
            val incident = snapshot(item, item.evidence, state = ObservationIncidentState.INTERRUPTED,
                finishReason = "OBSERVATION_SESSION_CLOSED")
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
        finishReason: String? = null
    ) = ObservationIncident(
        item.incidentId, item.signature, item.failureClass, item.stage, state, count,
        item.firstSequence, lastSequence, evidence.toList(),
        if (evidence.size > 1) ObservationCaptureState.COMPLETE else ObservationCaptureState.NOT_AVAILABLE,
        finishReason, if (evidence.size > 1) null else "NO_PRIOR_EVENTS"
    )

    private fun appendEvidence(evidence: ArrayDeque<String>, eventId: String) {
        if (evidence.lastOrNull() == eventId) return
        evidence.addLast(eventId)
        while (evidence.size > MAX_EVIDENCE) evidence.removeFirst()
    }

    private fun correlationKey(c: ObservationCorrelation): String? {
        val values = listOf(c.runId, c.taskId, c.transactionId, c.actionId, c.traceId, c.requestId,
            c.parentEventId, c.pageIdentity, c.windowIdentity, c.generation?.toString())
        if (values.none { it != null }) return null
        return values.joinToString("|") { it ?: "?" }
    }

    companion object {
        private const val MAX_EVIDENCE = 32
        private const val MAX_ACTIVE = 64
    }
}
