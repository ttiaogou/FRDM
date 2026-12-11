package com.freedom.observation.event

import com.freedom.observation.api.ObservationFaultBounds
import java.security.MessageDigest

enum class ObservationLevel { DEBUG, INFO, WARN, ERROR, FATAL }

enum class ObservationResult { SUCCESS, FAILURE, CANCELLED, UNKNOWN }

/** Event nature is distinct from severity, operation outcome and failure detail. */
enum class ObservationNature { NORMAL, UNKNOWN, ANOMALY, FAULT }

enum class ObservationFailureClass { NONE, CANCELLED, TRANSIENT, PERMANENT, UNKNOWN, SEVERE, CRASH }

enum class AttachmentAvailability { AVAILABLE, NOT_AVAILABLE, NOT_AUTHORIZED, REJECTED, CORRUPT }

data class ObservationCorrelation(
    val runId: String? = null,
    val taskId: String? = null,
    val transactionId: String? = null,
    val actionId: String? = null,
    val pageIdentity: String? = null,
    val windowIdentity: String? = null,
    val generation: Long? = null,
    val traceId: String? = null,
    val requestId: String? = null,
    val parentEventId: String? = null
)

data class ObservationException(
    val type: String,
    val errorCode: String,
    val failureClass: ObservationFailureClass,
    val stage: String,
    val causeType: String? = null,
    val frames: List<String> = emptyList()
) {
    companion object {
        /** Captures only stable class/method facts; throwable messages and source paths are omitted. */
        fun capture(
            error: Throwable,
            stage: String,
            uncaught: Boolean = false,
            failureClass: ObservationFailureClass = ObservationFailureClass.UNKNOWN
        ): ObservationException {
            fun code(value: String) = value.replace(Regex("[^A-Za-z0-9_.:/-]"), "_").take(96).ifBlank { "unknown" }
            val simple = error.javaClass.simpleName.ifBlank { "UnknownException" }
            // Record the actual type; classification belongs to the source.
            val failure = if (uncaught) ObservationFailureClass.CRASH else failureClass
            return ObservationException(
                code(error.javaClass.name), code(simple), failure, code(stage),
                error.cause
                    ?.javaClass
                    ?.name
                    ?.let(::code),
                error.stackTrace.take(32).map { code("${it.className}.${it.methodName}") }
            )
        }

        fun stableSignature(exception: ObservationException): String {
            val source = listOf(exception.type, exception.errorCode, exception.failureClass.name, exception.stage)
                .joinToString("|")
                .toByteArray(Charsets.UTF_8)
            return MessageDigest.getInstance("SHA-256").digest(source).joinToString("") { "%02x".format(it) }
        }
    }
}

enum class ObservationIncidentState { OPEN, ENDED, INTERRUPTED }

enum class ObservationCaptureState { COMPLETE, PARTIAL, NOT_AVAILABLE }

data class ObservationIncident(
    val incidentId: String,
    val signature: String,
    val failureClass: ObservationFailureClass,
    val stage: String,
    val state: ObservationIncidentState = ObservationIncidentState.OPEN,
    val occurrenceCount: Int = 1,
    val firstSequence: Long? = null,
    val lastSequence: Long? = null,
    val evidenceEventIds: List<String> = emptyList(),
    val captureState: ObservationCaptureState = ObservationCaptureState.NOT_AVAILABLE,
    val finishReason: String? = null,
    val missingReason: String? = null,
    val firstWallTimeMillis: Long? = null
)

data class ObservationMetric(
    val name: String,
    val value: Double,
    val unit: String
)

data class ObservationAttachment(
    val attachmentId: String,
    val name: String,
    val mediaType: String,
    val sizeBytes: Long,
    val sha256: String? = null,
    val availability: AttachmentAvailability,
    val missingReason: String? = null,
    val path: String? = null
)

/** An explicitly out-of-scope attachment is not a failed capture or retained payload. */
internal fun ObservationAttachment.requiresEvidenceRetention() =
    availability != AttachmentAvailability.NOT_AVAILABLE || missingReason != "NOT_IN_SCOPE"

enum class ObservationCyclePhase { START, STEP, COMPLETE, ABORT, DEFERRED }

/** An explicit producer-confirmed retention boundary, not a business state machine. */
data class ObservationCycle(
    val kind: String,
    val id: String,
    val phase: ObservationCyclePhase
)

/** Caller-supplied facts only. Free text is a short, non-sensitive diagnostic summary. */
data class ObservationRecord(
    val level: ObservationLevel,
    val component: String,
    val eventType: String,
    val result: ObservationResult,
    val reason: String? = null,
    val message: String = "",
    val correlation: ObservationCorrelation = ObservationCorrelation(),
    val stage: String? = null,
    val attributes: Map<String, String> = emptyMap(),
    val exception: ObservationException? = null,
    val incident: ObservationIncident? = null,
    val metric: ObservationMetric? = null,
    val attachments: List<ObservationAttachment> = emptyList(),
    val incidentEndId: String? = null,
    val incidentEndReason: String? = null,
    val nonSensitiveContentConfirmed: Boolean = false,
    val attachmentContents: Map<String, ByteArray> = emptyMap(),
    val cycle: ObservationCycle? = null,
    /** Non-null is a source-owned fault declaration; UNKNOWN is a reported fault with unknown classification. */
    val faultClass: ObservationFailureClass? = null,
    /** Source classification for a non-fault fact; never declares a fault. */
    val nonFaultNature: ObservationNature? = null
) {
    // The explicit source fault declaration is the only authority for FAULT.
    // Existing source-owned problem and unknown facts supply the initial non-fault mapping.
    val nature: ObservationNature
        get() = when {
            faultClass != null -> ObservationNature.FAULT
            nonFaultNature != null -> nonFaultNature
            eventType == "UNKNOWN_EVENT" -> ObservationNature.UNKNOWN
            eventType == "PAGE_ISSUE" -> ObservationNature.ANOMALY
            else -> ObservationNature.NORMAL
        }

    /** Convert only a producer-supplied immutable root identity; no lookup of the currently running task. */
    fun inRound(scope: String?): ObservationRecord {
        val parts = scope?.split('/') ?: return this
        if (parts.size !in 3..4 || !parts[0].matches(Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,95}")) ||
            !parts[2].matches(Regex("[a-f0-9]{64}"))) return this
        val leaf = parts.getOrNull(3)
        if (leaf != null && (!leaf.matches(Regex("[a-f0-9]{64}")) ||
                (correlation.transactionId != null && correlation.transactionId != leaf))) return this
        val generation = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return this
        if (correlation.generation != null && correlation.generation != generation) return this
        return copy(
            correlation = correlation.copy(runId = "run-$generation", generation = generation,
                taskId = parts[2], transactionId = leaf ?: correlation.transactionId,
                traceId = correlation.traceId ?: correlation.taskId?.takeIf { it != parts[2] }),
            cycle = ObservationCycle(parts[0], parts[2], ObservationCyclePhase.STEP)
        )
    }

    companion object {
        fun diagnosticKey(label: String) =
            label.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase(java.util.Locale.ROOT)

        /** Split only at the existing event attribute boundary; every group retains the same origin. */
        fun groupedObservationFields(record: ObservationRecord, fields: List<Pair<String, String>>): List<ObservationRecord> {
            val limit = if (record.cycle == null) 16 else 11
            if (record.attributes.size + fields.size <= limit)
                return listOf(record.copy(attributes = record.attributes + fields.toMap()))
            val base = if (record.attributes.size <= limit - 2) record.attributes else
                record.attributes.filterKeys { it in setOf("provider", "attempt", "ocr_result", "phase", "failure_kind") }
            val remaining = (record.attributes - base.keys).toList() + fields
            return remaining.chunked(minOf(8, limit - base.size - 1)).mapIndexed { index, group ->
                record.copy(attributes = base + ("metric_group" to (index + 1).toString()) + group.toMap(),
                    faultClass = record.faultClass.takeIf { index == 0 },
                    nonFaultNature = if (index == 0) record.nonFaultNature else ObservationNature.NORMAL,
                    metric = record.metric.takeIf { index == 0 })
            }
        }

        /** Project the original OCR host facts without importing OCR or looking up a live owner. */
        fun fromOcr(
            code: String,
            requestId: String?,
            attempt: Int?,
            phase: String?,
            sourceResult: String,
            failureKind: String?,
            elapsedMs: Long?,
            correlationId: String?,
            sourceLevel: String,
            receivedRecords: Int?,
            droppedRecords: Int?,
            previousState: String?,
            stateSequence: Long?,
            pluginRequestOffsetMs: Long?,
            hostFacts: Map<String, String>,
            diagnosticScope: String?,
            faultConfirmed: Boolean,
            waitLimitMs: Long?,
            performanceFields: Map<String, String>,
        ): List<ObservationRecord> {
            val result = when (sourceResult) {
                "SUCCESS", "EMPTY", "EMPTY_RESULT" -> ObservationResult.SUCCESS
                "CANCELLED", "INVALIDATED", "REQUEST_CANCELLED", "REQUEST_INVALIDATED" -> ObservationResult.CANCELLED
                "FAILURE", "FAILED", "TIMEOUT" -> ObservationResult.FAILURE
                "PLUGIN_END" -> if (droppedRecords == 0) ObservationResult.SUCCESS else ObservationResult.UNKNOWN
                else -> if (failureKind != null) ObservationResult.FAILURE else ObservationResult.UNKNOWN
            }
            val level = if (diagnosticScope != null && (code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE" ||
                code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END" && result != ObservationResult.SUCCESS)) ObservationLevel.ERROR
            else when (sourceLevel) {
                "ERROR" -> ObservationLevel.ERROR
                "WARN" -> ObservationLevel.WARN
                "DEBUG" -> ObservationLevel.DEBUG
                else -> ObservationLevel.INFO
            }
            val attributes = buildMap {
                put("ocr_result", sourceResult)
                attempt?.let { put("attempt", it.toString()) }
                phase?.let { put("phase", it) }
                failureKind?.let { put("failure_kind", it) }
                elapsedMs?.let { put("elapsed_ms", it.toString()) }
                receivedRecords?.let { put("diagnostic_records_received", it.toString()) }
                droppedRecords?.let { put("diagnostic_records_dropped", it.toString()) }
                previousState?.let { put("previous_state", it) }
                stateSequence?.let { put("state_sequence", it.toString()) }
                pluginRequestOffsetMs?.let { put("plugin_request_offset_ms", it.toString()) }
                putAll(hostFacts)
            }
            // This token is emitted by MessageVisualOcr from the immutable observation ID, not a live page lookup.
            val parts = correlationId?.split('-')
            val generation = parts?.takeIf { it.size == 4 && it[0] == "message" && it[3].toIntOrNull()?.let { n -> n >= 0 } == true }
                ?.get(1)?.toLongOrNull()?.takeIf { it >= 0 }
            val page = if (generation != null) parts?.get(2)?.toLongOrNull()?.takeIf { it > 0 } else null
            val record = ObservationRecord(
                level = level,
                component = "ocr.host",
                eventType = code,
                result = result,
                reason = failureKind,
                message = code,
                correlation = ObservationCorrelation(
                    requestId = requestId, traceId = correlationId,
                    generation = generation?.takeIf { page != null }, runId = generation?.takeIf { page != null }?.let { "run-$it" },
                    pageIdentity = page?.let { "page-$it" }
                ),
                stage = phase,
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { faultConfirmed },
                nonFaultNature = when {
                    code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE" ||
                        code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END" && (droppedRecords ?: 0) > 0 -> ObservationNature.ANOMALY
                    code == "OCR_CLIENT_REQUEST_FINISHED" && failureKind in setOf(
                        "BIND_REJECTED",
                        "OCR_CLEANUP_FAILED",
                        "OCR_WATCHDOG_FAILED"
                    ) -> ObservationNature.ANOMALY
                    else -> null
                },
                metric = elapsedMs?.takeIf { it >= 0L }
                    ?.let { ObservationMetric("ocr_reported_duration", it.toDouble(), "ms") },
                attributes = attributes,
                nonSensitiveContentConfirmed = true,
            ).inRound(diagnosticScope)
            // UI/management calls have no transaction. Keep the actual budget without
            // attributing it to an unrelated live business.
            val withWait = if (record.correlation.transactionId == null || requestId == null) {
                if (waitLimitMs != null)
                    record.copy(attributes = record.attributes + ("host_request_budget_ms" to waitLimitMs.toString()))
                else record
            } else {
                val wait = when (code) {
                    "OCR_CLIENT_REQUEST_STARTED" -> mapOf(
                        "wait_phase" to "STARTED", "wait_object" to "OCR_RECOGNITION",
                        "wait_reason" to "REQUEST_RECEIVED")
                    "OCR_CLIENT_REQUEST_BUDGET" -> mapOf(
                        "wait_phase" to "CHANGED", "wait_stage" to "HOST_BUDGET_ARMED",
                        "wait_limit_ms" to requireNotNull(waitLimitMs).toString())
                    "OCR_CLIENT_REQUEST_FINISHED" -> mapOf(
                        "wait_phase" to "ENDED", "wait_end_reason" to (failureKind ?: sourceResult))
                    else -> emptyMap()
                }
                record.copy(attributes = record.attributes + wait)
            }
            val fields = performanceFields.flatMap { (label, value) ->
                val key = diagnosticKey(label)
                val parts = value.chunked(112)
                if (parts.size <= 1) listOf(key to value)
                else parts.mapIndexed { index, part -> "${key}_part_${index + 1}" to part }
            }
            return groupedObservationFields(withWait, fields)
        }

        /** The input owner reports only counts and its real verification result, never editor text. */
        fun fromInput(
            scope: String,
            requestId: String,
            expectedLength: Int,
            confirmedLength: Int,
            attempted: Int,
            unverified: Boolean,
            status: String? = null,
            faultConfirmed: Boolean = false,
            started: Boolean = false,
            readReason: String? = null,
            queryStage: String? = null
        ): ObservationRecord {
            val result = when (status) {
                null -> if (started) ObservationResult.UNKNOWN else ObservationResult.SUCCESS
                "COMPLETE" -> ObservationResult.SUCCESS
                "CANCELLED" -> ObservationResult.CANCELLED
                "UNKNOWN", "READ_UNAVAILABLE", "TARGET_LOST", "BUSY" ->
                    ObservationResult.UNKNOWN
                else -> ObservationResult.FAILURE
            }
            return ObservationRecord(
                if (result == ObservationResult.SUCCESS || result == ObservationResult.CANCELLED)
                    ObservationLevel.INFO else ObservationLevel.WARN,
                "input.execution",
                when {
                    started -> "INPUT_STARTED"
                    status == null -> "INPUT_SEGMENT_CONFIRMED"
                    else -> "INPUT_RESULT"
                },
                result,
                reason = status,
                correlation = ObservationCorrelation(requestId = requestId),
                attributes = mapOf(
                    "expected_utf16_length" to expectedLength.toString(),
                    "confirmed_utf16_length" to confirmedLength.toString(),
                    "attempted_segments" to attempted.toString(),
                    "last_write_unverified" to unverified.toString()
                ) + when {
                    started -> mapOf("wait_phase" to "STARTED", "wait_object" to "INPUT_PROGRESS",
                        "wait_reason" to "INPUT_STARTED")
                    status == null -> mapOf("wait_phase" to "PROGRESSED", "wait_stage" to "SEGMENT_CONFIRMED")
                    else -> mapOf("wait_phase" to "ENDED", "wait_end_reason" to status)
                } + listOfNotNull(
                    readReason?.let { "read_reason" to it },
                    queryStage?.let { "query_stage" to it }
                ).toMap(),
                nonSensitiveContentConfirmed = true,
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { faultConfirmed },
                nonFaultNature = when (status) {
                    "PARTIAL", "CONTENT_CONFLICT" -> ObservationNature.ANOMALY
                    else -> null
                }
            ).inRound(scope)
        }

        fun fromLifecycle(name: String): ObservationRecord = ObservationRecord(
            ObservationLevel.INFO, "app.lifecycle", name, ObservationResult.SUCCESS,
            message = "Main host lifecycle: $name", nonSensitiveContentConfirmed = true
        )

        fun fromUi(
            event: String,
            success: Boolean,
            detail: String,
            cancelled: Boolean = false
        ): ObservationRecord {
            val result = when {
                cancelled -> ObservationResult.CANCELLED
                success -> ObservationResult.SUCCESS
                else -> ObservationResult.FAILURE
            }
            return ObservationRecord(
                if (result == ObservationResult.FAILURE) ObservationLevel.WARN else ObservationLevel.INFO,
                "app.ui", event, result, message = detail, nonSensitiveContentConfirmed = true
            )
        }

        fun fromFloating(event: String, success: Boolean, reason: String): ObservationRecord = ObservationRecord(
            if (success) ObservationLevel.INFO else ObservationLevel.WARN,
            "app.floating", event, if (success) ObservationResult.SUCCESS else ObservationResult.FAILURE,
            reason = reason, nonSensitiveContentConfirmed = true
        )

        /** Convert source-reported facts; this is record construction, never a second write entry. */
        fun fromAi(
            code: String,
            provider: String?,
            attempt: Int,
            elapsedMs: String?,
            correlation: ObservationCorrelation,
            faultConfirmed: Boolean
        ): ObservationRecord {
            val transportStage = code in setOf(
                "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED", "HTTP_OUTPUT_STREAM_READY",
                "HTTP_REQUEST_BODY_WRITTEN", "HTTP_RESPONSE_HEADERS_REQUESTED", "HTTP_RESPONSE_HEADERS_RECEIVED",
                "HTTP_RESPONSE_BODY_READING", "HTTP_RESPONSE_BODY_READ"
            )
            return ObservationRecord(
                if (transportStage || code in setOf("ATTEMPT", "REPLY", "LOCAL_FALLBACK"))
                    ObservationLevel.INFO else ObservationLevel.WARN,
                "ai.generation", if (transportStage) "MODEL_TRANSPORT_STAGE" else "MODEL_ATTEMPT",
                when (code) {
                    "ATTEMPT", "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED",
                    "HTTP_RESPONSE_HEADERS_REQUESTED", "HTTP_RESPONSE_BODY_READING" -> ObservationResult.UNKNOWN
                    "REPLY", "LOCAL_FALLBACK", "HTTP_OUTPUT_STREAM_READY", "HTTP_REQUEST_BODY_WRITTEN",
                    "HTTP_RESPONSE_HEADERS_RECEIVED", "HTTP_RESPONSE_BODY_READ" -> ObservationResult.SUCCESS
                    "WAIT", "DO_NOT_REPLY" -> ObservationResult.UNKNOWN
                    "CANCELLED" -> ObservationResult.CANCELLED
                    else -> ObservationResult.FAILURE
                },
                reason = code, correlation = correlation,
                attributes = buildMap {
                    provider?.let { put("provider", it) }
                    put("attempt", attempt.toString())
                },
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { faultConfirmed },
                nonFaultNature = when {
                    transportStage -> ObservationNature.NORMAL
                    code in setOf(
                        "HTTP_401", "HTTP_403", "HTTP_404", "HTTP_408", "HTTP_413", "HTTP_429",
                        "HTTP_5XX", "HTTP_OTHER", "TIMEOUT", "TRANSPORT",
                        "RESPONSE_TOO_LARGE", "EMPTY_OUTPUT", "INVALID_PROTOCOL"
                    ) -> ObservationNature.ANOMALY
                    else -> null
                },
                metric = elapsedMs?.toLongOrNull()?.takeIf { it >= 0L }
                    ?.let { ObservationMetric("ai_attempt_duration", it.toDouble(), "ms") },
                nonSensitiveContentConfirmed = true
            )
        }

        fun fromStorage(
            kind: String,
            correlation: ObservationCorrelation,
            faultConfirmed: Boolean
        ): ObservationRecord {
            val failure = kind in setOf("STORAGE_FAILED", "CAPACITY_REACHED", "TASK_FAILED")
            return ObservationRecord(
                if (failure) ObservationLevel.WARN else ObservationLevel.INFO,
                "conversation.storage", kind,
                if (failure) ObservationResult.FAILURE
                else if (kind == "DISPATCH_RESERVED") ObservationResult.UNKNOWN
                else ObservationResult.SUCCESS,
                correlation = correlation,
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { faultConfirmed },
                nonSensitiveContentConfirmed = true
            )
        }

        fun fromMessage(
            outcome: String?,
            reason: String,
            correlation: ObservationCorrelation,
            framePhase: String?,
            frameAttempt: Int?,
            receiptSample: Int?,
            rowIndex: Int?
        ): ObservationRecord {
            if (outcome == null) {
                return ObservationRecord(
                    ObservationLevel.INFO, "message.transaction", "FRAME_EVIDENCE",
                    if (reason in setOf("FRAME_READY", "FRAME_REUSED", "FRAME_MESSAGES_REUSED",
                            "FRAME_MESSAGES_ALIGNED", "OCR_REUSED", "OCR_REUSED_PARTIAL"))
                        ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                    reason = reason, correlation = correlation,
                    attributes = buildMap {
                        framePhase?.let { put("frame_phase", it) }
                        frameAttempt?.let { put("frame_attempt", it.toString()) }
                        receiptSample?.let { put("receipt_sample", it.toString()) }
                        rowIndex?.let { put("row_index", it.toString()) }
                    },
                    nonSensitiveContentConfirmed = true, nonFaultNature = ObservationNature.NORMAL
                )
            }
            val successful = outcome in setOf("SENT", "ALREADY_COMPLETED")
            // A carried transaction outcome is not a second fault declaration,
            // and SEND_UNKNOWN is not itself a new unknown page event.
            return ObservationRecord(
                when {
                    successful -> ObservationLevel.INFO
                    outcome == "SEND_UNKNOWN" -> ObservationLevel.ERROR
                    else -> ObservationLevel.WARN
                },
                "message.transaction", outcome,
                when {
                    successful -> ObservationResult.SUCCESS
                    outcome == "CANCELLED" -> ObservationResult.CANCELLED
                    outcome == "FAILED" -> ObservationResult.FAILURE
                    else -> ObservationResult.UNKNOWN
                },
                reason = reason, correlation = correlation.copy(pageIdentity = null, windowIdentity = null),
                nonSensitiveContentConfirmed = true
            )
        }

        fun fromRuntime(
            kind: String,
            outcome: String,
            reason: String?,
            correlation: ObservationCorrelation,
            attributes: Map<String, String>,
            faultConfirmed: Boolean,
            gestureStatus: String?,
            businessId: String? = null,
            roundOutcome: String? = null,
            childResultStatus: String? = null,
            waitObject: String? = null,
            waitLimitMs: Long? = null,
            gestureKind: String? = null,
            gestureDirection: String? = null,
            gestureBounds: ObservationFaultBounds? = null,
            gestureDurationMs: Long? = null,
            gestureReason: String? = null,
            generatedGestureStart: Pair<Float, Float>? = null,
            generatedGestureEnd: Pair<Float, Float>? = null,
            queryStage: String? = null
        ): ObservationRecord {
            val cycle = if (kind != "PAGE_SNAPSHOT" && businessId != null && correlation.taskId != null) {
                val phase = when (kind) {
                    "ADMISSION" -> if (outcome == "SUCCESS") ObservationCyclePhase.START else ObservationCyclePhase.STEP
                    "OWNERSHIP_RELEASED" -> when (roundOutcome) {
                        "COMPLETE" -> ObservationCyclePhase.COMPLETE
                        "DEFERRED" -> ObservationCyclePhase.DEFERRED
                        else -> ObservationCyclePhase.ABORT
                    }
                    else -> ObservationCyclePhase.STEP
                }
                ObservationCycle(businessId, correlation.taskId, phase)
            } else null
            val fields = buildMap {
                putAll(attributes)
                // Intent belongs to the request or submission, not the physical receipt.
                // Keep the original action identity and the independent actual geometry.
                if (kind == "ACTION_REQUESTED" || kind == "ACTION_SUBMISSION") {
                    gestureKind?.let { put("gesture_kind", it) }
                    gestureDirection?.let { put("gesture_direction", it) }
                    gestureBounds?.let { put("requested_gesture_bounds", with(it) { "$left,$top,$right,$bottom" }) }
                    gestureDurationMs?.let { put("requested_gesture_duration_ms", it.toString()) }
                }
                gestureStatus?.let { put("gesture_status", it) }
                gestureReason?.let { put("gesture_reason", it) }
                generatedGestureStart?.let { put("generated_gesture_start_px", "${it.first},${it.second}") }
                generatedGestureEnd?.let { put("generated_gesture_end_px", "${it.first},${it.second}") }
                if (generatedGestureStart != null && generatedGestureEnd != null) {
                    put("generated_gesture_dx_px", (generatedGestureEnd.first - generatedGestureStart.first).toString())
                }
                childResultStatus?.let { put("child_result_status", it) }
                // The source owns reservation, dispatch, callback and result facts.
                // These labels never create another deadline or infer business progress.
                if ((correlation.actionId != null || correlation.requestId != null) && correlation.transactionId != null) {
                    when (kind) {
                        "ACTION_REQUESTED" -> {
                            put("wait_phase", "STARTED")
                            put("wait_object", "GESTURE_RESULT")
                            put("wait_reason", "ACTION_RESERVED")
                        }
                        "ACTION_DISPATCHED" -> {
                            put("wait_phase", "CHANGED")
                            put("wait_stage", "PLATFORM_DISPATCHED")
                        }
                        "ACTION_RECEIPT_WAIT_STARTED" -> {
                            put("wait_phase", "CHANGED")
                            put("wait_stage", "PLATFORM_CALLBACK_WAIT")
                        }
                        "WAIT_STARTED" -> {
                            put("wait_phase", "STARTED")
                            waitObject?.let { put("wait_object", it) }
                            reason?.let { put("wait_reason", it) }
                        }
                        "WAIT_ENDED" -> {
                            put("wait_phase", "ENDED")
                            reason?.let { put("wait_end_reason", it) }
                        }
                        "ACTION_RESULT" -> {
                            put("wait_phase", "ENDED")
                            put("wait_end_reason", reason?.takeIf { it.isNotBlank() } ?: outcome)
                        }
                        "ACTION_SUBMISSION" -> if (reason == "ENGINE_REJECTED") {
                            put("wait_phase", "ENDED")
                            put("wait_end_reason", "ENGINE_REJECTED")
                        }
                    }
                    waitLimitMs?.let { put("wait_limit_ms", it.toString()) }
                }
                // Archive semantics are derived solely from the original authority fact,
                // never from an inferred failure, recovery, or a later live owner.
                when (kind) {
                    "PAGE_AVAILABLE" -> {
                        put("fault_series", "PAGE_SUPPLY")
                        put("fault_boundary", "SERIES_RECOVERED")
                    }
                    "PAGE_UNAVAILABLE" -> if (faultConfirmed) put("fault_series", "PAGE_SUPPLY")
                    "CHILD_RESULT_CONSUMED" -> put("fault_boundary", "TRANSACTION_ENDED")
                    "ACTION_CHANNEL_RELEASED" -> put("fault_boundary", "ACTION_ENDED")
                    "STOPPED" -> put("fault_boundary", "RUN_ENDED")
                }
            }
            return ObservationRecord(
                if (outcome == "FAILURE" || outcome == "UNKNOWN") ObservationLevel.WARN else ObservationLevel.INFO,
                "runtime.foundation", kind,
                when (cycle?.phase) {
                    ObservationCyclePhase.ABORT -> ObservationResult.CANCELLED
                    ObservationCyclePhase.DEFERRED -> ObservationResult.UNKNOWN
                    else -> ObservationResult.valueOf(outcome)
                },
                reason = reason, correlation = correlation, attributes = fields,
                stage = queryStage,
                nonSensitiveContentConfirmed = true, cycle = cycle,
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { faultConfirmed },
                nonFaultNature = when {
                    kind == "PAGE_ISSUE" && reason in setOf(
                        "GREETINGS_ROUND_CAPACITY", "PROFILE_ID_MISSING", "PROFILE_AVATAR_UNAVAILABLE",
                        "SCROLL_REGION_UNAVAILABLE", "SCROLL_CAPABILITY_UNCONFIRMED",
                        "SELECTED_ROW_NOT_ACTIONABLE", "BEFORE_INPUT_UNAVAILABLE", "BEFORE_SEND_UNAVAILABLE",
                        "CONVERSATION_CHANGED", "COORDINATES_UNAVAILABLE", "FINAL_EVIDENCE_STALE",
                        "DYNAMIC_OCR_REQUEST_CANCELLED"
                    ) -> ObservationNature.NORMAL
                    kind == "ACTION_RESULT" && gestureStatus == "FAILED" -> ObservationNature.ANOMALY
                    else -> null
                }
            )
        }

        fun fromAccessibility(
            kind: String,
            reason: String?,
            correlation: ObservationCorrelation,
            attributes: Map<String, String>,
            faultConfirmed: Boolean
        ): ObservationRecord {
            val failure = kind == "CONFIGURATION_FAILED" || kind == "SCREENSHOT_REJECTED" ||
                kind == "QUERY_REJECTED" && reason in setOf("PLATFORM_ERROR", "CALLER_THREAD", "SUBSCRIBER_LIMIT")
            val warning = failure || kind in setOf("QUERY_REJECTED", "QUERY_PARTIAL", "EVENT_OVERFLOW")
            return ObservationRecord(
                if (warning) ObservationLevel.WARN else ObservationLevel.INFO,
                "accessibility.foundation", kind,
                if (failure) ObservationResult.FAILURE else if (warning) ObservationResult.UNKNOWN
                else ObservationResult.SUCCESS,
                reason = reason, correlation = correlation,
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { faultConfirmed },
                nonFaultNature = when {
                    kind == "EVENT_OVERFLOW" || kind == "CONFIGURATION_FAILED" ||
                        kind == "QUERY_REJECTED" && failure -> ObservationNature.ANOMALY
                    else -> null
                },
                attributes = attributes, nonSensitiveContentConfirmed = true
            )
        }
    }
}

/** Exact queued repetitions represented by one stable evidence ID and the latest occurrence. */
internal data class ObservationRepeat(val count: Int, val firstSequence: Long, val firstWallTimeMillis: Long, val firstElapsedNanos: Long)

/** Latest cumulative checkpoint for one stable non-fault event type. Counts are not per-attachment. */
internal data class ObservationArchiveSummary(
    val groupId: String,
    val occurrenceCount: Long,
    val captureFailureCount: Long,
    val firstWallTimeMillis: Long,
    val lastWallTimeMillis: Long
) {
    companion object {
        val checkpointOrder = compareBy<ObservationArchiveSummary> { it.occurrenceCount }.thenBy { it.captureFailureCount }
    }
}

internal data class ObservationEvent(
    val schemaVersion: Int,
    val eventId: String,
    val processSessionId: String,
    val sequence: Long,
    val wallTimeMillis: Long,
    val elapsedTimeNanos: Long,
    val level: ObservationLevel,
    val component: String,
    val eventType: String,
    val result: ObservationResult,
    val reason: String?,
    val message: String,
    val correlation: ObservationCorrelation,
    val stage: String?,
    val attributes: Map<String, String>,
    val exception: ObservationException?,
    val incident: ObservationIncident?,
    val metric: ObservationMetric?,
    val attachments: List<ObservationAttachment>,
    val repeat: ObservationRepeat? = null,
    // Null is retained only for historical v1 events that had no explicit nature.
    val nature: ObservationNature? = null,
    val archiveSummary: ObservationArchiveSummary? = null
)

internal fun ObservationEvent.detached() =
    copy(
        correlation = correlation.copy(),
        attributes = attributes.toMap(),
        exception = exception?.copy(frames = exception.frames.toList()),
        incident = incident?.copy(evidenceEventIds = incident.evidenceEventIds.toList()),
        attachments = attachments.toList()
    )
