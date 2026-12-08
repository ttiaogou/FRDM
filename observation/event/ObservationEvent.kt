package com.freedom.observation.event

enum class ObservationLevel { DEBUG, INFO, WARN, ERROR, FATAL }
enum class ObservationResult { SUCCESS, FAILURE, CANCELLED, UNKNOWN }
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
)

data class ObservationIncident(
    val incidentId: String,
    val signature: String,
    val failureClass: ObservationFailureClass,
    val stage: String
)

data class ObservationMetric(val name: String, val value: Double, val unit: String)

data class ObservationAttachment(
    val attachmentId: String,
    val name: String,
    val mediaType: String,
    val sizeBytes: Long,
    val sha256: String? = null,
    val availability: AttachmentAvailability,
    val missingReason: String? = null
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
    val attachments: List<ObservationAttachment> = emptyList()
)

data class ObservationEvent(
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
    val attachments: List<ObservationAttachment>
)
