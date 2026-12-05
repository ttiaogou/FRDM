package com.freedom.data

import com.freedom.core.logging.RunDiagnosticEventSchema
import com.freedom.core.logging.RunLogSeveritySource
import com.freedom.core.logging.RunDiagnosticCounters
import com.freedom.core.logging.RunDiagnosticEvent
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.core.logging.RunLogBudgetPolicy
import com.freedom.core.logging.EvidencePhase
import org.json.JSONObject

/** Keeps the persisted diagnostic event schema in one place. Field names are compatibility data. */
internal object RunDiagnosticEventJsonCodec {
    private fun JSONObject.longOrNull(name: String): Long? =
        if (has(name) && !isNull(name)) optLong(name) else null

    private fun JSONObject.booleanOrNull(name: String): Boolean? =
        if (has(name) && !isNull(name)) optBoolean(name) else null

    fun encode(event: RunDiagnosticEvent): String = JSONObject()
        .put(RunDiagnosticEventSchema.SCHEMA_VERSION, RunDiagnosticEventSchema.CURRENT_VERSION)
        .put(RunDiagnosticEventSchema.SEQUENCE, event.sequence)
        .put(RunDiagnosticEventSchema.EVENT_ID, event.eventId)
        .put(RunDiagnosticEventSchema.RUN_ID, event.runId)
        .put(RunDiagnosticEventSchema.TASK_ID, event.taskId)
        .put(RunDiagnosticEventSchema.TRACE_ID, event.traceId)
        .put(RunDiagnosticEventSchema.PROCESS_SESSION_ID, event.processSessionId)
        .put(RunDiagnosticEventSchema.OBSERVATION_ID, event.observationId)
        .put(RunDiagnosticEventSchema.CAPTURE_ID, event.captureId)
        .put(RunDiagnosticEventSchema.REQUEST_ID, event.requestId ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.PARENT_EVENT_ID, event.parentEventId ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.INCIDENT_ID, event.incidentId ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.EVIDENCE_PHASE, event.evidencePhase?.name ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.CAPTURED_AT_EPOCH_MS, event.capturedAtEpochMs ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.CAPTURE_DELAY_MS, event.captureDelayMs ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.WINDOW_GENERATION, event.windowGeneration ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.EVIDENCE_TRUNCATED, event.evidenceTruncated ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.EVIDENCE_MISSING_REASON, event.evidenceMissingReason ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.TIMESTAMP_EPOCH_MS, event.timestampEpochMs)
        .put(RunDiagnosticEventSchema.ELAPSED_REALTIME_MS, event.elapsedRealtimeMs)
        .put(RunDiagnosticEventSchema.LEVEL, event.level.name)
        .put(RunDiagnosticEventSchema.CATEGORY, event.category.name)
        .put(RunDiagnosticEventSchema.COMPONENT, event.component)
        .put(RunDiagnosticEventSchema.EVENT_TYPE, event.eventType)
        .put(RunDiagnosticEventSchema.MESSAGE, event.message)
        .put(RunDiagnosticEventSchema.ACTION_ID, event.actionId ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.WINDOW_ID, event.windowId ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.PACKAGE_NAME, event.packageName ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.ACTIVITY_CLASS, event.activityClass ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.PAGE_GENERATION, event.pageGeneration ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.INPUT_ORIGIN, event.inputOrigin ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.INPUT_ORIGIN_EVIDENCE, event.inputOriginEvidence ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.VIEW_ID, event.viewId ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.PREVIOUS_STATE, event.previousState ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.CURRENT_STATE, event.currentState ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.RESULT, event.result ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.REASON, event.reason ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.ERROR_TYPE, event.errorType ?: JSONObject.NULL)
        .put(RunDiagnosticEventSchema.SEVERITY_SOURCE, event.severitySource.name)
        .put(RunDiagnosticEventSchema.REQUEST_GENERATION, event.requestGeneration ?: JSONObject.NULL)
        .toString()

    fun decode(json: JSONObject): RunDiagnosticEvent = RunDiagnosticEvent(
        sequence = json.optLong(RunDiagnosticEventSchema.SEQUENCE),
        eventId = json.optString(RunDiagnosticEventSchema.EVENT_ID),
        runId = json.optString(RunDiagnosticEventSchema.RUN_ID),
        taskId = json.optString(RunDiagnosticEventSchema.TASK_ID),
        traceId = json.optString(RunDiagnosticEventSchema.TRACE_ID),
        processSessionId = json.optString(RunDiagnosticEventSchema.PROCESS_SESSION_ID).ifBlank { json.optString(RunDiagnosticEventSchema.RUN_ID) },
        observationId = json.optString(RunDiagnosticEventSchema.OBSERVATION_ID).ifBlank { json.optString(RunDiagnosticEventSchema.EVENT_ID) },
        captureId = json.optString(RunDiagnosticEventSchema.CAPTURE_ID).ifBlank { json.optString(RunDiagnosticEventSchema.OBSERVATION_ID) },
        requestId = json.optString(RunDiagnosticEventSchema.REQUEST_ID).takeIf(String::isNotBlank),
        parentEventId = json.optString(RunDiagnosticEventSchema.PARENT_EVENT_ID).takeIf(String::isNotBlank),
        incidentId = json.optString(RunDiagnosticEventSchema.INCIDENT_ID).takeIf(String::isNotBlank),
        evidencePhase = runCatching { EvidencePhase.valueOf(json.optString(RunDiagnosticEventSchema.EVIDENCE_PHASE)) }.getOrNull(),
        capturedAtEpochMs = json.longOrNull(RunDiagnosticEventSchema.CAPTURED_AT_EPOCH_MS),
        captureDelayMs = json.longOrNull(RunDiagnosticEventSchema.CAPTURE_DELAY_MS),
        windowGeneration = json.longOrNull(RunDiagnosticEventSchema.WINDOW_GENERATION),
        evidenceTruncated = json.booleanOrNull(RunDiagnosticEventSchema.EVIDENCE_TRUNCATED),
        evidenceMissingReason = json.optString(RunDiagnosticEventSchema.EVIDENCE_MISSING_REASON).takeIf(String::isNotBlank),
        timestampEpochMs = json.optLong(RunDiagnosticEventSchema.TIMESTAMP_EPOCH_MS),
        elapsedRealtimeMs = json.optLong(RunDiagnosticEventSchema.ELAPSED_REALTIME_MS),
        level = runCatching { RunLogLevel.valueOf(json.optString(RunDiagnosticEventSchema.LEVEL)) }.getOrDefault(RunLogLevel.INFO),
        category = runCatching { RunLogCategory.valueOf(json.optString(RunDiagnosticEventSchema.CATEGORY)) }.getOrDefault(RunLogCategory.GENERAL),
        component = json.optString(RunDiagnosticEventSchema.COMPONENT),
        eventType = json.optString(RunDiagnosticEventSchema.EVENT_TYPE),
        message = json.optString(RunDiagnosticEventSchema.MESSAGE),
        actionId = json.optString(RunDiagnosticEventSchema.ACTION_ID).takeIf(String::isNotBlank),
        windowId = if (json.has(RunDiagnosticEventSchema.WINDOW_ID) && !json.isNull(RunDiagnosticEventSchema.WINDOW_ID)) json.optInt(RunDiagnosticEventSchema.WINDOW_ID) else null,
        packageName = json.optString(RunDiagnosticEventSchema.PACKAGE_NAME).takeIf(String::isNotBlank),
        activityClass = json.optString(RunDiagnosticEventSchema.ACTIVITY_CLASS).takeIf(String::isNotBlank),
        pageGeneration = if (json.has(RunDiagnosticEventSchema.PAGE_GENERATION) && !json.isNull(RunDiagnosticEventSchema.PAGE_GENERATION)) json.optLong(RunDiagnosticEventSchema.PAGE_GENERATION) else null,
        inputOrigin = json.optString(RunDiagnosticEventSchema.INPUT_ORIGIN).takeIf(String::isNotBlank),
        inputOriginEvidence = json.optString(RunDiagnosticEventSchema.INPUT_ORIGIN_EVIDENCE).takeIf(String::isNotBlank),
        viewId = json.optString(RunDiagnosticEventSchema.VIEW_ID).takeIf(String::isNotBlank),
        previousState = json.optString(RunDiagnosticEventSchema.PREVIOUS_STATE).takeIf(String::isNotBlank),
        currentState = json.optString(RunDiagnosticEventSchema.CURRENT_STATE).takeIf(String::isNotBlank),
        result = json.optString(RunDiagnosticEventSchema.RESULT).takeIf(String::isNotBlank),
        reason = json.optString(RunDiagnosticEventSchema.REASON).takeIf(String::isNotBlank),
        errorType = json.optString(RunDiagnosticEventSchema.ERROR_TYPE).takeIf(String::isNotBlank),
        severitySource = runCatching { RunLogSeveritySource.valueOf(json.optString(RunDiagnosticEventSchema.SEVERITY_SOURCE)) }
            .getOrDefault(RunLogSeveritySource.LEGACY_INFERRED),
        requestGeneration = if (json.has(RunDiagnosticEventSchema.REQUEST_GENERATION) && !json.isNull(RunDiagnosticEventSchema.REQUEST_GENERATION))
            json.optLong(RunDiagnosticEventSchema.REQUEST_GENERATION) else null
    )

    fun errorDetailLine(event: RunDiagnosticEvent, detail: String): String = JSONObject()
        .put("sequence", event.sequence)
        .put("eventId", event.eventId)
        .put("capturedAtEpochMs", event.timestampEpochMs)
        .put("errorType", event.errorType ?: "UNKNOWN")
        .put("detail", detail)
        .toString()

    fun boundEventFields(event: RunDiagnosticEvent): RunDiagnosticEvent {
        var bounded = event.copy(
            runId = event.runId.take(96),
            taskId = event.taskId.take(96),
            traceId = event.traceId.take(128),
            processSessionId = event.processSessionId.take(128),
            observationId = event.observationId.take(128),
            captureId = event.captureId.take(128),
            requestId = event.requestId?.take(128),
            parentEventId = event.parentEventId?.take(128),
            incidentId = event.incidentId?.take(128),
            evidenceMissingReason = event.evidenceMissingReason?.take(160),
            component = event.component.take(80),
            eventType = event.eventType.take(100),
            message = RunLogBudgetPolicy.truncateUtf8(
                event.message,
                RunLogBudgetPolicy.MAX_RUN_EVENT_RECORD_BYTES - 5 * 1024
            ),
            actionId = event.actionId?.take(128),
            packageName = event.packageName?.take(160),
            activityClass = event.activityClass?.take(180),
            inputOrigin = event.inputOrigin?.take(40),
            inputOriginEvidence = event.inputOriginEvidence?.take(80),
            viewId = event.viewId?.take(240),
            previousState = event.previousState?.take(100),
            currentState = event.currentState?.take(100),
            result = event.result?.take(100),
            reason = event.reason?.let { RunLogBudgetPolicy.truncateUtf8(it, 512) },
            errorType = event.errorType?.take(160)
        )
        var messageBudget = RunLogBudgetPolicy.utf8Size(bounded.message)
        while (RunLogBudgetPolicy.utf8Size(RunDiagnosticEventJsonCodec.encode(bounded)) > RunLogBudgetPolicy.MAX_RUN_EVENT_RECORD_BYTES &&
            messageBudget > 0
        ) {
            messageBudget = (messageBudget * 3 / 4).coerceAtLeast(0)
            bounded = bounded.copy(message = RunLogBudgetPolicy.truncateUtf8(bounded.message, messageBudget))
        }
        if (RunLogBudgetPolicy.utf8Size(RunDiagnosticEventJsonCodec.encode(bounded)) > RunLogBudgetPolicy.MAX_RUN_EVENT_RECORD_BYTES) {
            bounded = bounded.copy(
                component = bounded.component.take(32),
                eventType = bounded.eventType.take(40),
                actionId = bounded.actionId?.take(48),
                packageName = bounded.packageName?.take(64),
                activityClass = bounded.activityClass?.take(64),
                inputOriginEvidence = bounded.inputOriginEvidence?.take(32),
                viewId = bounded.viewId?.take(64),
                reason = bounded.reason?.let { RunLogBudgetPolicy.truncateUtf8(it, 96) },
                errorType = bounded.errorType?.take(64)
            )
        }
        return bounded
    }

    fun counters(counters: RunDiagnosticCounters) = JSONObject()
        .put("acceptedEvents", counters.acceptedEvents)
        .put("writtenEvents", counters.writtenEvents)
        .put("errorEvents", counters.errorEvents)
        .put("warningEvents", counters.warningEvents)
        .put("deduplicatedEvents", counters.deduplicatedEvents)
        .put("droppedEvents", counters.droppedEvents)
        .put("droppedBytes", counters.droppedBytes)
        .put("truncatedRecords", counters.truncatedRecords)
        .put("truncatedBytes", counters.truncatedBytes)
        .put("writeFailures", counters.writeFailures)
        .put("eventBytes", counters.eventBytes)
        .put("errorDetailBytes", counters.errorDetailBytes)
        .put("errorDetailDroppedCount", counters.errorDetailDroppedCount)
        .put("errorDetailDroppedBytes", counters.errorDetailDroppedBytes)
        .put("normalEvictedEvents", counters.normalEvictedEvents)
        .put("normalEvictedBytes", counters.normalEvictedBytes)
        .put("aiReplyBoundaryCyclesPublished", counters.aiReplyBoundaryCyclesPublished ?: JSONObject.NULL)
        .put("browseBoundaryCyclesPublished", counters.browseBoundaryCyclesPublished ?: JSONObject.NULL)
        .put("nearbyBoundaryCyclesPublished", counters.nearbyBoundaryCyclesPublished ?: JSONObject.NULL)
        .put("cycleBoundaryReplacedEvents", counters.cycleBoundaryReplacedEvents ?: JSONObject.NULL)
        .put("cycleBoundaryReplacedBytes", counters.cycleBoundaryReplacedBytes ?: JSONObject.NULL)
        .put("cycleBoundaryPublishFailures", counters.cycleBoundaryPublishFailures ?: JSONObject.NULL)
        .put("cycleProcessPublishedEvents", counters.cycleProcessPublishedEvents ?: JSONObject.NULL)
        .put("cycleProcessPublishedBytes", counters.cycleProcessPublishedBytes ?: JSONObject.NULL)
        .put("cycleProcessReplacedEvents", counters.cycleProcessReplacedEvents ?: JSONObject.NULL)
        .put("cycleProcessReplacedBytes", counters.cycleProcessReplacedBytes ?: JSONObject.NULL)
        .put("privateConfirmedSendObservations", counters.privateConfirmedSendObservations ?: JSONObject.NULL)
        .put("greetingsConfirmedSendObservations", counters.greetingsConfirmedSendObservations ?: JSONObject.NULL)
        .put("privateCompletedSendObservations", counters.privateCompletedSendObservations ?: JSONObject.NULL)
        .put("greetingsCompletedSendObservations", counters.greetingsCompletedSendObservations ?: JSONObject.NULL)
        .put("publishedHandoffCycles", counters.publishedHandoffCycles ?: JSONObject.NULL)
        .put("publishedImageVerifiedCycles", counters.publishedImageVerifiedCycles ?: JSONObject.NULL)
        .put("publishedAiCycleElapsedMs", counters.publishedAiCycleElapsedMs ?: JSONObject.NULL)
        .put("publishedBrowseCycleElapsedMs", counters.publishedBrowseCycleElapsedMs ?: JSONObject.NULL)
        .put("incidentAggregatedDetailEvents", counters.incidentAggregatedDetailEvents ?: JSONObject.NULL)
        .put("retainedEvents", counters.retainedEvents)
        .put("queueDroppedEvents", counters.queueDroppedEvents)
        .put("budgetDroppedEvents", counters.budgetDroppedEvents)
        .put("incidentCaptured", counters.incidentCaptured)
        .put("incidentRejected", counters.incidentRejected)
        .put("incidentWriteFailures", counters.incidentWriteFailures)
        .put("incidentPostLimited", counters.incidentPostLimited)
        .put("incidentMerged", counters.incidentMerged)
        .put("incidentResolved", counters.incidentResolved)
        .put("incidentUnresolved", counters.incidentUnresolved)
        .put("incidentInterrupted", counters.incidentInterrupted)
}
