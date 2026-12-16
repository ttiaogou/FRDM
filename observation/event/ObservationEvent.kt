package com.freedom.observation.event

enum class ObservationLevel { DEBUG, INFO, WARN, ERROR, FATAL }

enum class ObservationResult { SUCCESS, FAILURE, CANCELLED, UNKNOWN }

enum class ObservationNature { NORMAL, FAULT }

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


    }
}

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
    val metric: ObservationMetric? = null,
    val attachments: List<ObservationAttachment> = emptyList(),
    val nonSensitiveContentConfirmed: Boolean = false,
    val attachmentContents: Map<String, ByteArray> = emptyMap(),
    val cycle: ObservationCycle? = null,
    /** Non-null is a source-owned fault declaration; UNKNOWN is a reported fault with unknown classification. */
    val faultClass: ObservationFailureClass? = null,
    /** Source classification for a non-fault fact; never declares a fault. */
    val nonFaultNature: ObservationNature? = null
) {
    val nature: ObservationNature
        get() = if (faultClass != null) ObservationNature.FAULT else ObservationNature.NORMAL

    /** Project a host-validated origin; this layer never parses or infers its source identity. */
    fun inRound(roundCorrelation: ObservationCorrelation?, roundCycle: ObservationCycle?): ObservationRecord {
        if (roundCorrelation?.generation == null || roundCorrelation.taskId == null || roundCycle == null ||
            roundCorrelation.generation < 0 ||
            roundCycle.id != roundCorrelation.taskId ||
            correlation.generation?.let { it != roundCorrelation.generation } == true ||
            roundCorrelation.transactionId?.let { transactionId ->
                correlation.transactionId?.let { it != transactionId }
            } == true) return this
        return copy(
            correlation = correlation.copy(runId = roundCorrelation.runId ?: correlation.runId,
                generation = roundCorrelation.generation, taskId = roundCorrelation.taskId,
                transactionId = roundCorrelation.transactionId ?: correlation.transactionId,
                traceId = correlation.traceId ?: correlation.taskId?.takeIf { it != roundCorrelation.taskId }),
            cycle = roundCycle
        )
    }

    companion object {
        /** Encode the business's explicit retention boundary and fault declaration; no runtime decision. */
        fun fromBusiness(
            business: String, generation: Long, round: String?, reason: String,
            phase: ObservationCyclePhase, fault: Boolean
        ): ObservationRecord = ObservationRecord(
            level = if (fault) ObservationLevel.WARN else ObservationLevel.INFO,
            component = "business.$business",
            eventType = if (phase != ObservationCyclePhase.STEP) reason else if (fault) "PAGE_ISSUE" else "COMPONENT_FACT",
            result = when (phase) {
                ObservationCyclePhase.START, ObservationCyclePhase.COMPLETE -> ObservationResult.SUCCESS
                ObservationCyclePhase.ABORT -> if (fault) ObservationResult.FAILURE else ObservationResult.CANCELLED
                else -> ObservationResult.UNKNOWN
            },
            reason = reason,
            correlation = ObservationCorrelation(runId = "run-$generation", generation = generation, taskId = round),
            cycle = round?.let { ObservationCycle(business, it, phase) },
            nonSensitiveContentConfirmed = true,
            faultClass = ObservationFailureClass.UNKNOWN.takeIf { fault },
            nonFaultNature = ObservationNature.NORMAL.takeUnless { fault }
        )

        /** Encode a responsibility source's confirmed fact using its original scope. */
        fun fromTransaction(component: String, origin: RoundOrigin?, transactionId: String?,
                            reason: String, fault: Boolean, actionId: String? = null,
                            result: ObservationResult = ObservationResult.UNKNOWN): ObservationRecord =
            ObservationRecord(
                if (fault) ObservationLevel.WARN else ObservationLevel.INFO,
                component, if (fault) "PAGE_ISSUE" else "COMPONENT_FACT", result,
                reason = reason,
                correlation = (origin?.correlation ?: ObservationCorrelation()).copy(
                    transactionId = transactionId, actionId = actionId),
                cycle = origin?.cycle, nonSensitiveContentConfirmed = true,
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { fault },
                nonFaultNature = ObservationNature.NORMAL.takeUnless { fault }
            )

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
            pluginRequestOffsetMs: Long?,
            hostFacts: Map<String, String>,
            diagnosticScoped: Boolean,
            messageOrigin: ObservationCorrelation?,
            roundCorrelation: ObservationCorrelation?,
            roundCycle: ObservationCycle?,
            nature: ObservationNature,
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
            val level = if (diagnosticScoped && (code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE" ||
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
                pluginRequestOffsetMs?.let { put("plugin_request_offset_ms", it.toString()) }
                putAll(hostFacts)
            }
            val record = ObservationRecord(
                level = level,
                component = "ocr.host",
                eventType = code,
                result = result,
                reason = failureKind,
                message = code,
                correlation = (messageOrigin ?: ObservationCorrelation()).copy(
                    requestId = requestId, traceId = correlationId
                ),
                stage = phase,
                faultClass = if (nature == ObservationNature.FAULT) ObservationFailureClass.UNKNOWN else null,
                nonFaultNature = if (nature == ObservationNature.FAULT) null else nature,
                metric = elapsedMs?.takeIf { it >= 0L }
                    ?.let { ObservationMetric("ocr_reported_duration", it.toDouble(), "ms") },
                attributes = attributes,
                nonSensitiveContentConfirmed = true,
            ).inRound(roundCorrelation, roundCycle)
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
            requestId: String,
            expectedLength: Int,
            confirmedLength: Int,
            attempted: Int,
            unverified: Boolean,
            status: String? = null,
            started: Boolean = false,
            nature: ObservationNature = ObservationNature.NORMAL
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
                },
                nonSensitiveContentConfirmed = true,
                faultClass = if (nature == ObservationNature.FAULT) ObservationFailureClass.UNKNOWN else null,
                nonFaultNature = nature.takeIf { it != ObservationNature.FAULT }
            )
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
            nature: ObservationNature = ObservationNature.NORMAL,
            transportStage: Boolean = false
        ): ObservationRecord {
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
                faultClass = if (nature == ObservationNature.FAULT) ObservationFailureClass.UNKNOWN else null,
                nonFaultNature = nature.takeIf { it != ObservationNature.FAULT },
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
            rowIndex: Int?,
            normalProgressEvidence: Boolean
        ): ObservationRecord {
            if (outcome == null) {
                return ObservationRecord(
                    ObservationLevel.INFO, "message.transaction", "FRAME_EVIDENCE",
                    if (normalProgressEvidence) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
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
            // A carried transaction outcome is not a second fault declaration,
            // and SEND_UNKNOWN is not itself a new unknown page event.
            return ObservationRecord(
                when {
                    normalProgressEvidence -> ObservationLevel.INFO
                    outcome == "SEND_UNKNOWN" -> ObservationLevel.ERROR
                    else -> ObservationLevel.WARN
                },
                "message.transaction", outcome,
                when {
                    normalProgressEvidence -> ObservationResult.SUCCESS
                    outcome == "CANCELLED" -> ObservationResult.CANCELLED
                    outcome == "FAILED" -> ObservationResult.FAILURE
                    else -> ObservationResult.UNKNOWN
                },
                reason = reason, correlation = correlation.copy(pageIdentity = null, windowIdentity = null),
                nonSensitiveContentConfirmed = true
            )
        }

    }
}

/** Exact queued repetitions represented by one stable evidence ID and the latest occurrence. */
internal data class ObservationRepeat(val count: Int, val firstSequence: Long, val firstWallTimeMillis: Long, val firstElapsedNanos: Long)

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
    val metric: ObservationMetric?,
    val attachments: List<ObservationAttachment>,
    val repeat: ObservationRepeat? = null,
    val nature: ObservationNature
)

internal fun ObservationEvent.detached() =
    copy(
        correlation = correlation.copy(),
        attributes = attributes.toMap(),
        exception = exception?.copy(frames = exception.frames.toList()),
        attachments = attachments.toList()
    )

data class RoundOrigin(
    val businessId: String,
    val generation: Long,
    val taskId: String?,
    val transactionId: String?
) {
    val correlation get() = ObservationCorrelation(runId = "run-$generation", generation = generation,
        taskId = taskId, transactionId = transactionId)
    val cycle get() = taskId?.let { ObservationCycle(businessId, it, ObservationCyclePhase.STEP) }
}

fun ObservationRecord.withRoundOrigin(origin: RoundOrigin?): ObservationRecord =
    if (origin == null) this
    else if (origin.cycle != null) inRound(origin.correlation, origin.cycle)
    else if (correlation.generation?.let { it != origin.generation } == true ||
        correlation.transactionId?.let { it != origin.transactionId } == true) this
    else copy(correlation = correlation.copy(runId = origin.correlation.runId,
        generation = origin.generation, transactionId = origin.transactionId))

/** Parse the original producer identity once, without a lookup of the currently running task. */
fun parseRoundScope(
    token: String?, expectedGeneration: Long? = null, expectedTransaction: String? = null
): RoundOrigin? {
    val parts = token?.split('/') ?: return null
    if (parts.size == 5 && parts[0] == "direct") {
        val business = parts[1].takeIf { it in setOf("private-messages", "received-greetings", "dynamic-browsing", "nearby-browse") } ?: return null
        val generation = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val round = parts[3].takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,96}")) } ?: return null
        val transaction = parts[4].takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,96}")) } ?: return null
        if (expectedGeneration != null && expectedGeneration != generation ||
            expectedTransaction != null && expectedTransaction != transaction) return null
        return RoundOrigin(business, generation, round, transaction)
    }
    if (parts.size == 3 && parts[0] == "transaction") {
        val generation = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val transaction = parts[2].takeIf { it.matches(Regex("[a-f0-9]{64}")) } ?: return null
        if (expectedGeneration != null && expectedGeneration != generation ||
            expectedTransaction != null && expectedTransaction != transaction) return null
        return RoundOrigin("transaction", generation, null, transaction)
    }
    if (parts.size !in 3..4 || !parts[0].matches(Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,95}")) ||
        !parts[2].matches(Regex("[a-f0-9]{64}"))) return null
    val leaf = parts.getOrNull(3)
    if (leaf != null && (!leaf.matches(Regex("[a-f0-9]{64}")) ||
            (expectedTransaction != null && expectedTransaction != leaf))) return null
    val generation = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    if (expectedGeneration != null && expectedGeneration != generation) return null
    return RoundOrigin(parts[0], generation, parts[2], leaf ?: expectedTransaction)
}
