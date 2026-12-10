package com.freedom.observation.event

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
            eventType == "PAGE_ISSUE" || eventType == "WAIT_OBSERVATION_THRESHOLD" -> ObservationNature.ANOMALY
            else -> ObservationNature.NORMAL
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
