package com.freedom.application.ports

import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel

/** Application-facing diagnostics capability; concrete file and retention details stay in Data. */
interface RunDiagnosticsPort {
    fun activeRunId(): String?
    /** Readiness only; this never grants run authorization or starts another run. */
    fun isReadyForRunStart(): Boolean
    fun awaitReadyForRunStart(timeoutMillis: Long = 14_000L): Boolean
    /** Completion notification for callers that must recheck run authorization after startup recovery. */
    fun whenInitialized(onComplete: (Boolean) -> Unit) = onComplete(isReadyForRunStart())
    fun awaitFinalizedRun(runId: String, timeoutMillis: Long = 8_000L): Boolean
    fun latestReportText(): String
    /** Export only sealed history; the data owner prevents concurrent retention eviction. */
    fun withSealedHistoryForExport(copy: (Set<String>) -> Unit) = copy(emptySet())
    /** Diagnostic-only input; no monitor-history duplication is required. */
    fun recordInput(input: RunDiagnosticInput) {}
    /** Late producer callbacks must remain scoped to their original run. */
    fun recordInputForRun(runId: String, input: RunDiagnosticInput): Boolean = false
    /** Preserve a producer's original structured-event dedup admission. */
    fun recordInputForRun(runId: String, input: RunDiagnosticInput, allowDedup: Boolean) {
        recordInputForRun(runId, input)
    }
    /** Capture the diagnostic origin at the producer's verified admission, not callback arrival. */
    fun captureBusinessCycleOrigin(taskId: String?, runGeneration: Long?): BusinessCycleOrigin? = null
    /** Same legacy ingress and classification, but anchored to the original source. */
    fun recordLogForCycle(origin: BusinessCycleOrigin, message: String): Boolean = false
    /** Legacy transport metadata is admitted atomically against its original diagnostic run. */
    fun recordLogForRun(runId: String, message: String): Boolean = false
    /** Existing verified OCR source frame; never a new platform screenshot request. */
    fun recordOcrSourceScreenshot(source: com.freedom.core.logging.OcrObservationContext,
                                  png: ByteArray, capturedAtEpochMs: Long) {}
    /** Reuse a text-free tree from the exact OCR source page; never perform a new platform read. */
    fun recordOcrSourceTree(source: com.freedom.core.logging.OcrObservationContext,
                            snapshot: AccessibilityTreeSnapshot) {}

    /** Begin an independent, app-private OCR image-test evidence transaction; never opens a business run. */
    fun beginOcrTest(testId: String): Boolean = false
    /** Transfers the exact decoded image sent to OCR into the bounded test transaction. */
    fun recordOcrTestInput(testId: String, png: ByteArray, width: Int, height: Int, sha256: String): Boolean = false
    fun awaitOcrTestInputStored(testId: String, timeoutMillis: Long = 15_000L): Boolean = false
    /** Request-scoped OCR diagnostics; callers must provide the original testId and requestId. */
    fun recordOcrTestEvent(testId: String, requestId: String?, attempt: Int?, eventType: String,
                           level: String, message: String): Boolean = false
    /** Seal complete result, performance and recovery evidence through the shared diagnostics writer. */
    fun finishOcrTest(testId: String, outcome: String, resultJson: String,
                      performanceJson: String, recoveryJson: String): Boolean = false
    /** Wait only from a background test/export worker; never blocks recognition or the UI. */
    fun awaitOcrTestSealed(testId: String, timeoutMillis: Long = 15_000L): Boolean = false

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
