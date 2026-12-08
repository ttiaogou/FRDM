package com.freedom.observation.event

import java.io.IOException
import java.util.concurrent.CancellationException
import java.security.MessageDigest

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
) {
    companion object {
        /** Captures only stable class/method facts; throwable messages and source paths are omitted. */
        fun capture(
            error: Throwable,
            stage: String,
            uncaught: Boolean = false
        ): ObservationException {
            fun code(value: String) = value.replace(Regex("[^A-Za-z0-9_.:/-]"), "_").take(96).ifBlank { "unknown" }
            val simple = error.javaClass.simpleName.ifBlank { "UnknownException" }
            val failure = when {
                uncaught -> ObservationFailureClass.CRASH
                error is CancellationException || error is InterruptedException -> ObservationFailureClass.CANCELLED
                error is VirtualMachineError || error is LinkageError -> ObservationFailureClass.SEVERE
                error is IOException -> ObservationFailureClass.TRANSIENT
                error is IllegalArgumentException || error is SecurityException -> ObservationFailureClass.PERMANENT
                else -> ObservationFailureClass.UNKNOWN
            }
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
    val missingReason: String? = null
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
    val missingReason: String? = null
)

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
    val cycle: ObservationCycle? = null
) {
    companion object {
        fun elapsedMetric(
            component: String,
            eventType: String,
            startedAtNanos: Long
        ): ObservationRecord =
            ObservationRecord(
                ObservationLevel.INFO, component, eventType, ObservationResult.SUCCESS,
                metric = ObservationMetric("duration", (System.nanoTime() - startedAtNanos).coerceAtLeast(0).toDouble(), "ns")
            )

        fun managedHeapMetric(
            component: String,
            eventType: String
        ): ObservationRecord {
            val runtime = Runtime.getRuntime()
            return ObservationRecord(
                ObservationLevel.INFO, component, eventType, ObservationResult.SUCCESS,
                metric = ObservationMetric("managed_heap_used", (runtime.totalMemory() - runtime.freeMemory()).toDouble(), "bytes_heap_used")
            )
        }
    }
}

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

internal fun ObservationEvent.detached() =
    copy(
        correlation = correlation.copy(),
        attributes = attributes.toMap(),
        exception = exception?.copy(frames = exception.frames.toList()),
        incident = incident?.copy(evidenceEventIds = incident.evidenceEventIds.toList()),
        attachments = attachments.toList()
    )
