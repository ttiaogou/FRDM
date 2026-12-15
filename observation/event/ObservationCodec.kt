package com.freedom.observation.event

import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationRejectReason
import java.nio.charset.StandardCharsets
import java.io.StringReader
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import com.google.gson.GsonBuilder
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken

internal object ObservationCodec {
    const val SCHEMA_VERSION = 2
    const val MAX_EVENT_BYTES = 16 * 1024

    internal class NodeAttachmentBudgetExceeded : IllegalArgumentException("Node attachment exceeds 4 MiB")

    /** Internal UTF-8 encoding buffer; no event admission, disk write or export authority.
     * A single encoder owns it. Reject bytes beyond the existing limit before appending. */
    internal class NodeAttachmentBuffer : ByteArrayOutputStream() {
        override fun write(b: Int) {
            if (size() >= Observation.MAX_NODE_ATTACHMENT_BYTES) throw NodeAttachmentBudgetExceeded()
            super.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len > Observation.MAX_NODE_ATTACHMENT_BYTES - size()) throw NodeAttachmentBudgetExceeded()
            super.write(b, off, len)
        }
    }

    private const val MAX_ATTRIBUTES = 16
    private const val MAX_ATTACHMENTS = 8
    private val code = Regex("[A-Za-z0-9][A-Za-z0-9_.:/-]{0,95}")
    private val hash = Regex("[a-fA-F0-9]{64}")
    private val lowerHash = Regex("[a-f0-9]{64}")
    private val mediaType = Regex("[a-z0-9.+-]+/[a-z0-9.+-]+")
    private val archivePath = Regex("(?:(?:normal|unknown|anomaly)/|incidents/incident_(?:[0-9]{8}_[0-9]{6}_[0-9]{3}|unknown_[a-f0-9]{16})(?:_[0-9]+)?/)?attachments/(?:[a-f0-9]{64}\\.bin|node-tree-[a-f0-9]{64}\\.json|screenshot-[a-f0-9]{64}\\.jpg)")
    private val fieldKey = Regex("[a-z][a-z0-9_]{0,47}")
    private val generatedIncidentId = Regex("[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}")
    private val forbiddenFieldParts =
        setOf("password", "passwd", "token", "secret", "credential", "body", "phone", "email", "contact", "account", "username", "raw", "api_key")
    private val secret =
        Regex("(?i)(?:\\b(?:password|passwd|token|secret|api[_ -]?key|authorization|bearer)\\b\\s*[:=]\\s*\\S+|\\bsk-[A-Za-z0-9_-]{12,}\\b|\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b)")
    private val control = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]")

    fun validate(
        source: ObservationRecord,
        submitting: Boolean = false,
        authorizedFaultEvidence: Boolean = false,
        frozenAttributes: Map<String, String>? = null
    ): ObservationRejectReason? {
        // The deferred writer validates the exact detached values which can be
        // published, never a later mutation of the original host record.
        val record = if (frozenAttributes != null) {
            if (source.attributes.toMap() != frozenAttributes)
                return ObservationRejectReason.INVALID_INPUT
            source.copy(attributes = frozenAttributes)
        } else source
        // Retired autonomous event: historical records remain readable, but new submissions are invalid.
        if (submitting && record.eventType == "WAIT_OBSERVATION_THRESHOLD")
            return ObservationRejectReason.INVALID_INPUT
        if (authorizedFaultEvidence && (!submitting || record.eventType !in setOf("PAGE_FAULT_SCENE", "PAGE_PREPRESERVED_SCENE") ||
                record.attachments.any {
                    (it.attachmentId to it.mediaType) !in setOf(
                        "node-tree" to "application/json", "screenshot" to "image/jpeg") &&
                        !(record.eventType == "PAGE_PREPRESERVED_SCENE" &&
                            record.attributes["capture_trigger"] == "UNKNOWN_EVENT" &&
                            it.attachmentId == "prior-node-tree" && it.mediaType == "application/json")
                })) return ObservationRejectReason.INVALID_INPUT
        record.attributes["scene_part"]?.let { part ->
            if (submitting && (!authorizedFaultEvidence || part !in setOf("NODES", "SCREENSHOT") ||
                (part == "NODES" && record.attachments.any { it.attachmentId != "node-tree" }) ||
                (part == "SCREENSHOT" && record.attachments.any { it.attachmentId == "node-tree" })))
                return ObservationRejectReason.INVALID_INPUT
        }
        if (record.nonFaultNature == ObservationNature.FAULT) return ObservationRejectReason.INVALID_INPUT
        if (record.eventType == "UNKNOWN_EVENT" && (record.nature != ObservationNature.UNKNOWN ||
            record.result != ObservationResult.UNKNOWN || record.attributes["event_origin"] != "UNKNOWN"))
            return ObservationRejectReason.INVALID_INPUT
        val rejectedTrigger = record.attributes["trigger_rejection"]
        if (submitting && rejectedTrigger != null &&
            (!authorizedFaultEvidence || record.correlation.parentEventId != null ||
                record.faultClass != null || record.attributes["scene_incident_id"] != null ||
                ObservationRejectReason.entries.none { it.name == rejectedTrigger } ||
                record.attributes["trigger_type"]?.let(::isCode) != true))
            return ObservationRejectReason.INVALID_INPUT
        if (submitting && record.eventType == "PAGE_PREPRESERVED_SCENE" &&
            (!authorizedFaultEvidence || record.faultClass != null ||
                (record.correlation.parentEventId == null && rejectedTrigger == null)))
            return ObservationRejectReason.INVALID_INPUT
        if (submitting &&
            (
                (
                    record.message.isNotEmpty() ||
                        record.attributes.isNotEmpty() ||
                        record.attachments.isNotEmpty() ||
                        record.attachmentContents.isNotEmpty()
                ) &&
                    !record.nonSensitiveContentConfirmed && !authorizedFaultEvidence
            )
        )
            return ObservationRejectReason.SENSITIVE_INPUT
        if (submitting && record.attributes.keys.any { it.startsWith("obs_cycle_") || it in setOf("node_ref_seq", "node_payload", "node_ref_payload") }) return ObservationRejectReason.INVALID_INPUT
        val attributeLimit = if (record.eventType in setOf("PAGE_FAULT_SCENE", "PAGE_PREPRESERVED_SCENE") &&
            (!submitting || authorizedFaultEvidence)) 24 else MAX_ATTRIBUTES
        if (submitting &&
            record.attributes.keys.any { key -> key in forbiddenFieldParts || key.split('_').any { it in forbiddenFieldParts } }
        )
            return ObservationRejectReason.SENSITIVE_INPUT
        record.cycle?.let {
            if (!isCode(it.kind) ||
                !isCode(it.id) ||
                record.attributes.size > attributeLimit - 5 ||
                (it.phase == ObservationCyclePhase.COMPLETE && record.result != ObservationResult.SUCCESS)
            ) return ObservationRejectReason.INVALID_INPUT
        }
        if (submitting && record.incident != null) return ObservationRejectReason.INVALID_INPUT // generated snapshots are observation-owned
        if (record.faultClass == ObservationFailureClass.NONE ||
            (record.faultClass != null && record.incidentEndId != null)
        ) return ObservationRejectReason.INVALID_INPUT
        if ((record.incidentEndId == null) != (record.incidentEndReason == null) ||
            record.incidentEndId?.let { !isCode(it) } == true ||
            record.incidentEndReason?.let { !isCode(it) } == true ||
            (record.incidentEndId != null && record.exception != null)
        ) return ObservationRejectReason.INVALID_INPUT
        validateSourceIdentity(record)?.let { return it }
        val c = record.correlation
        // These two storage-owned markers are derived after source admission,
        // not an increase in the producer's permitted attribute budget.
        val storedNodeFields = if (submitting) 0 else record.attributes.count { (key, value) ->
            value == "CONTENT_HASH" && (
                key == "node_payload" && record.eventType == "PAGE_SNAPSHOT" &&
                    record.attachments.any { it.attachmentId == "node-tree" && it.sha256 != null } ||
                key == "node_payload" && record.eventType == "PAGE_PREPRESERVED_SCENE" &&
                    record.attributes["capture_trigger"] == "UNKNOWN_EVENT" && c.parentEventId != null &&
                    record.attachments.any { it.attachmentId in setOf("node-tree", "prior-node-tree") &&
                        it.mediaType == "application/json" && it.sha256 != null } ||
                key == "node_ref_payload" && record.eventType == "PAGE_FAULT_SCENE" &&
                    record.attributes["node_ref_seq"] != null &&
                    record.attachments.any { it.attachmentId == "node-tree" && it.sha256 != null }
            )
        }
        if (record.attributes.size - storedNodeFields > attributeLimit ||
            record.attributes.keys.any { !fieldKey.matches(it) } ||
            (!submitting && storedNodeFields != record.attributes.keys.count { it in setOf("node_payload", "node_ref_payload") }))
            return ObservationRejectReason.INVALID_INPUT
        validateWaitFields(record)?.let { return it }
        record.attributes.forEach { (key, value) ->
            // The incident owner generates a UUIDv4, not a phone number. Only this
            // typed link on a scene with a parent event is exempt from free-text screening.
            if (record.eventType != "PAGE_FAULT_SCENE" || key != "scene_incident_id" ||
                c.parentEventId == null || !generatedIncidentId.matches(value)
            ) textRejectReason(value, 128)?.let { return it }
        }
        record.exception?.let { e ->
            if (!isCode(e.type) ||
                !isCode(e.errorCode) ||
                !isCode(e.stage) ||
                (e.causeType != null && !isCode(e.causeType)) ||
                e.frames.size > 32 ||
                e.frames.any { !safeText(it, 192) || it.contains('/') || it.contains('\\') }
            ) {
                return ObservationRejectReason.INVALID_INPUT
            }
        }
        record.incident?.let { i ->
            if (!isCode(i.incidentId) ||
                !lowerHash.matches(i.signature) ||
                !isCode(i.stage) ||
                i.occurrenceCount !in 1..1_000_000 ||
                i.evidenceEventIds.size > 32 ||
                i.evidenceEventIds.any { !isCode(it) } ||
                (i.firstSequence != null && i.firstSequence <= 0) ||
                (i.lastSequence != null && i.lastSequence <= 0) ||
                (i.firstWallTimeMillis != null && i.firstWallTimeMillis < 0) ||
                (i.finishReason != null && !isCode(i.finishReason)) ||
                (i.missingReason != null && !isCode(i.missingReason))
            ) return ObservationRejectReason.INVALID_INPUT
        }
        record.metric?.let { m ->
            if (!isCode(m.name) || !isCode(m.unit) || !m.value.isFinite()) return ObservationRejectReason.INVALID_INPUT
        }
        if (record.attachments.size > MAX_ATTACHMENTS ||
            record.attachments.any { a ->
                !isCode(a.attachmentId) ||
                    !safeText(a.name, 128) ||
                    a.name.isBlank() ||
                    a.name.contains('/') ||
                    a.name.contains('\\') ||
                    a.name == "." ||
                    a.name == ".." ||
                    !isMediaType(a.mediaType) ||
                    a.sizeBytes < 0 ||
                    a.sizeBytes > Observation.MAX_ATTACHMENT_BYTES ||
                    (a.sha256 != null && !hash.matches(a.sha256)) ||
                    (a.availability == AttachmentAvailability.AVAILABLE && a.sha256 == null) ||
                    (a.path != null && (submitting || a.availability != AttachmentAvailability.AVAILABLE || !archivePath.matches(a.path))) ||
                    (a.availability != AttachmentAvailability.AVAILABLE && (a.missingReason == null || !isCode(a.missingReason)))
            }
        ) return ObservationRejectReason.INVALID_INPUT
        if (submitting) {
            if (record.attachments
                    .map { it.attachmentId }
                    .distinct()
                    .size != record.attachments.size ||
                record.attachmentContents.size > MAX_ATTACHMENTS ||
                record.attachmentContents.values.sumOf { it.size.toLong() } > Observation.MAX_ATTACHMENT_BYTES ||
                record.attachmentContents.any { (id, bytes) ->
                    record.attachments.none {
                        it.attachmentId == id &&
                            it.availability == AttachmentAvailability.AVAILABLE &&
                            it.sizeBytes == bytes.size.toLong()
                    }
                } ||
                record.attachments.any {
                    it.availability == AttachmentAvailability.AVAILABLE &&
                        it.attachmentId !in record.attachmentContents
                }
            )
                return ObservationRejectReason.INVALID_INPUT
            // Ordinary attachments require the producer's non-sensitive confirmation.
            // The observer's own explicitly scoped fault attachments may contain target UI
            // evidence, not ordinary log text. Raw text still passes the common screening.
            if (record.attachments.any { a ->
                    val bytes = record.attachmentContents[a.attachmentId]
                    bytes != null &&
                        a.mediaType.startsWith("text/") &&
                        (bytes.size > 64 * 1024 || !safeText(String(bytes, Charsets.UTF_8), 64 * 1024))
                }
            ) return ObservationRejectReason.SENSITIVE_INPUT
        }
        return null
    }

    /** Only the fixed source identity, bounded memory shape and actual wait
     * lifecycle are needed during a runtime authority transition. Free-text privacy,
     * the complete schema and precise bytes are checked by the existing writer. */
    internal fun validateRuntimeHandoff(record: ObservationRecord): ObservationRejectReason? {
        // Only known host fact projections use deferred full validation.
        // General records, evidence payloads and observer-owned terminal records
        // still use the original immediate contract.
        val metricName = when (record.component) {
            "ocr.host" -> "ocr_reported_duration"
            "ai.generation" -> "ai_attempt_duration"
            "runtime.foundation", "conversation.storage", "accessibility.foundation",
            "input.execution", "message.transaction", "app.lifecycle", "app.ui", "app.floating",
            "business.private-messages", "business.received-greetings", "business.dynamic-browsing",
            "business.nearby-browse", "transactions.conversation", "transactions.profile", "transactions.dynamic", "transactions.action" -> null
            else -> return ObservationRejectReason.INVALID_INPUT
        }
        if (record.metric?.let { metric ->
                metric.name != metricName || metric.unit != "ms" ||
                    !metric.value.isFinite() || metric.value < 0
            } == true) return ObservationRejectReason.INVALID_INPUT
        val validMessage = when (record.component) {
            "ocr.host" -> record.message == record.eventType
            "app.lifecycle" -> record.message == "Main host lifecycle: ${record.eventType}"
            // UI details are bounded by validateSourceIdentity.
            "app.ui" -> true
            else -> record.message.isEmpty()
        }
        if (!validMessage) return ObservationRejectReason.INVALID_INPUT
        if (record.component == "conversation.storage" &&
            (record.attributes.isNotEmpty() || record.cycle != null ||
                record.correlation != ObservationCorrelation(taskId = record.correlation.taskId,
                    actionId = record.correlation.actionId)))
            return ObservationRejectReason.INVALID_INPUT
        val businessCycle = record.component in setOf("business.private-messages", "business.received-greetings",
            "business.dynamic-browsing", "business.nearby-browse")
        if (businessCycle && record.cycle?.let {
                it.kind != record.component.removePrefix("business.") ||
                    it.id != record.correlation.taskId
            } == true) return ObservationRejectReason.INVALID_INPUT
        if (record.component != "runtime.foundation" && !businessCycle && record.cycle?.phase?.let {
                it != ObservationCyclePhase.STEP
            } == true) return ObservationRejectReason.INVALID_INPUT
        if (record.exception != null || record.incident != null ||
            record.attachments.isNotEmpty() || record.attachmentContents.isNotEmpty() ||
            record.incidentEndId != null || record.incidentEndReason != null ||
            record.correlation.parentEventId != null ||
            record.eventType == "WAIT_OBSERVATION_THRESHOLD" ||
            record.nonFaultNature == ObservationNature.FAULT || record.faultClass == ObservationFailureClass.NONE ||
            (record.eventType == "UNKNOWN_EVENT" && (record.nature != ObservationNature.UNKNOWN ||
                record.result != ObservationResult.UNKNOWN || record.attributes["event_origin"] != "UNKNOWN"))
        ) return ObservationRejectReason.INVALID_INPUT
        if (!record.nonSensitiveContentConfirmed && (record.attributes.isNotEmpty() || record.message.isNotEmpty()))
            return ObservationRejectReason.SENSITIVE_INPUT
        val limit = if (record.cycle == null) MAX_ATTRIBUTES else MAX_ATTRIBUTES - 5
        if (record.attributes.size > limit || record.attributes.keys.any { it.length > 48 } ||
            record.attributes.values.any { it.length > 128 })
            return ObservationRejectReason.INVALID_INPUT
        record.cycle?.let {
            if (!isCode(it.kind) || !isCode(it.id) ||
                (it.phase == ObservationCyclePhase.COMPLETE && record.result != ObservationResult.SUCCESS))
                return ObservationRejectReason.INVALID_INPUT
        }
        validateSourceIdentity(record)?.let { return it }
        validateWaitFields(record)?.let { return it }
        // These values can contribute to later source-derived wait/leaf context.
        // Validate them before that state changes, not just before log publication.
        for (key in listOf("parent_transaction_id", "wait_object", "wait_reason",
            "wait_stage", "wait_limit_ms", "wait_end_reason")) {
            record.attributes[key]?.let { value ->
                textRejectReason(value, 128)?.let { return it }
            }
        }
        return null
    }

    private fun validateSourceIdentity(record: ObservationRecord): ObservationRejectReason? {
        if (!isCode(record.component) ||
            !isCode(record.eventType) ||
            (record.reason != null && !isCode(record.reason)) ||
            (record.stage != null && !isCode(record.stage))
        ) return ObservationRejectReason.INVALID_INPUT
        textRejectReason(record.message, 2048)?.let { return it }
        val c = record.correlation
        if (listOf(c.runId, c.taskId, c.transactionId, c.actionId, c.pageIdentity, c.windowIdentity, c.traceId, c.requestId, c.parentEventId)
                .any { it != null && !isCode(it) } ||
            (c.generation != null && c.generation < 0)
        ) {
            return ObservationRejectReason.INVALID_INPUT
        }
        return null
    }

    private fun validateWaitFields(record: ObservationRecord): ObservationRejectReason? {
        val c = record.correlation
        // A source-owned wait is an ordinary fact, never an inferred failure.
        // Reuse the original transaction and request/action identities rather than
        // assigning another identity or changing the persisted event schema.
        val waitPhase = record.attributes["wait_phase"]
        if (waitPhase != null) {
            val fields = record.attributes
            val limit = fields["wait_limit_ms"]
            if (c.transactionId == null || (c.requestId == null && c.actionId == null) ||
                (limit != null && limit.toLongOrNull()?.let { it >= 0 && it.toString() == limit } != true))
                return ObservationRejectReason.INVALID_INPUT
            val valid = when (waitPhase) {
                "STARTED" -> fields["wait_object"]?.let(::isCode) == true &&
                    fields["wait_reason"]?.let(::isCode) == true && record.faultClass == null
                "CHANGED" -> (fields["wait_stage"]?.let(::isCode) == true || limit != null) &&
                    record.faultClass == null
                "PROGRESSED" -> fields["wait_stage"]?.let(::isCode) == true &&
                    limit == null && record.faultClass == null
                "ENDED" -> fields["wait_end_reason"]?.let(::isCode) == true
                else -> false
            }
            if (!valid) return ObservationRejectReason.INVALID_INPUT
        } else if (record.attributes.keys.any { it in setOf(
                "wait_object", "wait_reason", "wait_stage", "wait_limit_ms", "wait_end_reason"
            ) }) return ObservationRejectReason.INVALID_INPUT
        return null
    }

    private val json = GsonBuilder()
        .serializeNulls()
        .disableHtmlEscaping()
        .setStrictness(Strictness.STRICT)
        .create()

    internal fun encodeJson(value: Any?): String = json.toJson(value)

    private fun eventFields(event: ObservationEvent): Map<String, Any?> =
            linkedMapOf(
                "schemaVersion" to event.schemaVersion, "eventId" to event.eventId,
                "processSessionId" to event.processSessionId, "sequence" to event.sequence,
                "wallTimeMillis" to event.wallTimeMillis, "elapsedTimeNanos" to event.elapsedTimeNanos,
                "level" to event.level.name, "component" to event.component, "eventType" to event.eventType,
                "result" to event.result.name, "reason" to event.reason, "message" to event.message,
                "correlation" to encodeCorrelation(event.correlation), "stage" to event.stage,
                "attributes" to event.attributes.toSortedMap(), "exception" to event.exception?.let(::encodeException),
                "incident" to event.incident?.let(::encodeIncident), "metric" to event.metric?.let(::encodeMetric),
                "attachments" to event.attachments.map(::encodeAttachment)
            ).apply {
                event.nature?.let { put("nature", it.name) }
                event.archiveSummary?.let { summary ->
                    put("archiveSummary", mapOf("groupId" to summary.groupId,
                        "occurrenceCount" to summary.occurrenceCount, "captureFailureCount" to summary.captureFailureCount,
                        "firstWallTimeMillis" to summary.firstWallTimeMillis, "lastWallTimeMillis" to summary.lastWallTimeMillis))
                }
                event.repeat?.let { put("repeat", mapOf("count" to it.count, "firstSequence" to it.firstSequence,
                    "firstWallTimeMillis" to it.firstWallTimeMillis, "firstElapsedNanos" to it.firstElapsedNanos)) }
            }

    fun encode(event: ObservationEvent): String = encodeJson(eventFields(event))

    // JSON can escape each UTF-16 code unit as six ASCII bytes. This upper
    // bound uses the same fields as the encoder, so an ordinary accepted event
    // can defer serialization without weakening the exact 16 KiB admission limit.
    internal fun encodedSizeBound(event: ObservationEvent): Long =
        jsonSize(eventFields(event), true) { 2L + 6L * it.length }

    // Prepare producer-owned strings before the admission monitor. Use the same
    // Gson scalar encoding as the actual event, including escapes and UTF-8.
    // This local map never survives admission and is not a second event cache.
    internal fun prepareAdmissionTextSizes(event: ObservationEvent): Map<String, Long> {
        val sizes = HashMap<String, Long>()
        jsonSize(eventFields(event), false) { sizes.getOrPut(it) { encodedTextSize(it) } }
        return sizes
    }

    // The final event has its actual sequence, time, repeat and generated fields.
    // Only bounded generated scalars can be absent from the prepared source map.
    internal fun exactEncodedSize(event: ObservationEvent, textSizes: Map<String, Long>): Long =
        jsonSize(eventFields(event), false) { textSizes[it] ?: encodedTextSize(it) }

    private fun encodedTextSize(value: String): Long =
        encodeJson(value).toByteArray(StandardCharsets.UTF_8).size.toLong()

    private fun jsonSize(value: Any?, conservative: Boolean, textSize: (String) -> Long): Long = when (value) {
        null -> 4L
        is String -> textSize(value)
        is Number, is Boolean -> value.toString().length.toLong()
        is Map<*, *> -> 2L + value.entries.sumOf { (key, item) ->
            jsonSize(key, conservative, textSize) + jsonSize(item, conservative, textSize) + 2L
        } - if (!conservative && value.isNotEmpty()) 1L else 0L
        is List<*> -> 2L + value.sumOf { jsonSize(it, conservative, textSize) + 1L } -
            if (!conservative && value.isNotEmpty()) 1L else 0L
        else -> error("Unsupported observation JSON field")
    }

    fun encodeLine(event: ObservationEvent): ByteArray = (encode(event) + "\n").toByteArray(StandardCharsets.UTF_8)

    fun decode(line: String): ObservationEvent {
        require(line.toByteArray(StandardCharsets.UTF_8).size <= MAX_EVENT_BYTES)
        val root = JsonReader(StringReader(line)).use { reader ->
            reader.strictness = Strictness.STRICT
            val value = readValue(reader, 0)
            require(reader.peek() == JsonToken.END_DOCUMENT) { "trailing JSON" }
            value as? Map<*, *> ?: error("event is not an object")
        }
        val version = root.int("schemaVersion")
        require(version == 1 || version == SCHEMA_VERSION) { "unsupported schema version" }
        val keys = if (version == 1) EVENT_KEYS else EVENT_KEYS + "nature"
        val optionalKeys = if (version == 1) setOf("repeat") else setOf("repeat", "archiveSummary")
        require(root.keys.containsAll(keys) && root.keys.all { it in keys || it in optionalKeys }) {
            "event fields do not match schema"
        }
        val c = root.obj("correlation")
        val attributes = root.obj("attributes").entries.associate { (key, value) ->
            (key as? String ?: error("attribute key is not text")) to (value as? String ?: error("attribute is not text"))
        }
        val exception = root.optionalObj("exception")?.let { map ->
            ObservationException(
                map.string("type"), map.string("errorCode"), ObservationFailureClass.valueOf(map.string("failureClass")),
                map.string("stage"), map.optionalString("causeType"),
                map.array("frames").map {
                    it as? String ?: error("frame is not text")
                }
            )
        }
        val incident = root.optionalObj("incident")?.let { map ->
            ObservationIncident(
                map.string("incidentId"), map.string("signature"),
                ObservationFailureClass.valueOf(map.string("failureClass")), map.string("stage"),
                ObservationIncidentState.valueOf(map.string("state")), map.int("occurrenceCount"),
                map.optionalLong("firstSequence"), map.optionalLong("lastSequence"),
                map.array("evidenceEventIds").map { it as? String ?: error("evidence id is not text") },
                ObservationCaptureState.valueOf(map.string("captureState")), map.optionalString("finishReason"),
                map.optionalString("missingReason"), map.optionalLong("firstWallTimeMillis")
            )
        }
        val metric = root.optionalObj("metric")?.let { map ->
            ObservationMetric(map.string("name"), map.number("value"), map.string("unit"))
        }
        val attachments = root.array("attachments").map { raw ->
            val map = raw as? Map<*, *> ?: error("attachment is not an object")
            ObservationAttachment(
                map.string("attachmentId"), map.string("name"), map.string("mediaType"),
                map.long("sizeBytes"), map.optionalString("sha256"), AttachmentAvailability.valueOf(map.string("availability")),
                map.optionalString("missingReason"), map.optionalString("path")
            )
        }
        val repeat = if ("repeat" in root) root.obj("repeat").let { map ->
            require(map.keys == setOf("count", "firstSequence", "firstWallTimeMillis", "firstElapsedNanos"))
            ObservationRepeat(map.int("count"), map.long("firstSequence"), map.long("firstWallTimeMillis"), map.long("firstElapsedNanos"))
        } else null
        val archiveSummary = if ("archiveSummary" in root) root.obj("archiveSummary").let { map ->
            require(map.keys == setOf("groupId", "occurrenceCount", "captureFailureCount", "firstWallTimeMillis", "lastWallTimeMillis"))
            ObservationArchiveSummary(map.string("groupId"), map.long("occurrenceCount"), map.long("captureFailureCount"),
                map.long("firstWallTimeMillis"), map.long("lastWallTimeMillis")).also { summary ->
                require(lowerHash.matches(summary.groupId) && summary.occurrenceCount > 0 &&
                    summary.captureFailureCount in 0..summary.occurrenceCount &&
                    summary.firstWallTimeMillis >= 0 && summary.lastWallTimeMillis >= 0)
            }
        } else null
        return ObservationEvent(
            root.int("schemaVersion"), root.string("eventId"), root.string("processSessionId"), root.long("sequence"),
            root.long("wallTimeMillis"), root.long("elapsedTimeNanos"), ObservationLevel.valueOf(root.string("level")),
            root.string("component"), root.string("eventType"), ObservationResult.valueOf(root.string("result")),
            root.optionalString("reason"), root.string("message"),
            ObservationCorrelation(
                c.optionalString("runId"), c.optionalString("taskId"), c.optionalString("transactionId"), c.optionalString("actionId"),
                c.optionalString("pageIdentity"), c.optionalString("windowIdentity"), c.optionalLong("generation"),
                c.optionalString("traceId"), c.optionalString("requestId"), c.optionalString("parentEventId")
            ),
            root.optionalString("stage"), attributes, exception, incident, metric, attachments, repeat,
            if (version == 1) null else ObservationNature.valueOf(root.string("nature")), archiveSummary
        ).also { event ->
            if (archiveSummary != null) require(event.nature in setOf(ObservationNature.UNKNOWN, ObservationNature.ANOMALY) ||
                event.eventType == "PAGE_PREPRESERVED_SCENE")
            repeat?.let {
                require(it.count in 2..1_000_000 && it.firstSequence > 0 &&
                    event.sequence - it.firstSequence + 1 == it.count.toLong() &&
                    it.firstWallTimeMillis >= 0 && it.firstElapsedNanos in 0..event.elapsedTimeNanos)
            }
            require(event.sequence > 0 && isCode(event.eventId) && isCode(event.processSessionId))
            require(validate(event.asRecord()) == null) { "event contains invalid fields" }
        }
    }

    private fun encodeCorrelation(c: ObservationCorrelation) =
        linkedMapOf(
            "runId" to c.runId, "taskId" to c.taskId, "transactionId" to c.transactionId, "actionId" to c.actionId,
            "pageIdentity" to c.pageIdentity, "windowIdentity" to c.windowIdentity, "generation" to c.generation,
            "traceId" to c.traceId, "requestId" to c.requestId, "parentEventId" to c.parentEventId
        )

    private fun encodeException(e: ObservationException) =
        linkedMapOf(
            "type" to e.type, "errorCode" to e.errorCode, "failureClass" to e.failureClass.name,
            "stage" to e.stage, "causeType" to e.causeType, "frames" to e.frames
        )

    private fun encodeIncident(i: ObservationIncident) =
        linkedMapOf(
            "incidentId" to i.incidentId, "signature" to i.signature, "failureClass" to i.failureClass.name,
            "stage" to i.stage, "state" to i.state.name, "occurrenceCount" to i.occurrenceCount,
            "firstSequence" to i.firstSequence, "lastSequence" to i.lastSequence, "evidenceEventIds" to i.evidenceEventIds,
            "captureState" to i.captureState.name, "finishReason" to i.finishReason, "missingReason" to i.missingReason,
            "firstWallTimeMillis" to i.firstWallTimeMillis
        )

    private fun encodeMetric(m: ObservationMetric) = linkedMapOf("name" to m.name, "value" to m.value, "unit" to m.unit)

    private fun encodeAttachment(a: ObservationAttachment) =
        linkedMapOf(
            "attachmentId" to a.attachmentId, "name" to a.name, "mediaType" to a.mediaType, "sizeBytes" to a.sizeBytes,
            "sha256" to a.sha256, "availability" to a.availability.name, "missingReason" to a.missingReason
        ).apply { a.path?.let { put("path", it) } }

    private fun isCode(value: String) = value.length <= 96 && code.matches(value) && !secret.containsMatchIn(value)

    private fun isMediaType(value: String) = value.length <= 96 && mediaType.matches(value)

    private val phone = Regex("(?<![A-Za-z0-9])(?:\\+?[0-9][0-9 ()-]{7,}[0-9])(?![A-Za-z0-9])")

    /** Fault attachment only: reuse the existing sensitive-pattern boundary, without the
     * ordinary log field length limit. Password/editable node values never reach it. */
    internal fun diagnosticNodeText(value: String?): String? =
        value?.let { if (textRejectReason(it, 4096) == null) it else "[REDACTED]" }

    private fun safeText(value: String, max: Int) = textRejectReason(value, max) == null

    private fun textRejectReason(value: String, max: Int): ObservationRejectReason? = when {
        value.length > max || control.containsMatchIn(value) -> ObservationRejectReason.INVALID_INPUT
        secret.containsMatchIn(value) || phone.containsMatchIn(value) -> ObservationRejectReason.SENSITIVE_INPUT
        else -> null
    }

    private val EVENT_KEYS = setOf(
        "schemaVersion", "eventId", "processSessionId", "sequence", "wallTimeMillis", "elapsedTimeNanos",
        "level", "component", "eventType", "result", "reason", "message", "correlation", "stage", "attributes",
        "exception", "incident", "metric", "attachments"
    )

    private fun ObservationEvent.asRecord() =
        ObservationRecord(
            level, component, eventType, result, reason, message, correlation,
            stage, attributes, exception, incident, metric, attachments
        )

    private fun Map<*, *>.string(key: String) = this[key] as? String ?: error("$key is not text")

    private fun Map<*, *>.optionalString(key: String) =
        when (val value = this[key]) {
            null -> null
            is String -> value
            else -> error("$key is not optional text")
        }

    private fun Map<*, *>.long(key: String) = this[key] as? Long ?: error("$key is not an integer")

    private fun Map<*, *>.optionalLong(key: String) = this[key]?.let { it as? Long ?: error("$key is not an integer") }

    private fun Map<*, *>.int(key: String) = long(key).also { require(it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) }.toInt()

    private fun Map<*, *>.number(key: String) = (this[key] as? Number)?.toDouble() ?: error("$key is not a number")

    private fun Map<*, *>.obj(key: String) = this[key] as? Map<*, *> ?: error("$key is not an object")

    private fun Map<*, *>.optionalObj(key: String) =
        when (val value = this[key]) {
            null -> null
            is Map<*, *> -> value
            else -> error("$key is not an optional object")
        }

    private fun Map<*, *>.array(key: String) = this[key] as? List<*> ?: error("$key is not an array")

    // Gson owns JSON grammar, escapes and tokenization. The event contract owns duplicate keys,
    // exact integer types and bounded nesting (the schema itself is shallow).
    private fun readValue(
        reader: JsonReader,
        depth: Int
    ): Any? {
        require(depth <= 8) { "JSON nesting limit" }
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> linkedMapOf<String, Any?>().apply {
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    require(!containsKey(key)) { "duplicate JSON key" }
                    put(key, readValue(reader, depth + 1))
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> buildList<Any?> {
                reader.beginArray()
                while (reader.hasNext()) add(readValue(reader, depth + 1))
                reader.endArray()
            }
            JsonToken.STRING -> reader.nextString()
            JsonToken.NUMBER -> reader.nextString().let { raw ->
                if (raw.any { it == '.' || it == 'e' || it == 'E' }) BigDecimal(raw) else raw.toLong()
            }
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> {
                reader.nextNull();
                null
            }
            else -> error("unexpected JSON token")
        }
    }
}
