package com.freedom.observation.incident

import com.freedom.observation.event.ObservationCaptureState
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationNature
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
        val component: String,
        val eventType: String,
        val series: String?,
        val connectionGeneration: String?,
        val configurationGeneration: String?,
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

    // A common round or a matching page is not proof that a pre-capture
    // belongs to a subsequently confirmed fault. Require the actual operation.
    private fun sameWaitOperation(a: ObservationCorrelation, b: ObservationCorrelation): Boolean =
        a.runId != null && a.runId == b.runId && a.generation != null && a.generation == b.generation &&
            a.taskId != null && a.taskId == b.taskId && a.transactionId != null &&
            a.transactionId == b.transactionId &&
            (if (a.actionId != null || b.actionId != null)
                a.actionId != null && a.actionId == b.actionId
            else a.requestId != null && a.requestId == b.requestId)

    private fun isPrepreservedTrigger(event: ObservationEvent): Boolean =
        when (event.nature) {
            ObservationNature.UNKNOWN, ObservationNature.ANOMALY -> true
            // Historical records predate the unified nature.
            null -> event.eventType in setOf("WAIT_OBSERVATION_THRESHOLD", "UNKNOWN_EVENT")
            else -> false
        }

    /** Source-only fault identity. No active Incident state is read or changed. */
    data class FaultIdentity(
        val failure: ObservationException,
        val signature: String,
        val series: String?,
        val scope: String?,
        val evidenceKey: String
    )

    /** Prepare the expensive, source-only signature before taking the event monitor. */
    fun prepare(record: ObservationRecord): FaultIdentity? {
        // This descriptor is used only for the signature, not as a fictitious exception.
        val failure = record.faultClass?.let { classification ->
            record.exception?.copy(failureClass = classification)
                ?: ObservationException(record.component, record.reason ?: record.eventType,
                    classification, record.stage ?: record.eventType)
        } ?: return null
        val correlation = correlationKey(record.correlation)
        val signature = ObservationException.stableSignature(failure)
        // Continuity is declared by the source. Without it, use the exact
        // operation identity and conservative evidence equality. A scene is
        // evidence only, never proof that two distinct operations share a fault.
        val c = record.correlation
        val series = record.attributes["fault_series"]?.takeIf {
            c.runId != null && c.generation != null
        }
        val scope = if (series != null) com.freedom.observation.event.ObservationCodec.encodeJson(listOf(
            c.runId, c.generation, c.taskId, c.transactionId, series,
            record.attributes["connection_generation"], record.attributes["configuration_generation"]
        )) else correlation?.let { com.freedom.observation.event.ObservationCodec.encodeJson(
            listOf(it, c.windowIdentity, c.pageIdentity)) }
        val sceneFields = setOf("scene_state", "window_revision", "captured_elapsed_ms")
        val evidenceKey = java.security.MessageDigest.getInstance("SHA-256").digest(
            com.freedom.observation.event.ObservationCodec.encodeJson(listOf(
                record.result.name, record.level.name, record.reason, record.message, record.stage, record.exception,
                record.attributes.filterKeys { if (series != null) it !in sceneFields else it != "scene_state" }.toSortedMap(),
                record.metric, record.attachments
            )).toByteArray(Charsets.UTF_8)
        ).joinToString("") { "%02x".format(it) }
        return FaultIdentity(failure, signature, series, scope, evidenceKey)
    }

    fun prepare(
        record: ObservationRecord,
        eventId: String,
        sequence: Long,
        wallTimeMillis: Long,
        prior: List<ObservationEvent>,
        identity: FaultIdentity?,
        occurrences: Int = 1,
        firstSequence: Long = sequence,
        firstWallTimeMillis: Long = wallTimeMillis
    ): Prepared {
        // Without a source fault, a parent link or an active incident there is
        // no incident identity to resolve.
        if (record.faultClass == null && record.correlation.parentEventId == null && active.isEmpty())
            return Prepared(null) {}
        // A rejected trigger never supplies an accepted parent or incident identity.
        if (record.eventType in setOf("PAGE_FAULT_SCENE", "PAGE_PREPRESERVED_SCENE") &&
            record.attributes["trigger_rejection"] != null) return Prepared(null) {}
        // A normal page snapshot is rolling evidence, not a new incident or a scene retry.
        if (record.faultClass == null && (record.eventType == "PAGE_SNAPSHOT" ||
                record.nature == ObservationNature.UNKNOWN || record.nature == ObservationNature.ANOMALY ||
                record.attributes["fault_boundary"] != null)) return Prepared(null) {}
        if (record.faultClass == null && record.cycle?.phase in setOf(
                ObservationCyclePhase.COMPLETE, ObservationCyclePhase.DEFERRED, ObservationCyclePhase.ABORT
            )
        ) return Prepared(null) {}
        val failure = identity?.failure
        val correlation = correlationKey(record.correlation)
        // Explicit provenance only. Shared scope is context, not proven causality.
        val prePreserved = record.eventType == "PAGE_PREPRESERVED_SCENE"
        val causeEvent = if (prePreserved) {
            // The original non-fault trigger remains the parent. A real, later fault
            // may receive this late evidence only when its operation is proven.
            val trigger = prior.singleOrNull { event ->
                event.eventId == record.correlation.parentEventId &&
                    isPrepreservedTrigger(event) &&
                    event.correlation.traceId == record.correlation.traceId &&
                    sameWaitOperation(event.correlation, record.correlation)
            }
            val matches = if (trigger == null) emptyList() else prior.filter { event ->
                event.sequence > trigger.sequence && event.incident?.firstSequence ==
                        (event.repeat?.firstSequence ?: event.sequence) &&
                    sameWaitOperation(event.correlation, record.correlation)
            }.distinctBy { it.incident?.incidentId }
            matches.singleOrNull() ?: return Prepared(null) {}
        } else if (failure == null) record.correlation.parentEventId?.let { parentId ->
            prior.singleOrNull { event ->
                val source = event.correlation
                val current = record.correlation
                event.eventId == parentId && event.incident != null &&
                    source.runId == current.runId && source.generation == current.generation &&
                    source.taskId == current.taskId
            }
        } else null
        val cause = causeEvent?.incident?.incidentId
        if (failure == null) {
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
                // A late capture must inherit the latest terminal fact, not the
                // OPEN snapshot on the original trigger.
                val previous = prior.asSequence().mapNotNull { it.incident }
                    .filter { it.incidentId == cause && it.state != ObservationIncidentState.OPEN }
                    .lastOrNull() ?: causeEvent?.incident?.takeIf { it.state != ObservationIncidentState.OPEN }
                    // If the terminal fact has left the bounded timeline, do not
                    // resurrect its earlier OPEN snapshot as a live incident.
                    ?: return Prepared(null) {}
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
        val fault = requireNotNull(identity)
        val signature = fault.signature
        val series = fault.series
        val scope = fault.scope
        val evidenceKey = fault.evidenceKey
        val key = scope?.let { "$it|${record.component}|${record.eventType}|$signature|$evidenceKey" }
            ?: "unique:$eventId"
        val existing = active[key]
        val evidence = ArrayDeque(existing?.evidence.orEmpty())
        if (existing == null && failure.failureClass == ObservationFailureClass.CRASH &&
            record.component == "app.uncaught" && record.eventType == "thread.uncaught") {
            // This is process history, not a claim that the last task caused
            // the exception. The supplied timeline belongs to this process only.
            prior.asSequence().filter { it.sequence < sequence }
                .distinctBy { it.eventId }.sortedBy { it.sequence }.toList()
                .takeLast(MAX_EVIDENCE - 1).forEach { appendEvidence(evidence, it.eventId) }
        } else if (existing == null && correlation != null) {
            val base = correlationKey(record.correlation.copy(requestId = null))
            prior
                .asSequence()
                .filter { previous ->
                    if (previous.attributes["trigger_rejection"] != null) return@filter false
                    if (isPrepreservedTrigger(previous) || previous.eventType == "PAGE_PREPRESERVED_SCENE")
                        return@filter sameWaitOperation(previous.correlation, record.correlation)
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
            failure.stage, record.component, record.eventType, series,
            record.attributes["connection_generation"], record.attributes["configuration_generation"],
            record.correlation, firstSequence, firstWallTimeMillis, eventId, hasPrior,
            record.attributes["scene_state"] in setOf("REQUESTED", "CAPTURE_BUSY",
                "CAPTURE_BUSY_SCREENSHOT", "CAPTURE_BUSY_NODES", "CAPTURE_BUSY_BOTH"), false, 0, false, sequence, 0, ArrayDeque()
        )
        val count = (item.count + occurrences).coerceAtMost(1_000_000)
        val result = when {
            existing == null && active.size >= MAX_ACTIVE ->
                snapshot(item, evidence, count, sequence, ObservationIncidentState.INTERRUPTED, "INCIDENT_CAPACITY_LIMIT")
            item.count == 1_000_000 -> snapshot(item, evidence, count, sequence).copy(
                captureState = ObservationCaptureState.PARTIAL, missingReason = "INCIDENT_OCCURRENCE_LIMIT")
            else -> snapshot(item, evidence, count, sequence)
        }
        // Permit two initial attempts when evidence is incomplete, then bounded representative
        // recapture; a new scope or confirmed export starts a fresh capture opportunity.
        val capture = item.count < 1_000_000 && item.sceneExpected &&
            ((!item.sceneCaptured && count - item.captureBaseline <= 2) || count % 16 == 0)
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

    fun scenePersisted(event: ObservationEvent, complete: Boolean) {
        if (!complete) return
        active.values.singleOrNull { it.incidentId == event.incident?.incidentId }?.sceneCaptured = true
    }

    /** Both parts must be from the same accepted trigger and actually persisted.
     * The bounded existing timeline supplies the earlier part; no second index. */
    fun completeScene(event: ObservationEvent, persisted: List<ObservationEvent>): Boolean {
        if (event.eventType != "PAGE_FAULT_SCENE") return false
        fun available(scene: ObservationEvent, id: String) =
            (id != "node-tree" || scene.attributes["node_read"] == null) &&
                scene.attachments.any { it.attachmentId == id && it.availability == AttachmentAvailability.AVAILABLE }
        val part = event.attributes["scene_part"] ?: return false
        val parent = event.correlation.parentEventId ?: return false
        val incident = event.incident?.incidentId ?: return false
        val own = if (part == "NODES") "node-tree" else if (part == "SCREENSHOT") "screenshot" else return false
        val other = if (part == "NODES") "screenshot" else "node-tree"
        val otherPart = if (part == "NODES") "SCREENSHOT" else "NODES"
        return available(event, own) && persisted.any {
            it.eventType == event.eventType && it.processSessionId == event.processSessionId &&
                it.correlation.parentEventId == parent && it.incident?.incidentId == incident &&
                it.attributes["scene_part"] == otherPart && available(it, other)
        }
    }

    /** Close only the collection scope the owner actually ended. Only a
     * SERIES_RECOVERED fact says that the specific capability recovered. */
    fun finishBoundary(boundary: ObservationEvent): List<ObservationEvent> {
        val phase = boundary.attributes["obs_cycle_phase"]
        val kind = boundary.attributes["fault_boundary"]
        if (!isBoundary(boundary)) return emptyList()
        val c = boundary.correlation
        val run = c.runId ?: return emptyList()
        val generation = c.generation ?: return emptyList()
        val items = active.values.filter { item ->
            val source = item.correlation
            source.runId == run && source.generation == generation && when {
                kind == "SERIES_RECOVERED" -> boundary.result == ObservationResult.SUCCESS &&
                    item.series != null && item.series == boundary.attributes["fault_series"] &&
                    item.component == boundary.component && source.taskId == c.taskId &&
                    source.transactionId == c.transactionId &&
                    item.connectionGeneration == boundary.attributes["connection_generation"] &&
                    item.configurationGeneration == boundary.attributes["configuration_generation"]
                kind == "TRANSACTION_ENDED" -> c.taskId != null && c.transactionId != null &&
                    source.taskId == c.taskId && source.transactionId == c.transactionId
                kind == "ACTION_ENDED" -> c.taskId != null && c.transactionId != null && c.actionId != null &&
                    source.taskId == c.taskId && source.transactionId == c.transactionId &&
                    source.actionId == c.actionId && item.component == boundary.component &&
                    item.eventType == "ACTION_RESULT"
                kind == "RUN_ENDED" -> source.taskId == null
                phase in setOf("COMPLETE", "DEFERRED", "ABORT") -> c.taskId != null && source.taskId == c.taskId
                else -> false
            }
        }
        val finishReason = when (kind) {
            "SERIES_RECOVERED" -> "SOURCE_RECOVERED"
            "TRANSACTION_ENDED" -> "TRANSACTION_" + (boundary.attributes["child_result_status"] ?: boundary.result.name)
            "ACTION_ENDED" -> "ACTION_CHANNEL_RELEASED"
            "RUN_ENDED" -> "RUN_STOPPED"
            else -> "ROUND_$phase"
        }
        val interrupted = kind == "RUN_ENDED" || phase == "ABORT" ||
            kind == "TRANSACTION_ENDED" && boundary.result == ObservationResult.CANCELLED
        return items.mapIndexed { index, item ->
            val id = UUID.randomUUID().toString()
            val seq = boundary.sequence + index + 1
            val evidence = ArrayDeque(item.evidence)
            appendEvidence(evidence, boundary.eventId, item.triggerId)
            appendEvidence(evidence, id, item.triggerId)
            val result = boundary.copy(
                eventId = id, sequence = seq, component = "observation.incident",
                eventType = if (kind == null) "incident.round_ended" else "incident.scope_ended",
                level = ObservationLevel.INFO, reason = finishReason, message = "",
                correlation = item.correlation.copy(parentEventId = boundary.eventId), stage = item.stage,
                attributes = if (kind == null) mapOf("round_phase" to requireNotNull(phase))
                    else mapOf("boundary_kind" to kind, "boundary_result" to boundary.result.name),
                exception = null, metric = null, attachments = emptyList(),
                incident = snapshot(item, evidence, lastSequence = seq, hasFollowup = true,
                    state = if (interrupted) ObservationIncidentState.INTERRUPTED else ObservationIncidentState.ENDED,
                    finishReason = finishReason)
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
                ObservationCodec.SCHEMA_VERSION, UUID.randomUUID().toString(), sessionId, sequence, wallTimeMillis, elapsedNanos,
                ObservationLevel.WARN, "observation.incident", "incident.interrupted", ObservationResult.UNKNOWN,
                "OBSERVATION_SESSION_CLOSED", "Incident evidence collection ended; business outcome remains unknown.",
                item.correlation, item.stage, emptyMap(), null, incident, null, emptyList(),
                nature = ObservationNature.NORMAL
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
        internal const val MAX_ACTIVE = 64

        internal fun isBoundary(event: ObservationEvent): Boolean =
            event.attributes["fault_boundary"] in setOf("SERIES_RECOVERED", "TRANSACTION_ENDED", "ACTION_ENDED", "RUN_ENDED") ||
                event.attributes["obs_cycle_phase"] in setOf("COMPLETE", "DEFERRED", "ABORT")
    }
}
