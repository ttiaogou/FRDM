package com.freedom.observation.event

import com.freedom.observation.api.ObservationRejectReason
import java.nio.charset.StandardCharsets

internal object ObservationCodec {
    const val SCHEMA_VERSION = 1
    const val MAX_EVENT_BYTES = 16 * 1024
    private const val MAX_ATTRIBUTES = 16
    private const val MAX_ATTACHMENTS = 8
    private const val MAX_ATTACHMENT_BYTES = 2L * 1024 * 1024
    private val code = Regex("[A-Za-z0-9][A-Za-z0-9_.:/-]{0,95}")
    private val fieldKey = Regex("[a-z][a-z0-9_]{0,47}")
    private val forbiddenFieldParts = setOf("password", "passwd", "token", "secret", "credential", "body", "phone", "email", "contact", "account", "username", "raw", "api_key")
    private val secret = Regex("(?i)(?:\\b(?:password|passwd|token|secret|api[_ -]?key|authorization|bearer)\\b\\s*[:=]\\s*\\S+|\\bsk-[A-Za-z0-9_-]{12,}\\b|\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b)")
    private val control = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]")

    fun validate(record: ObservationRecord, submitting: Boolean = false): ObservationRejectReason? {
        if (submitting && ((record.message.isNotEmpty() || record.attributes.isNotEmpty() || record.attachments.isNotEmpty() || record.attachmentContents.isNotEmpty()) && !record.nonSensitiveContentConfirmed))
            return ObservationRejectReason.SENSITIVE_INPUT
        if (submitting && record.attributes.keys.any { it.startsWith("obs_cycle_") }) return ObservationRejectReason.INVALID_INPUT
        if (submitting && record.attributes.keys.any { key -> key in forbiddenFieldParts || key.split('_').any { it in forbiddenFieldParts } })
            return ObservationRejectReason.SENSITIVE_INPUT
        record.cycle?.let {
            if (!isCode(it.kind) || !isCode(it.id) || record.attributes.size > MAX_ATTRIBUTES - 5 ||
                (it.phase == ObservationCyclePhase.COMPLETE && record.result != ObservationResult.SUCCESS)) return ObservationRejectReason.INVALID_INPUT
        }
        if (submitting && record.incident != null) return ObservationRejectReason.INVALID_INPUT // generated snapshots are observation-owned
        if ((record.incidentEndId == null) != (record.incidentEndReason == null) ||
            record.incidentEndId?.let { !isCode(it) } == true || record.incidentEndReason?.let { !isCode(it) } == true ||
            (record.incidentEndId != null && record.exception != null)) return ObservationRejectReason.INVALID_INPUT
        if (!isCode(record.component) || !isCode(record.eventType) ||
            (record.reason != null && !isCode(record.reason)) ||
            (record.stage != null && !isCode(record.stage))) return ObservationRejectReason.INVALID_INPUT
        if (!safeText(record.message, 2048)) return textRejectReason(record.message, 2048)
        val c = record.correlation
        if (listOf(c.runId, c.taskId, c.transactionId, c.actionId, c.pageIdentity, c.windowIdentity, c.traceId, c.requestId, c.parentEventId)
                .any { it != null && !isCode(it) } || (c.generation != null && c.generation < 0)) {
            return ObservationRejectReason.INVALID_INPUT
        }
        if (record.attributes.size > MAX_ATTRIBUTES || record.attributes.any { (key, value) ->
                !fieldKey.matches(key) || !safeText(value, 128)
            }) return if (record.attributes.values.any { secret.containsMatchIn(it) || phone.containsMatchIn(it) })
            ObservationRejectReason.SENSITIVE_INPUT else ObservationRejectReason.INVALID_INPUT
        record.exception?.let { e ->
            if (!isCode(e.type) || !isCode(e.errorCode) || !isCode(e.stage) ||
                (e.causeType != null && !isCode(e.causeType)) || e.frames.size > 32 ||
                e.frames.any { !safeText(it, 192) || it.contains('/') || it.contains('\\') }) {
                return ObservationRejectReason.INVALID_INPUT
            }
        }
        record.incident?.let { i ->
            if (!isCode(i.incidentId) || !Regex("[a-f0-9]{64}").matches(i.signature) || !isCode(i.stage) ||
                i.occurrenceCount !in 1..1_000_000 || i.evidenceEventIds.size > 32 ||
                i.evidenceEventIds.any { !isCode(it) } ||
                (i.firstSequence != null && i.firstSequence <= 0) ||
                (i.lastSequence != null && i.lastSequence <= 0) ||
                (i.finishReason != null && !isCode(i.finishReason)) ||
                (i.missingReason != null && !isCode(i.missingReason))) return ObservationRejectReason.INVALID_INPUT
        }
        record.metric?.let { m ->
            if (!isCode(m.name) || !isCode(m.unit) || !m.value.isFinite()) return ObservationRejectReason.INVALID_INPUT
        }
        if (record.attachments.size > MAX_ATTACHMENTS || record.attachments.any { a ->
                !isCode(a.attachmentId) || !safeText(a.name, 128) || a.name.isBlank() ||
                    a.name.contains('/') || a.name.contains('\\') || a.name == "." || a.name == ".." ||
                    !isMediaType(a.mediaType) || a.sizeBytes < 0 || a.sizeBytes > MAX_ATTACHMENT_BYTES ||
                    (a.sha256 != null && !Regex("[a-fA-F0-9]{64}").matches(a.sha256)) ||
                    (a.availability == AttachmentAvailability.AVAILABLE && a.sha256 == null) ||
                    (a.availability != AttachmentAvailability.AVAILABLE && (a.missingReason == null || !isCode(a.missingReason)))
            }) return ObservationRejectReason.INVALID_INPUT
        if (submitting) {
            if (record.attachments.map { it.attachmentId }.distinct().size != record.attachments.size ||
                record.attachmentContents.size > MAX_ATTACHMENTS ||
                record.attachmentContents.values.sumOf { it.size.toLong() } > MAX_ATTACHMENT_BYTES ||
                record.attachmentContents.any { (id, bytes) ->
                    record.attachments.none { it.attachmentId == id && it.availability == AttachmentAvailability.AVAILABLE && it.sizeBytes == bytes.size.toLong() }
                } || record.attachments.any { it.availability == AttachmentAvailability.AVAILABLE && it.attachmentId !in record.attachmentContents })
                return ObservationRejectReason.INVALID_INPUT
            // Reject unstructured attachment payloads unless their source explicitly confirms non-sensitive content.
            // Raw text supplied as a file must still pass the common secret/control screening.
            if (record.attachments.any { a ->
                    val bytes = record.attachmentContents[a.attachmentId]
                    bytes != null && a.mediaType.startsWith("text/") &&
                        (bytes.size > 64 * 1024 || !safeText(String(bytes, Charsets.UTF_8), 64 * 1024))
                }) return ObservationRejectReason.SENSITIVE_INPUT
        }
        return null
    }

    fun encode(event: ObservationEvent): String {
        val fields = linkedMapOf<String, String>()
        fields["schemaVersion"] = event.schemaVersion.toString()
        fields["eventId"] = quote(event.eventId)
        fields["processSessionId"] = quote(event.processSessionId)
        fields["sequence"] = event.sequence.toString()
        fields["wallTimeMillis"] = event.wallTimeMillis.toString()
        fields["elapsedTimeNanos"] = event.elapsedTimeNanos.toString()
        fields["level"] = quote(event.level.name)
        fields["component"] = quote(event.component)
        fields["eventType"] = quote(event.eventType)
        fields["result"] = quote(event.result.name)
        fields["reason"] = nullable(event.reason)
        fields["message"] = quote(event.message)
        fields["correlation"] = encodeCorrelation(event.correlation)
        fields["stage"] = nullable(event.stage)
        fields["attributes"] = event.attributes.toSortedMap().entries.joinToString(prefix = "{", postfix = "}") {
            "${quote(it.key)}:${quote(it.value)}"
        }
        fields["exception"] = event.exception?.let(::encodeException) ?: "null"
        fields["incident"] = event.incident?.let(::encodeIncident) ?: "null"
        fields["metric"] = event.metric?.let(::encodeMetric) ?: "null"
        fields["attachments"] = event.attachments.joinToString(prefix = "[", postfix = "]", transform = ::encodeAttachment)
        return fields.entries.joinToString(prefix = "{", postfix = "}") { "${quote(it.key)}:${it.value}" }
    }

    fun decode(line: String): ObservationEvent {
        require(line.toByteArray(StandardCharsets.UTF_8).size <= MAX_EVENT_BYTES)
        val root = JsonParser(line).parse() as? Map<*, *> ?: error("event is not an object")
        require(root.keys == EVENT_KEYS) { "event fields do not match schema" }
        require(root.int("schemaVersion") == SCHEMA_VERSION) { "unsupported schema version" }
        val c = root.obj("correlation")
        val attributes = root.obj("attributes").entries.associate { (key, value) ->
            (key as? String ?: error("attribute key is not text")) to (value as? String ?: error("attribute is not text"))
        }
        val exception = root.optionalObj("exception")?.let { map ->
            ObservationException(
                map.string("type"), map.string("errorCode"), ObservationFailureClass.valueOf(map.string("failureClass")),
                map.string("stage"), map.optionalString("causeType"), map.array("frames").map { it as? String ?: error("frame is not text") }
            )
        }
        val incident = root.optionalObj("incident")?.let { map ->
            ObservationIncident(map.string("incidentId"), map.string("signature"),
                ObservationFailureClass.valueOf(map.string("failureClass")), map.string("stage"),
                ObservationIncidentState.valueOf(map.string("state")), map.int("occurrenceCount"),
                map.optionalLong("firstSequence"), map.optionalLong("lastSequence"),
                map.array("evidenceEventIds").map { it as? String ?: error("evidence id is not text") },
                ObservationCaptureState.valueOf(map.string("captureState")), map.optionalString("finishReason"),
                map.optionalString("missingReason"))
        }
        val metric = root.optionalObj("metric")?.let { map ->
            ObservationMetric(map.string("name"), map.number("value"), map.string("unit"))
        }
        val attachments = root.array("attachments").map { raw ->
            val map = raw as? Map<*, *> ?: error("attachment is not an object")
            ObservationAttachment(map.string("attachmentId"), map.string("name"), map.string("mediaType"),
                map.long("sizeBytes"), map.optionalString("sha256"), AttachmentAvailability.valueOf(map.string("availability")),
                map.optionalString("missingReason"))
        }
        return ObservationEvent(
            root.int("schemaVersion"), root.string("eventId"), root.string("processSessionId"), root.long("sequence"),
            root.long("wallTimeMillis"), root.long("elapsedTimeNanos"), ObservationLevel.valueOf(root.string("level")),
            root.string("component"), root.string("eventType"), ObservationResult.valueOf(root.string("result")),
            root.optionalString("reason"), root.string("message"), ObservationCorrelation(
                c.optionalString("runId"), c.optionalString("taskId"), c.optionalString("transactionId"), c.optionalString("actionId"),
                c.optionalString("pageIdentity"), c.optionalString("windowIdentity"), c.optionalLong("generation"),
                c.optionalString("traceId"), c.optionalString("requestId"), c.optionalString("parentEventId")
            ), root.optionalString("stage"), attributes, exception, incident, metric, attachments
        ).also { event ->
            require(event.sequence > 0 && isCode(event.eventId) && isCode(event.processSessionId))
            require(validate(event.asRecord()) == null) { "event contains invalid fields" }
        }
    }

    private fun encodeCorrelation(c: ObservationCorrelation) = linkedMapOf(
        "runId" to nullable(c.runId), "taskId" to nullable(c.taskId), "transactionId" to nullable(c.transactionId),
        "actionId" to nullable(c.actionId), "pageIdentity" to nullable(c.pageIdentity), "windowIdentity" to nullable(c.windowIdentity),
        "generation" to (c.generation?.toString() ?: "null"), "traceId" to nullable(c.traceId),
        "requestId" to nullable(c.requestId), "parentEventId" to nullable(c.parentEventId)
    ).entries.joinToString(prefix = "{", postfix = "}") { "${quote(it.key)}:${it.value}" }

    private fun encodeException(e: ObservationException) = "{" + listOf(
        "type" to quote(e.type), "errorCode" to quote(e.errorCode), "failureClass" to quote(e.failureClass.name),
        "stage" to quote(e.stage), "causeType" to nullable(e.causeType),
        "frames" to e.frames.joinToString(prefix = "[", postfix = "]", transform = ::quote)
    ).joinToString(",") { "${quote(it.first)}:${it.second}" } + "}"

    private fun encodeIncident(i: ObservationIncident) = "{" + listOf(
        "incidentId" to quote(i.incidentId), "signature" to quote(i.signature),
        "failureClass" to quote(i.failureClass.name), "stage" to quote(i.stage),
        "state" to quote(i.state.name), "occurrenceCount" to i.occurrenceCount.toString(),
        "firstSequence" to (i.firstSequence?.toString() ?: "null"),
        "lastSequence" to (i.lastSequence?.toString() ?: "null"),
        "evidenceEventIds" to i.evidenceEventIds.joinToString(prefix = "[", postfix = "]", transform = ::quote),
        "captureState" to quote(i.captureState.name), "finishReason" to nullable(i.finishReason),
        "missingReason" to nullable(i.missingReason)
    ).joinToString(",") { "${quote(it.first)}:${it.second}" } + "}"

    private fun encodeMetric(m: ObservationMetric) = "{" + listOf(
        "name" to quote(m.name), "value" to m.value.toString(), "unit" to quote(m.unit)
    ).joinToString(",") { "${quote(it.first)}:${it.second}" } + "}"

    private fun encodeAttachment(a: ObservationAttachment) = "{" + listOf(
        "attachmentId" to quote(a.attachmentId), "name" to quote(a.name), "mediaType" to quote(a.mediaType),
        "sizeBytes" to a.sizeBytes.toString(), "sha256" to nullable(a.sha256), "availability" to quote(a.availability.name),
        "missingReason" to nullable(a.missingReason)
    ).joinToString(",") { "${quote(it.first)}:${it.second}" } + "}"

    private fun quote(value: String): String = buildString(value.length + 2) {
        append('"')
        value.forEach { char ->
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }

    private fun nullable(value: String?) = value?.let(::quote) ?: "null"
    private fun isCode(value: String) = value.length <= 96 && code.matches(value) && !secret.containsMatchIn(value)
    private fun isMediaType(value: String) = value.length <= 96 && Regex("[a-z0-9.+-]+/[a-z0-9.+-]+").matches(value)
    private val phone = Regex("(?<![A-Za-z0-9])(?:\\+?[0-9][0-9 ()-]{7,}[0-9])(?![A-Za-z0-9])")
    private fun safeText(value: String, max: Int) = value.length <= max && !control.containsMatchIn(value) && !secret.containsMatchIn(value) && !phone.containsMatchIn(value)
    private fun textRejectReason(value: String, max: Int) = if (value.length <= max && !control.containsMatchIn(value) && (secret.containsMatchIn(value) || phone.containsMatchIn(value)))
        ObservationRejectReason.SENSITIVE_INPUT else ObservationRejectReason.INVALID_INPUT

    private val EVENT_KEYS = setOf("schemaVersion", "eventId", "processSessionId", "sequence", "wallTimeMillis", "elapsedTimeNanos",
        "level", "component", "eventType", "result", "reason", "message", "correlation", "stage", "attributes",
        "exception", "incident", "metric", "attachments")

    private fun ObservationEvent.asRecord() = ObservationRecord(level, component, eventType, result, reason, message, correlation,
        stage, attributes, exception, incident, metric, attachments)

    private fun Map<*, *>.string(key: String) = this[key] as? String ?: error("$key is not text")
    private fun Map<*, *>.optionalString(key: String) = when (val value = this[key]) {
        null -> null
        is String -> value
        else -> error("$key is not optional text")
    }
    private fun Map<*, *>.long(key: String) = (this[key] as? Number)?.toLong() ?: error("$key is not an integer")
    private fun Map<*, *>.optionalLong(key: String) = this[key]?.let { (it as? Number)?.toLong() ?: error("$key is not an integer") }
    private fun Map<*, *>.int(key: String) = long(key).toInt()
    private fun Map<*, *>.number(key: String) = (this[key] as? Number)?.toDouble() ?: error("$key is not a number")
    private fun Map<*, *>.obj(key: String) = this[key] as? Map<*, *> ?: error("$key is not an object")
    private fun Map<*, *>.optionalObj(key: String) = when (val value = this[key]) {
        null -> null
        is Map<*, *> -> value
        else -> error("$key is not an optional object")
    }
    private fun Map<*, *>.array(key: String) = this[key] as? List<*> ?: error("$key is not an array")

    private class JsonParser(private val source: String) {
        private var index = 0
        fun parse(): Any? {
            val value = value()
            whitespace()
            require(index == source.length) { "trailing JSON" }
            return value
        }
        private fun value(): Any? {
            whitespace()
            require(index < source.length) { "unexpected end of JSON" }
            return when (source[index]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                '-', in '0'..'9' -> number()
                else -> error("unexpected JSON token")
            }
        }
        private fun obj(): Map<String, Any?> {
            index++
            whitespace()
            val result = linkedMapOf<String, Any?>()
            if (take('}')) return result
            while (true) {
                whitespace(); require(source.getOrNull(index) == '"') { "object key expected" }
                val key = string()
                require(!result.containsKey(key)) { "duplicate JSON key" }
                whitespace(); require(take(':')) { "colon expected" }
                result[key] = value()
                whitespace()
                if (take('}')) return result
                require(take(',')) { "comma expected" }
            }
        }
        private fun array(): List<Any?> {
            index++
            whitespace()
            val result = ArrayList<Any?>()
            if (take(']')) return result
            while (true) {
                result.add(value())
                whitespace()
                if (take(']')) return result
                require(take(',')) { "comma expected" }
            }
        }
        private fun string(): String {
            require(take('"'))
            val out = StringBuilder()
            while (index < source.length) {
                val char = source[index++]
                when (char) {
                    '"' -> return out.toString()
                    '\\' -> {
                        require(index < source.length) { "bad escape" }
                        when (val escaped = source[index++]) {
                            '"', '\\', '/' -> out.append(escaped)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                require(index + 4 <= source.length) { "bad unicode escape" }
                                out.append(source.substring(index, index + 4).toInt(16).toChar())
                                index += 4
                            }
                            else -> error("bad escape")
                        }
                    }
                    else -> { require(char.code >= 0x20); out.append(char) }
                }
            }
            error("unterminated string")
        }
        private fun number(): Number {
            val start = index
            if (source[index] == '-') index++
            while (source.getOrNull(index)?.isDigit() == true) index++
            var decimal = false
            if (source.getOrNull(index) == '.') { decimal = true; index++; while (source.getOrNull(index)?.isDigit() == true) index++ }
            if (source.getOrNull(index) == 'e' || source.getOrNull(index) == 'E') {
                decimal = true; index++
                if (source.getOrNull(index) == '+' || source.getOrNull(index) == '-') index++
                while (source.getOrNull(index)?.isDigit() == true) index++
            }
            val text = source.substring(start, index)
            return if (decimal) text.toDouble() else text.toLong()
        }
        private fun <T> literal(text: String, result: T): T {
            require(source.startsWith(text, index)) { "invalid literal" }
            index += text.length
            return result
        }
        private fun take(char: Char): Boolean {
            if (source.getOrNull(index) != char) return false
            index++
            return true
        }
        private fun whitespace() { while (source.getOrNull(index)?.isWhitespace() == true) index++ }
    }
}
