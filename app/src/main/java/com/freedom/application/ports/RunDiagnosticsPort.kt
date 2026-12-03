package com.freedom.application.ports

import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel

/** Application-facing diagnostics capability; concrete file and retention details stay in Data. */
interface RunDiagnosticsPort {
    fun activeRunId(): String?
    /** Readiness only; this never grants run authorization or starts another run. */
    fun isReadyForRunStart(): Boolean
    fun awaitReadyForRunStart(timeoutMillis: Long = 14_000L): Boolean
    fun awaitFinalizedRun(runId: String, timeoutMillis: Long = 8_000L): Boolean
    fun latestReportText(): String
    /** Export only sealed history; the data owner prevents concurrent retention eviction. */
    fun withSealedHistoryForExport(copy: (Set<String>) -> Unit) = copy(emptySet())
    /** Diagnostic-only input; no monitor-history duplication is required. */
    fun recordInput(input: RunDiagnosticInput) {}
    /** Late producer callbacks must remain scoped to their original run. */
    fun recordInputForRun(runId: String, input: RunDiagnosticInput) {}
    /** Existing verified OCR source frame; never a new platform screenshot request. */
    fun recordOcrSourceScreenshot(source: com.freedom.core.logging.OcrObservationContext,
                                  png: ByteArray, capturedAtEpochMs: Long) {}
    /** Reuse a text-free tree from the exact OCR source page; never perform a new platform read. */
    fun recordOcrSourceTree(source: com.freedom.core.logging.OcrObservationContext,
                            snapshot: AccessibilityTreeSnapshot) {}

    /** Read-only, run-scoped anomaly evidence; no task or UI authority. */
    fun pendingPageAnomaly(window: WindowRef, taskId: String): String? = null
    fun claimPageAnomaly(runId: String): Boolean = false
    fun matchingPageAnomalySequence(runId: String, taskId: String, window: WindowRef?): Long? = null
    /** Declare a typed fault through the same ingress and obtain its exact retained sequence. */
    fun recordPageAnomalyTrigger(runId: String, input: RunDiagnosticInput): Long? = null
    /** An explicit producer may select only its own fault, never a nearby higher-priority event. */
    fun matchingPageAnomalySequence(runId: String, taskId: String, window: WindowRef?,
                                    expectedTriggerSequence: Long): Long? =
        matchingPageAnomalySequence(runId, taskId, window)?.takeIf { it == expectedTriggerSequence }
    fun recordPageAnomalyUnavailable(runId: String, taskId: String, window: WindowRef?,
                                     triggerSequence: Long?, reason: String) {}
    fun recordPageAnomaly(runId: String, taskId: String, runGeneration: Long, reason: String,
                          snapshot: AccessibilityTreeSnapshot, triggerSequence: Long? = null) {}

    /** Run-scoped, pre-sanitized wire evidence. Never routed through ordinary runtime logs. */
    fun recordAiContextDiagnostic(runId: String, jsonLine: String) {}

    fun recordStructured(
        eventType: String,
        category: RunLogCategory,
        level: RunLogLevel = RunLogLevel.INFO,
        component: String,
        message: String,
        actionId: String? = null,
        windowId: Int? = null,
        previousState: String? = null,
        currentState: String? = null,
        result: String? = null,
        reason: String? = null,
        errorType: String? = null,
        errorDetail: String? = null,
        packageName: String? = null,
        activityClass: String? = null,
        pageGeneration: Long? = null,
        inputOrigin: String? = null,
        inputOriginEvidence: String? = null,
        viewId: String? = null
    )

    fun recordException(
        component: String,
        eventType: String,
        message: String,
        error: Throwable,
        actionId: String? = null,
        windowId: Int? = null
    )
}
