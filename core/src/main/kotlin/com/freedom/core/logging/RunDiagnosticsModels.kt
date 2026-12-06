package com.freedom.core.logging

/** Persisted JSONL event v2 contract. Names and order are compatibility data. */
object RunDiagnosticEventSchema {
    const val CURRENT_VERSION = 2
    const val LEGACY_VERSION = 1
    const val SCHEMA_VERSION = "schemaVersion"
    const val SEQUENCE = "sequence"
    const val EVENT_ID = "eventId"
    const val RUN_ID = "runId"
    const val TASK_ID = "taskId"
    const val TRACE_ID = "traceId"
    const val PROCESS_SESSION_ID = "processSessionId"
    const val OBSERVATION_ID = "observationId"
    const val CAPTURE_ID = "captureId"
    const val REQUEST_ID = "requestId"
    const val PARENT_EVENT_ID = "parentEventId"
    const val INCIDENT_ID = "incidentId"
    const val EVIDENCE_PHASE = "evidencePhase"
    const val CAPTURED_AT_EPOCH_MS = "capturedAtEpochMs"
    const val CAPTURE_DELAY_MS = "captureDelayMs"
    const val WINDOW_GENERATION = "windowGeneration"
    const val EVIDENCE_TRUNCATED = "evidenceTruncated"
    const val EVIDENCE_MISSING_REASON = "evidenceMissingReason"
    const val TIMESTAMP_EPOCH_MS = "timestampEpochMs"
    const val ELAPSED_REALTIME_MS = "elapsedRealtimeMs"
    const val LEVEL = "level"
    const val CATEGORY = "category"
    const val COMPONENT = "component"
    const val EVENT_TYPE = "eventType"
    const val MESSAGE = "message"
    const val ACTION_ID = "actionId"
    const val WINDOW_ID = "windowId"
    const val PACKAGE_NAME = "packageName"
    const val ACTIVITY_CLASS = "activityClass"
    const val PAGE_GENERATION = "pageGeneration"
    const val INPUT_ORIGIN = "inputOrigin"
    const val INPUT_ORIGIN_EVIDENCE = "inputOriginEvidence"
    const val VIEW_ID = "viewId"
    const val PREVIOUS_STATE = "previousState"
    const val CURRENT_STATE = "currentState"
    const val RESULT = "result"
    const val REASON = "reason"
    const val ERROR_TYPE = "errorType"
    const val SEVERITY_SOURCE = "severitySource"
    const val REQUEST_GENERATION = "requestGeneration"

    /** JSONL keys emitted for every event (nullable keys are still present). */
    val FIELD_NAMES: List<String> = listOf(
        SCHEMA_VERSION,
        SEQUENCE,
        EVENT_ID,
        RUN_ID,
        TASK_ID,
        TRACE_ID,
        PROCESS_SESSION_ID,
        OBSERVATION_ID,
        CAPTURE_ID,
        REQUEST_ID,
        PARENT_EVENT_ID,
        INCIDENT_ID,
        EVIDENCE_PHASE,
        CAPTURED_AT_EPOCH_MS,
        CAPTURE_DELAY_MS,
        WINDOW_GENERATION,
        EVIDENCE_TRUNCATED,
        EVIDENCE_MISSING_REASON,
        TIMESTAMP_EPOCH_MS,
        ELAPSED_REALTIME_MS,
        LEVEL,
        CATEGORY,
        COMPONENT,
        EVENT_TYPE,
        MESSAGE,
        ACTION_ID,
        WINDOW_ID,
        PACKAGE_NAME,
        ACTIVITY_CLASS,
        PAGE_GENERATION,
        INPUT_ORIGIN,
        INPUT_ORIGIN_EVIDENCE,
        VIEW_ID,
        PREVIOUS_STATE,
        CURRENT_STATE,
        RESULT,
        REASON,
        ERROR_TYPE,
        SEVERITY_SOURCE,
        REQUEST_GENERATION
    )
}

/** Stable evidence lifecycle labels shared by event and attachment metadata. */
enum class EvidencePhase {
    LAST_KNOWN,
    AT_TRIGGER,
    POST_TRIGGER,
    POST_RECOVERY
}

/** Severity levels are stable machine-readable values used by reports and UI filters. */
enum class RunLogLevel { TRACE, DEBUG, INFO, WARN, ERROR, FATAL }

/** Persisted provenance: a producer's declared level must not be inferred again. */
enum class RunLogSeveritySource { LEGACY_INFERRED, PRODUCER_DECLARED }

/**
 * Immutable diagnostic provenance captured at source admission. The start ID is
 * the actual eventId of the authoritative cycle opening, never a synthetic
 * transaction ID. A missing start explicitly means unassociated evidence.
 * No business/UI authority and no global/thread-local current-cycle lookup.
 */
data class BusinessCycleOrigin(
    val runId: String?,
    val taskId: String?,
    val runGeneration: Long?,
    val startEventId: String?,
    val actionId: String? = null
) {
    fun attach(event: RunDiagnosticEvent): RunDiagnosticEvent {
        if (event.runId != runId || taskId == null ||
            (event.taskId != taskId && event.taskId != runId && event.taskId != "UNKNOWN") ||
            (actionId != null && event.actionId != null && event.actionId != actionId))
            return event
        // Keep the original transaction trace/request/action/parent and its own
        // request generation (e.g. the draft coordinator's local generation).
        return event.copy(taskId = taskId,
            parentEventId = event.parentEventId ?: startEventId,
            requestGeneration = event.requestGeneration ?: runGeneration,
            actionId = event.actionId ?: actionId)
    }
}

/** Immutable provenance of an actual OCR batch; not an operation or recovery permit. */
data class OcrObservationContext(
    val runId: String,
    val taskId: String,
    val runGeneration: Long,
    val window: com.freedom.core.accessibility.api.WindowRef,
    val observationId: String,
    val cycleOrigin: BusinessCycleOrigin? = null,
) {
    fun input(type: String, level: RunLogLevel, component: String, message: String,
              requestId: String? = null): RunDiagnosticInput = RunDiagnosticInput(
        eventType = type, level = level, category = RunLogCategory.COLLECTION,
        component = component, message = message, taskId = taskId,
        traceId = observationId, observationId = observationId, captureId = observationId,
        requestId = requestId ?: observationId, actionId = requestId ?: observationId,
        requestGeneration = runGeneration, windowId = window.windowId,
        packageName = window.packageName, activityClass = window.activityClass,
        pageGeneration = window.generation, windowGeneration = window.generation,
        inputOrigin = "OCR_BATCH_HASH", inputOriginEvidence = "SOURCE_CALLBACK_VERIFIED",
        cycleOrigin = cycleOrigin,
    )

    fun matches(event: RunDiagnosticEvent): Boolean =
        event.runId == runId && event.taskId == taskId &&
            event.traceId == observationId && event.observationId == observationId &&
            event.requestGeneration == runGeneration && event.windowId == window.windowId &&
            event.packageName == window.packageName && event.activityClass == window.activityClass &&
            event.pageGeneration == window.generation && event.windowGeneration == window.generation &&
            event.captureId == observationId && event.inputOrigin == "OCR_BATCH_HASH"
}

/**
 * Typed observations of existing business boundaries. These facts do not authorize
 * business actions or declare that a cycle is eligible for normal evidence replacement.
 * The diagnostic writer associates them using the existing v2 event fields.
 */
enum class BusinessCycleBoundary {
    MAIN_READY, MAIN_SWITCHED, MAIN_STOPPED, MAIN_INTERRUPTED, MAIN_UNCONFIRMED,
    PRIVATE_STARTED, PRIVATE_HANDOFF, PRIVATE_HANDOFF_DEFERRED,
    PRIVATE_RETURN_CONFIRMED, PRIVATE_RETURN_DEFERRED, PRIVATE_RETURN_PARTIAL, PRIVATE_RECOVERY_REARMED,
    BROWSE_STARTED, BROWSE_DETAIL_CONFIRMED, BROWSE_IMAGE_DETAIL_CONFIRMED,
    BROWSE_IMAGE_VERIFIED, BROWSE_BACK_ADMITTED, BROWSE_RETURN_RECONCILED, BROWSE_RETURN_CONFIRMED,
    NEARBY_STARTED, NEARBY_USER_CLICK_COMPLETED, NEARBY_DYNAMIC_SKIPPED, NEARBY_DYNAMIC_BOTTOM,
    NEARBY_DYNAMIC_SAMPLE_COMPLETED, NEARBY_DYNAMIC_SCROLL_END,
    NEARBY_BACK_ADMITTED, NEARBY_RETURN_CONFIRMED;

    fun input(mainTask: String, taskId: String, generation: Long, component: String,
              reason: String): RunDiagnosticInput = RunDiagnosticInput(
        eventType = EVENT_TYPE, level = RunLogLevel.INFO, category = RunLogCategory.TASK,
        component = component, message = "Business boundary: $name",
        taskId = taskId, requestGeneration = generation, result = name, reason = reason,
        inputOrigin = ORIGIN, inputOriginEvidence = mainTask
    )

    companion object {
        const val EVENT_TYPE: String = "BUSINESS_CYCLE_BOUNDARY"
        const val ORIGIN: String = "EXISTING_BUSINESS_BOUNDARY"
    }
}

/** A producer-owned observation, without storage identities or any business/UI authority.
 *  Text is for display; typed fields, not its wording, govern classification.
 */
data class RunDiagnosticInput(
    val eventType: String,
    val level: RunLogLevel,
    val category: RunLogCategory,
    val component: String,
    val message: String,
    val taskId: String? = null,
    val traceId: String? = null,
    val observationId: String? = null,
    val captureId: String? = null,
    val requestId: String? = null,
    val parentEventId: String? = null,
    val incidentId: String? = null,
    val evidencePhase: EvidencePhase? = null,
    val capturedAtEpochMs: Long? = null,
    val captureDelayMs: Long? = null,
    val windowGeneration: Long? = null,
    val evidenceTruncated: Boolean? = null,
    val evidenceMissingReason: String? = null,
    val result: String? = null,
    val reason: String? = null,
    val requestGeneration: Long? = null,
    val actionId: String? = null,
    val windowId: Int? = null,
    val packageName: String? = null,
    val activityClass: String? = null,
    val pageGeneration: Long? = null,
    val inputOrigin: String? = null,
    val inputOriginEvidence: String? = null,
    val viewId: String? = null,
    val previousState: String? = null,
    val currentState: String? = null,
    val errorType: String? = null,
    val errorDetail: String? = null,
    /** In-memory source context; persisted via the existing causal parent field. */
    val cycleOrigin: BusinessCycleOrigin? = null
) {
    fun toEvent(
        runId: String, sequence: Long, timestampEpochMs: Long, elapsedRealtimeMs: Long,
        processSessionId: String = runId
    ): RunDiagnosticEvent {
        val eventId = java.util.UUID.randomUUID().toString()
        val request = requestId ?: traceId ?: actionId
        val observation = observationId ?: request ?: eventId
        val event = RunDiagnosticEvent(
        sequence = sequence,
        eventId = eventId,
        runId = runId,
        taskId = taskId ?: "UNKNOWN",
        traceId = traceId ?: actionId ?: runId,
        processSessionId = processSessionId,
        observationId = observation,
        captureId = captureId ?: observation,
        requestId = request,
        parentEventId = parentEventId,
        incidentId = incidentId,
        evidencePhase = evidencePhase,
        capturedAtEpochMs = capturedAtEpochMs,
        captureDelayMs = captureDelayMs,
        windowGeneration = windowGeneration,
        evidenceTruncated = evidenceTruncated,
        evidenceMissingReason = evidenceMissingReason,
        timestampEpochMs = timestampEpochMs,
        elapsedRealtimeMs = elapsedRealtimeMs,
        level = level,
        category = category,
        component = component,
        eventType = eventType,
        message = RunLogBudgetPolicy.redactSensitivePayload(message),
        result = result,
        reason = reason?.let(RunLogBudgetPolicy::redactSensitivePayload),
        severitySource = RunLogSeveritySource.PRODUCER_DECLARED,
        requestGeneration = requestGeneration,
        actionId = actionId,
        windowId = windowId,
        packageName = packageName,
        activityClass = activityClass,
        pageGeneration = pageGeneration,
        inputOrigin = inputOrigin,
        inputOriginEvidence = inputOriginEvidence,
        viewId = viewId,
        previousState = previousState,
        currentState = currentState,
        errorType = errorType,
        errorDetail = errorDetail
        )
        return cycleOrigin?.attach(event) ?: event
    }
}

enum class RunLogCategory {
    LIFECYCLE,
    TASK,
    NAVIGATION,
    INPUT,
    GESTURE,
    COLLECTION,
    DATA_QUALITY,
    ARCHIVE,
    ERROR,
    GENERAL
}

data class RunDiagnosticEvent(
    val sequence: Long,
    val eventId: String,
    val runId: String,
    val taskId: String,
    val traceId: String,
    val processSessionId: String = runId,
    val observationId: String = eventId,
    val captureId: String = observationId,
    val requestId: String? = null,
    val parentEventId: String? = null,
    val incidentId: String? = null,
    val evidencePhase: EvidencePhase? = null,
    val capturedAtEpochMs: Long? = null,
    val captureDelayMs: Long? = null,
    val windowGeneration: Long? = null,
    val evidenceTruncated: Boolean? = null,
    val evidenceMissingReason: String? = null,
    val timestampEpochMs: Long,
    val elapsedRealtimeMs: Long,
    val level: RunLogLevel,
    val category: RunLogCategory,
    val component: String,
    val eventType: String,
    val message: String,
    val actionId: String? = null,
    val windowId: Int? = null,
    val packageName: String? = null,
    val activityClass: String? = null,
    val pageGeneration: Long? = null,
    val inputOrigin: String? = null,
    val inputOriginEvidence: String? = null,
    val viewId: String? = null,
    val previousState: String? = null,
    val currentState: String? = null,
    val result: String? = null,
    val reason: String? = null,
    val errorType: String? = null,
    /** Optional stack/exception detail; persisted separately under its own byte budget. */
    val errorDetail: String? = null,
    val severitySource: RunLogSeveritySource = RunLogSeveritySource.LEGACY_INFERRED,
    val requestGeneration: Long? = null
)

data class RunDiagnosticCounters(
    val acceptedEvents: Long = 0,
    val writtenEvents: Long = 0,
    val errorEvents: Long = 0,
    val warningEvents: Long = 0,
    val deduplicatedEvents: Long = 0,
    val droppedEvents: Long = 0,
    val droppedBytes: Long = 0,
    val truncatedRecords: Long = 0,
    val truncatedBytes: Long = 0,
    val writeFailures: Long = 0,
    val eventBytes: Long = 0,
    val errorDetailBytes: Long = 0,
    val errorDetailDroppedCount: Long = 0,
    val errorDetailDroppedBytes: Long = 0,
    /** Intentional rotation, not a capture or write failure. */
    val normalEvictedEvents: Long = 0,
    val normalEvictedBytes: Long = 0,
    val retainedEvents: Long = 0,
    val queueDroppedEvents: Long = 0,
    val budgetDroppedEvents: Long = 0,
    val incidentCaptured: Long = 0,
    val incidentRejected: Long = 0,
    val incidentWriteFailures: Long = 0,
    val incidentPostLimited: Long = 0,
    val incidentMerged: Long = 0,
    val incidentResolved: Long = 0,
    val incidentUnresolved: Long = 0,
    val incidentInterrupted: Long = 0,
    // Exact boundary-slot publications, not business success or reply counts.
    // Null means unavailable in older/recovered counter checkpoints.
    val aiReplyBoundaryCyclesPublished: Long? = null,
    val browseBoundaryCyclesPublished: Long? = null,
    val nearbyBoundaryCyclesPublished: Long? = null,
    val cycleBoundaryReplacedEvents: Long? = null,
    val cycleBoundaryReplacedBytes: Long? = null,
    val cycleBoundaryPublishFailures: Long? = null,
    // Admitted ordinary rows, not a count of real business operations. Null in older reports.
    val cycleProcessPublishedEvents: Long? = null,
    val cycleProcessPublishedBytes: Long? = null,
    val cycleProcessReplacedEvents: Long? = null,
    val cycleProcessReplacedBytes: Long? = null,
    // These are bounded observational totals of published cycles, not business counts.
    val privateConfirmedSendObservations: Long? = null,
    val greetingsConfirmedSendObservations: Long? = null,
    val privateCompletedSendObservations: Long? = null,
    val greetingsCompletedSendObservations: Long? = null,
    val publishedHandoffCycles: Long? = null,
    val publishedImageVerifiedCycles: Long? = null,
    val publishedAiCycleElapsedMs: Long? = null,
    val publishedBrowseCycleElapsedMs: Long? = null,
    val incidentAggregatedDetailEvents: Long? = null
)

data class RunDiagnosticIssue(
    val code: String,
    val level: RunLogLevel,
    val title: String,
    val description: String,
    val evidenceSequences: List<Long> = emptyList(),
    val suggestedAction: String
)

data class RunDiagnosticHistoryPattern(
    val code: String,
    val occurrenceCount: Int,
    val analyzedRunCount: Int,
    val presentInCurrentRun: Boolean
)

data class RunDiagnosticReport(
    val runId: String,
    val taskId: String,
    val result: String,
    val startedAtEpochMs: Long,
    val finishedAtEpochMs: Long,
    val durationMs: Long,
    val counters: RunDiagnosticCounters,
    val issues: List<RunDiagnosticIssue>,
    val conclusion: String,
    val historicalPatterns: List<RunDiagnosticHistoryPattern> = emptyList()
)
